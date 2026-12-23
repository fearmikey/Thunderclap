package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.BeepAlign
import com.fearmikey.thunderclap.core.Synth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BeepPitchTest {
    @Test fun defaultIs2332() {
        assertEquals(2_332, AppSettings().beep.pitchHz)
        assertEquals(2_332, BeepSettings.pitchFromStored(null, false))
    }

    @Test fun oldDefaultMovesAlongButChoicesStay() {
        assertEquals(2_332, BeepSettings.pitchFromStored(2_800, false))
        assertEquals(2_800, BeepSettings.pitchFromStored(2_800, true))
        assertEquals(1_500, BeepSettings.pitchFromStored(1_500, false))
        assertEquals(4_000, BeepSettings.pitchFromStored(9_999, true))
    }

    @Test fun sliderStopsAtTheDefault() {
        assertEquals(2_332, BeepSettings.snapPitch(2_332.0))
        assertEquals(2_332, BeepSettings.snapPitch(2_350.0))
        assertEquals(2_300, BeepSettings.snapPitch(2_300.0))
        assertEquals(2_400, BeepSettings.snapPitch(2_390.0))
        assertEquals(800, BeepSettings.snapPitch(800.0))
        assertEquals(4_000, BeepSettings.snapPitch(4_000.0))
    }

    @Test fun timerFindsItsOwnBeepAtTheDefaultPitch() {
        val sr = 48_000
        val buf = FloatArray(sr * 4)
        Synth.addBeep(buf, sr, 2_137, 2_332.0, 300, vol = 0.3)
        val found = BeepAlign.find(buf, 0, sr, 2_332.0, 300, 2L * sr)!!
        assertTrue("found at $found", abs(found - 2_137L * sr / 1000) <= sr / 100)
    }
}
