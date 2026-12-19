package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.VideoMarkers
import com.fearmikey.thunderclap.core.WaveWindow
import com.fearmikey.thunderclap.core.Waveform
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Tc

/** What a waveform gesture targets. */
private sealed interface DragTarget {
    data object Playhead : DragTarget
    data object Beep : DragTarget
    data class Shot(val index: Int) : DragTarget
}

/**
 * Mockup `.vwave`: audio peaks of the visible window, the BEEP marker, numbered shot markers and the
 * playhead. Tap a shot marker to remove it, drag a marker to move it, tap or drag elsewhere to scrub.
 */
@Composable
fun WaveformScrubber(
    envelope: FloatArray?,
    envelopeStartMs: Long,
    window: WaveWindow,
    markers: VideoMarkers,
    playheadMs: Long,
    onSeek: (Long) -> Unit,
    onRemoveShot: (Int) -> Unit,
    onMoveShot: (index: Int, toMs: Long, first: Boolean) -> Int,
    onMoveBeep: (toMs: Long, first: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val chipSlop = with(density) { 14.dp.toPx() }
    val lineSlop = with(density) { 6.dp.toPx() }
    val labelBand = with(density) { 20.dp.toPx() }
    val beepLabel = stringResource(R.string.video_marker_beep)
    val desc = stringResource(R.string.video_waveform_desc)
    val cur by rememberUpdatedState(Triple(window, markers, playheadMs))
    var dragShot by remember { mutableIntStateOf(-1) }

    // Markers are easy to grab by their chips at the top; on the waveform itself only a tight slop
    // applies, so taps between close shots still scrub.
    fun hit(x: Float, y: Float, width: Float): DragTarget {
        val (w, m, _) = cur
        val slop = if (y <= labelBand + chipSlop / 2) chipSlop else lineSlop
        val shotXs = m.shotsMs.map { w.xOf(it, width) }
        val s = Waveform.nearestWithin(shotXs, x, slop)
        val beepD = m.beepMs?.let { kotlin.math.abs(w.xOf(it, width) - x) } ?: Float.MAX_VALUE
        return when {
            s >= 0 && beepD < kotlin.math.abs(shotXs[s] - x) -> DragTarget.Beep
            s >= 0 -> DragTarget.Shot(s)
            beepD <= slop * 1.5f -> DragTarget.Beep
            else -> DragTarget.Playhead
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(100.dp)
            .semantics { contentDescription = desc }
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    when (val t = hit(p.x, p.y, size.width.toFloat())) {
                        is DragTarget.Shot -> onRemoveShot(t.index)
                        else -> onSeek(cur.first.timeAt(p.x, size.width.toFloat()).coerceAtLeast(0))
                    }
                }
            }
            .pointerInput(Unit) {
                var target: DragTarget = DragTarget.Playhead
                var first = true
                detectDragGestures(
                    onDragStart = { p ->
                        target = hit(p.x, p.y, size.width.toFloat())
                        first = true
                        dragShot = (target as? DragTarget.Shot)?.index ?: -1
                    },
                    onDragEnd = { dragShot = -1 },
                    onDragCancel = { dragShot = -1 },
                ) { change, _ ->
                    change.consume()
                    val t = cur.first.timeAt(change.position.x.coerceIn(0f, size.width.toFloat()), size.width.toFloat()).coerceAtLeast(0)
                    when (val tg = target) {
                        DragTarget.Playhead -> onSeek(t)
                        DragTarget.Beep -> onMoveBeep(t, first)
                        is DragTarget.Shot -> {
                            val ni = onMoveShot(tg.index, t, first)
                            target = DragTarget.Shot(ni)
                            dragShot = ni
                        }
                    }
                    first = false
                }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            drawWave(envelope, envelopeStartMs, window, labelBand)
            drawMarkers(measurer, window, markers, beepLabel, dragShot)
            val px = window.xOf(playheadMs, size.width)
            if (px in 0f..size.width) drawRect(Color.White, Offset(px - 1.dp.toPx(), labelBand), Size(2.dp.toPx(), size.height - labelBand))
        }
    }
}

private fun DrawScope.drawWave(envelope: FloatArray?, envStartMs: Long, window: WaveWindow, top: Float) {
    val barW = 2.dp.toPx()
    val step = 3.dp.toPx()
    val buckets = (size.width / step).toInt().coerceAtLeast(1)
    val mid = top + (size.height - top) / 2
    val half = (size.height - top) / 2 * 0.92f
    if (envelope == null) {
        drawRect(Tc.Dim, Offset(0f, mid - 0.5.dp.toPx()), Size(size.width, 1.dp.toPx()))
        return
    }
    val peaks = Waveform.peaks(envelope, envStartMs, window.startMs, window.endMs, buckets)
    for (i in 0 until buckets) {
        val h = (Waveform.displayLevel(peaks[i]) * half).coerceAtLeast(0.5.dp.toPx())
        drawRect(Tc.Ink.copy(alpha = 0.7f), Offset(i * step, mid - h), Size(barW, h * 2))
    }
}

private fun DrawScope.drawMarkers(
    measurer: TextMeasurer,
    window: WaveWindow,
    m: VideoMarkers,
    beepLabel: String,
    dragShot: Int,
) {
    val style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.5.sp)
    val chipH = 18.dp.toPx()
    val lineW = 2.dp.toPx()
    m.shotsMs.forEachIndexed { i, t ->
        val x = window.xOf(t, size.width)
        if (x < -chipH || x > size.width + chipH) return@forEachIndexed
        val n = m.shotNumber(i)
        val color = if (n == null) Tc.Dim else Tc.Live
        drawRect(color.copy(alpha = if (i == dragShot) 1f else 0.6f), Offset(x - lineW / 2, chipH), Size(lineW, size.height - chipH))
        val label = n?.toString() ?: "×"
        val tl = measurer.measure(label, style.copy(color = if (n == null) Tc.Ink else Tc.OnLive))
        val w = maxOf(chipH, tl.size.width + 8.dp.toPx())
        drawRoundRect(color, Offset(x - w / 2, 0f), Size(w, chipH), CornerRadius(chipH / 2))
        drawText(tl, topLeft = Offset(x - tl.size.width / 2f, (chipH - tl.size.height) / 2f))
    }
    m.beepMs?.let { b ->
        val x = window.xOf(b, size.width)
        if (x < -60.dp.toPx() || x > size.width + 60.dp.toPx()) return@let
        drawRect(Tc.Ink.copy(alpha = 0.8f), Offset(x - lineW / 2, chipH), Size(lineW, size.height - chipH))
        val tl = measurer.measure(beepLabel, style.copy(color = Tc.Bg, letterSpacing = 1.sp))
        val w = tl.size.width + 12.dp.toPx()
        drawRoundRect(Tc.Ink, Offset(x - w / 2, 0f), Size(w, chipH), CornerRadius(chipH / 2))
        drawText(tl, topLeft = Offset(x - tl.size.width / 2f, (chipH - tl.size.height) / 2f))
    }
}
