package com.fearmikey.thunderclap.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class ExportSizingTest {
    @Test fun neverUpscalesAndKeepsTheAspect() {
        // portrait 1080p phone clip (displayed 1080x1920)
        assertEquals(720, ExportSizing.targetShortSide(1080, 1920, ExportSize.HD_720))
        assertNull(ExportSizing.targetShortSide(1080, 1920, ExportSize.FULL_HD_1080))
        assertEquals(720 to 1280, ExportSizing.outputSize(1080, 1920, ExportSize.HD_720))
        // 4K landscape
        assertEquals(1920 to 1080, ExportSizing.outputSize(3840, 2160, ExportSize.FULL_HD_1080))
        // small clips stay as they are with either choice
        assertNull(ExportSizing.targetShortSide(720, 1280, ExportSize.HD_720))
        assertEquals(484 to 640, ExportSizing.outputSize(484, 640, ExportSize.HD_720))
        assertFalse(ExportSizing.offersChoice(720, 1280))
        assertTrue(ExportSizing.offersChoice(1080, 1920))
        // odd sizes end up even
        val (w, h) = ExportSizing.outputSize(1081, 1921, ExportSize.HD_720)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertEquals(ExportSize.HD_720, ExportSize.DEFAULT)
    }

    @Test fun labels() {
        assertEquals("1080p", ExportSizing.label(1080, 1920))
        assertEquals("720p", ExportSizing.label(1280, 720))
        assertEquals("484×640", ExportSizing.label(484, 640))
        assertEquals("", ExportSizing.label(0, 0))
    }
}

class HudFrameKeyTest {
    private val s = ShotString(listOf(1_000L, 1_300, 1_550))

    @Test fun staticBeforeTheBeepAndAfterTheLastShot() {
        assertEquals(HudFrameKey.of(s, -5_000, null), HudFrameKey.of(s, -1, null))
        assertEquals(HudFrameKey.of(s, 1_550, null), HudFrameKey.of(s, 9_000, null))
        // the timer runs in hundredths in between
        assertNotEquals(HudFrameKey.of(s, 500, null), HudFrameKey.of(s, 533, null))
        assertEquals(HudFrameKey.of(s, 501, null), HudFrameKey.of(s, 503, null))
        // a shot changes the HUD even when the time shows the same hundredth
        assertNotEquals(HudFrameKey.of(s, 999, null), HudFrameKey.of(s, 1_000, null))
        // the official time replaces the final time
        assertNotEquals(HudFrameKey.of(s, 9_000, null), HudFrameKey.of(s, 9_000, 1_620))
    }
}

class VideoSessionTest {
    private val session = VideoSession(
        uri = "content://media/picker/0/com.android.providers.media.photopicker/media/1000000042",
        fingerprint = VideoSession.fingerprint(32_815, 1080, 1920, 68_313_838),
        savedAtMs = 1_766_000_000_000,
        markers = VideoMarkers(23_440, listOf(23_100, 24_050, 24_400)),
        beepIndex = 0,
        preset = DetectionPreset.INDOOR,
        parTimesMs = listOf(8_000),
        score = Scorecard(Hits(a = 13, c = 2, miss = 1, otherPenalty = 10), PowerFactor.MAJOR, officialTimeMs = 7_620),
        edited = true,
    )

    @Test fun roundTrip() {
        assertEquals(session, VideoSession.decode(session.encode()))
        val bare = session.copy(markers = VideoMarkers(), parTimesMs = emptyList(), score = Scorecard(), beepIndex = -1, edited = false)
        assertEquals(bare, VideoSession.decode(bare.encode()))
        // shots before the beep are kept but don't count
        assertEquals(2, session.shotCount)
    }

    @Test fun unreadableIsNull() {
        assertNull(VideoSession.decode(""))
        assertNull(VideoSession.decode("v=2\nuri=x"))
        assertNull(VideoSession.decode("v=1\nuri=x\nshots=1,zz"))
    }

    @Test fun listNumbers() {
        // the official time wins over the video's 0.96 s; 13 A, 2 C major, a miss and 10 penalty points = 53
        assertEquals(7_620L, session.timeMs)
        assertEquals(53 / 7.62, session.hitFactor!!, 1e-9)
        val video = session.copy(score = Scorecard(Hits(a = 2)))
        assertEquals(960L, video.timeMs)
        assertEquals(10 / 0.96, video.hitFactor!!, 1e-9)
        // no hits: no hit factor (not 0); no beep and no official time: no time
        assertNull(session.copy(score = Scorecard(officialTimeMs = 7_620)).hitFactor)
        val bare = session.copy(markers = VideoMarkers(), score = Scorecard(Hits(a = 2)))
        assertNull(bare.timeMs)
        assertNull(bare.hitFactor)
    }

    @Test fun sameWorkIgnoresTheSaveTime() {
        assertTrue(session.sameWork(session.copy(savedAtMs = 1)))
        assertTrue(!session.sameWork(session.copy(hfGauge = true)))
        assertTrue(!session.sameWork(session.copy(markers = session.markers.withShotAdded(25_000))))
    }

    @Test fun keepsTheNewest() {
        val list = (1..5).map { session.copy(uri = "u$it", savedAtMs = it.toLong()) }
        assertEquals(listOf("u2", "u1"), VideoSession.toDrop(list, 3))
        assertTrue(VideoSession.toDrop(list, 10).isEmpty())
    }
}

class MarkerEditingTest {
    @Test fun labelsSkipCrowdedChipsButKeepTheSelectedOne() {
        val xs = listOf(10f, 15f, 20f, 60f, 64f, 120f)
        assertArrayEquals(booleanArrayOf(true, false, false, true, false, true), Waveform.labelled(xs, 22f))
        // selecting shot 5 (index 4) labels it; its close neighbor gives way
        assertArrayEquals(booleanArrayOf(true, false, false, false, true, true), Waveform.labelled(xs, 22f, keep = 4))
    }

    @Test fun windowPansAndShowsJumps() {
        val w = WaveWindow(10_000, 2_000)
        assertEquals(9_000L, w.panned(500f, 1_000f, 30_000).startMs) // drag right = earlier
        assertEquals(0L, w.panned(100_000f, 1_000f, 30_000).startMs)  // clamped
        assertEquals(w, w.showing(11_000, 30_000))                      // already visible: stays
        assertEquals(24_000L, w.showing(25_000, 30_000).startMs)        // jump: centered
        assertTrue(w.isZoomed(30_000))
        assertFalse(WaveWindow(0, 30_000).isZoomed(30_000))
    }

    @Test fun handPlacedShotSnapsToTheOnset() {
        val sr = 48_000
        val r = Random(3)
        val buf = FloatArray(sr * 2)
        for (i in buf.indices) buf[i] = ((r.nextDouble() * 2 - 1) * 0.01).toFloat()
        val onset = 48_000 // 1.000 s
        for (i in 0 until sr / 4) {
            val env = 0.9 * kotlin.math.exp(-i / (sr * 0.05))
            buf[onset + i] = ((r.nextDouble() * 2 - 1) * maxOf(env, 0.01)).toFloat()
        }
        val audio = VideoAudio(buf, sr)
        val env = VideoShotDetector.envelope(buf, sr)
        for (tap in listOf(975L, 1_000L, 1_030L)) {
            val t = VideoAnalysis.snapToShot(audio, env, tap)
            assertTrue("tap $tap -> $t", abs(t - 1_000) <= 2)
        }
        // nothing that sounds like a shot nearby: the time stays where it was put
        assertEquals(1_500L, VideoAnalysis.snapToShot(audio, env, 1_500))
    }

    @Test fun snapPicksTheNearestOfTwoCloseShots() {
        val sr = 48_000
        val r = Random(9)
        val buf = FloatArray(sr * 2)
        for (i in buf.indices) buf[i] = ((r.nextDouble() * 2 - 1) * 0.01).toFloat()
        for (onsetMs in listOf(1_000, 1_130)) {
            val onset = onsetMs * sr / 1000
            for (i in 0 until sr / 10) {
                val v = ((r.nextDouble() * 2 - 1) * maxOf(0.9 * kotlin.math.exp(-i / (sr * 0.01)), 0.01)).toFloat()
                if (abs(v) > abs(buf[onset + i])) buf[onset + i] = v
            }
        }
        val audio = VideoAudio(buf, sr)
        val env = VideoShotDetector.envelope(buf, sr)
        val a = VideoAnalysis.snapToShot(audio, env, 1_045, VideoAnalysis.ADD_SNAP_MS)
        val b = VideoAnalysis.snapToShot(audio, env, 1_090, VideoAnalysis.ADD_SNAP_MS)
        assertTrue("1045 -> $a", abs(a - 1_000) <= 2)
        assertTrue("1090 -> $b", abs(b - 1_130) <= 2)
    }

    @Test fun hitFactorUsesTheTimeAsShown() {
        val s = ShotString(listOf(1_000L, 7_535))
        val card = Scorecard(Hits(a = 13, c = 2), PowerFactor.MINOR)
        assertEquals(7_540L, card.timeMs(s))
        assertEquals(71 / 7.54, card.hitFactor(s)!!, 1e-9)
        assertEquals(7_620L, card.copy(officialTimeMs = 7_620).timeMs(s))
    }
}
