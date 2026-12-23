package com.fearmikey.thunderclap.core

/**
 * The scoring work on one clip, kept so leaving the screen never loses it: markers, detection
 * preset, par, hits, power factor and official time. Saved per clip and restored when the same
 * clip is opened again (matched by its uri or, after a fresh pick, by [fingerprint]).
 */
data class VideoSession(
    val uri: String,
    val fingerprint: String,
    val savedAtMs: Long,
    val markers: VideoMarkers,
    /** Index of the detected beep candidate, -1 = set by hand. */
    val beepIndex: Int,
    val preset: DetectionPreset,
    val parTimesMs: List<Long>,
    val score: Scorecard,
    /** Markers were changed by hand after the last detection (a preset switch asks first). */
    val edited: Boolean,
    /** The overlay's hit factor gauge was switched on for this clip. */
    val hfGauge: Boolean = false,
) {
    val shotCount: Int get() = markers.toShotString().shotCount

    /** Stage time as the scoring card shows it (official time first), or null without one. */
    val timeMs: Long? get() = score.timeMs(markers.toShotString())

    /** Hit factor, or null when no hits were entered or there is no time. */
    val hitFactor: Double? get() = if (score.hits.isEmpty) null else score.hitFactor(markers.toShotString())

    /** Same work on the same clip, whenever it was saved. */
    fun sameWork(other: VideoSession): Boolean = copy(savedAtMs = 0) == other.copy(savedAtMs = 0)

    fun encode(): String = buildString {
        fun kv(k: String, v: Any?) { append(k).append('=').append(v ?: "").append('\n') }
        kv("v", 1)
        kv("uri", uri.replace("\n", ""))
        kv("fp", fingerprint)
        kv("at", savedAtMs)
        kv("beep", markers.beepMs)
        kv("shots", markers.shotsMs.joinToString(","))
        kv("bi", beepIndex)
        kv("preset", preset.name)
        kv("par", parTimesMs.joinToString(","))
        val h = score.hits
        kv("hits", listOf(h.a, h.c, h.d, h.miss, h.noShoot, h.procedural, h.otherPenalty).joinToString(","))
        kv("pf", score.powerFactor.name)
        kv("official", score.officialTimeMs)
        kv("edited", edited)
        kv("gauge", hfGauge)
    }

    companion object {
        /** Fingerprint of a clip that survives a new picker uri: duration, displayed size and file size. */
        fun fingerprint(durationMs: Long, width: Int, height: Int, sizeBytes: Long): String =
            "$durationMs:${width}x$height:$sizeBytes"

        /** Null when [text] is not a session this version can read. */
        fun decode(text: String): VideoSession? = runCatching {
            val m = text.lineSequence().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            if (m["v"] != "1") return null
            fun longs(k: String) = m[k].orEmpty().split(',').filter { it.isNotBlank() }.map { it.trim().toLong() }
            val hits = longs("hits").map { it.toInt() }.let { l -> List(7) { l.getOrElse(it) { 0 } } }
            VideoSession(
                uri = m.getValue("uri"),
                fingerprint = m["fp"].orEmpty(),
                savedAtMs = m["at"]?.toLongOrNull() ?: 0,
                markers = VideoMarkers(m["beep"]?.toLongOrNull(), longs("shots").sorted()),
                beepIndex = m["bi"]?.toIntOrNull() ?: -1,
                preset = DetectionPreset.entries.firstOrNull { it.name == m["preset"] } ?: DetectionPreset.OUTDOOR,
                parTimesMs = longs("par"),
                score = Scorecard(
                    hits = Hits(hits[0], hits[1], hits[2], hits[3], hits[4], hits[5], hits[6]),
                    powerFactor = PowerFactor.entries.firstOrNull { it.name == m["pf"] } ?: PowerFactor.MINOR,
                    officialTimeMs = m["official"]?.toLongOrNull(),
                ),
                edited = m["edited"] == "true",
                hfGauge = m["gauge"] == "true",
            )
        }.getOrNull()

        /** Keeps the newest [max] sessions (by save time); returns the uris to drop. */
        fun toDrop(sessions: List<VideoSession>, max: Int): List<String> =
            sessions.sortedByDescending { it.savedAtMs }.drop(max).map { it.uri }
    }
}
