package com.fearmikey.thunderclap.core

import com.fearmikey.thunderclap.data.Session
import com.fearmikey.thunderclap.data.SessionCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A string or rep that hears nothing: hint, automatic end, no auto-repeat. */
class NoShotTest {
    private val bill = DrillPresets.billDrill // par 2.00, 6 shots
    private val cfg = TimerConfig()

    private fun started(d: Drill): TimerState {
        var s = TimerState()
        s = TimerMachine.reduce(s, TimerEvent.Start(0, 0), d).first
        return TimerMachine.reduce(s, TimerEvent.BeepPlayed(0), d).first
    }

    @Test fun hintAfterFiveSecondsWithoutAShot() {
        val s = started(bill)
        assertFalse(s.showNoShotHint(4_999, bill))
        assertTrue(s.showNoShotHint(5_000, bill))
        // One shot heard: no hint.
        val shot = TimerMachine.reduce(s, TimerEvent.Shot(900), bill).first
        assertFalse(shot.showNoShotHint(9_000, bill))
        // Par-only dry fire never listens, so never hints.
        val parOnly = DrillPresets.drawFirstShot.copy(clickDetection = false)
        assertFalse(started(parOnly).showNoShotHint(9_000, parOnly))
    }

    @Test fun liveStringWithNothingHeardEndsByItself() {
        assertEquals(15_000L, cfg.noShotEndAt(bill))
        var s = started(bill)
        s = TimerMachine.reduce(s, TimerEvent.Tick(2_100), bill).first // par beep
        val (still, _) = TimerMachine.reduce(s, TimerEvent.Tick(14_999), bill)
        assertEquals(Phase.RUNNING, still.phase)
        val (done, fx) = TimerMachine.reduce(still, TimerEvent.Tick(15_000), bill)
        assertEquals(Phase.DONE, done.phase)
        assertTrue(done.heardNothing)
        assertEquals(listOf<TimerEffect>(TimerEffect.StringFinished), fx)
    }

    @Test fun longParWaitsForTheParBeepPlusSilence() {
        val elPres = DrillPresets.elPresidente // par 10 s
        assertEquals(15_000L, cfg.noShotEndAt(elPres))
        val long = Drill("x", "Long", parTimesMs = listOf(20_000))
        assertEquals(23_000L, cfg.noShotEndAt(long))
        assertNull(cfg.noShotEndAt(DrillPresets.drawFirstShot.copy(clickDetection = false)))
        assertNull(TimerConfig(noShotEndMs = 0).noShotEndAt(bill))
    }

    @Test fun autoRepsStopInsteadOfRestingWhenNothingIsHeard() {
        val d = DrillPresets.drawFirstShot // click mode, auto-repeat, par 1.20
        var s = started(d)
        s = TimerMachine.reduce(s, TimerEvent.Tick(1_300), d).first
        val (done, _) = TimerMachine.reduce(s, TimerEvent.Tick(15_000), d)
        assertEquals(Phase.DONE, done.phase)
        assertNull(done.nextStartAtMs)
        assertTrue(done.heardNothing)
        // With a click the rep rests and repeats as before.
        val (rest, _) = TimerMachine.reduce(started(d), TimerEvent.Shot(900), d)
        assertEquals(Phase.REST, rest.phase)
        assertFalse(rest.heardNothing)
    }

    @Test fun aShotKeepsTheSilenceRuleNotTheNoShotRule() {
        var s = started(bill)
        s = TimerMachine.reduce(s, TimerEvent.Shot(1_000), bill).first
        s = TimerMachine.reduce(s, TimerEvent.Tick(2_100), bill).first
        val (done, _) = TimerMachine.reduce(s, TimerEvent.Tick(5_100), bill)
        assertEquals(Phase.DONE, done.phase)
        assertFalse(done.heardNothing)
    }
}

class DrillEditTest {
    @Test fun builtInsAreKnownAndResettable() {
        val fast = DrillPresets.fast.copy(fireMode = FireMode.DRY)
        assertTrue(DrillInfo.isBuiltIn(fast))
        assertFalse(DrillInfo.isModified(fast)) // the fire mode comes from the home screen
        val edited = fast.withLastPar(4_500)
        assertTrue(DrillInfo.isModified(edited))
        assertEquals(DrillPresets.fast.id, DrillInfo.preset(edited)?.id) // description stays
        val reset = DrillInfo.resetToDefault(edited)
        assertEquals(DrillPresets.fast.parTimesMs, reset.parTimesMs)
        assertEquals(FireMode.DRY, reset.fireMode)
        val mine = Drill("d1", "Doubles 2x2", parTimesMs = listOf(2_500))
        assertFalse(DrillInfo.isBuiltIn(mine))
        assertFalse(DrillInfo.isModified(mine))
        assertEquals(mine, DrillInfo.resetToDefault(mine))
    }

    @Test fun firstOwnDrillIsMyDrillOne() {
        val pattern = { n: Int -> "My drill $n" }
        assertEquals("My drill 1", DrillInfo.newDrillName(DrillPresets.all, pattern))
        val withOne = DrillPresets.all + Drill("d1", "Doubles")
        assertEquals("My drill 2", DrillInfo.newDrillName(withOne, pattern))
        // A name already taken is skipped.
        val taken = DrillPresets.all + Drill("d1", "My drill 2")
        assertEquals("My drill 3", DrillInfo.newDrillName(taken, pattern))
    }

    @Test fun quickParReplacesOrRemovesTheLastPar() {
        val bill = DrillPresets.billDrill
        assertEquals(listOf(2_500L), bill.withQuickPar(2_500).parTimesMs)
        assertEquals(emptyList<Long>(), bill.withQuickPar(null).parTimesMs)
        val two = Drill("x", "x", parTimesMs = listOf(1_500, 3_000))
        assertEquals(listOf(1_500L, 2_000L), two.withQuickPar(2_000).parTimesMs)
        assertEquals(listOf(1_000L), two.withQuickPar(1_000).parTimesMs)
        assertEquals(listOf(1_500L), two.withQuickPar(null).parTimesMs)
        assertEquals(emptyList<Long>(), Drill("y", "y").withQuickPar(null).parTimesMs)
    }

    @Test fun parInput() {
        assertEquals(2_500L, ParInput.parse("2.5"))
        assertEquals(2_500L, ParInput.parse(" 2,50 "))
        assertEquals(4_000L, ParInput.parse("4"))
        assertEquals(100L, ParInput.parse("0.10"))
        assertNull(ParInput.parse("0.05"))
        assertNull(ParInput.parse("301"))
        assertNull(ParInput.parse(""))
        assertNull(ParInput.parse("abc"))
    }

    @Test fun volumeCheck() {
        assertEquals(VolumeCheck.Level.MUTED, VolumeCheck.level(0f))
        assertEquals(VolumeCheck.Level.LOW, VolumeCheck.level(0.2f))
        assertEquals(VolumeCheck.Level.OK, VolumeCheck.level(0.3f))
        assertEquals(VolumeCheck.Level.OK, VolumeCheck.level(1f))
    }

    @Test fun csvFileNameHasTheDate() {
        val utc = ZoneId.of("UTC")
        // 2026-12-20 09:31 UTC
        val s = Session("s1797745197408", "preset-draw", "Draw to first shot", 1_797_759_060_000, FireMode.DRY, DetectionPreset.DRY_FIRE)
        assertEquals("thunderclap-draw-to-first-shot-2026-12-20-0931.csv", SessionCsv.fileName(s, utc))
        assertEquals("thunderclap-session-2026-12-20-0931.csv", SessionCsv.fileName(s.copy(drillName = "★"), utc))
    }
}
