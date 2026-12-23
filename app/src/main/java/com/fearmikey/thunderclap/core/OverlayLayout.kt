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
    /** Show the hit factor panel once the string is done (only when hits were entered). */
    val showScore: Boolean = true,
    /** The small "THUNDERCLAP" label at the top of the timer panel. */
    val showBrand: Boolean = true,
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

/**
 * Panel boxes in frame pixels. [score] is the hit factor panel (null when not shown or when it can't
 * fit); its content is drawn at [scoreScale] times the size it was measured at.
 */
data class HudPlacement(
    val timer: HudBox,
    val splits: HudBox?,
    val timeline: HudBox?,
    val score: HudBox? = null,
    val scoreScale: Float = 1f,
    /** The hit factor gauge (null when off or when it can't fit); drawn at [gaugeScale]. */
    val gauge: HudBox? = null,
    val gaugeScale: Float = 1f,
) {
    /** Every placed box (for overlap checks). */
    val boxes: List<HudBox> get() = listOfNotNull(timer, splits, timeline, score, gauge)
}

/**
 * Geometry of the video HUD, shared by the live preview and the export so both match.
 * Sizes are in "units": 1 unit = 1% of the frame width (16:9 frames; taller or narrower frames use
 * the width a 16:9 frame of the same height would have, whichever is smaller), times the HUD size.
 * The mockup's CSS (`cqw`) uses the same unit. Panel contents (text and the padding around it) use
 * [panelUnit], [TEXT_SCALE] times larger, so every text reads bigger than the mockup at the same size.
 */
object OverlayLayout {
    const val MARGIN_X = 3f
    const val MARGIN_Y = 4f
    const val TIMELINE_HEIGHT = 3f
    const val GAP = 1.5f

    /** Panel text (and its padding) relative to the mockup sizes: the owner asked for bigger text. */
    const val TEXT_SCALE = 1.22f

    /** Hit factor gauge panel size in panel units ([panelUnit]). */
    const val GAUGE_W = 15f
    const val GAUGE_H = 13.6f

    /** Smallest scale the gauge is drawn at; below this it is left out. */
    const val MIN_GAUGE_SCALE = 0.6f

    /** One unit before scaling. */
    fun baseUnit(frameW: Int, frameH: Int): Float = min(frameW.toFloat(), frameH * 16f / 9f) / 100f

    /** One unit at the style's size. */
    fun unit(frameW: Int, frameH: Int, style: OverlayStyle): Float = baseUnit(frameW, frameH) * style.sizePercent / 100f

    /** Unit for panel contents: [unit] times [TEXT_SCALE]. */
    fun panelUnit(frameW: Int, frameH: Int, style: OverlayStyle): Float = unit(frameW, frameH, style) * TEXT_SCALE

    /** Timeline length: the string or the par, whichever is longer, plus 5% headroom. */
    fun timelineSpanMs(string: ShotString, showPar: Boolean): Long {
        val total = string.totalMs ?: 0L
        val par = if (showPar) string.parTimesMs.lastOrNull() ?: 0L else 0L
        val longest = max(total, par)
        return if (longest <= 0) 1_000 else (longest * 1.05).toLong().coerceAtLeast(1)
    }

    /** Position (0..1) of [tMs] on a timeline of [spanMs]. */
    fun timelineFraction(tMs: Long, spanMs: Long): Float = (tMs.toFloat() / spanMs).coerceIn(0f, 1f)

    /**
     * Height available for the splits panel (the timeline takes the opposite edge in Full HUD, and the
     * hit factor gauge, [gaugeH] tall, the opposite corner on the splits' side).
     */
    fun splitsMaxHeight(frameW: Int, frameH: Int, style: OverlayStyle, gaugeH: Float = 0f): Float {
        val base = baseUnit(frameW, frameH)
        val u = unit(frameW, frameH, style)
        var avail = frameH - 2 * MARGIN_Y * base
        if (style.showsTimeline) avail -= TIMELINE_HEIGHT * u + GAP * base
        if (gaugeH > 0 && style.showsSplits) avail -= gaugeH + GAP * base
        return max(0f, avail)
    }

    /**
     * Gauge panel size in frame pixels at scale 1 (it scales with the HUD size like the text). Portrait
     * frames get it [PORTRAIT_GAUGE] times bigger: their unit comes from the narrow width while there
     * is height to spare, and the gauge sits in an otherwise empty corner.
     */
    fun gaugeSize(frameW: Int, frameH: Int, style: OverlayStyle): Pair<Float, Float> {
        val pu = panelUnit(frameW, frameH, style) * (if (frameH > frameW) PORTRAIT_GAUGE else 1f)
        return GAUGE_W * pu to GAUGE_H * pu
    }

    const val PORTRAIT_GAUGE = 1.3f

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
        scoreW: Float = 0f,
        scoreH: Float = 0f,
        gaugeW: Float = 0f,
        gaugeH: Float = 0f,
        gaugeRoomH: Float = gaugeH,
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
        val (gauge, gScale) = placeGauge(frameW, frameH, style, timer, timeline, gaugeW, gaugeH, gaugeRoomH)
        var shownSplits = splits
        var (score, scale) = placeScore(frameW, frameH, style, timer, listOfNotNull(splits, gauge), timeline, scoreW, scoreH)
        if (score == null && splits != null) {
            // A big HUD on a landscape frame: on the end card the result matters more than the last
            // splits, so the score panel takes the splits panel's place.
            placeScoreInSplitsCorner(frameW, frameH, style, timer, gauge, timeline, scoreW, scoreH)?.let { (b, k) ->
                shownSplits = null
                score = b
                scale = k
            }
        }
        return HudPlacement(timer, shownSplits, timeline, score, scale, gauge, gScale)
    }

    /**
     * Height to keep free for the gauge ([gaugeH] tall at scale 1): all of it with Timer only (it
     * shares the timer's edge, not the splits' side); with splits, as much as leaves the splits panel
     * [minSplitsH] (a few rows) in a landscape frame. Pass it to [splitsMaxHeight] and [place], so the
     * gauge keeps one size through the whole video while the splits list grows.
     */
    fun gaugeRoom(frameW: Int, frameH: Int, style: OverlayStyle, gaugeH: Float, minSplitsH: Float): Float {
        if (gaugeH <= 0) return 0f
        val band = splitsMaxHeight(frameW, frameH, style)
        if (!style.showsSplits) return min(gaugeH, band)
        return max(0f, min(gaugeH, band - minSplitsH - GAP * baseUnit(frameW, frameH)))
    }

    /**
     * The gauge takes a corner the time and splits don't use, so it never covers them or the middle
     * of the frame (where the shooter is): with Timer only, the other corner on the timer's edge;
     * with splits, the corner diagonal to the timer (the splits list is shortened to leave it room),
     * inside the timeline in Full HUD. It shrinks to [roomH] (down to [MIN_GAUGE_SCALE]) when the
     * frame is too small, else it is left out.
     */
    private fun placeGauge(
        frameW: Int,
        frameH: Int,
        style: OverlayStyle,
        timer: HudBox,
        timeline: HudBox?,
        w: Float,
        h: Float,
        roomH: Float,
    ): Pair<HudBox?, Float> {
        if (w <= 0 || h <= 0) return null to 1f
        val base = baseUnit(frameW, frameH)
        val mx = MARGIN_X * base
        val my = MARGIN_Y * base
        val gap = GAP * base
        val c = style.corner
        val left = !c.left
        val top = if (style.showsSplits) !c.top else c.top
        // Vertical band between the margins and the timeline (which is on the edge opposite the timer).
        var bandTop = my
        var bandBottom = frameH - my
        if (timeline != null) {
            if (c.top) bandBottom = timeline.top - gap else bandTop = timeline.bottom + gap
        }
        val availH = min(roomH, bandBottom - bandTop)
        // Horizontal room: next to the timer when they share an edge.
        val availW = if (!style.showsSplits) frameW - 2 * mx - timer.width - gap else frameW - 2 * mx
        val scale = minOf(1f, availH / h, availW / w)
        if (scale < MIN_GAUGE_SCALE) return null to 1f
        val bw = w * scale
        val bh = h * scale
        val x = if (left) mx else frameW - mx - bw
        val y = if (top) bandTop else bandBottom - bh
        return HudBox(x, y, bw, bh) to scale
    }

    /**
     * Smallest scale the score panel is drawn at; below this it is left out (unreadable). Relative to
     * the bigger panel text, so the smallest text it can end up with is the same as before the text
     * grew (half the mockup size).
     */
    const val MIN_SCORE_SCALE = 0.5f / TEXT_SCALE

    /**
     * The score panel goes in the timer panel's column, on the same outer edge: below the timer for
     * top corners, above it for bottom corners. When that column is too short (big HUD on a landscape
     * frame) it goes next to the timer on the same edge instead, whichever lets it be bigger. It
     * shrinks (down to [MIN_SCORE_SCALE]) to stay inside the frame margins and clear of the timeline,
     * the splits panel and the gauge.
     */
    private fun placeScore(
        frameW: Int,
        frameH: Int,
        style: OverlayStyle,
        timer: HudBox,
        others: List<HudBox>,
        timeline: HudBox?,
        w: Float,
        h: Float,
    ): Pair<HudBox?, Float> {
        if (!style.showScore || w <= 0 || h <= 0) return null to 1f
        val base = baseUnit(frameW, frameH)
        val mx = MARGIN_X * base
        val my = MARGIN_Y * base
        val gap = GAP * base
        val c = style.corner
        val bandTop = if (!c.top && timeline != null) timeline.bottom + gap else my
        val bandBottom = if (c.top && timeline != null) timeline.top - gap else frameH - my

        // Fits a box anchored at (x edge, y edge) into [left, right] x [top, bottom], clear of [others].
        fun fit(left: Float, right: Float, top: Float, bottom: Float): Pair<HudBox, Float>? {
            var scale = minOf(1f, (bottom - top) / h, (right - left) / w)
            if (scale <= 0) return null
            fun box(s: Float): HudBox {
                val bw = w * s
                val bh = h * s
                val x = if (c.left) left else right - bw
                val y = if (c.top) top else bottom - bh
                return HudBox(x, y, bw, bh)
            }
            // Shrinking can move it off a box it overlapped (bottom corners grow upward), so settle twice.
            repeat(2) {
                for (o in others) {
                    val b = box(scale)
                    val overlapsV = b.top < o.bottom && b.bottom > o.top
                    val overlapsH = b.left < o.right && b.right > o.left
                    if (overlapsV && overlapsH) {
                        val availW = if (c.left) o.left - gap - left else right - (o.right + gap)
                        scale = minOf(scale, availW / w)
                    }
                }
            }
            return if (scale > 0) box(scale) to scale else null
        }

        val column = if (c.top) fit(mx, frameW - mx, timer.bottom + gap, bandBottom) else fit(mx, frameW - mx, bandTop, timer.top - gap)
        val beside = if (c.left) fit(timer.right + gap, frameW - mx, bandTop, bandBottom) else fit(mx, timer.left - gap, bandTop, bandBottom)
        val best = listOfNotNull(column, beside).maxByOrNull { it.second } ?: return null to 1f
        // Prefer the column unless it would have to shrink the panel where beside the timer wouldn't.
        val pick = if (column != null && column.second >= best.second - 0.05f) column else best
        if (pick.second < MIN_SCORE_SCALE) return null to 1f
        return pick
    }

    /** The score panel in the splits panel's corner (clear of the timer, the gauge and the timeline). */
    private fun placeScoreInSplitsCorner(
        frameW: Int,
        frameH: Int,
        style: OverlayStyle,
        timer: HudBox,
        gauge: HudBox?,
        timeline: HudBox?,
        w: Float,
        h: Float,
    ): Pair<HudBox, Float>? {
        if (!style.showScore || w <= 0 || h <= 0) return null
        val base = baseUnit(frameW, frameH)
        val mx = MARGIN_X * base
        val my = MARGIN_Y * base
        val gap = GAP * base
        val c = style.corner
        var top = if (!c.top && timeline != null) timeline.bottom + gap else my
        var bottom = if (c.top && timeline != null) timeline.top - gap else frameH - my
        if (gauge != null) {
            if (c.top) bottom = minOf(bottom, gauge.top - gap) else top = maxOf(top, gauge.bottom + gap)
        }
        val left = if (c.left) timer.right + gap else mx
        val right = if (c.left) frameW - mx else timer.left - gap
        val scale = minOf(1f, (bottom - top) / h, (right - left) / w)
        if (scale < MIN_SCORE_SCALE) return null
        val bw = w * scale
        val bh = h * scale
        val x = if (c.left) right - bw else left
        val y = if (c.top) top else bottom - bh
        return HudBox(x, y, bw, bh) to scale
    }
}
