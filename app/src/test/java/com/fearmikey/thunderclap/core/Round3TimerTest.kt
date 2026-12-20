package com.fearmikey.thunderclap.core

import com.fearmikey.thunderclap.core.SetupStep.DRILL
import com.fearmikey.thunderclap.core.SetupStep.GO
import com.fearmikey.thunderclap.core.SetupStep.HEAR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Round-3 timer fixes: Calibrate from GO, mic denial, par-only without a par, rep numbering, par text. */
class CalibrateFromGoTest {
    @Test fun calibrateFromExpressGoReturnsToGo() {
        val go = SetupFlow.start(FireMode.LIVE, setupDone = true, safetyChecklist = true)
        assertEquals(GO, go.step)
        val cal = go.edit(HEAR)
        assertEquals(HEAR, cal.step)
        assertFalse(cal.isFirst) // Back must not leave the setup
        assertEquals(GO, cal.back()!!.step)
        assertEquals(listOf(GO), cal.back()!!.path) // the inserted step is taken out again
        assertEquals(GO, cal.next().step) // "Do this later" / Next
        // Once back on GO, Back leaves the setup as before.
        assertEquals(null, cal.back()!!.back())
    }

    @Test fun calibrateOnFirstWalkReturnsToGoNotDrill() {
        val go = SetupFlow.start(FireMode.LIVE, setupDone = false, safetyChecklist = true).next().next()
        val cal = go.edit(HEAR)
        assertEquals(0, cal.index)
        assertEquals(GO, cal.next().step)
        assertEquals(GO, cal.back()!!.step)
        assertEquals(DRILL, cal.next().back()!!.step) // normal walking again afterwards
    }

    @Test fun editStateSurvivesEncoding() {
        val cal = SetupFlow.start(FireMode.LIVE, true, true).edit(HEAR)
        assertEquals(cal, SetupFlow.decode(cal.encode()))
        val plain = SetupFlow.start(FireMode.LIVE, false, true)
        assertEquals(plain, SetupFlow.decode(plain.encode()))
        assertEquals(plain, SetupFlow.decode("LIVE|HEAR,DRILL,GO|0")) // saved by an older build
    }
}

class MicAccessTest {
    @Test fun firstDenialOrDismissExplainsAndOffersRetry() {
        assertEquals(MicAccess.Outcome.DENIED, MicAccess.afterRequest(false, shouldShowRationale = true, deniedBefore = false))
        // Dismissed prompt on the first try: no rationale yet, but not blocked either.
        assertEquals(MicAccess.Outcome.DENIED, MicAccess.afterRequest(false, shouldShowRationale = false, deniedBefore = false))
    }

    @Test fun secondDenialIsBlockedAndPointsToSettings() {
        assertEquals(MicAccess.Outcome.BLOCKED, MicAccess.afterRequest(false, shouldShowRationale = false, deniedBefore = true))
        assertEquals(MicAccess.Outcome.DENIED, MicAccess.afterRequest(false, shouldShowRationale = true, deniedBefore = true))
        assertEquals(MicAccess.Outcome.GRANTED, MicAccess.afterRequest(true, shouldShowRationale = false, deniedBefore = true))
    }

    @Test fun blockedBeforeAsking() {
        assertTrue(MicAccess.blocked(granted = false, shouldShowRationale = false, deniedBefore = true))
        assertFalse(MicAccess.blocked(granted = false, shouldShowRationale = true, deniedBefore = true))
        assertFalse(MicAccess.blocked(granted = false, shouldShowRationale = false, deniedBefore = false)) // never asked
        assertFalse(MicAccess.blocked(granted = true, shouldShowRationale = false, deniedBefore = true))
    }
}

class ParOnlyNoParTest {
    private val parOnly = DrillPresets.drawFirstShot.copy(clickDetection = false, parTimesMs = emptyList(), autoRepeat = true, restMs = 4_000)

    @Test fun needsParOnlyForParOnlyDryFireWithoutPar() {
        assertTrue(parOnly.needsPar)
        assertFalse(parOnly.copy(parTimesMs = listOf(1_200)).needsPar)
        assertFalse(parOnly.copy(clickDetection = true).needsPar) // a click ends the rep
        assertFalse(parOnly.copy(fireMode = FireMode.LIVE).needsPar) // live always listens
        // The quick editor's "No par" would create it from a single par.
        assertTrue(parOnly.copy(parTimesMs = listOf(1_200)).withQuickPar(null).needsPar)
        assertFalse(parOnly.copy(parTimesMs = listOf(800, 1_200)).withQuickPar(null).needsPar)
    }

    @Test fun repWithoutParStillEndsAndAutoRepeats() {
        var s = TimerMachine.reduce(TimerState(), TimerEvent.Start(0, 0), parOnly).first
        s = TimerMachine.reduce(s, TimerEvent.BeepPlayed(0), parOnly).first
        val (still, _) = TimerMachine.reduce(s, TimerEvent.Tick(14_999), parOnly)
        assertEquals(Phase.RUNNING, still.phase)
        val (done, fx) = TimerMachine.reduce(still, TimerEvent.Tick(15_000), parOnly)
        assertEquals(Phase.REST, done.phase) // auto reps keep cycling
        assertEquals(19_000L, done.nextStartAtMs)
        assertTrue(TimerEffect.StringFinished in fx) // so the rep reaches history
    }

    @Test fun parOnlyWithParStillEndsAtTheParBeep() {
        val d = parOnly.copy(parTimesMs = listOf(1_200))
        var s = TimerMachine.reduce(TimerState(), TimerEvent.Start(0, 0), d).first
        s = TimerMachine.reduce(s, TimerEvent.BeepPlayed(0), d).first
        s = TimerMachine.reduce(s, TimerEvent.Tick(1_200), d).first
        assertEquals(Phase.RUNNING, s.phase)
        assertEquals(Phase.REST, TimerMachine.reduce(s, TimerEvent.Tick(1_700), d).first.phase)
    }
}

class RepNumberTest {
    @Test fun stoppingBeforeTheBeepGivesTheNumberBack() {
        val d = DrillPresets.drawFirstShot
        val start = TimerMachine.reduce(TimerState(stringNumber = 2), TimerEvent.Start(0, 3_000), d).first
        assertEquals(3, start.stringNumber)
        val stopped = TimerMachine.reduce(start, TimerEvent.Stop(1_000), d).first
        assertEquals(Phase.IDLE, stopped.phase)
        assertEquals(2, stopped.stringNumber)
        // A rest that is stopped keeps the finished rep's number.
        val rest = TimerState(phase = Phase.REST, nextStartAtMs = 9_000, stringNumber = 2)
        assertEquals(2, TimerMachine.reduce(rest, TimerEvent.Stop(1_000), d).first.stringNumber)
    }
}

class ParTextTest {
    @Test fun allParsAreShown() {
        assertEquals("4.00", ParText.of(listOf(4_000)))
        assertEquals("3.00 / 4.00", ParText.of(listOf(3_000, 4_000)))
        assertEquals("", ParText.of(emptyList()))
    }
}
