package com.fearmikey.thunderclap.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** A start-beep candidate found in recorded audio. */
data class BeepCandidate(
    val startSample: Long,
    val endSample: Long,
    val freqHz: Double,
    /** Mean tonality (0..1) over the run: share of the window's energy in the tone. */
    val tonality: Double,
    val levelDbfs: Double,
) {
    fun startMs(sampleRate: Int): Long = startSample * 1000 / sampleRate
    fun durationMs(sampleRate: Int): Long = (endSample - startSample) * 1000 / sampleRate
}

/**
 * Finds shot-timer beeps (a steady tone, roughly 1-5 kHz, 80 ms or longer) in mono PCM.
 * Works on any timer's beep, so a video recorded with someone else's timer can be analyzed.
 */
object BeepDetector {
    data class Params(
        val minFreqHz: Double = 900.0,
        val maxFreqHz: Double = 5_000.0,
        val minDurationMs: Int = 80,
        val minTonality: Double = 0.45,
        val minLevelDbfs: Double = -45.0,
        /** When set, only tones within +/- 8% of this frequency count (our own beep, a known timer). */
        val freqHintHz: Double? = null,
    )

    fun find(samples: FloatArray, sampleRate: Int, params: Params = Params()): List<BeepCandidate> {
        val n = fftSizeFor(sampleRate)
        val hop = n / 2
        if (samples.size < n) return emptyList()
        val window = DoubleArray(n) { 0.5 - 0.5 * cos(2 * Math.PI * it / (n - 1)) }
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val binHz = sampleRate.toDouble() / n
        val lo = max(1, (params.minFreqHz / binHz).toInt())
        val hi = minOf(n / 2 - 2, (params.maxFreqHz / binHz).toInt() + 1)

        data class Frame(val start: Long, val bin: Int, val tonal: Double, val rms: Double)
        val frames = ArrayList<Frame>(samples.size / hop + 1)
        var pos = 0
        while (pos + n <= samples.size) {
            var sumSq = 0.0
            for (i in 0 until n) {
                val s = samples[pos + i].toDouble()
                sumSq += s * s
                re[i] = s * window[i]; im[i] = 0.0
            }
            fft(re, im)
            var total = 0.0
            for (k in 1 until n / 2) total += re[k] * re[k] + im[k] * im[k]
            var bestK = lo
            var best = -1.0
            for (k in lo..hi) {
                val p = re[k] * re[k] + im[k] * im[k]
                if (p > best) { best = p; bestK = k }
            }
            val peak = (bestK - 1..bestK + 1).sumOf { re[it] * re[it] + im[it] * im[it] }
            val tonal = if (total <= 0) 0.0 else peak / total
            frames += Frame(pos.toLong(), bestK, tonal, sqrt(sumSq / n))
            pos += hop
        }

        val minLevel = fromDbfs(params.minLevelDbfs)
        fun ok(f: Frame): Boolean {
            if (f.tonal < params.minTonality || f.rms < minLevel) return false
            val hint = params.freqHintHz ?: return true
            return abs(f.bin * binHz - hint) <= hint * 0.08 + binHz
        }

        val out = ArrayList<BeepCandidate>()
        var i = 0
        while (i < frames.size) {
            if (!ok(frames[i])) { i++; continue }
            var j = i
            while (j + 1 < frames.size && ok(frames[j + 1]) && abs(frames[j + 1].bin - frames[i].bin) <= 2) j++
            val start = frames[i].start
            val end = frames[j].start + n
            val durMs = (end - start - hop) * 1000 / sampleRate // runs overlap by half a window at each end
            if (durMs >= params.minDurationMs) {
                val run = frames.subList(i, j + 1)
                val bin = run.map { it.bin }.groupingBy { it }.eachCount().maxBy { it.value }.key
                val freq = refineFreq(samples, start.toInt(), (end - start).toInt(), sampleRate, bin * binHz, binHz)
                val rms = run.maxOf { it.rms }
                out += BeepCandidate(
                    startSample = refineOnset(samples, start.toInt(), n, rms),
                    endSample = end,
                    freqHz = freq,
                    tonality = run.map { it.tonal }.average(),
                    levelDbfs = dbfs(rms * sqrt(2.0)),
                )
            }
            i = j + 1
        }
        return out
    }

    /** First sample in the run's first window whose amplitude reaches half the tone's peak. */
    private fun refineOnset(samples: FloatArray, from: Int, n: Int, toneRms: Double): Long {
        val half = toneRms * sqrt(2.0) * 0.5
        val end = minOf(samples.size, from + n)
        for (i in from until end) if (abs(samples[i]) >= half) return i.toLong()
        return from.toLong()
    }

    /** Goertzel sweep around the coarse peak to report the pitch within a few Hz. */
    private fun refineFreq(samples: FloatArray, from: Int, len: Int, sr: Int, coarse: Double, binHz: Double): Double {
        val l = minOf(len, samples.size - from, sr / 5)
        if (l <= 0) return coarse
        var bestF = coarse
        var best = -1.0
        var f = coarse - binHz
        while (f <= coarse + binHz) {
            val w = 2 * Math.PI * f / sr
            val c = 2 * cos(w)
            var s1 = 0.0; var s2 = 0.0
            for (i in 0 until l) {
                val s0 = samples[from + i] + c * s1 - s2
                s2 = s1; s1 = s0
            }
            val p = s1 * s1 + s2 * s2 - c * s1 * s2
            if (p > best) { best = p; bestF = f }
            f += 2.0
        }
        return bestF
    }

    /** ~21 ms windows: 1024 at 48 kHz, 512 at 22-24 kHz. */
    fun fftSizeFor(sampleRate: Int): Int {
        var n = 256
        while (n * 1000L / sampleRate < 20) n *= 2
        return n
    }

    /** In-place iterative radix-2 FFT. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * Math.PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * Turns a recording into a [ShotString]: start beep + the shots after it.
 * Used by video analysis; the result is editable (drag/remove/add markers) before export.
 */
object StringAnalyzer {
    data class Result(
        val beep: BeepCandidate,
        val beepCandidates: List<BeepCandidate>,
        val shotSamples: List<Long>,
        val string: ShotString,
    )

    /**
     * @param beepIndex which beep candidate starts the string (UI "Change" picks another).
     * @param maxBelowLoudestDb drop impulses this far below the loudest one (neighbor bays).
     */
    fun analyze(
        samples: FloatArray,
        sampleRate: Int,
        detection: DetectionConfig,
        parTimesMs: List<Long> = emptyList(),
        beepParams: BeepDetector.Params = BeepDetector.Params(),
        beepIndex: Int = 0,
        maxBelowLoudestDb: Double = 18.0,
    ): Result? {
        val beeps = BeepDetector.find(samples, sampleRate, beepParams)
        val beep = beeps.getOrNull(beepIndex) ?: return null
        return analyzeFromBeep(samples, sampleRate, detection, beep, beeps, parTimesMs, maxBelowLoudestDb)
    }

    fun analyzeFromBeep(
        samples: FloatArray,
        sampleRate: Int,
        detection: DetectionConfig,
        beep: BeepCandidate,
        beeps: List<BeepCandidate> = listOf(beep),
        parTimesMs: List<Long> = emptyList(),
        maxBelowLoudestDb: Double = 18.0,
    ): Result {
        // The string ends at the next beep (next shooter / next stage) or the end of the clip.
        val nextBeep = beeps.firstOrNull { it.startSample > beep.endSample }?.startSample ?: Long.MAX_VALUE
        val onsets = ShotDetector.detectAll(samples, sampleRate, detection, fromSample = beep.endSample)
            .filter { it.sample < nextBeep }
        val kept = ShotDetector.keepLoudest(onsets, maxBelowLoudestDb)
        val shotSamples = kept.map { it.sample }
        val shotsMs = shotSamples.map { (it - beep.startSample) * 1000 / sampleRate }
        return Result(beep, beeps, shotSamples, ShotString(shotsMs, parTimesMs))
    }
}
