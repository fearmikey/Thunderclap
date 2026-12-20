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
import com.fearmikey.thunderclap.core.HitFactor
import com.fearmikey.thunderclap.core.HitZone
import com.fearmikey.thunderclap.core.Hud
import com.fearmikey.thunderclap.core.HudBox
import com.fearmikey.thunderclap.core.OverlayLayout
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Tc
import java.util.Locale
import kotlin.math.max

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

    /**
     * @param tMs time since the start beep (negative before it).
     * @param beepKnown false draws nothing (no beep yet, so no meaningful time).
     * @param score hits entered for the run: once the string is done (and [OverlayStyle.showScore])
     *   a hit factor panel is drawn in the timer's column; an official time replaces the final time.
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
    ) {
        if (!beepKnown || width <= 0 || height <= 0) return
        canvasRef = canvas
        val u = OverlayLayout.unit(width, height, style)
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
        var rows = IntRange.EMPTY
        var splitsW = 0f
        var splitsH = 0f
        if (style.showsSplits && frame.shotsFired > 0) {
            val maxRows = OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(width, height, style), rowH, pad)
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

        val place = OverlayLayout.place(width, height, style, timerW, timerH, splitsW, splitsH, scoreW, scoreH)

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

        // --- timeline: draw
        place.timeline?.let { b ->
            roundRect(b, 1.5f * u, lineBg)
            val span = OverlayLayout.timelineSpanMs(string, showPar)
            val r = HudBox(b.left + 1.5f * u, b.top + 1.3f * u, b.width - 3f * u, 0.45f * u)
            roundRect(r, 0.3f * u, rail)
            val f = OverlayLayout.timelineFraction(frame.elapsedMs, span)
            if (f > 0) roundRect(HudBox(r.left, r.top, r.width * f, r.height), 0.3f * u, live)
            for (i in 0 until frame.shotsFired) {
                val sx = r.left + r.width * OverlayLayout.timelineFraction(string.shotsMs[i], span)
                roundRect(HudBox(sx - 0.225f * u, r.top - 0.6f * u, 0.45f * u, 1.6f * u), 0.2f * u, white)
            }
            if (showPar) {
                val px = r.left + r.width * OverlayLayout.timelineFraction(string.parTimesMs.last(), span)
                fill.color = good
                canvas.drawRect(px - 0.175f * u, r.top - u, px + 0.175f * u, r.top + 1.4f * u, fill)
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
