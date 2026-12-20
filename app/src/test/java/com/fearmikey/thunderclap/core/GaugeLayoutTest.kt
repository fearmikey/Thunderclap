package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gauge and score placement with panel sizes like the renderer measures (in panel units). */
class GaugeLayoutTest {
    private val frames = listOf(1280 to 720, 720 to 1280, 1920 to 1080, 1080 to 1920)

    private fun overlaps(a: HudBox, b: HudBox) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    private fun inside(b: HudBox, w: Int, h: Int) = b.left >= -0.01f && b.top >= -0.01f && b.right <= w + 0.01f && b.bottom <= h + 0.01f

    /** Places like the renderer: timer 26 x 18, split rows 4.1 + padding, score 34 x 13 panel units. */
    private fun placeAll(w: Int, h: Int, style: OverlayStyle, fired: Int, finished: Boolean): HudPlacement {
        val pu = OverlayLayout.panelUnit(w, h, style)
        val (gw, gh) = OverlayLayout.gaugeSize(w, h, style)
        val rowH = 4.1f * pu
        val pad = 0.9f * pu
        val room = OverlayLayout.gaugeRoom(w, h, style, gh, 3 * rowH + 2 * pad)
        val maxRows = OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(w, h, style, room), rowH, pad)
        val rows = OverlayLayout.visibleSplits(fired, maxRows).count()
        val splitsH = if (style.showsSplits && rows > 0) rows * rowH + 2 * pad else 0f
        return OverlayLayout.place(
            w, h, style, 26f * pu, 18f * pu, if (splitsH > 0) 15f * pu else 0f, splitsH,
            if (finished) 34f * pu else 0f, if (finished) 13f * pu else 0f, gw, gh, room,
        )
    }

    @Test fun nothingOverlapsOrLeavesTheFrame() {
        for ((w, h) in frames) for (layout in HudLayout.entries) for (corner in HudCorner.entries) for (size in listOf(60, 100, 150))
            for (finished in listOf(false, true)) {
                val style = OverlayStyle(layout = layout, corner = corner, sizePercent = size)
                val p = placeAll(w, h, style, 16, finished)
                val boxes = p.boxes
                val name = "${w}x$h $layout $corner $size finished=$finished"
                boxes.forEach { assertTrue("$name off frame: $it", inside(it, w, h)) }
                for (i in boxes.indices) for (j in i + 1 until boxes.size) assertFalse("$name: $i/$j overlap", overlaps(boxes[i], boxes[j]))
                assertNotNull("$name: gauge left out", p.gauge)
                if (finished) assertNotNull("$name: score left out", p.score)
            }
    }

    @Test fun gaugeKeepsItsSizeWhileTheSplitsGrow() {
        for ((w, h) in frames) for (layout in HudLayout.entries) {
            val style = OverlayStyle(layout = layout, corner = HudCorner.TOP_LEFT)
            val sizes = (0..16).map { placeAll(w, h, style, it, false).gauge }
            assertTrue(sizes.all { it == sizes.first() })
        }
    }

    @Test fun gaugeSitsInACornerTheTimerAndSplitsDontUse() {
        val style = OverlayStyle(layout = HudLayout.FULL, corner = HudCorner.TOP_LEFT)
        val p = placeAll(1280, 720, style, 5, false)
        val g = p.gauge!!
        // Diagonal to the timer: right side, just above the timeline.
        assertTrue(g.left > 640 && g.bottom <= p.timeline!!.top)
        val timerOnly = placeAll(720, 1280, style.copy(layout = HudLayout.TIMER), 5, false)
        // Timer only: the other corner on the timer's edge.
        assertTrue(timerOnly.gauge!!.left > 360 && timerOnly.gauge!!.top < 200)
    }

    @Test fun landscapeSplitsKeepAtLeastThreeRowsNextToTheGauge() {
        for (size in listOf(60, 100, 150)) {
            val style = OverlayStyle(layout = HudLayout.FULL, corner = HudCorner.TOP_LEFT, sizePercent = size)
            val pu = OverlayLayout.panelUnit(1280, 720, style)
            val rowH = 4.1f * pu
            val pad = 0.9f * pu
            val (_, gh) = OverlayLayout.gaugeSize(1280, 720, style)
            val room = OverlayLayout.gaugeRoom(1280, 720, style, gh, 3 * rowH + 2 * pad)
            assertTrue(OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(1280, 720, style, room), rowH, pad) >= 3)
        }
    }

    @Test fun noGaugeLeavesTheLayoutAsBefore() {
        val style = OverlayStyle(layout = HudLayout.FULL)
        val a = OverlayLayout.place(1280, 720, style, 300f, 200f, 180f, 300f)
        assertNull(a.gauge)
        assertEquals(OverlayLayout.splitsMaxHeight(1280, 720, style), OverlayLayout.splitsMaxHeight(1280, 720, style, 0f), 0f)
    }
}
