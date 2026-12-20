package com.fearmikey.thunderclap.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Editable markers of an analyzed video, in milliseconds of media time (the player's position).
 * Shots are kept as absolute times so moving the beep keeps every shot where it was heard.
 */
data class VideoMarkers(val beepMs: Long? = null, val shotsMs: List<Long> = emptyList()) {
    init { require(shotsMs.zipWithNext().all { (a, b) -> a <= b }) { "shots must be sorted" } }

    /** The string the HUD shows: shots at or after the beep, relative to it. */
    fun toShotString(parTimesMs: List<Long> = emptyList()): ShotString {
        val b = beepMs ?: return ShotString(emptyList(), parTimesMs)
        return ShotString(shotsMs.filter { it >= b }.map { it - b }, parTimesMs)
    }

    /** Shot number (1-based) of marker [index] in the string, or null when it is before the beep. */
    fun shotNumber(index: Int): Int? {
        val b = beepMs ?: return null
        val t = shotsMs.getOrNull(index) ?: return null
        if (t < b) return null
        return shotsMs.subList(0, index).count { it >= b } + 1
    }

    /**
     * Snaps the string to an official time (beep-relative): when a shot lies within [toleranceMs]
     * of it, that shot becomes the last one and later markers are dropped. Null when no shot is
     * close enough (the markers stay as they are and the official time is used on its own).
     */
    fun snappedToOfficial(officialMs: Long, toleranceMs: Long = 150): VideoMarkers? {
        val b = beepMs ?: return null
        val rel = shotsMs.filter { it >= b }.map { it - b }
        val i = OfficialTime.nearestShot(rel, officialMs, toleranceMs)
        if (i < 0) return null
        val last = b + rel[i]
        return copy(shotsMs = shotsMs.filter { it <= last })
    }

    fun withBeep(atMs: Long): VideoMarkers = copy(beepMs = atMs.coerceAtLeast(0))

    fun withShotAdded(atMs: Long): VideoMarkers = copy(shotsMs = (shotsMs + atMs.coerceAtLeast(0)).sorted())

    fun withShotRemoved(index: Int): VideoMarkers = copy(shotsMs = shotsMs.filterIndexed { i, _ -> i != index })

    /** Moves marker [index]; returns the new markers and the marker's index after re-sorting. */
    fun withShotMoved(index: Int, toMs: Long): Pair<VideoMarkers, Int> {
        val to = toMs.coerceAtLeast(0)
        val rest = shotsMs.filterIndexed { i, _ -> i != index }
        val at = rest.indexOfFirst { it > to }.let { if (it < 0) rest.size else it }
        val moved = rest.toMutableList().apply { add(at, to) }
        return copy(shotsMs = moved) to at
    }
}

/** The visible slice of the audio timeline under the waveform: [startMs, startMs + spanMs). */
data class WaveWindow(val startMs: Long, val spanMs: Long) {
    init { require(spanMs > 0) }

    val endMs: Long get() = startMs + spanMs

    fun xOf(tMs: Long, widthPx: Float): Float = (tMs - startMs).toFloat() / spanMs * widthPx

    fun timeAt(xPx: Float, widthPx: Float): Long =
        if (widthPx <= 0) startMs else startMs + Math.round(xPx / widthPx * spanMs.toDouble())

    fun contains(tMs: Long): Boolean = tMs in startMs until endMs

    /** Zooms by [factor] (< 1 = zoom in) keeping [anchorMs] at the same screen position. */
    fun zoomed(factor: Double, anchorMs: Long, durationMs: Long): WaveWindow {
        val maxSpan = max(MIN_SPAN_MS, durationMs)
        val span = (spanMs * factor).toLong().coerceIn(MIN_SPAN_MS, maxSpan)
        val frac = ((anchorMs - startMs).toDouble() / spanMs).coerceIn(0.0, 1.0)
        val start = anchorMs - Math.round(frac * span)
        return WaveWindow(start, span).clamped(durationMs)
    }

    /**
     * Where the zoom buttons zoom around: the selected marker when it is in view, else the playhead
     * when it is in view, else the middle of the window (zooming around a playhead parked at 0:00
     * jumped the view to the start of the clip).
     */
    fun zoomAnchor(selectedMs: Long?, playheadMs: Long): Long = when {
        selectedMs != null && contains(selectedMs) -> selectedMs
        contains(playheadMs) -> playheadMs
        else -> startMs + spanMs / 2
    }

    /** Scrolls so [tMs] is visible again (it lands 10% from the left edge). */
    fun following(tMs: Long, durationMs: Long): WaveWindow =
        if (contains(tMs)) this else WaveWindow(tMs - spanMs / 10, spanMs).clamped(durationMs)

    /** A jump (split chip, selected marker) outside the window centers it; inside, nothing moves. */
    fun showing(tMs: Long, durationMs: Long): WaveWindow =
        if (tMs in startMs + spanMs / 20 until endMs - spanMs / 20) this
        else WaveWindow(tMs - spanMs / 2, spanMs).clamped(durationMs)

    /** Pans by [dxPx] of a [widthPx] wide view (drag right = earlier audio). */
    fun panned(dxPx: Float, widthPx: Float, durationMs: Long): WaveWindow {
        if (widthPx <= 0) return this
        val dMs = Math.round(dxPx / widthPx * spanMs.toDouble())
        return WaveWindow(startMs - dMs, spanMs).clamped(durationMs)
    }

    /** Shows less than the whole clip, so panning makes sense. */
    fun isZoomed(durationMs: Long): Boolean = durationMs > 0 && spanMs < durationMs

    fun clamped(durationMs: Long): WaveWindow {
        if (durationMs <= 0) return copy(startMs = max(0, startMs))
        val span = min(spanMs, max(MIN_SPAN_MS, durationMs))
        val start = startMs.coerceIn(0, max(0, durationMs - span))
        return WaveWindow(start, span)
    }

    companion object {
        const val MIN_SPAN_MS = 500L

        /** Initial window: from just before the beep to a little after the last shot, at least 3 s. */
        fun around(beepMs: Long?, lastShotMs: Long?, durationMs: Long): WaveWindow {
            if (beepMs == null) return WaveWindow(0, max(MIN_SPAN_MS, min(durationMs, 6_000))).clamped(durationMs)
            val start = beepMs - 250
            val end = max((lastShotMs ?: beepMs) + 800, start + 3_000)
            return WaveWindow(start, end - start).clamped(durationMs)
        }
    }
}

/** Waveform data for the scrubber: a 1 ms peak envelope computed once, then sliced per window. */
object Waveform {
    /** Peak absolute amplitude per [blockMs] block. Index i covers [i * blockMs, (i + 1) * blockMs). */
    fun envelope(samples: FloatArray, sampleRate: Int, blockMs: Int = 1): FloatArray {
        val block = max(1, sampleRate * blockMs / 1000)
        val n = (samples.size + block - 1) / block
        val out = FloatArray(n)
        for (b in 0 until n) {
            var peak = 0f
            val end = min(samples.size, (b + 1) * block)
            for (i in b * block until end) {
                val a = abs(samples[i])
                if (a > peak) peak = a
            }
            out[b] = peak
        }
        return out
    }

    /**
     * Peaks of [buckets] equal slices of [fromMs, toMs) of an envelope whose index 0 is [envStartMs].
     * Slices outside the audio are 0.
     */
    fun peaks(envelope: FloatArray, envStartMs: Long, fromMs: Long, toMs: Long, buckets: Int): FloatArray {
        val out = FloatArray(max(0, buckets))
        if (buckets <= 0 || toMs <= fromMs) return out
        val span = (toMs - fromMs).toDouble()
        for (b in 0 until buckets) {
            val a = (fromMs + span * b / buckets).toLong() - envStartMs
            val e = max(a + 1, (fromMs + span * (b + 1) / buckets).toLong() - envStartMs)
            var peak = 0f
            var i = max(0, a)
            val end = min(envelope.size.toLong(), e)
            while (i < end) {
                val v = envelope[i.toInt()]
                if (v > peak) peak = v
                i++
            }
            out[b] = peak
        }
        return out
    }

    /** Bar height 0..1 (square-root scale: the beep and the noise floor stay visible next to shots). */
    fun displayLevel(amplitude: Float): Float = sqrt(amplitude.coerceIn(0f, 1f))

    /** Index of the x position closest to [x] within [slopPx], or -1. */
    fun nearestWithin(xs: List<Float>, x: Float, slopPx: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        xs.forEachIndexed { i, mx ->
            val d = abs(mx - x)
            if (d <= slopPx && d < bestD) { best = i; bestD = d }
        }
        return best
    }

    /**
     * Which marker chips get a number label: left to right, a chip is labelled only when it sits at
     * least [minGapPx] from the last labelled one (close shots would print "1 1 1 1" on top of each
     * other); the others show as plain ticks. [keep] (the selected marker) is always labelled and
     * its neighbors give way. [xs] must be sorted.
     */
    fun labelled(xs: List<Float>, minGapPx: Float, keep: Int = -1): BooleanArray {
        val out = BooleanArray(xs.size)
        val k = xs.getOrNull(keep)
        var last = Float.NEGATIVE_INFINITY
        xs.forEachIndexed { i, x ->
            val clearOfKeep = k == null || i == keep || abs(x - k) >= minGapPx
            if (i == keep || (clearOfKeep && x - last >= minGapPx)) {
                out[i] = true
                last = x
            }
        }
        return out
    }
}

/** Media time formatting for the video screens ("0:04.21", "1:02:03.50", "0:48"). */
object MediaTime {
    fun precise(ms: Long): String {
        val t = max(0, ms)
        val hundredths = (t / 10) % 100
        val s = t / 1000
        return clock(s) + "." + hundredths.toString().padStart(2, '0')
    }

    fun whole(ms: Long): String = clock(max(0, ms) / 1000)

    private fun clock(totalSec: Long): String {
        val h = totalSec / 3600
        val m = (totalSec / 60) % 60
        val s = totalSec % 60
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
    }

    /** Seconds left of a job that is [percent] done after [elapsedMs], or null before 1%. */
    fun etaMs(elapsedMs: Long, percent: Int): Long? =
        if (percent <= 0 || percent >= 100) null else elapsedMs * (100 - percent) / percent
}
