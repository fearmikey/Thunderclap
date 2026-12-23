package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Speech around the string and the quiet second shot, on synthetic audio shaped like real phone clips:
 * the RO reads the time out loud right after the last shot, and the phone's automatic gain drops the
 * second shot by about 15 dB.
 */
class VideoVoiceTest {
    private val sr = 48_000
    private val shots = listOf(700L, 1_050L, 1_200L, 1_350L, 1_530L)

    private class Clip(val sr: Int, ms: Int) {
        val r = Random(11)
        val buf = FloatArray(sr * ms / 1000) { ((r.nextDouble() * 2 - 1) * 0.0005).toFloat() }

        private fun add(atMs: Long, ms: Int, v: (Int) -> Double) {
            val s = (atMs * sr / 1000).toInt()
            for (i in 0 until min(ms * sr / 1000, buf.size - s)) buf[s + i] += v(i).toFloat()
        }

        /** Broadband crack with an exponential tail. */
        fun shot(atMs: Long, level: Double = 0.9) = add(atMs, 250) { (r.nextDouble() * 2 - 1) * level * exp(-it / (sr * 0.025)) }

        /** A sudden loud vowel: harmonics of a 140 Hz voice up to 3.5 kHz. */
        fun vowel(atMs: Long, ms: Int = 180, level: Double = 0.12) = add(atMs, ms) { i ->
            val t = i.toDouble() / sr
            val env = min(1.0, i / (sr * 0.004)) * min(1.0, (ms * sr / 1000 - i) / (sr * 0.02))
            (1..25).sumOf { sin(2 * PI * 140 * it * t + it * it) } * level * env
        }

        /** An "s": noise between about 5 and 9 kHz only. */
        fun hiss(atMs: Long, ms: Int = 120, level: Double = 0.06) {
            val f = List(150) { 5_000 + r.nextDouble() * 4_000 to r.nextDouble() * 2 * PI }
            add(atMs, ms) { i -> f.sumOf { (hz, p) -> sin(2 * PI * hz * i / sr + p) } * level * min(1.0, i / (sr * 0.01)) }
        }

        fun audio() = VideoAudio(buf, sr)
    }

    private fun clip(rate: Int = sr) = Clip(rate, 4_000).also { c -> shots.forEach { c.shot(it) } }

    /** Shot times after a beep that ends at 300 ms. */
    private fun times(c: Clip): List<Long> {
        val beep = BeepCandidate(0, 300L * c.sr / 1000, 2_300.0, 0.95, -6.0)
        return VideoAnalysis.markersFromBeep(c.audio(), beep, listOf(beep), DetectionConfig.preset(DetectionPreset.OUTDOOR)).shotsMs
    }

    private fun assertTimes(expected: List<Long>, actual: List<Long>) {
        assertEquals(actual.toString(), expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertTrue("$actual", abs(e - a) <= 3) }
    }

    @Test fun theTimeReadOutLoudRightAfterTheStringIsNotShots() {
        val c = clip()
        c.vowel(2_250); c.hiss(2_440); c.vowel(2_570, 90); c.hiss(2_680); c.vowel(2_800, 250)
        assertTimes(shots, times(c))
    }

    @Test fun aWordInsideTheStringNeitherCountsNorEndsIt() {
        val c = clip()
        c.vowel(1_800); c.shot(2_250); c.shot(2_420)
        assertTimes(shots + listOf(2_250L, 2_420L), times(c))
    }

    @Test fun aLoudVoiceDoesNotHideTheShots() {
        // The voice is louder than the shots; the loudness limit must come from the shots.
        val c = Clip(sr, 4_000)
        shots.forEach { c.shot(it, 0.35) }
        c.vowel(2_300, 300, 0.12); c.hiss(2_700, 200, 0.03)
        val env = VideoShotDetector.envelope(c.buf, sr)
        val level = { ms: Long -> MarkerHints.levelDb(env, ms * sr / 1000, sr)!! }
        assertTrue("voice ${level(2_300)} shots ${shots.map(level)}", level(2_300) > shots.maxOf(level) + 3)
        assertTimes(shots, times(c))
    }

    @Test fun quietSecondShotIsFoundAndTheTotalStays() {
        val c = clip()
        c.shot(890, 0.9 * 10.0.pow(-15 / 20.0))
        assertTimes((shots + 890L).sorted(), times(c))
    }

    @Test fun quietSoundsOutsideTheOpeningPairAreNotAdded() {
        val quiet = 0.9 * 10.0.pow(-15 / 20.0)
        val c = clip()
        c.shot(520, quiet)   // a click before the first shot
        c.shot(1_730, quiet) // an echo or a case landing after the last one
        assertTimes(shots, times(c))
    }

    @Test fun aSoftRiseBetweenTheFirstTwoShotsIsNotAShot() {
        val c = clip()
        c.shot(890, 0.9 * 10.0.pow(-26 / 20.0))
        assertTimes(shots, times(c))
    }

    @Test fun aMuffledRecordingKeepsItsShots() {
        // Everything above about 6 kHz is gone: shots have no highs either, so highs can't mean "voice".
        val c = clip()
        repeat(6) {
            var y = 0.0
            val a = 1 - exp(-2 * PI * 9_000 / sr)
            for (i in c.buf.indices) { y += a * (c.buf[i] - y); c.buf[i] = y.toFloat() }
        }
        val peak = c.buf.maxOf { abs(it) }
        for (i in c.buf.indices) c.buf[i] = c.buf[i] * 0.9f / max(peak, 0.01f)
        assertTimes(shots, times(c))
    }

    @Test fun withoutRoomForHighsTheVoiceCheckIsOff() {
        val c = clip(22_050)
        assertNull(VideoShotDetector.envelope(c.buf, 22_050).bands)
        assertTimes(shots, times(c))
    }
}
