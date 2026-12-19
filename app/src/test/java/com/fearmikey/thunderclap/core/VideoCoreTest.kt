package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class VideoMarkersTest {
    private val m = VideoMarkers(4_210, listOf(5_190, 5_410, 5_600, 5_810, 5_990, 6_190))

    @Test fun stringIsRelativeToBeep() {
        val s = m.toShotString(listOf(2_000))
        assertEquals(listOf(980L, 1200, 1390, 1600, 1780, 1980), s.shotsMs)
        assertEquals("1.98", TimeFormat.seconds(s.totalMs!!))
        assertEquals(-20L, s.parDeltaMs)
    }

    @Test fun movingTheBeepKeepsShotsWhereTheyWereHeard() {
        val moved = m.withBeep(5_000)
        assertEquals(m.shotsMs, moved.shotsMs)
        assertEquals(listOf(190L, 410, 600, 810, 990, 1190), moved.toShotString().shotsMs)
        // a beep after a shot drops that shot from the string and from the numbering
        val late = m.withBeep(5_500)
        assertEquals(4, late.toShotString().shotCount)
        assertNull(late.shotNumber(0))
        assertEquals(1, late.shotNumber(2))
    }

    @Test fun noBeepNoShots() {
        assertEquals(0, VideoMarkers(null, listOf(100)).toShotString().shotCount)
    }

    @Test fun addRemoveMoveKeepOrder() {
        val added = m.withShotAdded(5_500)
        assertEquals(7, added.shotsMs.size)
        assertEquals(5_500L, added.shotsMs[2])
        assertEquals(m, added.withShotRemoved(2))
        val (moved, idx) = m.withShotMoved(0, 5_700)
        assertEquals(2, idx)
        assertEquals(listOf(5_410L, 5_600, 5_700, 5_810, 5_990, 6_190), moved.shotsMs)
        val (same, idx2) = m.withShotMoved(5, 6_250)
        assertEquals(5, idx2)
        assertEquals(6_250L, same.shotsMs.last())
    }
}

class WaveWindowTest {
    @Test fun aroundTheString() {
        val w = WaveWindow.around(4_210, 6_190, 10_000)
        assertEquals(3_960L, w.startMs)
        assertEquals(6_990L, w.endMs)
        val short = WaveWindow.around(1_000, 1_200, 10_000)
        assertEquals(3_000L, short.spanMs)
        val noBeep = WaveWindow.around(null, null, 48_000)
        assertEquals(0L, noBeep.startMs)
        assertEquals(6_000L, noBeep.spanMs)
        // never past the clip's end
        val atEnd = WaveWindow.around(9_500, null, 10_000)
        assertEquals(10_000L, atEnd.endMs)
    }

    @Test fun pixelMapping() {
        val w = WaveWindow(4_000, 3_000)
        assertEquals(500f, w.xOf(5_500, 1_000f), 0.01f)
        assertEquals(5_500L, w.timeAt(500f, 1_000f))
        assertEquals(4_000L, w.timeAt(0f, 0f))
    }

    @Test fun zoomKeepsAnchorAndLimits() {
        val w = WaveWindow(4_000, 3_000)
        val zin = w.zoomed(0.5, 5_500, 10_000)
        assertEquals(1_500L, zin.spanMs)
        assertEquals(500f, zin.xOf(5_500, 1_000f), 1f)
        assertEquals(WaveWindow.MIN_SPAN_MS, w.zoomed(0.01, 5_500, 10_000).spanMs)
        val zout = w.zoomed(100.0, 5_500, 10_000)
        assertEquals(WaveWindow(0, 10_000), zout)
    }

    @Test fun followScrollsOnlyWhenOutside() {
        val w = WaveWindow(4_000, 3_000)
        assertEquals(w, w.following(5_000, 10_000))
        assertEquals(6_900L, w.following(7_200, 20_000).startMs)
        assertEquals(7_000L, w.following(9_900, 10_000).startMs)
    }
}

class WaveformTest {
    @Test fun envelopeAndPeaks() {
        val sr = 48_000
        val buf = FloatArray(sr) // 1 s silence
        buf[sr / 2] = 0.9f      // spike at 500 ms
        val env = Waveform.envelope(buf, sr)
        assertEquals(1_000, env.size)
        assertEquals(0.9f, env[500], 0f)
        val p = Waveform.peaks(env, envStartMs = 0, fromMs = 0, toMs = 1_000, buckets = 10)
        assertEquals(0.9f, p[5], 0f)
        assertEquals(0f, p[4], 0f)
        // window partly before the audio and an offset audio start
        val q = Waveform.peaks(env, envStartMs = 100, fromMs = 0, toMs = 1_000, buckets = 10)
        assertEquals(0.9f, q[6], 0f)
        assertEquals(0f, q[0], 0f)
    }

    @Test fun displayScale() {
        assertEquals(1f, Waveform.displayLevel(1f), 0.001f)
        assertEquals(0.075f, Waveform.displayLevel(fromDbfs(-45.0).toFloat()), 0.001f)
        assertEquals(0.5f, Waveform.displayLevel(0.25f), 0.001f)
        assertEquals(0f, Waveform.displayLevel(0f), 0f)
        assertEquals(1f, Waveform.displayLevel(1.5f), 0f)
    }

    @Test fun nearestMarker() {
        val xs = listOf(100f, 130f, 400f)
        assertEquals(1, Waveform.nearestWithin(xs, 120f, 24f))
        assertEquals(-1, Waveform.nearestWithin(xs, 250f, 24f))
        assertEquals(2, Waveform.nearestWithin(xs, 410f, 24f))
    }
}

class MediaTimeTest {
    @Test fun formats() {
        assertEquals("0:04.21", MediaTime.precise(4_210))
        assertEquals("1:02:03.50", MediaTime.precise(3_723_500))
        assertEquals("0:48", MediaTime.whole(48_900))
        assertEquals(18_387L, MediaTime.etaMs(30_000, 62))
        assertNull(MediaTime.etaMs(1_000, 0))
    }
}

class OverlayLayoutTest {
    private val style = OverlayStyle()

    @Test fun unitsFollowTheFrame() {
        assertEquals(12.8f, OverlayLayout.baseUnit(1280, 720), 0.001f)
        assertEquals(19.2f, OverlayLayout.baseUnit(1920, 1080), 0.001f)
        // portrait: the width limits
        assertEquals(10.8f, OverlayLayout.baseUnit(1080, 1920), 0.001f)
        // ultra-wide frames are limited by the height
        assertEquals(19.2f, OverlayLayout.baseUnit(2520, 1080), 0.001f)
        assertEquals(12.8f * 1.1f, OverlayLayout.unit(1280, 720, style.copy(sizePercent = 110)), 0.001f)
    }

    @Test fun cornersMirrorTheSplitsAndTimeline() {
        val tl = OverlayLayout.place(1280, 720, style, 200f, 150f, 120f, 300f)
        assertEquals(38.4f, tl.timer.left, 0.01f)
        assertEquals(51.2f, tl.timer.top, 0.01f)
        assertEquals(1280 - 38.4f, tl.splits!!.right, 0.01f)
        assertEquals(720 - 51.2f, tl.timeline!!.bottom, 0.01f)

        val br = OverlayLayout.place(1280, 720, style.copy(corner = HudCorner.BOTTOM_RIGHT), 200f, 150f, 120f, 300f)
        assertEquals(1280 - 38.4f, br.timer.right, 0.01f)
        assertEquals(720 - 51.2f, br.timer.bottom, 0.01f)
        assertEquals(38.4f, br.splits!!.left, 0.01f)
        assertEquals(720 - 51.2f, br.splits.bottom, 0.01f)
        assertEquals(51.2f, br.timeline!!.top, 0.01f)
    }

    @Test fun layoutsHidePanels() {
        val timerOnly = OverlayLayout.place(1280, 720, style.copy(layout = HudLayout.TIMER), 200f, 150f, 120f, 300f)
        assertNull(timerOnly.splits)
        assertNull(timerOnly.timeline)
        val splits = OverlayLayout.place(1280, 720, style.copy(layout = HudLayout.TIMER_SPLITS), 200f, 150f, 120f, 300f)
        assertTrue(splits.splits != null && splits.timeline == null)
        // no shots yet: no splits panel
        assertNull(OverlayLayout.place(1280, 720, style, 200f, 150f).splits)
    }

    @Test fun splitRowsAndTimeline() {
        assertEquals(0 until 6, OverlayLayout.visibleSplits(6, 10))
        assertEquals(4 until 10, OverlayLayout.visibleSplits(10, 6))
        assertTrue(OverlayLayout.visibleSplits(0, 6).isEmpty())
        assertEquals(5, OverlayLayout.maxSplitRows(200f, 36f, 10f))
        assertEquals(1, OverlayLayout.maxSplitRows(10f, 36f, 10f))
        val full = OverlayLayout.splitsMaxHeight(1280, 720, style)
        val noLine = OverlayLayout.splitsMaxHeight(1280, 720, style.copy(layout = HudLayout.TIMER_SPLITS))
        assertTrue(noLine > full)
        val s = ShotString(listOf(980, 1200, 1390, 1600, 1780, 1980), listOf(2_000))
        assertEquals(2_100L, OverlayLayout.timelineSpanMs(s, showPar = true))
        assertEquals(2_079L, OverlayLayout.timelineSpanMs(s, showPar = false))
        assertEquals(1_000L, OverlayLayout.timelineSpanMs(ShotString(emptyList()), true))
        assertEquals(1f, OverlayLayout.timelineFraction(3_000, 2_100), 0f)
    }
}

class VideoAnalysisTest {
    private val sr = 48_000
    private val truth = listOf(980L, 1200, 1390, 1600, 1780, 1980)

    private fun clip(startMs: Long): VideoAudio {
        val buf = Synth.silence(sr, 10.0, floorDb = -45.0)
        Synth.addBeep(buf, sr, 4_210, 2_850.0, 300, vol = 0.4)
        truth.forEach { Synth.addShot(buf, sr, 4_210 + it) }
        Synth.addShot(buf, sr, 4_210 + 1_470, peak = 0.05)
        return VideoAudio(buf, sr, startMs)
    }

    @Test fun detectsBeepAndSplitsInMediaTime() {
        val audio = clip(startMs = 0)
        val beeps = VideoAnalysis.beepCandidates(audio)
        assertEquals(1, beeps.size)
        val m = VideoAnalysis.markersFromBeep(audio, beeps[0], beeps, DetectionConfig.preset(DetectionPreset.OUTDOOR))
        assertTrue(abs(m.beepMs!! - 4_210) <= 3)
        val s = m.toShotString()
        assertEquals(6, s.shotCount)
        s.shotsMs.zip(truth).forEach { (got, want) -> assertTrue("$got vs $want", abs(got - want) <= 4) }
    }

    @Test fun audioStartOffsetShiftsMediaTimesOnly() {
        val audio = clip(startMs = 40)
        val beeps = VideoAnalysis.beepCandidates(audio)
        val m = VideoAnalysis.markersFromBeep(audio, beeps[0], beeps, DetectionConfig.preset(DetectionPreset.INDOOR))
        assertTrue(abs(m.beepMs!! - 4_250) <= 3)
        assertEquals(6, m.toShotString().shotCount)
    }

    /** Lossy audio smears a shot's attack: the first loud millisecond can be quieter than a distant shot's. */
    @Test fun softAttackShotsBeatADistantShot() {
        val buf = Synth.silence(sr, 6.0, floorDb = -45.0)
        Synth.addBeep(buf, sr, 1_000, 2_850.0, 300, vol = 0.4)
        val r = kotlin.random.Random(3)
        fun softShot(atMs: Long, peak: Double) {
            val start = (atMs * sr / 1000).toInt()
            val attack = sr * 6 / 1000
            for (i in 0 until sr / 8) {
                val env = if (i < attack) peak * i * i / (attack.toDouble() * attack) else peak * kotlin.math.exp(-(i - attack) / (sr * 0.012))
                buf[start + i] += ((r.nextDouble() * 2 - 1) * env).toFloat()
            }
        }
        listOf(2_000L, 2_250, 2_500).forEach { softShot(it, 0.9) }
        Synth.addShot(buf, sr, 2_380, peak = 0.06, echo = 0.0) // neighbor bay, about -24 dB
        val audio = VideoAudio(buf, sr)
        val beeps = VideoAnalysis.beepCandidates(audio)
        val m = VideoAnalysis.markersFromBeep(audio, beeps[0], beeps, DetectionConfig.preset(DetectionPreset.OUTDOOR))
        assertEquals(3, m.shotsMs.size)
        m.shotsMs.zip(listOf(2_000L, 2_250, 2_500)).forEach { (got, want) -> assertTrue("$got vs $want", abs(got - want) <= 6) }
    }

    @Test fun manualBeepAtPlayhead() {
        val audio = clip(startMs = 0)
        val beep = VideoAnalysis.manualBeep(audio, 4_210)
        assertEquals(4_210L * sr / 1000, beep.startSample)
        val m = VideoAnalysis.markersFromBeep(audio, beep, listOf(beep), DetectionConfig.preset(DetectionPreset.OUTDOOR))
        assertEquals(4_210L, m.beepMs)
        assertEquals(6, m.toShotString().shotCount)
        assertEquals(0L, VideoAnalysis.manualBeep(audio, -50).startSample)
        assertEquals(audio.samples.size.toLong(), VideoAnalysis.manualBeep(audio, 99_000).endSample)
    }
}

class PcmMixTest {
    @Test fun stereo16ToMono() {
        val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(16384).putShort(0).putShort(-32768).putShort(-32768).flip()
        val out = FloatArray(4)
        assertEquals(2, PcmMix.mono16(b, 2, out, 1))
        assertEquals(0.25f, out[1], 1e-6f)
        assertEquals(-1f, out[2], 1e-6f)
        assertEquals(0, b.position()) // source untouched
    }

    @Test fun floatToMono() {
        val b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        b.putFloat(0.5f).putFloat(0.1f).putFloat(-0.2f).putFloat(-0.4f).flip()
        val out = FloatArray(2)
        assertEquals(2, PcmMix.monoFloat(b, 2, out, 0))
        assertEquals(0.3f, out[0], 1e-6f)
        assertEquals(-0.3f, out[1], 1e-6f)
        assertEquals(1, PcmMix.framesIn(12, 3, 4))
    }
}
