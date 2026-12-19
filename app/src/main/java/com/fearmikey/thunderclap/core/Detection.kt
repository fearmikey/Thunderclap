package com.fearmikey.thunderclap.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

enum class DetectionPreset { OUTDOOR, INDOOR, DRY_FIRE, CUSTOM }

/**
 * Shot detection settings.
 * @param sensitivity 1 (only very loud impulses) .. 10 (quiet dry-fire clicks).
 * @param echoMs hold-off after a detected shot; impulses inside it are echoes and ignored.
 * @param riseDb how far a block must jump above the recent background to count as an onset.
 * @param highPassHz removes wind/handling rumble; dry fire uses a higher cutoff (clicks are bright).
 */
data class DetectionConfig(
    val sensitivity: Int = 5,
    val echoMs: Int = 60,
    val riseDb: Double = 12.0,
    val highPassHz: Double = 150.0,
) {
    init {
        require(sensitivity in 1..10)
        require(echoMs in 0..1_000)
    }

    /** Onset threshold in dBFS: sensitivity 1 = -6 dBFS, 10 = -50 dBFS. */
    val thresholdDbfs: Double get() = -6.0 - (sensitivity - 1) * (44.0 / 9.0)

    companion object {
        fun preset(p: DetectionPreset, current: DetectionConfig = DetectionConfig()): DetectionConfig = when (p) {
            DetectionPreset.OUTDOOR -> DetectionConfig(sensitivity = 5, echoMs = 60)
            DetectionPreset.INDOOR -> DetectionConfig(sensitivity = 4, echoMs = 90)
            DetectionPreset.DRY_FIRE -> DetectionConfig(sensitivity = 9, echoMs = 40, riseDb = 10.0, highPassHz = 1_000.0)
            DetectionPreset.CUSTOM -> current
        }

        /** Threshold sensitivity that puts the quietest calibration hit 6 dB above the threshold. */
        fun sensitivityForPeak(quietestPeakDbfs: Double): Int {
            val target = quietestPeakDbfs - 6.0
            val s = 1 + Math.round((-6.0 - target) * 9.0 / 44.0).toInt()
            return s.coerceIn(1, 10)
        }
    }
}

fun dbfs(amplitude: Double): Double = if (amplitude <= 1e-9) -180.0 else 20 * log10(amplitude)
fun fromDbfs(db: Double): Double = 10.0.pow(db / 20.0)

/** A detected impulse: sample index of the onset and its peak level. */
data class Onset(val sample: Long, val peakDbfs: Double)

/**
 * Streaming impulse (shot / trigger click) detector for mono float PCM in [-1, 1].
 * Feed consecutive chunks with [process]; sample indices are absolute (counted from the first
 * sample ever fed), so the caller maps them to time with its own clock.
 */
class ShotDetector(private val sampleRate: Int, config: DetectionConfig) {
    var config: DetectionConfig = config
        set(value) { field = value; setupFilter() }

    private val blockSize = max(1, sampleRate / 1000) // 1 ms blocks
    private val historyBlocks = 10                   // background = mean of the last 10 ms
    private val history = DoubleArray(historyBlocks)
    private var historyPos = 0
    private var historyFill = 0

    private var hpA = 0.0
    private var hpPrevIn = 0.0
    private var hpPrevOut = 0.0

    private var block = DoubleArray(blockSize)
    private var blockFill = 0
    private var blockStart = 0L
    private var position = 0L
    private var holdUntil = -1L
    private var ignoreUntil = -1L

    /** Peak level (dBFS) of the most recent [process] call, for the input meter. */
    var lastPeakDbfs: Double = -180.0
        private set

    init { setupFilter() }

    private fun setupFilter() {
        val rc = 1.0 / (2 * Math.PI * config.highPassHz)
        val dt = 1.0 / sampleRate
        hpA = rc / (rc + dt)
    }

    /** Ignore everything before this absolute sample (e.g. while our own start beep plays). */
    fun ignoreUntil(sample: Long) { ignoreUntil = max(ignoreUntil, sample) }

    fun reset() {
        history.fill(0.0); historyPos = 0; historyFill = 0
        hpPrevIn = 0.0; hpPrevOut = 0.0; blockFill = 0; blockStart = 0; position = 0
        holdUntil = -1; ignoreUntil = -1; lastPeakDbfs = -180.0
    }

    fun process(samples: FloatArray, count: Int = samples.size): List<Onset> {
        val out = ArrayList<Onset>(2)
        var chunkPeak = 0.0
        val threshold = fromDbfs(config.thresholdDbfs)
        val riseFactor = fromDbfs(config.riseDb)
        for (i in 0 until count) {
            val x = samples[i].toDouble()
            val y = hpA * (hpPrevOut + x - hpPrevIn)
            hpPrevIn = x; hpPrevOut = y
            val a = abs(y)
            if (a > chunkPeak) chunkPeak = a
            if (blockFill == 0) blockStart = position
            block[blockFill++] = a
            position++
            if (blockFill == blockSize) {
                evaluateBlock(threshold, riseFactor)?.let(out::add)
                blockFill = 0
            }
        }
        lastPeakDbfs = dbfs(chunkPeak)
        return out
    }

    private fun evaluateBlock(threshold: Double, riseFactor: Double): Onset? {
        var peak = 0.0
        var firstOver = -1
        for (j in 0 until blockSize) {
            val v = block[j]
            if (v > peak) peak = v
            if (firstOver < 0 && v >= threshold) firstOver = j
        }
        var bgSum = 0.0
        for (k in 0 until historyFill) bgSum += history[k]
        val background = if (historyFill == 0) 0.0 else bgSum / historyFill
        // push this block's mean level into the background history
        var mean = 0.0
        for (j in 0 until blockSize) mean += block[j]
        history[historyPos] = mean / blockSize
        historyPos = (historyPos + 1) % historyBlocks
        if (historyFill < historyBlocks) historyFill++

        if (firstOver < 0) return null
        val onset = blockStart + firstOver
        if (onset < ignoreUntil || onset < holdUntil) return null
        if (peak < background * riseFactor) return null
        holdUntil = onset + config.echoMs.toLong() * sampleRate / 1000
        return Onset(onset, dbfs(peak))
    }

    companion object {
        /** Offline helper: detect over a whole buffer. */
        fun detectAll(samples: FloatArray, sampleRate: Int, config: DetectionConfig, fromSample: Long = 0): List<Onset> {
            val d = ShotDetector(sampleRate, config)
            d.ignoreUntil(fromSample)
            val chunk = 4096
            val res = ArrayList<Onset>()
            var i = 0
            val buf = FloatArray(chunk)
            while (i < samples.size) {
                val n = minOf(chunk, samples.size - i)
                System.arraycopy(samples, i, buf, 0, n)
                res += d.process(buf, n)
                i += n
            }
            return res
        }

        /**
         * Drops onsets far quieter than the loudest one (other shooters on neighboring bays when
         * analyzing a video). [maxBelowDb] = how far below the loudest onset a shot may be.
         */
        fun keepLoudest(onsets: List<Onset>, maxBelowDb: Double): List<Onset> {
            val loudest = onsets.maxOfOrNull { it.peakDbfs } ?: return onsets
            return onsets.filter { it.peakDbfs >= loudest - maxBelowDb }
        }
    }
}

/** Sine beep with short raised-cosine fades (no clicks), for the start and par beeps. */
object ToneSynth {
    fun beep(sampleRate: Int, freqHz: Double, durationMs: Int, volume: Double, fadeMs: Int = 4): FloatArray {
        val n = (sampleRate.toLong() * durationMs / 1000).toInt()
        val fade = minOf(n / 2, sampleRate * fadeMs / 1000)
        val v = volume.coerceIn(0.0, 1.0)
        val w = 2 * Math.PI * freqHz / sampleRate
        return FloatArray(n) { i ->
            val env = when {
                fade > 0 && i < fade -> 0.5 - 0.5 * kotlin.math.cos(Math.PI * i / fade)
                fade > 0 && i >= n - fade -> 0.5 - 0.5 * kotlin.math.cos(Math.PI * (n - 1 - i) / fade)
                else -> 1.0
            }
            (v * env * kotlin.math.sin(w * i)).toFloat()
        }
    }

    fun toPcm16(f: FloatArray): ShortArray =
        ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }

    /** Exponential map for the pitch slider: 0..1 -> 800..4000 Hz. */
    fun pitchForSlider(p: Double): Double = 800.0 * exp(p.coerceIn(0.0, 1.0) * kotlin.math.ln(5.0))
}
