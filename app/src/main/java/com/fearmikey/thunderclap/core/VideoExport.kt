package com.fearmikey.thunderclap.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Export resolution (overlay screen "Export size"). The short side of the output, never above the
 * source: a 720p clip exports at 720p with either choice, a 4K clip at 720p or 1080p.
 */
enum class ExportSize(val shortSide: Int) {
    HD_720(720),
    FULL_HD_1080(1080),
    ;

    companion object {
        /** 720p: fast, small, plenty for Instagram and messengers, and safe on phones with little memory. */
        val DEFAULT = HD_720
    }
}

object ExportSizing {
    /** Short side to scale the output to, or null to keep the source size (already small enough). */
    fun targetShortSide(sourceW: Int, sourceH: Int, size: ExportSize): Int? {
        val short = min(sourceW, sourceH)
        return if (short <= 0 || short <= size.shortSide) null else size.shortSide
    }

    /** Output frame size (even numbers, as encoders want), as displayed. */
    fun outputSize(sourceW: Int, sourceH: Int, size: ExportSize): Pair<Int, Int> {
        val target = targetShortSide(sourceW, sourceH, size) ?: return sourceW to sourceH
        val k = target.toDouble() / min(sourceW, sourceH)
        fun even(v: Double) = max(2, (v / 2).roundToInt() * 2)
        return even(sourceW * k) to even(sourceH * k)
    }

    /** True when the choice matters for this clip (its short side is above 720). */
    fun offersChoice(sourceW: Int, sourceH: Int): Boolean = targetShortSide(sourceW, sourceH, ExportSize.HD_720) != null

    /** "1080p" for standard sizes, "484×640" for odd ones (\"484p\" reads like a typo). */
    fun label(w: Int, h: Int): String {
        val short = min(w, h)
        if (short <= 0) return ""
        return if (short in STANDARD) "${short}p" else "$w×$h"
    }

    private val STANDARD = setOf(144, 240, 360, 480, 540, 720, 1080, 1440, 2160, 4320)
}

/** A slice of the clip in media time: [startMs, endMs). */
data class ClipRange(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
}

/**
 * "Trim to the run": the export starts [BEFORE_BEEP_MS] before the beep and ends [AFTER_LAST_MS]
 * after the last shot, so the result card stays on screen that long. The HUD times its frames from
 * the beep, so the export shifts it by [ClipRange.startMs].
 */
object ExportTrim {
    const val BEFORE_BEEP_MS = 2_000L
    const val AFTER_LAST_MS = 3_000L

    /**
     * The trimmed range, or null when it would keep (about) the whole clip anyway. [lastShotMs] is
     * the last shot's media time (null = no shots: the end is counted from the beep).
     * [durationMs] <= 0 = unknown (the end is then not clamped).
     */
    fun range(beepMs: Long, lastShotMs: Long?, durationMs: Long): ClipRange? {
        val start = (beepMs - BEFORE_BEEP_MS).coerceAtLeast(0)
        var end = maxOf(lastShotMs ?: beepMs, beepMs) + AFTER_LAST_MS
        if (durationMs > 0) end = end.coerceAtMost(durationMs)
        if (end <= start) return null
        val whole = durationMs > 0 && start < KEEP_SLACK_MS && end > durationMs - KEEP_SLACK_MS
        return if (whole) null else ClipRange(start, end)
    }

    /** Cutting less than this off both ends isn't worth a trim. */
    private const val KEEP_SLACK_MS = 250L
}

/**
 * Time left of an export. Transformer's percentage runs along the clip's media time, but the cost
 * per media second is far from even: the first seconds include codec setup and the seek to a trim
 * start, the run (beep to last shot) redraws the HUD on every frame, and after the last shot the HUD
 * is static and frames go about 4x faster (measured on the emulator). Averaging since the start, the
 * old estimate was 2-3x too high on long clips, whose tail is mostly static.
 *
 * So each part is timed on its own: the time per media ms is learned separately for the run
 * ([busyFromMs]..[busyToMs], relative to the export's start) and for the tail after it; a part not
 * reached yet is estimated from the one before it (the tail at [TAIL_FACTOR] of the run's cost).
 * [clipMs] <= 0 = unknown length (then only the overall rate is used). Null until [minElapsedMs]
 * have passed and the progress moved.
 */
class EtaEstimator(
    private val clipMs: Long,
    private val busyFromMs: Long = 0,
    private val busyToMs: Long = 0,
    private val minElapsedMs: Long = 4_000,
) {
    private var lastT = -1L
    private var lastPos = 0L
    private var firstT = -1L
    private var firstPos = 0L
    private var busyT = 0L
    private var busyM = 0L
    private var tailT = 0L
    private var tailM = 0L

    fun add(elapsedMs: Long, percent: Int): Long? {
        // The setup before the first percent says nothing about the rendering speed.
        if (percent <= 0) return null
        val len = if (clipMs > 0) clipMs else 100_000L
        val pos = len * percent.coerceAtMost(100) / 100
        if (firstT < 0) { firstT = elapsedMs; firstPos = pos }
        if (lastT >= 0 && elapsedMs > lastT && pos > lastPos) {
            val mid = (lastPos + pos) / 2
            val dt = elapsedMs - lastT
            val dm = pos - lastPos
            when {
                clipMs <= 0 -> {}
                mid in busyFromMs until busyToMs -> { busyT += dt; busyM += dm }
                mid >= busyToMs -> { tailT += dt; tailM += dm }
            }
        }
        if (lastT < 0 || pos != lastPos) { lastT = elapsedMs; lastPos = pos }
        if (elapsedMs < minElapsedMs || percent >= 100) return null
        val overallM = pos - firstPos
        if (overallM <= 0) return null
        val overall = (elapsedMs - firstT).toDouble() / overallM
        if (clipMs <= 0) return Math.round((len - pos) * overall)
        val busyRate = if (busyM >= MIN_SAMPLE_MS) busyT.toDouble() / busyM else overall
        val tailRate = if (tailM >= MIN_SAMPLE_MS) tailT.toDouble() / tailM else busyRate * TAIL_FACTOR
        val before = (minOf(busyFromMs, clipMs) - pos).coerceAtLeast(0)
        val busy = (minOf(busyToMs, clipMs) - maxOf(pos, busyFromMs)).coerceAtLeast(0)
        val tail = (clipMs - maxOf(pos, busyToMs)).coerceAtLeast(0)
        return Math.round(before * overall + busy * busyRate + tail * tailRate)
    }

    private companion object {
        /** Media ms a part must cover before its own rate is trusted. */
        const val MIN_SAMPLE_MS = 300L

        /** Cost of a static-HUD frame after the last shot relative to the run (emulator: about 0.26). */
        const val TAIL_FACTOR = 0.3
    }
}

/**
 * What the burned-in HUD looks like at one moment, reduced to the parts that change it. Frames
 * with the same key draw the same pixels, so the export redraws (and re-uploads) the overlay only
 * when the key changes: before the beep and after the last shot the HUD is static.
 */
object HudFrameKey {
    fun of(string: ShotString, tMs: Long, officialTimeMs: Long?): Long {
        val f = Hud.at(string, tMs)
        val shown = if (f.finished && officialTimeMs != null) officialTimeMs else f.elapsedMs
        val hundredths = Math.floorDiv(shown + 5, 10)
        // shots fired (< 4096) | finished | hundredths shown
        return (hundredths shl 13) or (f.shotsFired.toLong().coerceAtMost(4095) shl 1) or (if (f.finished) 1L else 0L)
    }

    /**
     * What the hit factor gauge shows at [tMs]: the value in steps of 0.005 (finer than its two
     * decimals) and its color zone, which can change within one step (the needle settling onto the
     * final value turns it green).
     */
    fun gauge(timeline: HitFactorTimeline, tMs: Long): Long {
        val v = timeline.displayAt(tMs)
        return Math.round(v * 200) * 4 + HitFactorTimeline.zone(v, timeline.finalHf).ordinal
    }
}
