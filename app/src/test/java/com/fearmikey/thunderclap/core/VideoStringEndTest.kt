package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

/** Regressions from a real indoor stage clip (4 arrays, 15 shots) that once stopped after 4 shots. */
class VideoStringEndTest {
    private val sr = 48_000
    private fun shot(ms: Long, peak: Double) = VideoShotDetector.Shot(ms * sr / 1000, 20.0, peak)

    @Test fun resumedArrayAfterAMoveContinuesEvenWhenQuieter() {
        // array 1, 1.36 s move, array 2 starts 4.5 dB below the median (noise gate opening), then normal
        val shots = listOf(shot(890, 30.0), shot(1070, 29.0), shot(1480, 26.0), shot(1780, 30.0),
            shot(3140, 25.5), shot(3380, 29.0), shot(3780, 29.0))
        assertEquals(7, VideoShotDetector.stringLength(shots, sr))
    }

    @Test fun loneQuieterSoundAfterAPauseStillEndsTheString() {
        val shots = listOf(shot(1000, 32.0), shot(1300, 33.0), shot(1600, 32.0), shot(3100, 23.0), shot(9000, 32.0))
        assertEquals(3, VideoShotDetector.stringLength(shots, sr))
    }

    @Test fun quieterClusterAfterAPauseEndsTheString() {
        // handling the phone / marking targets after the string: a cluster, but 5 dB below the median
        val shots = listOf(shot(1000, 32.0), shot(1300, 35.0), shot(1600, 32.0), shot(1900, 36.0),
            shot(5000, 25.0), shot(5550, 27.0))
        assertEquals(4, VideoShotDetector.stringLength(shots, sr))
    }

    @Test fun hardEndGapWinsOverAResumedCluster() {
        val shots = listOf(shot(1000, 30.0), shot(1200, 30.0), shot(5600, 30.0), shot(5800, 30.0))
        assertEquals(2, VideoShotDetector.stringLength(shots, sr))
    }

    @Test fun quietSoundJustBeforeAShotDoesNotSwallowIt() {
        val r = Random(3)
        val buf = FloatArray(sr * 3)
        fun burst(atMs: Long, peak: Double, decayMs: Double) {
            val start = (atMs * sr / 1000).toInt()
            for (i in 0 until sr / 3) {
                val idx = start + i
                if (idx >= buf.size) break
                val v = ((r.nextDouble() * 2 - 1) * peak * exp(-i / (sr * decayMs / 1000))).toFloat()
                if (abs(v) > abs(buf[idx])) buf[idx] = v
            }
        }
        burst(500, 0.9, 40.0)
        burst(1000, 0.9, 40.0)
        burst(1460, 0.02, 15.0)   // footstep 60 ms before the next shot (inside the 100 ms hold-off)
        burst(1520, 0.9, 40.0)
        val found = VideoShotDetector.detect(buf, sr)
        assertEquals(found.map { it.sample * 1000 / sr }.toString(), 3, found.size)
        assertTrue("${found.map { it.sample * 1000 / sr }}", abs(found[2].sample * 1000 / sr - 1520) <= 3)
    }
}
