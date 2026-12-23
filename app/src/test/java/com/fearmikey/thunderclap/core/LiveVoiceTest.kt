package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** The live detector's voice filter, on synthetic sounds shaped like the real ones it was measured on. */
class LiveVoiceTest {
    private val sr = 48_000
    private val outdoor = DetectionConfig.preset(DetectionPreset.OUTDOOR)
    private val indoor = DetectionConfig.preset(DetectionPreset.INDOOR)

    /** Rough voice: damped low pulses 12 ms apart, peaking at [peakDb]. */
    private fun addThroatClear(buf: FloatArray, atMs: Long, ms: Int, peakDb: Double) {
        val start = (atMs * sr / 1000).toInt()
        val period = sr * 12 / 1000
        val tone = DoubleArray(sr * ms / 1000) { i ->
            val p = (i % period).toDouble() / sr
            exp(-p / 0.0015) * (sin(2 * PI * 500 * p) + 0.6 * sin(2 * PI * 1_300 * p) + 0.3 * sin(2 * PI * 2_600 * p)) *
                min(1.0, i / (sr * 0.03))
        }
        val g = fromDbfs(peakDb) / tone.maxOf { abs(it) }
        for (i in tone.indices) buf[start + i] += (tone[i] * g).toFloat()
    }

    private fun ms(buf: FloatArray, c: DetectionConfig) = ShotDetector.detectAll(buf, sr, c).map { it.sample * 1000 / sr }

    @Test fun oneThroatClearUsedToBeSeveralShotsAndIsNoneNow() {
        val buf = Synth.silence(sr, 2.0)
        addThroatClear(buf, 500, 600, -9.0)
        assertTrue(ms(buf, DetectionConfig(sensitivity = 4, echoMs = 90, voiceFilter = false)).size >= 3)
        assertEquals(emptyList<Long>(), ms(buf, indoor))
        assertEquals(emptyList<Long>(), ms(buf, outdoor))
        assertEquals("even at the old sensitivity", emptyList<Long>(), ms(buf, outdoor.copy(sensitivity = 5)))
    }

    @Test fun shotsKeepTheirExactTimesNextToAVoice() {
        val shots = listOf(1_400L, 1_550L, 1_710L)
        for (c in listOf(outdoor, indoor)) {
            val buf = Synth.silence(sr, 2.5)
            addThroatClear(buf, 300, 600, -10.0)
            shots.forEach { Synth.addShot(buf, sr, it, peak = 0.9) }
            val found = ms(buf, c)
            assertEquals("$found", shots.size, found.size)
            found.zip(shots).forEach { (a, b) -> assertTrue("$found", abs(a - b) <= 1) }
        }
    }

    @Test fun anOverloadedMuffledShotStillCounts() {
        // Phone in a pocket: no highs left, but the mic is overloaded.
        val buf = Synth.silence(sr, 1.0)
        val start = sr / 2
        for (i in 0 until sr / 10) {
            val t = i.toDouble() / sr
            buf[start + i] = (sin(2 * PI * 700 * t) * 3 * exp(-t / 0.02)).coerceIn(-1.0, 1.0).toFloat()
        }
        assertEquals(1, ms(buf, indoor).size)
    }

    @Test fun shotInTheLastMillisecondsOfARecordingIsNotLost() {
        val buf = Synth.silence(sr, 1.0)
        Synth.addShot(buf, sr, 990, peak = 0.9)
        assertEquals(1, ms(buf, outdoor).size)
    }

    @Test fun chunkSizeDoesNotMatter() {
        val buf = Synth.silence(sr, 2.0)
        listOf(300L, 480L, 700L).forEach { Synth.addShot(buf, sr, it) }
        fun run(chunk: Int): List<Long> {
            val d = ShotDetector(sr, outdoor)
            return buf.toList().chunked(chunk).flatMap { d.process(it.toFloatArray()) }.map { it.sample }
        }
        assertEquals(3, run(480).size)
        assertEquals(run(480), run(97))
    }

    @Test fun dryFireIsNotFiltered() {
        assertEquals(false, DetectionConfig.preset(DetectionPreset.DRY_FIRE).voiceFilter)
    }

    @Test fun oldDefaultsMoveButChoicesAndCalibrationStay() {
        fun s(p: DetectionPreset, v: Int, cal: Boolean = false, new: Boolean = false) = DetectionConfig.liveSensitivityFromStored(p, v, cal, new)
        assertEquals(2, s(DetectionPreset.OUTDOOR, 5))
        assertEquals(2, s(DetectionPreset.INDOOR, 4))
        assertEquals(5, s(DetectionPreset.OUTDOOR, 5, cal = true))
        assertEquals(5, s(DetectionPreset.OUTDOOR, 5, new = true))
        assertEquals(7, s(DetectionPreset.INDOOR, 7))
        assertEquals(4, s(DetectionPreset.CUSTOM, 4))
    }
}
