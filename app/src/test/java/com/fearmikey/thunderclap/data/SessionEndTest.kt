package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.BackDialog
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.EndFlow
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.SessionEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back -> Stop while the string ends by itself. */
class BackDialogTest {
    @Test fun stopStillCountsWhenTheStringEndsBehindTheDialog() {
        var d = BackDialog.onBack(active = true)
        assertEquals(BackDialog.RUNNING, d)
        d = d.onActive(false) // sixth shot heard while the finger is on its way to Stop
        assertTrue("the dialog must stay up so the tap on Stop still leaves the timer", d.open)
        assertEquals(BackDialog.ENDED, d)
    }

    @Test fun nothingRunningLeavesAtOnceAndAClosedDialogStaysClosed() {
        assertFalse(BackDialog.onBack(active = false).open)
        assertFalse(BackDialog.CLOSED.onActive(true).open)
        assertFalse(BackDialog.CLOSED.onActive(false).open)
        assertEquals(BackDialog.RUNNING, BackDialog.RUNNING.onActive(true))
    }
}

class EndFlowTest {
    @Test fun dryFireIsOverComesBeforeTheSummary() {
        val ended = SessionEnd.Ended("s1")
        assertEquals(EndFlow.Step.Wait, EndFlow.step(confirmOpen = true, end = ended))
        assertEquals(EndFlow.Step.Summary("s1"), EndFlow.step(confirmOpen = false, end = ended))
    }

    @Test fun waitsForTheLastRepToBeSaved() {
        assertEquals(EndFlow.Step.Wait, EndFlow.step(false, SessionEnd.Stopping))
    }

    @Test fun nothingRecordedOrRestartedGoesHome() {
        assertEquals(EndFlow.Step.Home, EndFlow.step(false, SessionEnd.Ended(null)))
        assertEquals(EndFlow.Step.Home, EndFlow.step(false, SessionEnd.Idle))
        assertEquals(EndFlow.Step.Wait, EndFlow.step(true, SessionEnd.Idle))
    }
}

class SessionSummaryTest {
    private fun rec(vararg shots: Long, par: Long? = 2_000, at: Long = 0) = StringRecord(at, shots.toList(), listOfNotNull(par))
    private fun session(vararg r: StringRecord, mode: FireMode = FireMode.LIVE) =
        Session("s1", "preset-bill", "Bill Drill", 0, mode, DetectionPreset.OUTDOOR, r.toList())

    @Test fun nothingRecordedHasNoSummary() = assertNull(SessionSummary.of(session()))

    @Test fun liveStrings() {
        val s = session(rec(1_000, 1_250, 1_450, 2_100), rec(1_200, 1_380, 1_900), rec())
        val sum = SessionSummary.of(s)!!
        assertEquals(3, sum.count)
        assertEquals(2, sum.timed)
        assertEquals(1_900L, sum.bestMs)
        assertEquals(2, sum.bestNumber)
        assertEquals(2_000L, sum.avgMs)
        assertEquals(1_100L, sum.firstShotAvgMs)
        assertEquals(180L, sum.bestSplitMs)
        assertEquals(2_000L, sum.parMs)
        assertEquals(2, sum.withPar) // the empty string made no par and missed none
        assertEquals(1, sum.underPar)
        assertEquals(s.bestTotalMs, sum.bestMs)
        assertEquals(s.avgTotalMs, sum.avgMs)
    }

    @Test fun parBeepsOnlyRepsHaveACountAndAParButNoTimes() {
        val sum = SessionSummary.of(session(rec(par = 1_200), rec(par = 1_200), mode = FireMode.DRY))!!
        assertEquals(2, sum.count)
        assertEquals(0, sum.timed)
        assertEquals(1_200L, sum.parMs)
        assertEquals(0, sum.withPar)
        assertNull(sum.bestMs); assertNull(sum.bestNumber); assertNull(sum.avgMs)
        assertNull(sum.firstShotAvgMs); assertNull(sum.bestSplitMs)
    }

    @Test fun aChangedParIsNotShownAsOnePar() {
        val sum = SessionSummary.of(session(rec(1_900), rec(1_850, par = 1_800), rec(1_700, par = null)))!!
        assertNull(sum.parMs)
        assertEquals(2, sum.withPar)
        assertEquals(1, sum.underPar)
    }
}

class SessionRulesTest {
    private val bill = DrillPresets.billDrill
    private val hour = 3_600_000L
    private val last = Session(
        "s1", bill.id, bill.name, 0, FireMode.LIVE, DetectionPreset.OUTDOOR,
        listOf(StringRecord(2 * hour, listOf(1_900))),
    )

    @Test fun sameDrillAfterAShortBreakContinues() {
        assertTrue(SessionRules.continues(last, bill, 2 * hour + 60_000))
        assertTrue(SessionRules.continues(last, bill, 8 * hour))
    }

    @Test fun nextWeekIsANewSession() {
        assertFalse(SessionRules.continues(last, bill, 8 * hour + 1))
        assertFalse(SessionRules.continues(last, bill, 7 * 24 * hour))
    }

    @Test fun otherDrillOrModeOrNoSession() {
        assertFalse(SessionRules.continues(last, DrillPresets.fast, 2 * hour))
        assertFalse(SessionRules.continues(last, bill.copy(fireMode = FireMode.DRY), 2 * hour))
        assertFalse(SessionRules.continues(null, bill, 0))
    }
}
