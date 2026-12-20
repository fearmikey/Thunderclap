package com.fearmikey.thunderclap.core

import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Settings for finding shots in a recorded video's audio.
 * @param riseDb how far the high-band energy must jump within [riseWindowMs] to count as a shot.
 * @param minGapMs shortest split accepted; closer impulses are echoes.
 * @param belowLoudestDb drop impulses this far below the loudest one (other bays, talking, steps).
 * @param afterBeepMs ignore impulses this soon after the beep ends (the beep's echo, the gate closing).
 * @param pauseMs a silence longer than this (movement, reload) only continues the string when the
 *   shooting resumes about as loud as the string so far: the loudest shot within [clusterMs] after the
 *   pause must be within [pauseBelowDb] of the string's median peak. A quieter sound after a pause
 *   (talking, footsteps, handling the phone, the next bay) ends the string.
 * @param clusterMs see [pauseMs].
 * @param endGapMs the string always ends at a silence longer than this (0 = never).
 */
data class VideoDetectionConfig(
    val riseDb: Double = 8.0,
    val riseWindowMs: Int = 20,
    val minGapMs: Int = 100,
    val belowLoudestDb: Double = 12.0,
    val afterBeepMs: Int = 150,
    val pauseMs: Int = 1_000,
    val pauseBelowDb: Double = 4.0,
    val clusterMs: Int = 700,
    val endGapMs: Int = 4_000,
) {
    companion object {
        /** Indoor bays ring longer: a bigger jump and a longer echo hold-off. */
        fun forPreset(p: DetectionPreset): VideoDetectionConfig = when (p) {
            DetectionPreset.INDOOR -> VideoDetectionConfig(riseDb = 9.0, minGapMs = 110)
            else -> VideoDetectionConfig()
        }
    }
}

/**
 * Shot finder tuned for phone videos. Phone audio is heavily processed: automatic gain control
 * pins the level near full scale during a string and a noise gate drops it to digital silence
 * between strings, so absolute level says little. A gunshot still shows up as a sudden jump of
 * the energy above 2 kHz (broadband crack), which reverb tails, speech and footsteps don't make.
 *
 * Steps: high-band log energy in 2.5 ms hops (512-point Hann FFT), jump over the minimum of the
 * previous [VideoDetectionConfig.riseWindowMs], onset = first frame above half of that jump,
 * echo hold-off, then a loudness filter on each burst's peak.
 */
object VideoShotDetector {
    const val BAND_LOW_HZ = 2_000.0
    private const val HOP_MS = 2.5
    private const val LOOK_MS = 40
    private const val PEAK_MS = 60

    /** One detected shot: absolute sample index of the onset, jump size and burst peak (dB). */
    data class Shot(val sample: Long, val riseDb: Double, val peakDb: Double)

    class Envelope(val energyDb: DoubleArray, val hopSamples: Int, val winSamples: Int) {
        /** Sample index at the center of frame [i]. */
        fun sampleOf(i: Int): Long = i.toLong() * hopSamples + winSamples / 2
    }

    fun envelope(samples: FloatArray, sampleRate: Int): Envelope {
        val win = 512.coerceAtMost(Integer.highestOneBit(max(64, sampleRate / 40)) * 2)
        val hop = max(1, (sampleRate * HOP_MS / 1000).roundToInt())
        val frames = if (samples.size < win) 0 else 1 + (samples.size - win) / hop
        val w = DoubleArray(win) { 0.5 - 0.5 * cos(2 * Math.PI * it / (win - 1)) }
        val lo = max(1, (BAND_LOW_HZ * win / sampleRate).toInt())
        val re = DoubleArray(win)
        val im = DoubleArray(win)
        val out = DoubleArray(frames)
        for (f in 0 until frames) {
            val p = f * hop
            for (i in 0 until win) { re[i] = samples[p + i] * w[i]; im[i] = 0.0 }
            BeepDetector.fft(re, im)
            var e = 0.0
            for (k in lo until win / 2) e += re[k] * re[k] + im[k] * im[k]
            out[f] = 10 * log10(e + 1e-12)
        }
        return Envelope(out, hop, win)
    }

    /** Shots at or after [fromSample] and before [toSample]. */
    fun detect(
        samples: FloatArray,
        sampleRate: Int,
        config: VideoDetectionConfig = VideoDetectionConfig(),
        fromSample: Long = 0,
        toSample: Long = Long.MAX_VALUE,
        env: Envelope = envelope(samples, sampleRate),
    ): List<Shot> {
        val e = env.energyDb
        val n = e.size
        if (n == 0) return emptyList()
        val hopMs = env.hopSamples * 1000.0 / sampleRate
        val k = max(1, (config.riseWindowMs / hopMs).roundToInt())
        val look = max(1, (LOOK_MS / hopMs).roundToInt())
        val peakN = max(1, (PEAK_MS / hopMs).roundToInt())
        val gap = max(1, (config.minGapMs / hopMs).roundToInt())
        val prevMin = DoubleArray(n)
        for (i in 0 until n) {
            var m = Double.MAX_VALUE
            for (j in max(0, i - k) until i) if (e[j] < m) m = e[j]
            prevMin[i] = if (i == 0) e[0] else m
        }
        // Pass 1 finds the loudest burst; pass 2 skips bursts too far below it WITHOUT starting the
        // echo hold-off, so a quiet sound just before a shot (a footstep, the gate opening) can't
        // swallow the shot that follows it.
        val loudest = scan(samples, env, config, fromSample, toSample, prevMin, k, look, peakN, gap, minPeakDb = null)
            .maxOfOrNull { it.peakDb } ?: return emptyList()
        return scan(samples, env, config, fromSample, toSample, prevMin, k, look, peakN, gap, minPeakDb = loudest - config.belowLoudestDb)
    }

    private fun scan(
        samples: FloatArray,
        env: Envelope,
        config: VideoDetectionConfig,
        fromSample: Long,
        toSample: Long,
        prevMin: DoubleArray,
        k: Int,
        look: Int,
        peakN: Int,
        gap: Int,
        minPeakDb: Double?,
    ): List<Shot> {
        val e = env.energyDb
        val n = e.size
        val cand = ArrayList<Shot>()
        var i = 0
        while (i < n && env.sampleOf(i) < fromSample) i++
        while (i < n) {
            if (env.sampleOf(i) >= toSample) break
            if (e[i] - prevMin[i] >= config.riseDb) {
                var top = i
                for (j in i until minOf(n, i + look)) if (e[j] > e[top]) top = j
                var pk = e[top]
                for (j in top until minOf(n, top + peakN)) if (e[j] > pk) pk = e[j]
                // Skip on the onset's own top (within LOOK_MS), not the 60 ms peak window, which can reach
                // into the next shot and give a quiet footstep that shot's level.
                if (minPeakDb != null && e[top] < minPeakDb) { i++; continue }
                val base = prevMin[i]
                val half = base + (e[top] - base) / 2
                var on = i
                while (on < top && e[on] < half) on++
                cand += Shot(refineOnset(samples, env.sampleOf(on) - env.winSamples / 2, env.sampleOf(top) + env.winSamples / 2), e[top] - base, pk)
                i = max(top, on + gap)
            } else {
                i++
            }
        }
        return cand
    }

    /**
     * Onset of the shot nearest to [centerSample] within [radiusSamples]: among the high-band jumps
     * of at least [minRiseDb] (each taken at its steepest frame), the closest one, with its onset
     * found the way [detect] finds onsets; null when nothing there jumps. A shot added or dragged by
     * hand snaps to it, so its split matches what detection would have given.
     */
    fun onsetNear(
        samples: FloatArray,
        sampleRate: Int,
        env: Envelope,
        centerSample: Long,
        radiusSamples: Long,
        minRiseDb: Double = VideoDetectionConfig().riseDb,
    ): Long? {
        val e = env.energyDb
        val n = e.size
        if (n < 3) return null
        val hopMs = env.hopSamples * 1000.0 / sampleRate
        val k = max(1, (VideoDetectionConfig().riseWindowMs / hopMs).roundToInt())
        val look = max(1, (LOOK_MS / hopMs).roundToInt())
        fun frameOf(sample: Long) = ((sample - env.winSamples / 2) / env.hopSamples).toInt().coerceIn(1, n - 2)
        val lo = frameOf(centerSample - radiusSamples)
        val hi = frameOf(centerSample + radiusSamples)
        fun base(i: Int): Double {
            var m = Double.MAX_VALUE
            for (j in max(0, i - k) until i) if (e[j] < m) m = e[j]
            return m
        }
        fun rise(i: Int) = e[i] - base(i)
        var best = -1
        var bestD = Long.MAX_VALUE
        for (i in lo..hi) {
            val r = rise(i)
            if (r < minRiseDb || r < rise(i - 1) || r < rise(i + 1)) continue
            val d = kotlin.math.abs(env.sampleOf(i) - centerSample)
            if (d < bestD) { best = i; bestD = d }
        }
        if (best < 0) return null
        val b = base(best)
        var top = best
        for (j in best until minOf(n, best + look)) if (e[j] > e[top]) top = j
        val half = b + (e[top] - b) / 2
        var on = max(0, best - k)
        while (on < top && e[on] < half) on++
        return refineOnset(samples, env.sampleOf(on) - env.winSamples / 2, env.sampleOf(top) + env.winSamples / 2)
    }

    /**
     * Sample-accurate onset inside [from, to): the first sample whose first difference (a crude
     * high-pass, so rumble and AGC drift don't count) reaches half of the largest one in the range.
     */
    fun refineOnset(samples: FloatArray, from: Long, to: Long): Long {
        val a = from.coerceIn(1, samples.size.toLong()).toInt()
        val b = to.coerceIn(1, samples.size.toLong()).toInt()
        if (b <= a) return a.toLong()
        var mx = 0f
        for (i in a until b) mx = maxOf(mx, kotlin.math.abs(samples[i] - samples[i - 1]))
        val half = mx / 2
        for (i in a until b) if (kotlin.math.abs(samples[i] - samples[i - 1]) >= half) return i.toLong()
        return a.toLong()
    }

    /**
     * Number of leading [shots] that belong to the string (see [VideoDetectionConfig.pauseMs] and
     * [VideoDetectionConfig.endGapMs]). Shots must be sorted.
     */
    fun stringLength(shots: List<Shot>, sampleRate: Int, config: VideoDetectionConfig = VideoDetectionConfig()): Int {
        if (shots.isEmpty()) return 0
        for (i in 1 until shots.size) {
            val gapMs = (shots[i].sample - shots[i - 1].sample) * 1000 / sampleRate
            if (config.endGapMs in 1 until gapMs) return i
            if (gapMs > config.pauseMs) {
                val peaks = shots.subList(0, i).map { it.peakDb }.sorted()
                val median = peaks[peaks.size / 2]
                // Judge the resumed array by its loudest shot within clusterMs: the first shot out of
                // the phone's noise gate often comes through a few dB quieter than the rest.
                var level = shots[i].peakDb
                var j = i + 1
                while (j < shots.size && (shots[j].sample - shots[j - 1].sample) * 1000 / sampleRate <= config.clusterMs &&
                    (shots[j].sample - shots[i].sample) * 1000 / sampleRate <= config.clusterMs
                ) { level = maxOf(level, shots[j].peakDb); j++ }
                if (level < median - config.pauseBelowDb) return i
            }
        }
        return shots.size
    }
}
