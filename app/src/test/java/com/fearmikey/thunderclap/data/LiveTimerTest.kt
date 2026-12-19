package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.audio.MeterHistory
import com.fearmikey.thunderclap.audio.meterLevel
import com.fearmikey.thunderclap.core.BeepAlign
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.MuteWindows
import com.fearmikey.thunderclap.core.SampleClock
import com.fearmikey.thunderclap.core.SampleRing
import com.fearmikey.thunderclap.core.ShotDetector
import com.fearmikey.thunderclap.core.StartMode
import com.fearmikey.thunderclap.core.Synth
import com.fearmikey.thunderclap.core.ToneCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import kotlin.math.abs

/** Live timer: clock mapping, beep alignment, mute windows, meter, JSON codecs and CSV. */
class LiveTimerTest {
    private val sr = 48_000

    @Test fun sampleClockRoundTripsAndMapsTimestamps() {
        assertEquals(1_000L, SampleClock.msOf(48_000, sr))
        assertEquals(48_000L, SampleClock.sampleOf(1_000, sr))
        assertEquals(20L, SampleClock.msOf(SampleClock.sampleOf(20, sr), sr))
        // anchor: frame 96000 captured at t=10 s; 0.5 s later = frame 120000
        assertEquals(120_000L, SampleClock.sampleAtNanos(96_000, 10_000_000_000L, 10_500_000_000L, sr))
        assertEquals(72_000L, SampleClock.sampleAtNanos(96_000, 10_000_000_000L, 9_500_000_000L, sr))
    }

    @Test fun sampleRingKeepsTheLatestSamplesByAbsoluteIndex() {
        val ring = SampleRing(10)
        ring.write(FloatArray(7) { it.toFloat() })
        ring.write(FloatArray(8) { (7 + it).toFloat() }) // 15 samples total, holds 5..14
        assertEquals(15L, ring.end)
        assertEquals(5L, ring.start)
        val (start, data) = ring.slice(0, 9)!!
        assertEquals(5L, start)
        assertEquals(listOf(5f, 6f, 7f, 8f), data.toList())
        assertNull(ring.slice(15, 20))
        assertEquals(listOf(13f, 14f), ring.slice(13, 100)!!.second.toList())
    }

    @Test fun beepAlignFindsOurBeepNearTheEstimateDespiteOtherTones() {
        // mic stream: someone else's 1800 Hz beep at 0.5 s, ours (2800 Hz) at 2.137 s, a shot after it
        val buf = Synth.silence(sr, 4.0, floorDb = -50.0)
        Synth.addBeep(buf, sr, 500, 1_800.0, 300, vol = 0.4)
        Synth.addBeep(buf, sr, 2_137, 2_800.0, 300, vol = 0.2)
        Synth.addShot(buf, sr, 3_100)
        val truth = SampleClock.sampleOf(2_137, sr)
        val playCall = SampleClock.sampleOf(2_000, sr)
        val fallback = SampleClock.sampleOf(2_090, sr) // timestamps were 47 ms off
        val w = BeepAlign.window(playCall, fallback, 300, sr)
        assertTrue(w.from <= playCall && w.to >= truth + SampleClock.sampleOf(300, sr))
        val ring = SampleRing(sr * 4)
        ring.write(buf)
        // the FFT frame grid depends on where the window starts: check several starts
        for (k in 0 until 6) {
            val (start, data) = ring.slice(w.from + k * 173, w.to)!!
            val found = BeepAlign.find(data, start, sr, 2_800.0, 300, fallback)
            assertNotNull(found)
            assertTrue("found $found truth $truth", abs(found!! - truth) <= sr / 1000) // within 1 ms
        }
    }

    @Test fun beepAlignReturnsNullWhenTheBeepIsNotHeard() {
        val buf = Synth.silence(sr, 1.0, floorDb = -50.0)
        Synth.addShot(buf, sr, 300)
        assertNull(BeepAlign.find(buf, 0, sr, 2_800.0, 300, 0))
    }

    @Test fun toneCheckTellsOurParBeepFromAShot() {
        val n = SampleClock.sampleOf(ToneCheck.WINDOW_MS.toLong(), sr).toInt()
        val beep = Synth.silence(sr, 0.5, floorDb = -60.0)
        Synth.addBeep(beep, sr, 100, 2_800.0, 300, vol = 0.5)
        val onset = SampleClock.sampleOf(100, sr).toInt()
        assertTrue(ToneCheck.isTone(beep.copyOfRange(onset, onset + n), sr, 2_800.0))
        val shot = Synth.silence(sr, 0.5, floorDb = -60.0)
        Synth.addShot(shot, sr, 100)
        assertFalse(ToneCheck.isTone(shot.copyOfRange(onset, onset + n), sr, 2_800.0))
        // a shot fired while the beep plays is still a shot
        Synth.addShot(beep, sr, 250)
        val at = SampleClock.sampleOf(250, sr).toInt()
        assertFalse(ToneCheck.isTone(beep.copyOfRange(at, at + n), sr, 2_800.0))
        assertEquals(0.0, ToneCheck.toneRatio(FloatArray(10), sr, 2_800.0), 0.0)
    }

    @Test fun muteWindowsDropOnlySamplesInsideAndPrune() {
        val m = MuteWindows()
        m.add(100, 200)
        m.add(500, 600)
        m.add(10, 5) // ignored: reversed
        assertTrue(m.contains(150))
        assertTrue(m.contains(600))
        assertFalse(m.contains(300))
        m.prune(250)
        assertEquals(1, m.size)
        assertFalse(m.contains(150))
    }

    @Test fun liveStringEndToEndOnTheSampleClock() {
        // What the engine does: detector onsets (absolute samples) minus the heard beep, in ms.
        val buf = Synth.silence(sr, 6.0, floorDb = -55.0)
        val beepMs = 2_050L
        Synth.addBeep(buf, sr, beepMs, 2_800.0, 300, vol = 0.3)
        val splits = listOf(980L, 220L, 190L, 210L, 180L, 200L)
        val shots = splits.runningReduce { a, b -> a + b }
        shots.forEach { Synth.addShot(buf, sr, beepMs + it) }
        val found = BeepAlign.find(buf, 0, sr, 2_800.0, 300, SampleClock.sampleOf(2_000, sr))!!
        val mute = MuteWindows().apply { add(found - sr / 100, found + SampleClock.sampleOf(360, sr)) }
        val onsets = ShotDetector.detectAll(buf, sr, DetectionPreset.OUTDOOR.let { com.fearmikey.thunderclap.core.DetectionConfig.preset(it) })
            .filterNot { mute.contains(it.sample) || it.sample < found }
        val rel = onsets.map { SampleClock.msOf(it.sample, sr) - SampleClock.msOf(found, sr) }
        assertEquals(shots.size, rel.size)
        rel.zip(shots).forEach { (a, b) -> assertTrue("$a vs $b", abs(a - b) <= 3) }
    }

    @Test fun meterHistoryBucketsAndFlagsHits() {
        val m = MeterHistory(size = 4, samplesPerBar = 100)
        assertFalse(m.add(60, -20.0, false))
        assertTrue(m.add(60, -40.0, true))
        val bars = m.snapshot()
        assertEquals(4, bars.size)
        assertEquals(meterLevel(-20.0), bars.last().level, 1e-6f)
        assertTrue(bars.last().hot)
        assertEquals(0f, bars.first().level, 0f)
        assertEquals(0f, meterLevel(-90.0), 0f)
        assertEquals(1f, meterLevel(3.0), 0f)
    }

    @Test fun drillCodecRoundTripsEveryPresetAndToleratesBadData() {
        val custom = Drill(
            "d1", "Plate rack, \"fast\"", fireMode = FireMode.DRY, startMode = StartMode.FIXED, fixedDelayMs = 2_500,
            randomMinMs = 1_000, randomMaxMs = 4_000, parTimesMs = listOf(1_500, 4_500), expectedShots = 8,
            autoRepeat = true, restMs = 7_000, hitFactor = true, clickDetection = false,
        )
        val all = DrillPresets.all + custom
        assertEquals(all, DrillCodec.decodeAll(DrillCodec.encodeAll(all)))
        val broken = """{"drills":[{"id":"x","name":"X","randomMinMs":5000,"randomMaxMs":1000,"parTimesMs":[3000,1000,1000,-5],"fireMode":"LASER"}]}"""
        val d = DrillCodec.decodeAll(broken).single()
        assertEquals(listOf(1_000L, 3_000L), d.parTimesMs)
        assertEquals(5_000L, d.randomMaxMs)
        assertEquals(FireMode.LIVE, d.fireMode)
    }

    private fun sampleSession() = Session(
        id = "s1", drillId = "preset-bill", drillName = "Bill Drill", startedAtEpochMs = 1_798_000_000_000,
        fireMode = FireMode.LIVE, preset = DetectionPreset.OUTDOOR,
        strings = listOf(
            StringRecord(1_798_000_010_000, listOf(980, 1_200, 1_390, 1_600, 1_780, 1_980), listOf(2_000), 2_300, "mic"),
            StringRecord(1_798_000_030_000, emptyList(), listOf(2_000), 1_700, "timestamp"),
            StringRecord(1_798_000_050_000, listOf(1_060, 2_310), listOf(2_000), 2_900, ""),
        ),
    )

    @Test fun sessionCodecRoundTripsAndStats() {
        val s = sampleSession()
        assertEquals(s, SessionCodec.decode(SessionCodec.encode(s)))
        assertEquals(1_980L, s.bestTotalMs)
        assertEquals(2_145L, s.avgTotalMs)
        val old = SessionCodec.decode("""{"id":"o","strings":[{"shotsMs":[900,300]}]}""")
        assertEquals(listOf(300L, 900L), old.strings.single().shotsMs)
        assertEquals(DetectionPreset.CUSTOM, old.preset)
    }

    @Test fun csvHasOneRowPerShotAndEscapes() {
        val s = sampleSession().copy(drillName = "Bill, \"the\" drill")
        val csv = SessionCsv.format(listOf(s), ZoneId.of("UTC")).trimEnd().lines()
        assertEquals(SessionCsv.HEADER, csv[0])
        assertEquals(1 + 6 + 1 + 2, csv.size)
        assertEquals("\"Bill, \"\"the\"\" drill\",2026-12-23 04:26:40,live,1,2026-12-23 04:26:50,1,0.98,0.98,2.00,-0.02", csv[1])
        assertEquals("\"Bill, \"\"the\"\" drill\",2026-12-23 04:26:40,live,1,2026-12-23 04:26:50,6,1.98,0.20,2.00,-0.02", csv[6])
        assertTrue(csv[7].endsWith(",2,2026-12-23 04:27:10,,,,2.00,"))
        assertTrue(csv[9].endsWith(",2,2.31,1.25,2.00,0.31"))
    }
}
