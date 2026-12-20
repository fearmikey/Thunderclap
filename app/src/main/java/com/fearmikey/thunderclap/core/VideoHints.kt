package com.fearmikey.thunderclap.core

import kotlin.math.max

/** Why a shot marker deserves a second look (the analysis screen shows a badge and one line). */
enum class MarkerHint {
    /** Later than the official time the RO's timer showed. */
    AFTER_OFFICIAL,

    /** In a quieter group after a pause at the end: the string may have ended before it. */
    AFTER_STRING,

    /** Far shorter split than the shooter's pace (or under 0.12 s): often an echo. */
    ECHO,

    /** Much quieter than the shots of the string. */
    QUIET,

    /** More shots than scored rounds: the shortest split for the pace is the likely extra. */
    SHORT_SPLIT,
}

/**
 * Flags markers a user should check, so fixing a detection is a look at a few marked shots instead
 * of a guess. The hints never change the markers; they are deliberately simple and only say "check
 * this one". Inputs are the markers, the loudness of each marker ([levelDb], same order as
 * [VideoMarkers.shotsMs], null when unknown), the official time and the rounds scored.
 */
object MarkerHints {
    /** A split this short is an echo or a double detection when one of the pair is clearly quieter. */
    const val ECHO_MAX_MS = 120L

    /** How much quieter the echo of a short pair must be ([ECHO_MAX_MS] rule). */
    const val ECHO_LEVEL_DB = 3.0

    /** A split below this share of the pace (median split inside the arrays) looks like an echo. */
    const val ECHO_RATIO = 0.55

    /** A shot this many dB below the string's loud shots (75th percentile) is suspicious. */
    const val QUIET_DB = 8.0

    /** A pause longer than this (and [GROUP_GAP_RATIO] x the pace) separates arrays. */
    const val GROUP_GAP_MIN_MS = 600L
    const val GROUP_GAP_RATIO = 3.0

    /** A trailing array this many dB quieter (median) than everything before it may be after the string. */
    const val LATE_GROUP_DB = 5.0

    /** Shots more than this after the official time are flagged. */
    const val OFFICIAL_SLACK_MS = 50L

    /** With more shots than rounds, splits under this share of the pace are candidates for the extra. */
    const val EXTRA_RATIO = 0.8

    /** Frames of the high-band envelope that make up a marker's level (40 ms at 2.5 ms hops). */
    private const val LEVEL_MS = 40.0

    /**
     * Loudness of the shot at [sample]: the peak of the high-band energy over the first 40 ms, the
     * same measure the shot detector compares shots by. Works for markers added by hand too.
     */
    fun levelDb(env: VideoShotDetector.Envelope, sample: Long, sampleRate: Int): Double? {
        val e = env.energyDb
        if (e.isEmpty() || sampleRate <= 0) return null
        val i0 = ((sample - env.winSamples / 2) / env.hopSamples).toInt().coerceIn(0, e.size - 1)
        val n = max(1, (LEVEL_MS * sampleRate / 1000 / env.hopSamples).toInt())
        var pk = e[i0]
        for (j in i0 until minOf(e.size, i0 + n)) if (e[j] > pk) pk = e[j]
        return pk
    }

    /**
     * Hints by marker index (into [VideoMarkers.shotsMs]). Only shots at or after the beep are
     * judged; one reason per marker, in the order of the enum (the most certain first).
     * [roundsScored] null = no hits entered.
     */
    fun find(markers: VideoMarkers, levelDb: List<Double?>, officialMs: Long?, roundsScored: Int?): Map<Int, MarkerHint> {
        val beep = markers.beepMs ?: return emptyMap()
        val idx = markers.shotsMs.indices.filter { markers.shotsMs[it] >= beep }
        if (idx.isEmpty()) return emptyMap()
        val rel = idx.map { markers.shotsMs[it] - beep }
        val lv = idx.map { levelDb.getOrNull(it) }
        val out = LinkedHashMap<Int, MarkerHint>()
        fun flag(k: Int, h: MarkerHint) { if (idx[k] !in out) out[idx[k]] = h }

        // 1. After the official time.
        if (officialMs != null) rel.forEachIndexed { k, t -> if (t > officialMs + OFFICIAL_SLACK_MS) flag(k, MarkerHint.AFTER_OFFICIAL) }

        // Splits inside the string (k >= 1; the first "split" is the draw) and the shooter's pace.
        val splits = (1 until rel.size).associateWith { rel[it] - rel[it - 1] }
        val allMedian = median(splits.values.map { it.toDouble() })
        val groupGap = max(GROUP_GAP_MIN_MS.toDouble(), (allMedian ?: 0.0) * GROUP_GAP_RATIO)
        val pace = median(splits.values.filter { it <= groupGap }.map { it.toDouble() })
            ?.takeIf { splits.values.count { it <= groupGap } >= 2 }

        // 2. Quieter arrays after a pause at the end of the string.
        val starts = listOf(0) + splits.filter { (_, s) -> s > groupGap }.keys.sorted()
        for (g in starts.indices.reversed()) {
            if (g == 0) break
            val from = starts[g]
            val to = if (g + 1 < starts.size) starts[g + 1] else rel.size
            val mine = median((from until to).mapNotNull { lv[it] }) ?: break
            val before = median((0 until from).mapNotNull { lv[it] }) ?: break
            if (mine > before - LATE_GROUP_DB) break
            for (k in from until to) flag(k, MarkerHint.AFTER_STRING)
        }

        // The quieter one of a close pair is the likely echo (the later one when levels are unknown).
        fun pairPick(k: Int): Int {
            val a = lv[k - 1]
            val b = lv[k]
            return if (a != null && b != null && a < b) k - 1 else k
        }

        // 3. Echo-short splits. Under ECHO_MAX_MS alone isn't enough for a fast shooter (0.11 s pairs
        // exist): the pair must also differ in level, as an echo is quieter than its shot.
        for ((k, s) in splits) {
            val relative = pace != null && s < pace * ECHO_RATIO
            val pick = pairPick(k)
            val other = if (pick == k) k - 1 else k
            val quieter = lv[pick] == null || lv[other] == null || lv[other]!! - lv[pick]!! >= ECHO_LEVEL_DB
            if (relative || (s < ECHO_MAX_MS && quieter)) flag(pick, MarkerHint.ECHO)
        }

        // 4. Much quieter than the string's loud shots.
        val known = lv.filterNotNull().sorted()
        if (known.size >= 3) {
            val loud = known[(3 * (known.size - 1)) / 4]
            lv.forEachIndexed { k, l -> if (l != null && l < loud - QUIET_DB) flag(k, MarkerHint.QUIET) }
        }

        // 5. More shots than rounds: point at the shortest splits for the pace.
        if (roundsScored != null && roundsScored > 0 && pace != null) {
            var need = rel.size - roundsScored - idx.count { it in out }
            if (need > 0) {
                val cands = splits.filter { (_, s) -> s < pace * EXTRA_RATIO }.entries.sortedBy { it.value }
                for ((k, _) in cands) {
                    if (need <= 0) break
                    val pick = pairPick(k)
                    if (idx[pick] in out || idx[k] in out || idx[k - 1] in out) continue
                    flag(pick, MarkerHint.SHORT_SPLIT)
                    need--
                }
            }
        }
        return out
    }

    private fun median(v: List<Double>): Double? = if (v.isEmpty()) null else v.sorted()[v.size / 2]
}
