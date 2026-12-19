package com.fearmikey.thunderclap.audio

import android.os.Process
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.ShotDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread

/** One input-meter bar: peak level mapped to 0..1 (-60..0 dBFS) and whether a hit landed in it. */
data class MeterBar(val level: Float, val hot: Boolean)

fun meterLevel(dbfs: Double): Float = ((dbfs + 60.0) / 60.0).toFloat().coerceIn(0f, 1f)

/** Rolling meter: one bar per ~25 ms, the last [size] bars. */
class MeterHistory(private val size: Int = 48, private val samplesPerBar: Int = 1_200) {
    private val bars = ArrayDeque<MeterBar>()
    private var acc = 0
    private var peak = -180.0
    private var hot = false

    fun add(count: Int, peakDbfs: Double, hit: Boolean): Boolean {
        acc += count
        if (peakDbfs > peak) peak = peakDbfs
        hot = hot || hit
        if (acc < samplesPerBar) return false
        bars.addLast(MeterBar(meterLevel(peak), hot))
        while (bars.size > size) bars.removeFirst()
        acc = 0; peak = -180.0; hot = false
        return true
    }

    fun snapshot(): List<MeterBar> = List(size - bars.size) { MeterBar(0f, false) } + bars
    fun clear() { bars.clear(); acc = 0; peak = -180.0; hot = false }
}

/**
 * Mic level monitor for the Beep & detection screen: live meter, hit counter and calibration
 * (peak level of each hit). Runs only while that screen is visible.
 */
class LevelMonitor(private val micFactory: () -> MicSource) {
    data class State(
        val running: Boolean = false,
        val bars: List<MeterBar> = emptyList(),
        val hits: Int = 0,
        /** Peak dBFS of each hit since the last [resetHits] (calibration uses the quietest). */
        val hitPeaks: List<Double> = emptyList(),
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var config = DetectionConfig()
    @Volatile private var running = false
    @Volatile private var reset = false
    @Volatile private var generation = 0

    fun setConfig(c: DetectionConfig) { config = c }
    fun resetHits() { reset = true }

    fun start() {
        if (running) return
        running = true
        val gen = ++generation
        thread(name = "tc-meter") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val mic = micFactory()
            if (!mic.start()) {
                _state.value = State(failed = true)
                running = false
                return@thread
            }
            val sr = mic.sampleRate
            var cfg = config
            val det = ShotDetector(sr, cfg)
            val meter = MeterHistory(samplesPerBar = sr / 40)
            val buf = FloatArray(sr / 100)
            val peaks = ArrayList<Double>()
            var lastPublish = 0L
            _state.value = State(running = true, bars = meter.snapshot())
            try {
                while (running && gen == generation) {
                    val n = mic.read(buf)
                    if (n < 0) { _state.value = _state.value.copy(failed = true); break }
                    if (n == 0) continue
                    if (config != cfg) { cfg = config; det.config = cfg }
                    if (reset) { reset = false; peaks.clear() }
                    val onsets = det.process(buf, n)
                    onsets.forEach { peaks += it.peakDbfs }
                    meter.add(n, det.lastPeakDbfs, onsets.isNotEmpty())
                    val now = System.nanoTime()
                    if (now - lastPublish > 33_000_000L || onsets.isNotEmpty()) {
                        lastPublish = now
                        _state.value = State(true, meter.snapshot(), peaks.size, peaks.toList())
                    }
                }
            } finally {
                mic.stop()
                if (gen == generation) _state.value = _state.value.copy(running = false)
            }
        }
    }

    fun stop() {
        running = false
        generation++
    }
}
