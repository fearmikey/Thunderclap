package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class HitFactorTest {
    @Test fun pointsByPowerFactor() {
        val h = Hits(a = 10, c = 4, d = 2, miss = 1, noShoot = 1, procedural = 1)
        assertEquals(50 + 16 + 4 - 30, HitFactor.points(h, PowerFactor.MAJOR))
        assertEquals(50 + 12 + 2 - 30, HitFactor.points(h, PowerFactor.MINOR))
    }

    @Test fun pointsNeverBelowZero() {
        val h = Hits(d = 1, miss = 3)
        assertEquals(-29, HitFactor.rawPoints(h, PowerFactor.MINOR))
        assertEquals(0, HitFactor.points(h, PowerFactor.MINOR))
        assertEquals(40, HitFactor.points(Hits(a = 10, otherPenalty = 10), PowerFactor.MINOR))
    }

    @Test fun hitFactorAndFormat() {
        assertEquals(10.0, HitFactor.of(40, 4_000)!!, 1e-9)
        assertNull(HitFactor.of(40, 0))
        assertNull(HitFactor.of(40, null))
        assertEquals("6.1234", HitFactor.format(6.12344))
        assertEquals("0.0000", HitFactor.format(0.0))
    }

    @Test fun hitsEditing() {
        var h = Hits()
        h = h.plus(HitZone.A, 1).plus(HitZone.A, 1).plus(HitZone.C, 1).plus(HitZone.D, -1)
        assertEquals(Hits(a = 2, c = 1), h)
        assertEquals(3, h.rounds)
        assertEquals(2, h.count(HitZone.A))
        assertTrue(Hits().isEmpty)
    }

    @Test fun scorecardTimeSourceAndMismatch() {
        val s = ShotString(listOf(980, 1200, 1390, 1600, 1780, 1980))
        val card = Scorecard(Hits(a = 5, c = 1), PowerFactor.MINOR)
        assertEquals(28, card.points)
        assertEquals(1980L, card.timeMs(s))
        assertEquals(28 / 1.98, card.hitFactor(s)!!, 1e-9)
        assertEquals(0, card.roundsMismatch(s))
        val official = card.copy(officialTimeMs = 2_000)
        assertEquals(14.0, official.hitFactor(s)!!, 1e-9)
        assertEquals(-1, card.copy(hits = Hits(a = 7)).roundsMismatch(s))
        assertNull(Scorecard().roundsMismatch(s))
    }

    @Test fun officialTime() {
        assertEquals(12_340L, OfficialTime.parse("12.34"))
        assertEquals(12_340L, OfficialTime.parse(" 12,34 "))
        assertEquals(5_000L, OfficialTime.parse("5"))
        assertNull(OfficialTime.parse("0"))
        assertNull(OfficialTime.parse("abc"))
        assertNull(OfficialTime.parse("900"))
        val shots = listOf(980L, 1200, 1390, 1600, 1780, 1980, 3500)
        assertEquals(5, OfficialTime.nearestShot(shots, 1990))
        assertEquals(-1, OfficialTime.nearestShot(shots, 2600))
    }
}

/**
 * Phone-style audio: AGC holds a high reverb floor during the string and a noise gate cuts to
 * silence between events, so shots are jumps of the high band, not absolute peaks.
 */
class VideoShotDetectorTest {
    private val sr = 48_000

    private fun phoneClip(seconds: Double, shotsMs: List<Long>, quietMs: List<Long> = emptyList(), seed: Int = 5): FloatArray {
        val r = Random(seed)
        val buf = FloatArray((sr * seconds).toInt())
        fun burst(atMs: Long, peak: Double, decayMs: Double, floor: Double) {
            val start = (atMs * sr / 1000).toInt()
            for (i in 0 until sr / 2) {
                val idx = start + i
                if (idx >= buf.size) break
                val env = maxOf(peak * kotlin.math.exp(-i / (sr * decayMs / 1000)), floor)
                val v = ((r.nextDouble() * 2 - 1) * env).toFloat()
                if (abs(v) > abs(buf[idx])) buf[idx] = v
            }
        }
        shotsMs.forEach { burst(it, 0.9, 60.0, 0.05) }      // loud crack, slow reverb tail held up by AGC
        quietMs.forEach { burst(it, 0.08, 20.0, 0.0) }      // footsteps / talking after the string
        return buf
    }

    @Test fun findsShotsOverAgcFloorAndRejectsEchoes() {
        val shots = listOf(1000L, 1180, 1340, 1520, 1700)
        val buf = phoneClip(3.0, shots)
        val found = VideoShotDetector.detect(buf, sr)
        assertEquals(shots.size, found.size)
        found.zip(shots).forEach { (f, t) -> assertTrue("${f.sample * 1000 / sr} vs $t", abs(f.sample * 1000 / sr - t) <= 3) }
    }

    @Test fun stringEndsBeforeQuietNoiseAfterAPause() {
        val shots = listOf(1000L, 1200, 1400)
        val buf = phoneClip(6.0, shots, quietMs = listOf(3000, 3600, 4200))
        val all = VideoShotDetector.detect(buf, sr, VideoDetectionConfig(belowLoudestDb = 40.0))
        assertTrue(all.size > shots.size)
        assertEquals(shots.size, VideoShotDetector.stringLength(all, sr))
    }

    @Test fun movementPauseKeepsLoudShotsButLongGapEnds() {
        val shots = listOf(1000L, 1250, 1500, 4000, 4250, 9000)
        val found = VideoShotDetector.detect(phoneClip(10.0, shots), sr)
        assertEquals(6, found.size)
        assertEquals(5, VideoShotDetector.stringLength(found, sr)) // 2.5 s move kept, 4.75 s gap ends it
    }

    @Test fun refineOnsetIsSampleAccurate() {
        val buf = FloatArray(2000)
        for (i in 1200 until 1300) buf[i] = if (i % 2 == 0) 0.5f else -0.5f
        assertEquals(1200L, VideoShotDetector.refineOnset(buf, 1000, 1500))
    }
}
