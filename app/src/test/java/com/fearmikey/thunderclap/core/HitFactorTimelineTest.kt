package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitFactorTimelineTest {
    private val eps = 1e-9

    /** 15 shots in four arrays with transitions, like a field course. */
    private val arrays = ShotString(
        listOf(1100L, 1350, 1600, 1850, 3100, 3330, 3560, 3800, 5000, 5250, 5500, 6700, 6950, 7200, 7540),
    )
    private val hits15 = Hits(a = 12, c = 2, d = 1)

    private fun tl(string: ShotString, score: Scorecard) = checkNotNull(HitFactorTimeline.of(string, score))

    @Test fun endsExactlyAtTheFinalHitFactorOnTheLastShot() {
        val score = Scorecard(hits15, PowerFactor.MINOR)
        val t = tl(arrays, score)
        val final = score.hitFactor(arrays)!!
        assertEquals(final, t.finalHf, eps)
        assertEquals(final, t.at(7540), eps)
        assertEquals(final, t.after(14), eps)
        // Holds it afterwards, and the eased display settles on it.
        assertEquals(final, t.at(20_000), eps)
        assertEquals(final, t.displayAt(7540 + HitFactorTimeline.EASE_MS), eps)
        assertEquals(final, t.displayAt(60_000), eps)
    }

    @Test fun zeroBeforeTheFirstShot() {
        val t = tl(arrays, Scorecard(hits15))
        assertEquals(0.0, t.at(-500), eps)
        assertEquals(0.0, t.at(0), eps)
        assertEquals(0.0, t.at(1099), eps)
        assertEquals(0.0, t.displayAt(1099), eps)
        assertTrue(t.at(1100) > 0)
    }

    @Test fun decaysMonotonicallyBetweenShots() {
        val t = tl(arrays, Scorecard(hits15))
        for (i in 0 until arrays.shotCount - 1) {
            val from = arrays.shotsMs[i]
            val to = arrays.shotsMs[i + 1]
            var prev = t.at(from)
            assertEquals(t.after(i), prev, eps)
            for (ms in from + 1 until to) {
                val v = t.at(ms)
                assertTrue("shot $i at $ms: $v > $prev", v < prev + eps)
                prev = v
            }
            assertEquals(t.before(i + 1), prev, 1e-2)
        }
        // A long transition drags it down more than a fast split.
        val dropTransition = t.after(3) - t.before(4)
        val dropSplit = t.after(1) - t.before(2)
        assertTrue(dropTransition > dropSplit)
    }

    @Test fun pointsAreSharedEquallyPerShot() {
        val score = Scorecard(hits15, PowerFactor.MINOR)
        val t = tl(arrays, score)
        val per = score.points.toDouble() / 15
        // After 4 shots at 1.85 s (video time 7.54 = stage time, so no scaling).
        assertEquals(4 * per / 1.85, t.at(1850), eps)
        assertEquals(1.0, t.timeScale, eps)
    }

    @Test fun majorScoresHigherThanMinorOnTheSameHits() {
        val minor = tl(arrays, Scorecard(hits15, PowerFactor.MINOR))
        val major = tl(arrays, Scorecard(hits15, PowerFactor.MAJOR))
        assertTrue(major.finalHf > minor.finalHf)
        // 12A 2C 1D: minor 60+6+1 = 67, major 60+8+2 = 70.
        assertEquals(67, minor.points)
        assertEquals(70, major.points)
        assertEquals(70 / 7.54, major.finalHf, eps)
        assertTrue(major.at(3000) > minor.at(3000))
    }

    @Test fun penaltiesAreSpreadProportionallyAndStillEndOnTheFinalValue() {
        val clean = Scorecard(Hits(a = 15))
        val penalized = Scorecard(Hits(a = 13, miss = 2, noShoot = 1, procedural = 1))
        val c = tl(arrays, clean)
        val p = tl(arrays, penalized)
        // 65 - 20 - 10 - 10 = 25 points.
        assertEquals(25, p.points)
        assertEquals(penalized.hitFactor(arrays)!!, p.at(7540), eps)
        // Every reading scales by the same ratio.
        assertEquals(25.0 / 75.0, p.at(3330) / c.at(3330), eps)
    }

    @Test fun penaltiesBelowZeroKeepTheGaugeAtZero() {
        val t = tl(arrays, Scorecard(Hits(a = 1, miss = 5)))
        assertEquals(0, t.points)
        assertEquals(0.0, t.at(4000), eps)
        assertEquals(0.0, t.finalHf, eps)
    }

    @Test fun officialTimeLongerThanTheVideoScalesTheClockAndEndsOnTheOfficialHitFactor() {
        val score = Scorecard(hits15, officialTimeMs = 7_680)
        val t = tl(arrays, score)
        val official = score.hitFactor(arrays)!!
        assertEquals(67 / 7.68, official, eps)
        assertEquals(official, t.at(7540), eps)
        assertEquals(official, t.displayAt(9_000), eps)
        assertEquals(7680.0 / 7540, t.timeScale, eps)
        // Uniform scale: every reading is the video-time reading times 7.54 / 7.68.
        val plain = tl(arrays, Scorecard(hits15))
        assertEquals(7540.0 / 7680, t.at(3330) / plain.at(3330), eps)
        // Still decays monotonically in the last segment.
        var prev = t.after(13)
        for (ms in 7201L until 7540) {
            val v = t.at(ms)
            assertTrue(v < prev + eps)
            prev = v
        }
    }

    @Test fun officialTimeShorterThanTheLastSplitStillWorks() {
        // RO's time far shorter than the markers (a stray late marker): the curve stays positive and
        // monotonic and still ends on the official hit factor.
        val score = Scorecard(hits15, officialTimeMs = 6_000)
        val t = tl(arrays, score)
        assertEquals(67 / 6.0, t.at(7540), eps)
        var prev = t.after(13)
        for (ms in 7201L until 7540) {
            val v = t.at(ms)
            assertTrue(v > 0 && v < prev + eps)
            prev = v
        }
    }

    @Test fun videoTimeIsRoundedLikeTheScorecard() {
        val s = ShotString(listOf(1000L, 2000, 3456))
        val score = Scorecard(Hits(a = 3))
        val t = tl(s, score)
        // Stage time 3.46 (rounded), so the gauge ends on 15 / 3.46, not 15 / 3.456.
        assertEquals(15 / 3.46, t.at(3456), eps)
        assertEquals(score.hitFactor(s)!!, t.finalHf, eps)
    }

    @Test fun oneShot() {
        val s = ShotString(listOf(1250L))
        val score = Scorecard(Hits(a = 1))
        val t = tl(s, score)
        assertEquals(0.0, t.at(1249), eps)
        assertEquals(5 / 1.25, t.at(1250), eps)
        assertEquals(5 / 1.25, t.at(5000), eps)
        assertEquals(5 / 1.25, t.peak, eps)
    }

    @Test fun noHitsOrNoShotsMeansNoGauge() {
        assertNull(HitFactorTimeline.of(arrays, Scorecard()))
        assertNull(HitFactorTimeline.of(ShotString(emptyList()), Scorecard(hits15)))
        assertNotNull(HitFactorTimeline.of(arrays, Scorecard(Hits(miss = 1))))
    }

    @Test fun displayEasesEachJumpWithoutOvershootOrJitter() {
        val t = tl(arrays, Scorecard(hits15))
        // Within the ease window after a shot the shown value stays between the levels before and after.
        val i = 4
        val lo = minOf(t.before(i), t.after(i))
        val hi = maxOf(t.before(i), t.after(i))
        var prev = t.displayAt(arrays.shotsMs[i])
        assertEquals(t.before(i), prev, 1e-6)
        for (ms in arrays.shotsMs[i]..arrays.shotsMs[i] + HitFactorTimeline.EASE_MS) {
            val v = t.displayAt(ms)
            assertTrue(v >= lo - 1e-6 && v <= hi + 1e-6)
            // A jump up eases upward: no frame-to-frame back and forth.
            if (t.after(i) > t.before(i)) assertTrue(v >= prev - 0.02)
            prev = v
        }
        // Same input, same needle (the export and the preview agree, seeks included).
        assertEquals(t.displayAt(3200), t.displayAt(3200), 0.0)
        // Continuous: no step larger than a small fraction of the scale between 1 ms apart frames.
        var last = t.displayAt(0)
        for (ms in 1L..9000) {
            val v = t.displayAt(ms)
            assertTrue("jump at $ms", kotlin.math.abs(v - last) < t.scaleMax * 0.05)
            last = v
        }
    }

    @Test fun fastShotsChainTheirEasing() {
        val s = ShotString(listOf(900L, 1000, 1100, 1200))
        val t = tl(s, Scorecard(Hits(a = 4)))
        var last = 0.0
        for (ms in 0L..2000) {
            val v = t.displayAt(ms)
            assertTrue(kotlin.math.abs(v - last) < t.scaleMax * 0.05)
            last = v
        }
        assertEquals(t.finalHf, t.displayAt(1200 + HitFactorTimeline.EASE_MS), eps)
    }

    @Test fun scaleIsANiceNumberAboveThePeakAndFinal() {
        val t = tl(arrays, Scorecard(hits15))
        assertTrue(t.scaleMax >= 1.25 * maxOf(t.peak, t.finalHf) - eps)
        assertEquals(1.0, HitFactorTimeline.niceCeil(0.3), eps)
        assertEquals(10.0, HitFactorTimeline.niceCeil(9.2), eps)
        assertEquals(12.0, HitFactorTimeline.niceCeil(11.0), eps)
        assertEquals(15.0, HitFactorTimeline.niceCeil(12.07), eps)
        assertEquals(5.0, HitFactorTimeline.tickStep(15.0), eps)
        assertEquals(20.0, HitFactorTimeline.niceCeil(15.01), eps)
        assertEquals(6.0, HitFactorTimeline.niceCeil(5.5), eps)
        assertEquals(2.5, HitFactorTimeline.niceCeil(2.2), eps)
        assertEquals(2.0, HitFactorTimeline.tickStep(10.0), eps)
        assertEquals(1.0, HitFactorTimeline.tickStep(5.0), eps)
    }

    @Test fun zonesAreRelativeToTheFinalValue() {
        assertEquals(GaugeZone.GREEN, HitFactorTimeline.zone(6.0, 5.0))
        assertEquals(GaugeZone.GREEN, HitFactorTimeline.zone(5.0, 5.0))
        assertEquals(GaugeZone.AMBER, HitFactorTimeline.zone(4.5, 5.0))
        assertEquals(GaugeZone.RED, HitFactorTimeline.zone(4.0, 5.0))
        assertFalse(HitFactorTimeline.zone(0.0, 5.0) == GaugeZone.GREEN)
    }

    @Test fun gaugeKeyHoldsStillAfterTheLastShot() {
        val t = tl(arrays, Scorecard(hits15))
        val settled = HudFrameKey.gauge(t, 7540 + HitFactorTimeline.EASE_MS)
        assertEquals(settled, HudFrameKey.gauge(t, 12_000))
        assertTrue(HudFrameKey.gauge(t, 2000) != HudFrameKey.gauge(t, 2900))
    }

    @Test fun gaugeKeyChangesWhenTheNeedleSettlesOntoTheFinalValue() {
        // The last ease step can round to the same 0.005 as the final value while still under it
        // (amber); the settled frame must still be redrawn green.
        val t = tl(arrays, Scorecard(hits15, officialTimeMs = 7_600))
        val keys = (7540L..7540 + HitFactorTimeline.EASE_MS).map { HudFrameKey.gauge(t, it) }
        val settled = keys.last()
        assertEquals(GaugeZone.GREEN.ordinal.toLong(), settled % 4)
        val before = keys.dropLast(1).last { it != settled }
        assertTrue(before % 4 != settled % 4 || before / 4 != settled / 4)
        // Every frame whose zone differs from the settled one has a different key.
        (7540L..7540 + HitFactorTimeline.EASE_MS).forEach { ms ->
            val v = t.displayAt(ms)
            if (HitFactorTimeline.zone(v, t.finalHf) != GaugeZone.GREEN) assertTrue(HudFrameKey.gauge(t, ms) != settled)
        }
    }

    @Test fun sessionKeepsTheGaugeSwitch() {
        val s = VideoSession(
            uri = "content://x/1", fingerprint = "1:2x3:4", savedAtMs = 5, markers = VideoMarkers(100, listOf(1200L)),
            beepIndex = 0, preset = DetectionPreset.OUTDOOR, parTimesMs = emptyList(), score = Scorecard(Hits(a = 1)),
            edited = false, hfGauge = true,
        )
        assertEquals(s, VideoSession.decode(s.encode()))
        // Sessions saved before the switch existed read as off.
        val old = s.encode().lineSequence().filterNot { it.startsWith("gauge=") }.joinToString("\n")
        assertEquals(false, VideoSession.decode(old)!!.hfGauge)
    }
}
