package com.fearmikey.thunderclap.core

/**
 * Memory check before decoding a video's audio track. The decoder keeps the whole track as mono
 * float (4 bytes per sample: 48 kHz = 11.5 MB per minute, 3 minutes = 35 MB) in one buffer sized
 * from the container's duration, and keeps that buffer (with a short zero tail) instead of making a
 * trimmed copy. A clip that wouldn't fit is refused with a message instead of crashing the app with
 * an OutOfMemoryError.
 */
object VideoDecodeBudget {
    /** Share of the free heap the decode may use (the player, the UI and the analysis need the rest). */
    const val HEAP_SHARE = 0.5

    /** Longest zero tail (seconds) the decoder leaves at the end instead of copying the track. */
    const val MAX_TAIL_S = 2

    /** Bytes available for the decode: [HEAP_SHARE] of what is left of the heap. */
    fun budgetBytes(maxHeap: Long, usedHeap: Long): Long =
        ((maxHeap - usedHeap).coerceAtLeast(0) * HEAP_SHARE).toLong()

    /** Bytes for a track of [samples] mono float samples. */
    fun peakBytes(samples: Long): Long = samples * 4

    fun fits(samples: Long, budget: Long): Boolean = peakBytes(samples) <= budget

    /** Longest clip (whole minutes) that fits [budget] at [sampleRate]. */
    fun maxMinutes(sampleRate: Int, budget: Long): Int =
        if (sampleRate <= 0) 0 else (budget / peakBytes(sampleRate.toLong()) / 60).toInt()
}
