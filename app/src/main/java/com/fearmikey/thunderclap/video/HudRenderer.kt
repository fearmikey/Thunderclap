package com.fearmikey.thunderclap.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.Hud
import com.fearmikey.thunderclap.core.HudBox
import com.fearmikey.thunderclap.core.OverlayLayout
import com.fearmikey.thunderclap.core.OverlayStyle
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
) {
    companion object {
        fun from(context: Context) = HudLabels(
            brand = context.getString(R.string.video_hud_brand),
            shotFormat = context.getString(R.string.video_hud_shot),
            underPar = context.getString(R.string.video_hud_under_par),
            overPar = context.getString(R.string.video_hud_over_par),
            locale = context.resources.configuration.locales[0],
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
     */
    fun draw(canvas: Canvas, width: Int, height: Int, string: ShotString, tMs: Long, style: OverlayStyle, beepKnown: Boolean = true) {
        if (!beepKnown || width <= 0 || height <= 0) return
        canvasRef = canvas
        val u = OverlayLayout.unit(width, height, style)
        val frame = Hud.at(string, tMs)
        val showPar = style.showParResult && string.parTimesMs.isNotEmpty()

        // --- timer panel: measure
        val brand = labels.brand
        val time = TimeFormat.seconds(frame.elapsedMs)
        val shots = String.format(labels.locale, labels.shotFormat, frame.shotsFired, string.shotCount)
        val delta = frame.parDeltaMs
        val pill = if (showPar && frame.finished && delta != null) {
            val d = if (delta == 0L) TimeFormat.seconds(0) else TimeFormat.signedSeconds(delta)
            String.format(labels.locale, if (delta <= 0) labels.underPar else labels.overPar, d)
        } else null

        val brandW = 1.8f * u + 0.6f * u + measure(brand, bold, 1.5f * u, 0.14f)
        val timeW = measure(time, semi, 8.5f * u, 0.01f)
        val shotsW = measure(shots, bold, 1.9f * u, 0.1f)
        val pillW = pill?.let { measure(it, bold, 1.7f * u, 0.08f) + 1.6f * u } ?: 0f
        val timerW = max(max(brandW, timeW), max(shotsW, pillW)) + 4f * u
        val brandH = 1.8f * u
        val timeH = 8.5f * u * 0.9f
        val shotsH = 1.9f * u * 1.2f
        val pillH = 1.7f * u * 1.2f + 0.6f * u
        var timerH = 1.2f * u + brandH + 0.4f * u + timeH + 0.5f * u + shotsH + 1.4f * u
        if (pill != null) timerH += 0.7f * u + pillH

        // --- splits panel: measure
        val rowH = 3.7f * u
        val pad = 0.9f * u
        var rows = IntRange.EMPTY
        var splitsW = 0f
        var splitsH = 0f
        if (style.showsSplits && frame.shotsFired > 0) {
            val maxRows = OverlayLayout.maxSplitRows(OverlayLayout.splitsMaxHeight(width, height, style), rowH, pad)
            rows = OverlayLayout.visibleSplits(frame.shotsFired, maxRows)
            var inner = 0f
            for (i in rows) {
                val w = measure("${i + 1}", semi, 2.5f * u, 0.01f) + 2f * u + measure(TimeFormat.seconds(frame.splitsMs[i]), semi, 2.5f * u, 0.01f)
                inner = max(inner, w + 2f * u)
            }
            splitsW = max(15f * u, inner + 2 * pad)
            splitsH = rows.count() * rowH + 2 * pad
        }

        val place = OverlayLayout.place(width, height, style, timerW, timerH, splitsW, splitsH)

        // --- timer panel: draw
        val t = place.timer
        roundRect(t, 1.4f * u, panelBg)
        var y = t.top + 1.2f * u
        val x = t.left + 2f * u
        drawBolt(canvas, x, y, 1.8f * u)
        textLine(canvas, brand, x + 2.4f * u, y, brandH, bold, 1.5f * u, 0.14f, brandInk)
        y += brandH + 0.4f * u
        textLine(canvas, time, x - 0.04f * u, y, timeH, semi, 8.5f * u, 0.01f, white)
        y += timeH + 0.5f * u
        textLine(canvas, shots, x, y, shotsH, bold, 1.9f * u, 0.1f, live)
        y += shotsH
        if (pill != null) {
            y += 0.7f * u
            val under = (delta ?: 0) <= 0
            roundRect(HudBox(x, y, pillW, pillH), 0.6f * u, if (under) goodBg else badBg)
            textLine(canvas, pill, x + 0.8f * u, y + 0.3f * u, pillH - 0.6f * u, bold, 1.7f * u, 0.08f, if (under) good else bad)
        }

        // --- splits panel: draw
        place.splits?.let { s ->
            roundRect(s, 1.4f * u, panelBg)
            var ry = s.top + pad
            for (i in rows) {
                val cur = i == frame.shotsFired - 1
                val row = HudBox(s.left + pad, ry, s.width - 2 * pad, rowH)
                if (cur) roundRect(row, 0.7f * u, live)
                textLine(canvas, "${i + 1}", row.left + u, ry + 0.6f * u, 2.5f * u, semi, 2.5f * u, 0.01f, if (cur) onLiveDim else muted)
                val v = TimeFormat.seconds(frame.splitsMs[i])
                val vw = measure(v, semi, 2.5f * u, 0.01f)
                textLine(canvas, v, row.right - u - vw, ry + 0.6f * u, 2.5f * u, semi, 2.5f * u, 0.01f, if (cur) onLive else ink)
                ry += rowH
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
