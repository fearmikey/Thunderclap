package com.fearmikey.thunderclap.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withTranslation
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.GaugeZone
import com.fearmikey.thunderclap.core.HitFactor
import com.fearmikey.thunderclap.core.HitFactorTimeline
import com.fearmikey.thunderclap.core.HitZone
import com.fearmikey.thunderclap.core.Hud
import com.fearmikey.thunderclap.core.HudBox
import com.fearmikey.thunderclap.core.HudPlacement
import com.fearmikey.thunderclap.core.OverlayLayout
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Tc
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** HUD texts, resolved from resources once (the export draws on a GL thread). */
data class HudLabels(
    val brand: String,
    val shotFormat: String,
    val underPar: String,
    val overPar: String,
    val locale: Locale,
    val hf: String,
    /** Points, time, power factor ("40 pts · 6.53 s · Minor"). */
    val scoreLine: String,
    val pointsOne: String,
    val pointsOther: String,
    val major: String,
    val minor: String,
    /** One hit count ("A 6"). */
    val hitItem: String,
    val separator: String,
    val zones: Map<HitZone, String>,
) {
    companion object {
        fun from(context: Context) = HudLabels(
            brand = context.getString(R.string.video_hud_brand),
            shotFormat = context.getString(R.string.video_hud_shot),
            underPar = context.getString(R.string.video_hud_under_par),
            overPar = context.getString(R.string.video_hud_over_par),
            locale = context.resources.configuration.locales[0],
            hf = context.getString(R.string.video_hud_hf),
            scoreLine = context.getString(R.string.video_hud_score_line),
            pointsOne = context.resources.getQuantityString(R.plurals.video_points, 1),
            pointsOther = context.resources.getQuantityString(R.plurals.video_points, 2),
            major = context.getString(R.string.video_pf_major),
            minor = context.getString(R.string.video_pf_minor),
            hitItem = context.getString(R.string.video_hud_hit_item),
            separator = context.getString(R.string.video_hud_separator),
            zones = zoneLabels(context),
        )

        fun zoneLabels(context: Context): Map<HitZone, String> = mapOf(
            HitZone.A to context.getString(R.string.video_zone_a),
            HitZone.C to context.getString(R.string.video_zone_c),
            HitZone.D to context.getString(R.string.video_zone_d),
            HitZone.MISS to context.getString(R.string.video_zone_m),
            HitZone.NO_SHOOT to context.getString(R.string.video_zone_ns),
            HitZone.PROCEDURAL to context.getString(R.string.video_zone_p),
        )
    }
}

/**
 * Draws the burned-in HUD (docs/design s7-s9) with android.graphics, so the Compose preview and the
 * Transformer export run the same code. Not thread-safe: use one instance per thread.
 */
class HudRenderer(private val labels: HudLabels) {
    private val condensed = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    private val semi = Typeface.create(condensed, 600, false)
    private val bold = Typeface.create(condensed, 700, false)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private val rect = RectF()
    private val bolt = Path()

    private val panelBg = Tc.Bg.copy(alpha = 0.74f).toArgb()
    private val lineBg = Tc.Bg.copy(alpha = 0.6f).toArgb()
    private val brandInk = Tc.Ink.copy(alpha = 0.8f).toArgb()
    private val ink = Tc.Ink.toArgb()
    private val muted = Tc.Muted.toArgb()
    private val live = Tc.Live.toArgb()
    private val onLive = Tc.OnLive.toArgb()
    private val onLiveDim = Tc.OnLive.copy(alpha = 0.7f).toArgb()
    private val good = Tc.Good.toArgb()
    private val goodBg = Tc.Good.copy(alpha = 0.16f).toArgb()
    private val bad = Tc.Bad.toArgb()
    private val badBg = Tc.Bad.copy(alpha = 0.16f).toArgb()
    private val rail = Color.White.copy(alpha = 0.25f).toArgb()
    private val white = Color.White.toArgb()
    private val warn = Tc.Warn.toArgb()
    private val zoneTrack = mapOf(
        GaugeZone.RED to Tc.Bad.copy(alpha = 0.38f).toArgb(),
        GaugeZone.AMBER to Tc.Warn.copy(alpha = 0.38f).toArgb(),
        GaugeZone.GREEN to Tc.Good.copy(alpha = 0.38f).toArgb(),
    )
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val needle = Path()

    /** Where the last [draw] put the panels (debug overlap checks). */
    var lastPlacement: HudPlacement? = null
        private set

    /**
     * @param tMs time since the start beep (negative before it).
     * @param beepKnown false draws nothing (no beep yet, so no meaningful time).
     * @param score hits entered for the run: once the string is done (and [OverlayStyle.showScore])
     *   a hit factor panel is drawn in the timer's column; an official time replaces the final time.
     * @param gauge the running hit factor: non-null draws the hit factor gauge.
     */
    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        string: ShotString,
        tMs: Long,
        style: OverlayStyle,
        beepKnown: Boolean = true,
        score: Scorecard? = null,
        gauge: HitFactorTimeline? = null,
    ) {
        if (!beepKnown || width <= 0 || height <= 0) return
        canvasRef = canvas
        // Panel contents (text and padding) use the panel unit; the timeline keeps the layout unit.
        val lu = OverlayLayout.unit(width, height, style)
        val u = OverlayLayout.panelUnit(width, height, style)
        val (gaugeW, gaugeH) = if (gauge != null) OverlayLayout.gaugeSize(width, height, style) else 0f to 0f
        val frame = Hud.at(string, tMs)
        val showPar = style.showParResult && string.parTimesMs.isNotEmpty()

        // --- timer panel: measure
        val brand = labels.brand
        val official = score?.officialTimeMs
        val time = TimeFormat.seconds(if (frame.finished && official != null) official else frame.elapsedMs)
        val shots = String.format(labels.locale, labels.shotFormat, frame.shotsFired, string.shotCount)
        val delta = frame.parDeltaMs
        val pill = if (showPar && frame.finished && delta != null) {
            val d = if (delta == 0L) TimeFormat.seconds(0) else TimeFormat.signedSeconds(delta)
            String.format(labels.locale, if (delta <= 0) labels.underPar else labels.overPar, d)
        } else null

        val showBrand = style.showBrand
        val brandW = if (showBrand) 1.8f * u + 0.6f * u + measure(brand, bold, 1.5f * u, 0.14f) else 0f
        val timeW = measure(time, semi, 8.5f * u, 0.01f)
        val shotsW = measure(shots, bold, SUB * u, 0.1f)
        val pillW = pill?.let { measure(it, bold, PILL * u, 0.08f) + 1.6f * u } ?: 0f
        val timerW = max(max(brandW, timeW), max(shotsW, pillW)) + 4f * u
        val brandH = if (showBrand) 1.8f * u + 0.4f * u else 0f
        val timeH = 8.5f * u * 0.9f
        val shotsH = SUB * u * 1.2f
        val pillH = PILL * u * 1.2f + 0.6f * u
        var timerH = 1.2f * u + brandH + timeH + 0.5f * u + shotsH + 1.4f * u
        if (pill != null) timerH += 0.7f * u + pillH

        // --- splits panel: measure
        val rowH = ROW * u
        val pad = 0.9f * u
        // The gauge keeps one size all video; the splits list keeps at least three rows next to it.
        val gaugeRoom = OverlayLayout.gaugeRoom(width, height, style, gaugeH, MIN_ROWS * rowH + 2 * pad)
        var rows = IntRange.EMPTY
        var splitsW = 0f
        var splitsH = 0f
        if (style.showsSplits && frame.shotsFired > 0) {
            val maxRows = OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(width, height, style, gaugeRoom), rowH, pad)
            rows = OverlayLayout.visibleSplits(frame.shotsFired, maxRows)
            var inner = 0f
            for (i in rows) {
                val w = measure("${i + 1}", semi, SPLIT * u, 0.01f) + 2f * u + measure(TimeFormat.seconds(frame.splitsMs[i]), semi, SPLIT * u, 0.01f)
                inner = max(inner, w + 2f * u)
            }
            splitsW = max(15f * u, inner + 2 * pad)
            splitsH = rows.count() * rowH + 2 * pad
        }

        // --- score panel: measure (after the last shot, when hits were entered)
        val hf = score?.takeIf { style.showScore && frame.finished && !it.hits.isEmpty }?.hitFactor(string)
        var scoreLines: Triple<String, String, String>? = null
        var scoreW = 0f
        var scoreH = 0f
        if (score != null && hf != null) {
            val pts = String.format(labels.locale, if (score.points == 1) labels.pointsOne else labels.pointsOther, score.points)
            val pf = if (score.powerFactor == PowerFactor.MAJOR) labels.major else labels.minor
            val line = String.format(labels.locale, labels.scoreLine, pts, TimeFormat.seconds(score.timeMs(string) ?: 0), pf)
            val hits = HitZone.entries
                .filter { it.ordinal <= HitZone.MISS.ordinal || score.hits.count(it) > 0 }
                .joinToString(labels.separator) { String.format(labels.locale, labels.hitItem, labels.zones[it] ?: it.name, score.hits.count(it)) }
            val value = HitFactor.format(hf)
            scoreLines = Triple(value, line, hits)
            val hfW = measure(labels.hf, bold, 2.6f * u, 0.1f) + 0.9f * u + measure(value, semi, 5.6f * u, 0.01f)
            scoreW = max(hfW, max(measure(line, bold, SUB * u, 0.06f), measure(hits, bold, SUB * u, 0.06f))) + 4f * u
            scoreH = SCORE_TOP * u + 5.6f * u * 0.9f + 0.6f * u + 2 * SUB * u * 1.2f + 0.3f * u + 1.4f * u
        }

        val place = OverlayLayout.place(width, height, style, timerW, timerH, splitsW, splitsH, scoreW, scoreH, gaugeW, gaugeH, gaugeRoom)
        lastPlacement = place

        // --- timer panel: draw
        val t = place.timer
        roundRect(t, 1.4f * u, panelBg)
        var y = t.top + 1.2f * u
        val x = t.left + 2f * u
        if (showBrand) {
            drawBolt(canvas, x, y, 1.8f * u)
            textLine(canvas, brand, x + 2.4f * u, y, 1.8f * u, bold, 1.5f * u, 0.14f, brandInk)
        }
        y += brandH
        textLine(canvas, time, x - 0.04f * u, y, timeH, semi, 8.5f * u, 0.01f, white)
        y += timeH + 0.5f * u
        textLine(canvas, shots, x, y, shotsH, bold, SUB * u, 0.1f, live)
        y += shotsH
        if (pill != null) {
            y += 0.7f * u
            val under = (delta ?: 0) <= 0
            roundRect(HudBox(x, y, pillW, pillH), 0.6f * u, if (under) goodBg else badBg)
            textLine(canvas, pill, x + 0.8f * u, y + 0.3f * u, pillH - 0.6f * u, bold, PILL * u, 0.08f, if (under) good else bad)
        }

        // --- splits panel: draw
        place.splits?.let { s ->
            roundRect(s, 1.4f * u, panelBg)
            var ry = s.top + pad
            for (i in rows) {
                val cur = i == frame.shotsFired - 1
                val row = HudBox(s.left + pad, ry, s.width - 2 * pad, rowH)
                if (cur) roundRect(row, 0.7f * u, live)
                val textH = rowH - 1.2f * u
                textLine(canvas, "${i + 1}", row.left + u, ry + 0.6f * u, textH, semi, SPLIT * u, 0.01f, if (cur) onLiveDim else muted)
                val v = TimeFormat.seconds(frame.splitsMs[i])
                val vw = measure(v, semi, SPLIT * u, 0.01f)
                textLine(canvas, v, row.right - u - vw, ry + 0.6f * u, textH, semi, SPLIT * u, 0.01f, if (cur) onLive else ink)
                ry += rowH
            }
        }

        // --- score panel: draw (content measured at scale 1, drawn at the placement's scale)
        val sb = place.score
        val lines = scoreLines
        if (sb != null && lines != null) {
            val k = place.scoreScale
            canvas.withTranslation(sb.left, sb.top) {
                scale(k, k)
                roundRect(HudBox(0f, 0f, sb.width / k, sb.height / k), 1.4f * u, panelBg)
                val sx = 2f * u
                var sy = SCORE_TOP * u
                val hfH = 5.6f * u * 0.9f
                textLine(canvas, labels.hf, sx, sy, hfH, bold, 2.6f * u, 0.1f, live)
                textLine(canvas, lines.first, sx + measure(labels.hf, bold, 2.6f * u, 0.1f) + 0.9f * u, sy, hfH, semi, 5.6f * u, 0.01f, white)
                sy += hfH + 0.6f * u
                val lineH = SUB * u * 1.2f
                textLine(canvas, lines.second, sx, sy, lineH, bold, SUB * u, 0.06f, ink)
                sy += lineH + 0.3f * u
                textLine(canvas, lines.third, sx, sy, lineH, bold, SUB * u, 0.06f, brandInk)
            }
        }

        // --- gauge: draw (content in panel units at scale 1, drawn at the placement's scale)
        val gb = place.gauge
        if (gauge != null && gb != null) {
            val k = place.gaugeScale
            canvas.withTranslation(gb.left, gb.top) {
                scale(k, k)
                drawGauge(this, gb.width / k, gb.height / k, gaugeW / OverlayLayout.GAUGE_W, gauge, gauge.displayAt(tMs))
            }
        }

        // --- timeline: draw
        place.timeline?.let { b ->
            roundRect(b, 1.5f * lu, lineBg)
            val span = OverlayLayout.timelineSpanMs(string, showPar)
            val r = HudBox(b.left + 1.5f * lu, b.top + 1.3f * lu, b.width - 3f * lu, 0.45f * lu)
            roundRect(r, 0.3f * lu, rail)
            val f = OverlayLayout.timelineFraction(frame.elapsedMs, span)
            if (f > 0) roundRect(HudBox(r.left, r.top, r.width * f, r.height), 0.3f * lu, live)
            for (i in 0 until frame.shotsFired) {
                val sx = r.left + r.width * OverlayLayout.timelineFraction(string.shotsMs[i], span)
                roundRect(HudBox(sx - 0.225f * lu, r.top - 0.6f * lu, 0.45f * lu, 1.6f * lu), 0.2f * lu, white)
            }
            if (showPar) {
                val px = r.left + r.width * OverlayLayout.timelineFraction(string.parTimesMs.last(), span)
                fill.color = good
                canvas.drawRect(px - 0.175f * lu, r.top - lu, px + 0.175f * lu, r.top + 1.4f * lu, fill)
            }
        }
        canvasRef = null
    }

    private companion object {
        const val SCORE_TOP = 1.2f
        /** Sub-line text (SHOT x/y, score lines) in units, sized to stay readable in a phone feed. */
        const val SUB = 2.3f
        const val PILL = 2.0f
        /** Split list row height and text size, in units. */
        const val ROW = 4.1f
        const val SPLIT = 2.9f
        /** Gauge arc radius and value text, in panel units; the arc runs 240 degrees from lower left. */
        const val GAUGE_R = 6.0f
        const val GAUGE_VALUE = 3.3f
        /** Split rows the gauge always leaves the splits panel. */
        const val MIN_ROWS = 3
        const val START = 150f
        const val SWEEP = 240f
    }

    /**
     * The hit factor gauge in a [w] x [h] panel ([u] = panel unit): a 240 degree arc from 0 to the
     * timeline's fixed full scale, zone colors relative to the final hit factor (red well below it,
     * amber just under, green above), a white tick at the final value, the needle and the value with
     * two decimals under the hub. The needle, the filled arc and the value take the zone color of
     * the current value.
     */
    private fun drawGauge(canvas: Canvas, w: Float, h: Float, u: Float, tl: HitFactorTimeline, value: Double) {
        roundRect(HudBox(0f, 0f, w, h), 1.4f * u, panelBg)
        val max = tl.scaleMax
        val cx = w / 2
        val r = GAUGE_R * u
        val cy = 1.25f * u + r
        val trackW = 1.1f * u
        fun angle(v: Double): Float = (START + SWEEP * (v / max).coerceIn(0.0, 1.0)).toFloat()
        fun px(a: Float, rad: Float) = cx + rad * cos(Math.toRadians(a.toDouble())).toFloat()
        fun py(a: Float, rad: Float) = cy + rad * sin(Math.toRadians(a.toDouble())).toFloat()
        rect.set(cx - r, cy - r, cx + r, cy + r)
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.strokeWidth = trackW
        // Zone track.
        val f = tl.finalHf
        val bounds = listOf(0.0, f * HitFactorTimeline.AMBER_FROM, f, max)
        listOf(GaugeZone.RED, GaugeZone.AMBER, GaugeZone.GREEN).forEachIndexed { i, z ->
            val a0 = angle(bounds[i])
            val a1 = angle(bounds[i + 1])
            if (a1 > a0) {
                stroke.color = zoneTrack.getValue(z)
                canvas.drawArc(rect, a0, a1 - a0, false, stroke)
            }
        }
        val zone = HitFactorTimeline.zone(value, f)
        val zc = when (zone) {
            GaugeZone.GREEN -> good
            GaugeZone.AMBER -> warn
            GaugeZone.RED -> bad
        }
        // Filled arc up to the value.
        val av = angle(value)
        if (av > START) {
            stroke.color = zc
            canvas.drawArc(rect, START, av - START, false, stroke)
        }
        // Scale ticks inside the arc.
        val step = HitFactorTimeline.tickStep(max)
        stroke.color = brandInk
        stroke.strokeWidth = 0.22f * u
        var t = 0.0
        while (t <= max + 1e-9) {
            val a = angle(t)
            canvas.drawLine(px(a, r - trackW / 2 - 0.25f * u), py(a, r - trackW / 2 - 0.25f * u), px(a, r - trackW / 2 - 1.0f * u), py(a, r - trackW / 2 - 1.0f * u), stroke)
            t += step
        }
        // Final hit factor tick across the track.
        val afin = angle(f)
        stroke.color = white
        stroke.strokeWidth = 0.42f * u
        stroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(px(afin, r - trackW / 2 - 0.9f * u), py(afin, r - trackW / 2 - 0.9f * u), px(afin, r + trackW / 2 + 0.5f * u), py(afin, r + trackW / 2 + 0.5f * u), stroke)
        // Needle: a tapered wedge from the hub to just inside the ticks.
        val len = r - trackW / 2 - 0.6f * u
        val back = 1.0f * u
        val half = 0.5f * u
        val rad = Math.toRadians(av.toDouble())
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        needle.reset()
        needle.moveTo(cx + dx * len, cy + dy * len)
        needle.lineTo(cx - dy * half - dx * back, cy + dx * half - dy * back)
        needle.lineTo(cx + dy * half - dx * back, cy - dx * half - dy * back)
        needle.close()
        fill.color = zc
        canvas.drawPath(needle, fill)
        fill.color = white
        canvas.drawCircle(cx, cy, 0.85f * u, fill)
        // "HF" in the free top corner (as on the score panel), the value under the hub, 0 and full
        // scale at the arc's ends.
        textLine(canvas, labels.hf, 0.75f * u, 0.55f * u, 1.9f * u, bold, 1.7f * u, 0.1f, live)
        val v = String.format(Locale.US, "%.2f", value)
        val vw = measure(v, semi, GAUGE_VALUE * u, 0.01f)
        textLine(canvas, v, cx - vw / 2, cy + 1.3f * u, GAUGE_VALUE * u * 0.9f, semi, GAUGE_VALUE * u, 0.01f, white)
        val endY = py(START, r) + 0.9f * u
        val zero = "0"
        val full = if (max % 1.0 == 0.0) max.toLong().toString() else String.format(Locale.US, "%.1f", max)
        val zw = measure(zero, bold, 1.6f * u, 0.04f)
        val fw = measure(full, bold, 1.6f * u, 0.04f)
        textLine(canvas, zero, px(START, r) - zw / 2, endY, 1.8f * u, bold, 1.6f * u, 0.04f, muted)
        textLine(canvas, full, px(START + SWEEP, r) - fw / 2, endY, 1.8f * u, bold, 1.6f * u, 0.04f, muted)
    }

    private fun measure(s: String, tf: Typeface, size: Float, spacingEm: Float): Float {
        text.typeface = tf; text.textSize = size; text.letterSpacing = spacingEm
        return text.measureText(s)
    }

    /** Draws [s] vertically centered in a line box [top, top + lineH). */
    private fun textLine(canvas: Canvas, s: String, x: Float, top: Float, lineH: Float, tf: Typeface, size: Float, spacingEm: Float, color: Int) {
        text.typeface = tf; text.textSize = size; text.letterSpacing = spacingEm; text.color = color
        val fm = text.fontMetrics
        // Center the cap height (digits and capitals) in the line box.
        val cap = -fm.ascent * 0.72f
        val baseline = top + (lineH + cap) / 2
        canvas.drawText(s, x, baseline, text)
    }

    /** Canvas of the current [draw] call. */
    private var canvasRef: Canvas? = null

    private fun roundRect(b: HudBox, r: Float, color: Int) {
        val c = canvasRef ?: return
        fill.color = color
        rect.set(b.left, b.top, b.right, b.bottom)
        c.drawRoundRect(rect, r, r, fill)
    }

    private fun drawBolt(canvas: Canvas, x: Float, y: Float, size: Float) {
        val k = size / 24f
        bolt.reset()
        bolt.moveTo(x + 14f * k, y + 1.5f * k)
        bolt.lineTo(x + 5f * k, y + 13.5f * k)
        bolt.lineTo(x + 11f * k, y + 13.5f * k)
        bolt.lineTo(x + 9f * k, y + 22.5f * k)
        bolt.lineTo(x + 19f * k, y + 9.5f * k)
        bolt.lineTo(x + 13f * k, y + 9.5f * k)
        bolt.lineTo(x + 15.5f * k, y + 1.5f * k)
        bolt.close()
        fill.color = live
        canvas.drawPath(bolt, fill)
    }
}
