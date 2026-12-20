package com.fearmikey.thunderclap.core

import com.fearmikey.thunderclap.core.SetupStep.DRILL
import com.fearmikey.thunderclap.core.SetupStep.GO
import com.fearmikey.thunderclap.core.SetupStep.HEAR
import com.fearmikey.thunderclap.core.SetupStep.MODE
import com.fearmikey.thunderclap.core.SetupStep.SAFETY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupFlowTest {
    @Test fun firstRunWalksEveryStep() {
        assertEquals(listOf(HEAR, DRILL, GO), SetupFlow.start(FireMode.LIVE, setupDone = false, safetyChecklist = true).path)
        assertEquals(listOf(SAFETY, MODE, DRILL, GO), SetupFlow.start(FireMode.DRY, setupDone = false, safetyChecklist = true).path)
        assertEquals(listOf(MODE, DRILL, GO), SetupFlow.start(FireMode.DRY, setupDone = false, safetyChecklist = false).path)
    }

    @Test fun completedSetupGoesToGoButDryStillAsksSafety() {
        assertEquals(listOf(GO), SetupFlow.start(FireMode.LIVE, setupDone = true, safetyChecklist = true).path)
        assertEquals(listOf(SAFETY, GO), SetupFlow.start(FireMode.DRY, setupDone = true, safetyChecklist = true).path)
        assertEquals(listOf(GO), SetupFlow.start(FireMode.DRY, setupDone = true, safetyChecklist = false).path)
    }

    @Test fun nextAndBackWalkThePath() {
        var f = SetupFlow.start(FireMode.LIVE, false, true)
        assertTrue(f.isFirst)
        f = f.next(); assertEquals(DRILL, f.step)
        f = f.next(); assertEquals(GO, f.step)
        assertEquals(GO, f.next().step) // stays on GO
        assertEquals(DRILL, f.back()!!.step)
        assertNull(SetupFlow.start(FireMode.LIVE, false, true).back()) // leaving the setup
    }

    @Test fun editInsertsSkippedStepBeforeGo() {
        val express = SetupFlow.start(FireMode.DRY, setupDone = true, safetyChecklist = true).next()
        assertEquals(GO, express.step)
        val e = express.edit(DRILL)
        assertEquals(listOf(SAFETY, DRILL, GO), e.path)
        assertEquals(DRILL, e.step)
        assertEquals(GO, e.back()!!.step) // an edit from GO returns there
        assertEquals(GO, e.next().step)
        // A step already on the path is just selected.
        val full = SetupFlow.start(FireMode.LIVE, false, true).next().next()
        assertEquals(listOf(HEAR, DRILL, GO), full.edit(DRILL).path)
        assertEquals(1, full.edit(DRILL).index)
    }

    @Test fun restartAndChangeDrill() {
        val express = SetupFlow.start(FireMode.LIVE, true, true)
        assertEquals(listOf(HEAR, DRILL, GO), express.restart(true).path)
        assertEquals(0, express.restart(true).index)
        val c = SetupFlow.changeDrill(FireMode.DRY)
        assertEquals(listOf(DRILL, GO), c.path)
        assertNull(c.back())
    }

    @Test fun stepperShowsTheFullWalk() {
        val express = SetupFlow.start(FireMode.DRY, true, true)
        assertEquals(listOf(SAFETY, MODE, DRILL, GO), express.stepperSteps(true))
        assertEquals(listOf(MODE, DRILL, GO), express.stepperSteps(false))
    }

    @Test fun encodeRoundTrips() {
        val f = SetupFlow.start(FireMode.DRY, false, true).next().next()
        assertEquals(f, SetupFlow.decode(f.encode()))
        assertNull(SetupFlow.decode("nonsense"))
        assertNull(SetupFlow.decode("LIVE|HEAR,DRILL|0")) // must end at GO
    }
}

class QuickStartTest {
    @Test fun onlyOnceThatModesSetupIsDone() {
        assertNull(QuickStart.mode(null, true, true))
        assertNull(QuickStart.mode(FireMode.LIVE, liveSetupDone = false, drySetupDone = true))
        assertEquals(FireMode.LIVE, QuickStart.mode(FireMode.LIVE, liveSetupDone = true, drySetupDone = false))
        assertNull(QuickStart.mode(FireMode.DRY, liveSetupDone = true, drySetupDone = false))
        assertEquals(FireMode.DRY, QuickStart.mode(FireMode.DRY, liveSetupDone = false, drySetupDone = true))
    }
}

class ParSuggestTest {
    @Test fun roundsDownToFiveHundredths() {
        assertEquals(1_900L, ParSuggest.roundDown(1_940))
        assertEquals(1_950L, ParSuggest.roundDown(1_950))
        assertEquals(1_950L, ParSuggest.roundDown(1_999))
        assertEquals(0L, ParSuggest.roundDown(49))
    }

    @Test fun suggestsWhenLatestIsBestAndUnderPar() {
        val s = ParSuggest.of(listOf(2_100, 2_050, 1_980), 2_000)!!
        assertEquals(1_980L, s.bestMs)
        assertEquals(70L, s.fasterByMs)
        assertEquals(2, s.comparedToString)
        assertEquals(1_950L, s.suggestedParMs)
    }

    @Test fun mockupExample() {
        // String 3 at 1.98 is 0.12 faster than string 1 (2.10); string 2 was slower.
        val s = ParSuggest.of(listOf(2_100, 2_300, 1_980), 2_000)!!
        assertEquals(120L, s.fasterByMs)
        assertEquals(1, s.comparedToString)
    }

    @Test fun noSuggestion() {
        assertNull(ParSuggest.of(listOf(1_900), 2_000)) // one string
        assertNull(ParSuggest.of(listOf(1_900, 1_950), 2_000)) // latest not the best
        assertNull(ParSuggest.of(listOf(1_900, 1_900), 2_000)) // tie is not better
        assertNull(ParSuggest.of(listOf(2_300, 2_100), 2_000)) // best but over par
        assertNull(ParSuggest.of(listOf(2_300, 1_900), null)) // no par
        assertNull(ParSuggest.of(listOf(2_300, null), 2_000)) // latest had no shots
        assertNull(ParSuggest.of(listOf(null, 1_900), 2_000)) // nothing earlier to beat
    }

    @Test fun skipsStringsWithoutShots() {
        val s = ParSuggest.of(listOf(null, 2_200, null, 1_870), 2_000)!!
        assertEquals(2, s.comparedToString)
        assertEquals(1_850L, s.suggestedParMs)
    }

    @Test fun suggestionStaysBelowPar() {
        // 1.96 rounds to 1.95 which is below a 1.97 par.
        assertEquals(1_950L, ParSuggest.of(listOf(2_000, 1_960), 1_970)!!.suggestedParMs)
        // A par of 1.95 with a best of 1.94 gives 1.90.
        assertEquals(1_900L, ParSuggest.of(listOf(2_000, 1_940), 1_950)!!.suggestedParMs)
    }

    @Test fun withLastParReplacesTheLastPar() {
        val d = Drill("x", "X", parTimesMs = listOf(1_000, 2_000))
        assertEquals(listOf(1_000L, 1_900L), d.withLastPar(1_900).parTimesMs)
        assertEquals(listOf(900L), d.withLastPar(900).parTimesMs) // earlier par no longer below it
        assertEquals(listOf(1_500L), Drill("y", "Y").withLastPar(1_500).parTimesMs)
    }
}

class DrillInfoTest {
    @Test fun presetsMatchUntilEdited() {
        assertEquals(DrillPresets.billDrill.id, DrillInfo.preset(DrillPresets.billDrill.copy(fireMode = FireMode.DRY))?.id)
        assertEquals(DrillPresets.drawFirstShot.id, DrillInfo.preset(DrillPresets.drawFirstShot.copy(clickDetection = false, autoRepeat = false))?.id)
        assertNull(DrillInfo.preset(DrillPresets.billDrill.copy(expectedShots = 4)))
        assertNull(DrillInfo.preset(DrillPresets.billDrill.copy(name = "Bill 5 yd")))
        assertNull(DrillInfo.preset(Drill("d1", "Mine")))
    }

    @Test fun reloadTag() {
        assertTrue(DrillInfo.hasReload(DrillPresets.fast))
        assertTrue(DrillInfo.hasReload(DrillPresets.elPresidente))
        assertFalse(DrillInfo.hasReload(DrillPresets.billDrill))
        // A new par keeps F.A.S.T. a F.A.S.T. (description + RELOAD tag stay); a new shot count doesn't.
        assertTrue(DrillInfo.hasReload(DrillPresets.fast.copy(parTimesMs = listOf(4_000))))
        assertFalse(DrillInfo.hasReload(DrillPresets.fast.copy(expectedShots = 4)))
    }
}

class ClickTestTest {
    @Test fun ignoresEchoesFarBelowTheLoudestClick() {
        assertNull(ClickTest.calibrationPeak(emptyList()))
        assertEquals(-28.0, ClickTest.calibrationPeak(listOf(-28.0))!!, 0.0)
        // Two clicks and an echo tail 24 dB down: the echo doesn't count.
        assertEquals(-31.0, ClickTest.calibrationPeak(listOf(-28.0, -52.0, -31.0))!!, 0.0)
        assertEquals(7, DetectionConfig.sensitivityForPeak(ClickTest.calibrationPeak(listOf(-28.0, -52.0, -31.0))!!))
        assertEquals(10, DetectionConfig.sensitivityForPeak(-52.0)) // what the echo alone would have set
    }
}
