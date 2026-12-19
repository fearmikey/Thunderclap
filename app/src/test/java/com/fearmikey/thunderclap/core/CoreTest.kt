package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

/** Synthetic recordings: noise floor, a timer beep, gunshot-like bursts with echoes, dry clicks. */
object Synth {
    fun silence(sr: Int, seconds: Double, floorDb: Double = -60.0, seed: Int = 1): FloatArray {
        val r = Random(seed)
        val a = fromDbfs(floorDb)
        return FloatArray((sr * seconds).toInt()) { ((r.nextDouble() * 2 - 1) * a).toFloat() }
    }

    fun addBeep(buf: FloatArray, sr: Int, atMs: Long, freq: Double, durMs: Int, vol: Double = 0.5) {
        val b = ToneSynth.beep(sr, freq, durMs, vol)
        val start = (atMs * sr / 1000).toInt()
        for (i in b.indices) if (start + i < buf.size) buf[start + i] += b[i]
    }

    fun addShot(buf: FloatArray, sr: Int, atMs: Long, peak: Double = 0.8, echoDelayMs: Int = 35, echo: Double = 0.35, seed: Int = 7) {
        val r = Random(seed + atMs.toInt())
        val start = (atMs * sr / 1000).toInt()
        val len = sr / 8
        fun burst(offset: Int, amp: Double) {
            for (i in 0 until len) {
                val idx = start + offset + i
                if (idx >= buf.size) break
                val env = amp * exp(-i / (sr * 0.012))
                buf[idx] += ((r.nextDouble() * 2 - 1) * env).toFloat()
            }
        }
        burst(0, peak)
        if (echo > 0) burst(echoDelayMs * sr / 1000, peak * echo)
    }

    fun addClick(buf: FloatArray, sr: Int, atMs: Long, peak: Double = 0.03) {
        val start = (atMs * sr / 1000).toInt()
        val len = sr / 500 // 2 ms
        for (i in 0 until len) {
            val sign = if (i % 2 == 0) 1 else -1
            buf[start + i] += (sign * peak * exp(-i / (len / 3.0))).toFloat()
        }
    }
}

class ShotStringTest {
    private val s = ShotString(listOf(980, 1200, 1390, 1600, 1780, 1980), listOf(2000))

    @Test fun splitsAndStats() {
        assertEquals(listOf(980L, 220, 190, 210, 180, 200), s.splitsMs)
        assertEquals(1980L, s.totalMs)
        assertEquals(980L, s.firstShotMs)
        assertEquals(180L, s.bestSplitMs)
        assertEquals(4, s.bestSplitIndex)
        assertEquals(200L, s.avgSplitMs)
        assertEquals(-20L, s.parDeltaMs)
        assertEquals(true, s.underPar)
    }

    @Test fun emptyAndSingle() {
        val e = ShotString(emptyList(), listOf(1000))
        assertNull(e.totalMs); assertNull(e.bestSplitMs); assertNull(e.parDeltaMs); assertEquals(-1, e.bestSplitIndex)
        val one = ShotString(listOf(1100), listOf(1000))
        assertNull(one.bestSplitMs); assertNull(one.avgSplitMs); assertEquals(100L, one.parDeltaMs)
    }

    @Test fun editing() {
        assertEquals(listOf(980L, 1390, 1600, 1780, 1980), s.withShotRemoved(1).shotsMs)
        assertEquals(1470L, s.withShotAdded(1470).shotsMs[3])
        assertEquals(listOf(980L, 1390, 1500, 1600, 1780, 1980), s.withShotMoved(1, 1500).shotsMs)
    }

    @Test fun hitFactor() {
        assertEquals(15.15, ShotString(listOf(1000, 1980)).hitFactor(30)!!, 0.01)
    }

    @Test fun format() {
        assertEquals("1.98", TimeFormat.seconds(1980))
        assertEquals("1.98", TimeFormat.seconds(1984))
        assertEquals("1.99", TimeFormat.seconds(1985))
        assertEquals("0.05", TimeFormat.seconds(50))
        assertEquals("12.30", TimeFormat.seconds(12300))
        assertEquals("+0.31", TimeFormat.signedSeconds(310))
        assertEquals("\u22120.02", TimeFormat.signedSeconds(-20))
    }
}

class DrillTest {
    @Test fun delays() {
        val r = Random(3)
        val d = Drill("x", "x", randomMinMs = 1500, randomMaxMs = 3000)
        repeat(200) { assertTrue(d.pickDelayMs(r) in 1500..3000) }
        assertEquals(0L, d.copy(startMode = StartMode.INSTANT).pickDelayMs(r))
        assertEquals(3000L, d.copy(startMode = StartMode.FIXED).pickDelayMs(r))
    }

    @Test fun listens() {
        assertTrue(DrillPresets.billDrill.listens)
        assertTrue(DrillPresets.drawFirstShot.listens)
        assertTrue(!DrillPresets.drawFirstShot.copy(clickDetection = false).listens)
    }

    @Test(expected = IllegalArgumentException::class) fun parsMustAscend() {
        Drill("x", "x", parTimesMs = listOf(2000, 1000))
    }
}

class ShotDetectorTest {
    private val sr = 48_000

    @Test fun detectsShotsAndRejectsEchoes() {
        val buf = Synth.silence(sr, 3.0)
        val shots = listOf(500L, 720L, 910L, 1120L, 1300L, 1500L)
        shots.forEach { Synth.addShot(buf, sr, it) }
        val found = ShotDetector.detectAll(buf, sr, DetectionConfig.preset(DetectionPreset.OUTDOOR))
        assertEquals(shots.size, found.size)
        found.zip(shots).forEach { (o, t) -> assertTrue("onset ${o.sample} vs $t", abs(o.sample * 1000 / sr - t) <= 2) }
    }

    @Test fun echoShorterThanHoldOffIsIgnoredButLateEchoWouldCount() {
        val buf = Synth.silence(sr, 1.0)
        Synth.addShot(buf, sr, 200, echoDelayMs = 120, echo = 0.6)
        val tight = ShotDetector.detectAll(buf, sr, DetectionConfig(sensitivity = 5, echoMs = 60))
        assertEquals(2, tight.size) // 120 ms echo is outside a 60 ms hold-off
        val loose = ShotDetector.detectAll(buf, sr, DetectionConfig(sensitivity = 5, echoMs = 150))
        assertEquals(1, loose.size)
    }

    @Test fun sensitivityControlsDryFireClicks() {
        val buf = Synth.silence(sr, 1.0)
        Synth.addClick(buf, sr, 400, peak = 0.03) // about -30 dBFS
        assertEquals(0, ShotDetector.detectAll(buf, sr, DetectionConfig.preset(DetectionPreset.OUTDOOR)).size)
        val dry = ShotDetector.detectAll(buf, sr, DetectionConfig.preset(DetectionPreset.DRY_FIRE))
        assertEquals(1, dry.size)
        assertTrue(abs(dry[0].sample * 1000 / sr - 400) <= 2)
    }

    @Test fun ownBeepIsIgnoredAndSteadyToneDoesNotTrigger() {
        val buf = Synth.silence(sr, 1.5)
        Synth.addBeep(buf, sr, 100, 2800.0, 300, vol = 0.8)
        // without ignore: only the beep onset can trigger, never the sustained tone
        val raw = ShotDetector.detectAll(buf, sr, DetectionConfig(sensitivity = 5))
        assertTrue(raw.size <= 1)
        val d = ShotDetector.detectAll(buf, sr, DetectionConfig(sensitivity = 5), fromSample = (400L * sr / 1000))
        assertEquals(0, d.size)
    }

    @Test fun streamingChunksMatchOffline() {
        val buf = Synth.silence(sr, 2.0)
        listOf(300L, 520L, 800L).forEach { Synth.addShot(buf, sr, it) }
        val det = ShotDetector(sr, DetectionConfig())
        val got = ArrayList<Onset>()
        var i = 0
        val sizes = intArrayOf(960, 333, 4096, 17)
        var k = 0
        while (i < buf.size) {
            val n = minOf(sizes[k++ % sizes.size], buf.size - i)
            got += det.process(buf.copyOfRange(i, i + n))
            i += n
        }
        assertEquals(ShotDetector.detectAll(buf, sr, DetectionConfig()).map { it.sample }, got.map { it.sample })
    }

    @Test fun keepLoudestDropsNeighborBays() {
        val buf = Synth.silence(sr, 2.0)
        Synth.addShot(buf, sr, 300, peak = 0.8)
        Synth.addShot(buf, sr, 700, peak = 0.04) // distant shooter, -26 dB
        Synth.addShot(buf, sr, 1100, peak = 0.7)
        val all = ShotDetector.detectAll(buf, sr, DetectionConfig(sensitivity = 8))
        assertEquals(3, all.size)
        assertEquals(2, ShotDetector.keepLoudest(all, 18.0).size)
    }

    @Test fun calibration() {
        assertEquals(5, DetectionConfig.sensitivityForPeak(-17.5))
        assertEquals(10, DetectionConfig.sensitivityForPeak(-70.0))
        assertEquals(1, DetectionConfig.sensitivityForPeak(0.0))
        assertEquals(-6.0, DetectionConfig(sensitivity = 1).thresholdDbfs, 1e-9)
        assertEquals(-50.0, DetectionConfig(sensitivity = 10).thresholdDbfs, 1e-9)
    }
}

class BeepDetectorTest {
    @Test fun findsBeepOnsetAndPitchAtCommonRates() {
        for (sr in intArrayOf(44_100, 48_000, 16_000)) {
            val buf = Synth.silence(sr, 3.0, floorDb = -50.0)
            Synth.addBeep(buf, sr, 1210, if (sr == 16_000) 2400.0 else 2850.0, 300)
            val b = BeepDetector.find(buf, sr)
            assertEquals("sr=$sr", 1, b.size)
            assertTrue("sr=$sr onset ${b[0].startMs(sr)}", abs(b[0].startMs(sr) - 1210) <= 3)
            val want = if (sr == 16_000) 2400.0 else 2850.0
            assertTrue("sr=$sr freq ${b[0].freqHz}", abs(b[0].freqHz - want) <= 10)
            assertTrue(abs(b[0].durationMs(sr) - 300) <= 30)
        }
    }

    @Test fun shotsAndShortChirpsAreNotBeeps() {
        val sr = 48_000
        val buf = Synth.silence(sr, 2.0)
        Synth.addShot(buf, sr, 300); Synth.addShot(buf, sr, 600)
        Synth.addBeep(buf, sr, 1000, 3000.0, 40) // too short
        assertEquals(0, BeepDetector.find(buf, sr).size)
    }

    @Test fun beepUnderShootingNoiseAndFrequencyHint() {
        val sr = 48_000
        val buf = Synth.silence(sr, 4.0, floorDb = -40.0)
        Synth.addBeep(buf, sr, 500, 1800.0, 200, vol = 0.3)   // someone else's timer
        Synth.addBeep(buf, sr, 2000, 3200.0, 250, vol = 0.3)  // ours
        Synth.addShot(buf, sr, 2400)
        assertEquals(2, BeepDetector.find(buf, sr).size)
        val hinted = BeepDetector.find(buf, sr, BeepDetector.Params(freqHintHz = 3200.0))
        assertEquals(1, hinted.size)
        assertTrue(abs(hinted[0].startMs(sr) - 2000) <= 3)
    }

    @Test fun fftMatchesKnownTone() {
        val n = 1024
        val re = DoubleArray(n) { kotlin.math.cos(2 * Math.PI * 64 * it / n) }
        val im = DoubleArray(n)
        BeepDetector.fft(re, im)
        val mags = (0 until n / 2).map { re[it] * re[it] + im[it] * im[it] }
        assertEquals(64, mags.indices.maxBy { mags[it] })
    }
}

class StringAnalyzerTest {
    @Test fun videoAudioToSplits() {
        val sr = 48_000
        val buf = Synth.silence(sr, 8.0, floorDb = -45.0)
        Synth.addBeep(buf, sr, 4210, 2850.0, 300, vol = 0.4)
        val shots = listOf(980L, 1200, 1390, 1600, 1780, 1980)
        shots.forEach { Synth.addShot(buf, sr, 4210 + it) }
        Synth.addShot(buf, sr, 4210 + 1470, peak = 0.05) // neighbor bay
        val r = StringAnalyzer.analyze(buf, sr, DetectionConfig.preset(DetectionPreset.OUTDOOR), listOf(2000))
        assertNotNull(r)
        r!!
        assertTrue(abs(r.beep.startMs(sr) - 4210) <= 3)
        assertEquals(6, r.string.shotCount)
        r.string.shotsMs.zip(shots).forEach { (got, want) -> assertTrue("$got vs $want", abs(got - want) <= 4) }
        assertEquals("1.98", TimeFormat.seconds(r.string.totalMs!!))
    }

    @Test fun noBeepNoResult() {
        val sr = 48_000
        val buf = Synth.silence(sr, 2.0)
        Synth.addShot(buf, sr, 500)
        assertNull(StringAnalyzer.analyze(buf, sr, DetectionConfig()))
    }
}

class TimerMachineTest {
    private val bill = DrillPresets.billDrill

    private fun run(vararg ev: TimerEvent, drill: Drill = bill, cfg: TimerConfig = TimerConfig()): Pair<TimerState, List<TimerEffect>> {
        var s = TimerState()
        val fx = ArrayList<TimerEffect>()
        for (e in ev) { val (n, f) = TimerMachine.reduce(s, e, drill, cfg); s = n; fx += f }
        return s to fx
    }

    @Test fun fullStringStopsAtExpectedShots() {
        val shots = listOf(980L, 1200, 1390, 1600, 1780, 1980)
        val events = mutableListOf<TimerEvent>(TimerEvent.Start(0, 2000), TimerEvent.BeepPlayed(2010))
        shots.forEach { events += TimerEvent.Shot(2010 + it) }
        val (s, fx) = run(*events.toTypedArray())
        assertEquals(Phase.DONE, s.phase)
        assertEquals(shots, s.shotsMs)
        assertEquals(TimerEffect.PlayStartBeep(2000), fx.first())
        assertEquals(TimerEffect.StringFinished, fx.last())
    }

    @Test fun reactionFloorAndShotsBeforeBeepIgnored() {
        val (s, _) = run(TimerEvent.Start(0, 1000), TimerEvent.Shot(500), TimerEvent.BeepPlayed(1000), TimerEvent.Shot(1050), TimerEvent.Shot(1300))
        assertEquals(listOf(300L), s.shotsMs)
    }

    @Test fun parBeepsAndSilenceTimeout() {
        val d = Drill("x", "x", parTimesMs = listOf(1500, 3000))
        val (s, fx) = run(
            TimerEvent.Start(0, 0), TimerEvent.BeepPlayed(0), TimerEvent.Shot(900),
            TimerEvent.Tick(1600), TimerEvent.Tick(3100), TimerEvent.Tick(5900), TimerEvent.Tick(6000), drill = d,
        )
        assertEquals(listOf(TimerEffect.PlayStartBeep(0), TimerEffect.PlayParBeep(0), TimerEffect.PlayParBeep(1), TimerEffect.StringFinished), fx)
        assertEquals(Phase.DONE, s.phase)
        assertEquals(900L, s.elapsedMs(99999))
        // silence is counted from the last par beep (3000), so 5900 was still running
        val (mid, _) = run(TimerEvent.Start(0, 0), TimerEvent.BeepPlayed(0), TimerEvent.Shot(900), TimerEvent.Tick(3100), TimerEvent.Tick(5900), drill = d)
        assertEquals(Phase.RUNNING, mid.phase)
    }

    @Test fun parOnlyDryFireEndsAfterLastPar() {
        val d = DrillPresets.drawFirstShot.copy(clickDetection = false, autoRepeat = false)
        val (s, fx) = run(TimerEvent.Start(0, 0), TimerEvent.BeepPlayed(0), TimerEvent.Shot(700), TimerEvent.Tick(1300), TimerEvent.Tick(1750), drill = d)
        assertEquals(Phase.DONE, s.phase)
        assertTrue(s.shotsMs.isEmpty())
        assertTrue(fx.contains(TimerEffect.PlayParBeep(0)))
    }

    @Test fun autoRepeatRestsThenStartsNextString() {
        val d = DrillPresets.drawFirstShot // 1 shot, auto-repeat, 4 s rest
        var (s, _) = run(TimerEvent.Start(0, 2000), TimerEvent.BeepPlayed(2000), TimerEvent.Shot(3100), drill = d)
        assertEquals(Phase.REST, s.phase)
        assertEquals(7100L, s.nextStartAtMs)
        val (s2, fx2) = TimerMachine.reduce(s, TimerEvent.Tick(7100), d)
        assertEquals(Phase.DELAY, s2.phase)
        assertEquals(2, s2.stringNumber)
        assertTrue(fx2.single() is TimerEffect.PlayStartBeep)
        s = s2
        val (s3, _) = TimerMachine.reduce(s, TimerEvent.Stop(7200), d)
        assertEquals(Phase.IDLE, s3.phase)
    }

    @Test fun manualStopAndRunningElapsed() {
        val (s, _) = run(TimerEvent.Start(0, 0), TimerEvent.BeepPlayed(100), TimerEvent.Shot(1100))
        assertEquals(1400L, s.elapsedMs(1500))
        val (d, fx) = TimerMachine.reduce(s, TimerEvent.Stop(1600), bill)
        assertEquals(Phase.DONE, d.phase)
        assertEquals(listOf<TimerEffect>(TimerEffect.StringFinished), fx)
    }
}

class HudTest {
    private val s = ShotString(listOf(980, 1200, 1390, 1600, 1780, 1980), listOf(2000))

    @Test fun runningThenFrozen() {
        assertEquals(HudFrame(0, 0, emptyList(), null, false), Hud.at(s, -500))
        val mid = Hud.at(s, 1430)
        assertEquals(1430L, mid.elapsedMs); assertEquals(3, mid.shotsFired); assertEquals(listOf(980L, 220, 190), mid.splitsMs)
        assertNull(mid.parDeltaMs)
        val end = Hud.at(s, 5000)
        assertEquals(1980L, end.elapsedMs); assertTrue(end.finished); assertEquals(-20L, end.parDeltaMs)
    }
}

class ToneSynthTest {
    @Test fun beepShape() {
        val b = ToneSynth.beep(48_000, 2800.0, 300, 0.5)
        assertEquals(14_400, b.size)
        assertEquals(0f, b[0], 1e-6f)
        assertTrue(b.maxOf { abs(it) } in 0.49f..0.5f)
        assertEquals(800.0, ToneSynth.pitchForSlider(0.0), 1e-6)
        assertEquals(4000.0, ToneSynth.pitchForSlider(1.0), 1e-6)
    }
}
