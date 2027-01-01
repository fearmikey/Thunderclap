package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedTest {
    @Test
    fun tapsGoThroughHalfAndQuarterAndBackToNormal() {
        val seen = generateSequence(PlaybackSpeed.NORMAL) { it.next() }.take(4).map { it.factor }.toList()
        assertEquals(listOf(1f, 0.5f, 0.25f, 1f), seen)
    }

    @Test
    fun pitchFollowsTheSpeedSoOneShotStaysOneShot() {
        PlaybackSpeed.entries.forEach { assertEquals(it.factor, it.pitch, 0f) }
    }
}
