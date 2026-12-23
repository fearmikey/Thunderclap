package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Phone-format robustness of the video analysis core: sample rates, long clips, memory, fullscreen. */
class VideoRobustnessTest {
    private val truth = listOf(980L, 1200, 1390, 1600, 1780, 1980)

    private fun clip(sr: Int, seconds: Double, beepMs: Long): VideoAudio {
        val buf = Synth.silence(sr, seconds, floorDb = -45.0)
        Synth.addBeep(buf, sr, beepMs, 2_850.0, 300, vol = 0.4)
        truth.forEach { Synth.addShot(buf, sr, beepMs + it) }
        Synth.addShot(buf, sr, beepMs + 1_470, peak = 0.05)
        return VideoAudio(buf, sr)
    }

    private fun assertString(audio: VideoAudio, beepMs: Long) {
        val beeps = VideoAnalysis.beepCandidates(audio)
        assertEquals(1, beeps.size)
        val m = VideoAnalysis.markersFromBeep(audio, beeps[0], beeps, DetectionConfig.preset(DetectionPreset.OUTDOOR))
        assertTrue("beep ${m.beepMs}", abs(m.beepMs!! - beepMs) <= 3)
        val s = m.toShotString()
        assertEquals(6, s.shotCount)
        s.shotsMs.zip(truth).forEach { (got, want) -> assertTrue("$got vs $want", abs(got - want) <= 4) }
    }

    @Test fun cdRateAudio() = assertString(clip(44_100, 10.0, 4_210), 4_210)

    /** A 3-minute clip with the string near the end (no drift over the track, no early cut). */
    @Test fun longClipStringNearTheEnd() = assertString(clip(48_000, 180.0, 170_000), 170_000)

    @Test fun audioStartWithEncoderPriming() {
        assertEquals(0L, AudioStart.mediaStartMs(null))
        assertEquals(0L, AudioStart.mediaStartMs(-21_333)) // AAC priming, dropped by the decoder
        assertEquals(0L, AudioStart.mediaStartMs(-6_500))  // Opus pre-skip, trimmed by the decoder
        assertEquals(40L, AudioStart.mediaStartMs(40_000)) // audio starts after the video
    }

    @Test fun decodeBudget() {
        val mb = 1_000_000L
        // 3 minutes at 48 kHz: 34.6 MB of floats (no trimmed copy on top).
        val threeMin = 180L * 48_000
        assertEquals(34_560_000L, VideoDecodeBudget.peakBytes(threeMin))
        val phone = VideoDecodeBudget.budgetBytes(maxHeap = 256 * mb, usedHeap = 40 * mb)
        assertTrue(VideoDecodeBudget.fits(threeMin, phone))
        assertFalse(VideoDecodeBudget.fits(30L * 60 * 48_000, phone))
        assertEquals(9, VideoDecodeBudget.maxMinutes(48_000, phone))
        assertEquals(0L, VideoDecodeBudget.budgetBytes(maxHeap = 100 * mb, usedHeap = 120 * mb))
        assertEquals(0, VideoDecodeBudget.maxMinutes(0, phone))
    }

    @Test fun fullscreenOrientation() {
        assertTrue(VideoFullscreen.wantsLandscape(1920, 1080))
        assertFalse(VideoFullscreen.wantsLandscape(1080, 1920)) // rotated portrait clip, as displayed
        assertFalse(VideoFullscreen.wantsLandscape(1080, 1080))
        assertFalse(VideoFullscreen.wantsLandscape(1000, 1040))
        assertFalse(VideoFullscreen.wantsLandscape(0, 0))
    }

    @Test fun smallPlayerControlsStayOffTheHud() {
        assertTrue(VideoFullscreen.controlsBelow(16f / 9)) // fills the pane: controls under the video
        assertTrue(VideoFullscreen.controlsBelow(4f / 3))
        assertFalse(VideoFullscreen.controlsBelow(9f / 16)) // room beside a portrait clip
        assertFalse(VideoFullscreen.controlsBelow(1f))
    }

    @Test fun fullscreenScrubBar() {
        assertEquals(0L, VideoFullscreen.scrubMs(0.5f, 0))
        assertEquals(24_000L, VideoFullscreen.scrubMs(0.5f, 48_000))
        assertEquals(48_000L, VideoFullscreen.scrubMs(1.4f, 48_000))
        assertEquals(0L, VideoFullscreen.scrubMs(-0.2f, 48_000))
        assertEquals(0.25f, VideoFullscreen.fraction(12_000, 48_000), 1e-6f)
        assertEquals(1f, VideoFullscreen.fraction(60_000, 48_000), 1e-6f)
        assertEquals(0f, VideoFullscreen.fraction(1_000, 0), 1e-6f)
        assertEquals(emptyList<Float>(), VideoFullscreen.ticks(VideoMarkers(), 10_000))
        val ticks = VideoFullscreen.ticks(VideoMarkers(2_000, listOf(3_000, 4_000)), 10_000)
        assertEquals(listOf(0.2f, 0.3f, 0.4f), ticks)
    }

    @Test fun fullscreenControlsHide() {
        assertFalse(VideoFullscreen.shouldHide(playing = false, scrubbing = false, sinceTouchMs = 10_000))
        assertFalse(VideoFullscreen.shouldHide(playing = true, scrubbing = true, sinceTouchMs = 10_000))
        assertFalse(VideoFullscreen.shouldHide(playing = true, scrubbing = false, sinceTouchMs = 2_999))
        assertTrue(VideoFullscreen.shouldHide(playing = true, scrubbing = false, sinceTouchMs = 3_000))
    }
}
