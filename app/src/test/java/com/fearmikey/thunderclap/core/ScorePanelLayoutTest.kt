package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placement of the hit factor panel (HudRenderer measures the panels in units; sizes here mirror it). */
class ScorePanelLayoutTest {
    private fun overlaps(a: HudBox, b: HudBox) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    private data class Case(val w: Int, val h: Int, val style: OverlayStyle, val pill: Boolean)

    /** Places all panels the way HudRenderer sizes them at the end of an 11-shot string. */
    private fun place(c: Case, shots: Int = 11): HudPlacement {
        val u = OverlayLayout.unit(c.w, c.h, c.style)
        val timerW = 30f * u
        val timerH = (if (c.pill) 18.6f else 15.2f) * u
        val rowH = 3.7f * u
        val pad = 0.9f * u
        val rows = OverlayLayout.visibleSplits(shots, OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(c.w, c.h, c.style), rowH, pad)).count()
        val splitsW = if (c.style.showsSplits) 15f * u else 0f
        val splitsH = if (c.style.showsSplits) rows * rowH + 2 * pad else 0f
        // "HF 13.5266" / "28 pts · 2.07 s · Minor" / "A 5 · C 1 · D 0 · M 0 · NS 1 · P 1"
        val scoreW = 34f * u
        val scoreH = 13.1f * u
        return OverlayLayout.place(c.w, c.h, c.style, timerW, timerH, splitsW, splitsH, scoreW, scoreH)
    }

    private val frames = listOf(720 to 1280, 480 to 640, 1280 to 720, 1920 to 1080, 640 to 360, 1080 to 1920)

    private fun allCases() = frames.flatMap { (w, h) ->
        HudCorner.entries.flatMap { corner ->
            HudLayout.entries.flatMap { layout ->
                listOf(60, 100, 150).flatMap { size ->
                    listOf(false, true).map { pill -> Case(w, h, OverlayStyle(layout = layout, corner = corner, sizePercent = size), pill) }
                }
            }
        }
    }

    @Test fun fitsEveryFrameCornerAndSizeWithoutOverlap() {
        for (c in allCases()) {
            val p = place(c)
            val s = assertNotNullMsg(p.score, "$c")
            val base = OverlayLayout.baseUnit(c.w, c.h)
            val eps = 0.01f
            assertTrue("inside frame margins $c $s", s.left >= OverlayLayout.MARGIN_X * base - eps && s.right <= c.w - OverlayLayout.MARGIN_X * base + eps)
            assertTrue("inside frame margins $c $s", s.top >= OverlayLayout.MARGIN_Y * base - eps && s.bottom <= c.h - OverlayLayout.MARGIN_Y * base + eps)
            assertFalse("timer overlap $c", overlaps(s, p.timer))
            p.splits?.let { assertFalse("splits overlap $c $s $it", overlaps(s, it)) }
            p.timeline?.let { assertFalse("timeline overlap $c $s $it", overlaps(s, it)) }
            assertTrue("readable $c ${p.scoreScale}", p.scoreScale >= OverlayLayout.MIN_SCORE_SCALE)
        }
    }

    @Test fun sitsInTheTimerColumn() {
        for (corner in HudCorner.entries) {
            for ((w, h) in listOf(720 to 1280, 1280 to 720)) {
                val p = place(Case(w, h, OverlayStyle(corner = corner), pill = false))
                val s = p.score!!
                if (corner.left) assertEquals(p.timer.left, s.left, 0.01f) else assertEquals(p.timer.right, s.right, 0.01f)
                if (corner.top) assertTrue("below the timer", s.top > p.timer.bottom) else assertTrue("above the timer", s.bottom < p.timer.top)
            }
        }
    }

    @Test fun fullSizeInPortraitAndAtNormalSizeInLandscape() {
        assertEquals(1f, place(Case(720, 1280, OverlayStyle(), pill = true)).scoreScale, 0f)
        assertEquals(1f, place(Case(480, 640, OverlayStyle(sizePercent = 150), pill = true)).scoreScale, 0f)
        assertEquals(1f, place(Case(1280, 720, OverlayStyle(), pill = false)).scoreScale, 0f)
        // Landscape at 150% with a par pill: shrinks to stay clear of the timeline.
        val big = place(Case(1280, 720, OverlayStyle(sizePercent = 150), pill = true))
        assertTrue(big.scoreScale < 1f)
    }

    @Test fun hiddenWhenOffOrNotMeasured() {
        val c = Case(1280, 720, OverlayStyle(showScore = false), pill = false)
        assertNull(place(c).score)
        assertNull(OverlayLayout.place(1280, 720, OverlayStyle(), 200f, 150f).score)
    }

    @Test fun leftOutWhenItCannotBeReadable() {
        // A panel far taller than the frame would shrink below the minimum scale.
        val p = OverlayLayout.place(1280, 720, OverlayStyle(), 300f, 300f, scoreW = 300f, scoreH = 5_000f)
        assertNull(p.score)
    }

    private fun <T> assertNotNullMsg(v: T?, msg: String): T {
        assertNotNull(msg, v)
        return v!!
    }
}

class OfficialTimeSnapTest {
    private val m = VideoMarkers(beepMs = 1_000, shotsMs = listOf(900, 2_000, 2_500, 3_100, 4_000))

    @Test fun snapsToTheNearestShotAndDropsLaterOnes() {
        // Beep-relative shots: 1000, 1500, 2100, 3000 (the 900 marker is before the beep and stays).
        val s = m.snappedToOfficial(2_150)!!
        assertEquals(listOf(900L, 2_000L, 2_500L, 3_100L), s.shotsMs)
        assertEquals(2_100L, s.toShotString().totalMs)
    }

    @Test fun lastShotMatchKeepsEverything() {
        assertEquals(m, m.snappedToOfficial(2_990))
    }

    @Test fun noShotCloseEnough() {
        assertNull(m.snappedToOfficial(2_400))
        assertNull(VideoMarkers().snappedToOfficial(1_000))
    }

    @Test fun scorecardUsesTheOfficialTime() {
        val string = m.toShotString()
        val card = Scorecard(Hits(a = 5, c = 1), PowerFactor.MINOR, officialTimeMs = 2_070)
        assertEquals(28, card.points)
        assertEquals("13.5266", HitFactor.format(card.hitFactor(string)!!))
        assertEquals(3_000L, card.copy(officialTimeMs = null).timeMs(string))
    }
}
