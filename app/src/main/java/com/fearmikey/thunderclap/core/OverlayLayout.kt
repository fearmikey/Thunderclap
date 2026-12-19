package com.fearmikey.thunderclap.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** What the burned-in overlay shows (overlay screen "Layout"). */
enum class HudLayout { TIMER, TIMER_SPLITS, FULL }

/** Where the timer panel sits; the splits panel takes the opposite side, the timeline the opposite edge. */
enum class HudCorner(val left: Boolean, val top: Boolean) {
    TOP_LEFT(true, true), TOP_RIGHT(false, true), BOTTOM_LEFT(true, false), BOTTOM_RIGHT(false, false)
}

data class OverlayStyle(
    val layout: HudLayout = HudLayout.FULL,
    val corner: HudCorner = HudCorner.TOP_LEFT,
    /** HUD scale in percent, [MIN_SIZE]..[MAX_SIZE]. */
    val sizePercent: Int = 100,
    /** Show the par marker and the "under/over par" result once the string is done. */
    val showParResult: Boolean = true,
    val keepAudio: Boolean = true,
) {
    init { require(sizePercent in MIN_SIZE..MAX_SIZE) }

    val showsSplits: Boolean get() = layout != HudLayout.TIMER
    val showsTimeline: Boolean get() = layout == HudLayout.FULL

    companion object {
        const val MIN_SIZE = 60
        const val MAX_SIZE = 150
        const val SIZE_STEP = 10
    }
}

/** Axis-aligned rectangle in frame pixels. */
data class HudBox(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

data class HudPlacement(val timer: HudBox, val splits: HudBox?, val timeline: HudBox?)

/**
 * Geometry of the video HUD, shared by the live preview and the export so both match.
 * Sizes are in "units": 1 unit = 1% of the frame width (16:9 frames; taller or narrower frames use
 * the width a 16:9 frame of the same height would have, whichever is smaller), times the HUD size.
 * The mockup's CSS (`cqw`) uses the same unit.
 */
object OverlayLayout {
    const val MARGIN_X = 3f
    const val MARGIN_Y = 4f
    const val TIMELINE_HEIGHT = 3f
    const val GAP = 1.5f

    /** One unit before scaling. */
    fun baseUnit(frameW: Int, frameH: Int): Float = min(frameW.toFloat(), frameH * 16f / 9f) / 100f

    /** One unit at the style's size. */
    fun unit(frameW: Int, frameH: Int, style: OverlayStyle): Float = baseUnit(frameW, frameH) * style.sizePercent / 100f

    /** Timeline length: the string or the par, whichever is longer, plus 5% headroom. */
    fun timelineSpanMs(string: ShotString, showPar: Boolean): Long {
        val total = string.totalMs ?: 0L
        val par = if (showPar) string.parTimesMs.lastOrNull() ?: 0L else 0L
        val longest = max(total, par)
        return if (longest <= 0) 1_000 else (longest * 1.05).toLong().coerceAtLeast(1)
    }

    /** Position (0..1) of [tMs] on a timeline of [spanMs]. */
    fun timelineFraction(tMs: Long, spanMs: Long): Float = (tMs.toFloat() / spanMs).coerceIn(0f, 1f)

    /** Height available for the splits panel (the timeline takes the opposite edge in Full HUD). */
    fun splitsMaxHeight(frameW: Int, frameH: Int, style: OverlayStyle): Float {
        val base = baseUnit(frameW, frameH)
        val u = unit(frameW, frameH, style)
        var avail = frameH - 2 * MARGIN_Y * base
        if (style.showsTimeline) avail -= TIMELINE_HEIGHT * u + GAP * base
        return max(0f, avail)
    }

    /** How many split rows fit in [maxHeight] given each row's height and the panel's padding. */
    fun maxSplitRows(maxHeight: Float, rowHeight: Float, padding: Float): Int =
        if (rowHeight <= 0) 0 else max(1, floor((maxHeight - 2 * padding) / rowHeight).toInt())

    /** Indices of the splits to list: the most recent [maxRows] of the [fired] ones. */
    fun visibleSplits(fired: Int, maxRows: Int): IntRange {
        if (fired <= 0 || maxRows <= 0) return IntRange.EMPTY
        return max(0, fired - maxRows) until fired
    }

    /** Places the panels whose sizes the renderer measured. */
    fun place(
        frameW: Int,
        frameH: Int,
        style: OverlayStyle,
        timerW: Float,
        timerH: Float,
        splitsW: Float = 0f,
        splitsH: Float = 0f,
    ): HudPlacement {
        val base = baseUnit(frameW, frameH)
        val u = unit(frameW, frameH, style)
        val mx = MARGIN_X * base
        val my = MARGIN_Y * base
        val c = style.corner
        val timerX = if (c.left) mx else frameW - mx - timerW
        val timerY = if (c.top) my else frameH - my - timerH
        val timer = HudBox(timerX, timerY, timerW, timerH)
        val splits = if (style.showsSplits && splitsW > 0 && splitsH > 0) {
            val x = if (c.left) frameW - mx - splitsW else mx
            val y = if (c.top) my else frameH - my - splitsH
            HudBox(x, y, splitsW, splitsH)
        } else null
        val timeline = if (style.showsTimeline) {
            val h = TIMELINE_HEIGHT * u
            val y = if (c.top) frameH - my - h else my
            HudBox(mx, y, frameW - 2 * mx, h)
        } else null
        return HudPlacement(timer, splits, timeline)
    }
}
