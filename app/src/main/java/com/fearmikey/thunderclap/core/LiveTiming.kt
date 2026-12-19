package com.fearmikey.thunderclap.core

import kotlin.math.abs

/**
 * Live timer clock helpers. The live engine counts microphone samples from the moment the mic
 * opened; every time it hands to [TimerMachine] is that count converted to ms, so shots, the start
 * beep and par beeps all live on one audio clock.
 */
object SampleClock {
    fun msOf(sample: Long, sampleRate: Int): Long = Math.floorDiv(sample * 1000, sampleRate.toLong())

    fun sampleOf(ms: Long, sampleRate: Int): Long = ms * sampleRate / 1000

    /**
     * Mic sample captured at [nanos] (monotonic), given one anchor pair from
     * `AudioRecord.getTimestamp` (or "the last sample read arrived at this time").
     */
    fun sampleAtNanos(anchorSample: Long, anchorNanos: Long, nanos: Long, sampleRate: Int): Long =
        anchorSample + Math.floorDiv((nanos - anchorNanos) * sampleRate, 1_000_000_000L)
}

/**
 * Fixed-size ring of the most recent mic samples, addressed by absolute sample index, so the beep
 * aligner can look back at the audio around the scheduled start beep.
 */
class SampleRing(val capacity: Int) {
    private val buf = FloatArray(capacity)

    /** Absolute index of the next sample to be written (= total samples written). */
    var end: Long = 0
        private set

    val start: Long get() = maxOf(0L, end - capacity)

    fun write(samples: FloatArray, count: Int = samples.size) {
        for (i in 0 until count) {
            buf[((end + i) % capacity).toInt()] = samples[i]
        }
        end += count
    }

    /** Copy of samples [from, to) clipped to what is still held; null when nothing overlaps. */
    fun slice(from: Long, to: Long): Pair<Long, FloatArray>? {
        val a = maxOf(from, start)
        val b = minOf(to, end)
        if (b <= a) return null
        val out = FloatArray((b - a).toInt())
        for (i in out.indices) out[i] = buf[((a + i) % capacity).toInt()]
        return a to out
    }

    fun clear() { end = 0 }
}

/**
 * Finds our own start beep in the mic stream (docs/DESIGN.md "Timing accuracy").
 * The search covers from a little before the moment we asked the speaker to play it up to the
 * fallback estimate plus the beep length and a margin for Bluetooth/output latency.
 */
object BeepAlign {
    data class Window(val from: Long, val to: Long)

    /**
     * @param playCallSample mic position when AudioTrack.play() was called.
     * @param fallbackSample beep onset estimated from audio timestamps (+ Bluetooth delay).
     * @param beepMs beep length.
     */
    fun window(playCallSample: Long, fallbackSample: Long, beepMs: Int, sampleRate: Int, marginMs: Int = 250): Window {
        val pre = SampleClock.sampleOf(30, sampleRate)
        val from = minOf(playCallSample, fallbackSample) - pre
        val to = maxOf(playCallSample, fallbackSample) + SampleClock.sampleOf((beepMs + marginMs).toLong(), sampleRate)
        return Window(maxOf(0L, from), to)
    }

    /**
     * Absolute onset sample of the beep inside [samples] (which starts at absolute index
     * [sliceStart]); the candidate nearest to [expectedSample] wins. Null = not heard.
     */
    fun find(
        samples: FloatArray,
        sliceStart: Long,
        sampleRate: Int,
        pitchHz: Double,
        beepMs: Int,
        expectedSample: Long,
        fadeMs: Int = 4,
    ): Long? {
        val params = BeepDetector.Params(
            freqHintHz = pitchHz,
            minDurationMs = (beepMs * 0.5).toInt().coerceIn(40, 200),
            minLevelDbfs = -55.0,
            minTonality = 0.35,
        )
        val c = BeepDetector.find(samples, sampleRate, params)
        if (c.isEmpty()) return null
        // BeepDetector reports where the tone reaches half its amplitude; our beep's raised-cosine
        // fade-in (ToneSynth, fadeMs) gets there after half the fade, so step back by that much.
        val fadeHalf = SampleClock.sampleOf(fadeMs.toLong(), sampleRate) / 2
        return c.map { sliceStart + it.startSample - fadeHalf }.minBy { abs(it - expectedSample) }
    }
}

/**
 * Sample ranges where our own beeps play: onsets inside them are the beep, not a shot.
 * Ranges are kept sorted by start; [prune] drops ranges that ended before a position.
 */
class MuteWindows {
    private val ranges = ArrayList<LongRange>()

    fun add(from: Long, to: Long) {
        if (to < from) return
        ranges += from..to
        ranges.sortBy { it.first }
    }

    fun contains(sample: Long): Boolean = ranges.any { sample in it }

    fun prune(before: Long) { ranges.removeAll { it.last < before } }

    fun clear() = ranges.clear()

    val size: Int get() = ranges.size
}

/**
 * Tells our par beep's onset from a shot fired while it plays: a beep's first milliseconds are a
 * pure tone at its pitch, a shot is broadband. [toneRatio] is the share of the window's energy at
 * [freqHz] (Goertzel, 1.0 = pure tone, ~2/N for white noise).
 */
object ToneCheck {
    const val WINDOW_MS = 5

    fun toneRatio(samples: FloatArray, sampleRate: Int, freqHz: Double): Double {
        val n = samples.size
        if (n == 0) return 0.0
        val c = 2 * kotlin.math.cos(2 * Math.PI * freqHz / sampleRate)
        var s1 = 0.0; var s2 = 0.0; var sumSq = 0.0
        for (x in samples) {
            val s0 = x + c * s1 - s2
            s2 = s1; s1 = s0
            sumSq += x.toDouble() * x
        }
        if (sumSq <= 1e-12) return 0.0
        val power = s1 * s1 + s2 * s2 - c * s1 * s2
        return (2 * power / (n * sumSq)).coerceIn(0.0, 1.0)
    }

    fun isTone(samples: FloatArray, sampleRate: Int, freqHz: Double, minRatio: Double = 0.5) =
        toneRatio(samples, sampleRate, freqHz) >= minRatio
}
