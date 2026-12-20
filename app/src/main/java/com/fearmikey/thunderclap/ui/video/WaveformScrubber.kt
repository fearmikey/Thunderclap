package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
    data object Pan : DragTarget
    data object Beep : DragTarget
    data class Shot(val index: Int) : DragTarget
}

/**
 * Mockup `.vwave`: audio peaks of the visible window, the BEEP marker, numbered shot markers and the
 * playhead. A tap never changes the markers: tap a marker to select it (the screen offers Delete),
 * tap elsewhere to move the playhead. Drag a marker to move it (it snaps to the shot on release),
 * drag the playhead to scrub, drag anywhere else to pan a zoomed view. Long-press adds a shot.
 */
@Composable
fun WaveformScrubber(
    envelope: FloatArray?,
    envelopeStartMs: Long,
    window: WaveWindow,
    durationMs: Long,
    markers: VideoMarkers,
    playheadMs: Long,
    selected: Int,
    /** Marker indices to check ([com.fearmikey.thunderclap.core.MarkerHints]): drawn with a badge. */
    flagged: Set<Int>,
    onSeek: (Long) -> Unit,
    onSelectShot: (Int) -> Unit,
    onAddShotAt: (Long) -> Unit,
    onMoveShot: (index: Int, toMs: Long, first: Boolean) -> Int,
    onMoveShotEnd: (index: Int) -> Unit,
    onMoveBeep: (toMs: Long, first: Boolean) -> Unit,
    onWindow: (WaveWindow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Fast strings put markers a few dp apart: a tap in the marker row picks the NEAREST marker
    // within a finger's width, so every marker can be selected without zooming.
    val chipSlop = with(density) { 24.dp.toPx() }
    val chipBand = with(density) { 34.dp.toPx() }
    val lineSlop = with(density) { 8.dp.toPx() }
    val headSlop = with(density) { 16.dp.toPx() }
    val labelBand = with(density) { 20.dp.toPx() }
    val beepLabel = stringResource(R.string.video_marker_beep)
    val desc = stringResource(R.string.video_waveform_desc)
    val cur by rememberUpdatedState(Triple(window, markers, playheadMs))
    val dur by rememberUpdatedState(durationMs)
    // The gesture detectors below start once (pointerInput(Unit)); read the callbacks through these
    // so they always see the current markers, not the ones from the first composition.
    val seek by rememberUpdatedState(onSeek)
    val selectShot by rememberUpdatedState(onSelectShot)
    val addShotAt by rememberUpdatedState(onAddShotAt)
    val moveShot by rememberUpdatedState(onMoveShot)
    val moveShotEnd by rememberUpdatedState(onMoveShotEnd)
    val moveBeep by rememberUpdatedState(onMoveBeep)
    val setWindow by rememberUpdatedState(onWindow)
    var dragShot by remember { mutableIntStateOf(-1) }
    var downAt by remember { mutableStateOf<Offset?>(null) }

    // Markers are easy to grab by their chips at the top; on the waveform itself only a tight slop
    // applies, so taps between close shots still move the playhead.
    fun hit(x: Float, y: Float, width: Float): DragTarget {
        val (w, m, head) = cur
        val slop = if (y <= chipBand) chipSlop else lineSlop
        val shotXs = m.shotsMs.map { w.xOf(it, width) }
        val s = Waveform.nearestWithin(shotXs, x, slop)
        val beepD = m.beepMs?.let { kotlin.math.abs(w.xOf(it, width) - x) } ?: Float.MAX_VALUE
        val headD = kotlin.math.abs(w.xOf(head, width) - x)
        return when {
            s >= 0 && beepD < kotlin.math.abs(shotXs[s] - x) -> DragTarget.Beep
            s >= 0 -> DragTarget.Shot(s)
            beepD <= slop * 1.5f -> DragTarget.Beep
            headD <= headSlop || !w.isZoomed(dur) -> DragTarget.Playhead
            else -> DragTarget.Pan
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(108.dp)
            .semantics { contentDescription = desc }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { p ->
                        when (val t = hit(p.x, p.y, size.width.toFloat())) {
                            is DragTarget.Shot -> selectShot(t.index)
                            else -> seek(cur.first.timeAt(p.x, size.width.toFloat()).coerceAtLeast(0))
                        }
                    },
                    onLongPress = { p -> addShotAt(cur.first.timeAt(p.x, size.width.toFloat()).coerceAtLeast(0)) },
                )
            }
            .pointerInput(Unit) {
                // Where the finger went down: a drag targets the marker under it, not the one under the
                // point where the touch slop was crossed (that can be the next marker in a fast string).
                awaitEachGesture { downAt = awaitFirstDown(requireUnconsumed = false).position }
            }
            .pointerInput(Unit) {
                var target: DragTarget = DragTarget.Playhead
                var first = true
                var panFrom = window
                var panX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { p ->
                        val start = downAt ?: p
                        target = hit(start.x, start.y, size.width.toFloat())
                        first = true
                        panFrom = cur.first
                        panX = p.x
                        dragShot = (target as? DragTarget.Shot)?.index ?: -1
                    },
                    onDragEnd = {
                        (target as? DragTarget.Shot)?.let { moveShotEnd(it.index) }
                        dragShot = -1
                    },
                    onDragCancel = { dragShot = -1 },
                ) { change, _ ->
                    change.consume()
                    val width = size.width.toFloat()
                    val t = cur.first.timeAt(change.position.x.coerceIn(0f, width), width).coerceAtLeast(0)
                    when (val tg = target) {
                        DragTarget.Playhead -> seek(t)
                        DragTarget.Pan -> setWindow(panFrom.panned(change.position.x - panX, width, dur))
                        DragTarget.Beep -> moveBeep(t, first)
                        is DragTarget.Shot -> {
                            val ni = moveShot(tg.index, t, first)
                            target = DragTarget.Shot(ni)
                            dragShot = ni
                        }
                    }
                    first = false
                }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(108.dp)) {
            val overview = 4.dp.toPx()
            drawWave(envelope, envelopeStartMs, window, labelBand, overview)
            drawMarkers(measurer, window, markers, beepLabel, if (dragShot >= 0) dragShot else selected, selected, overview, flagged)
            val px = window.xOf(playheadMs, size.width)
            if (px in 0f..size.width) drawRect(Color.White, Offset(px - 1.dp.toPx(), labelBand), Size(2.dp.toPx(), size.height - labelBand - overview))
            drawOverview(window, durationMs, overview)
        }
    }
}

private fun DrawScope.drawWave(envelope: FloatArray?, envStartMs: Long, window: WaveWindow, top: Float, bottomPad: Float) {
    val barW = 2.dp.toPx()
    val step = 3.dp.toPx()
    val buckets = (size.width / step).toInt().coerceAtLeast(1)
    val h0 = size.height - bottomPad
    val mid = top + (h0 - top) / 2
    val half = (h0 - top) / 2 * 0.92f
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

/** Thin bar under the waveform: where the visible window sits in the whole clip (only when zoomed). */
private fun DrawScope.drawOverview(window: WaveWindow, durationMs: Long, h: Float) {
    if (!window.isZoomed(durationMs)) return
    val y = size.height - h + 1.dp.toPx()
    val bh = h - 2.dp.toPx()
    drawRoundRect(Tc.Surface3, Offset(0f, y), Size(size.width, bh), CornerRadius(bh / 2))
    val x0 = window.startMs.toFloat() / durationMs * size.width
    val w = (window.spanMs.toFloat() / durationMs * size.width).coerceAtLeast(6.dp.toPx())
    drawRoundRect(Tc.Muted, Offset(x0, y), Size(w, bh), CornerRadius(bh / 2))
}

private fun DrawScope.drawMarkers(
    measurer: TextMeasurer,
    window: WaveWindow,
    m: VideoMarkers,
    beepLabel: String,
    highlight: Int,
    selected: Int,
    bottomPad: Float,
    flagged: Set<Int>,
) {
    val style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.5.sp)
    val chipH = 18.dp.toPx()
    val lineW = 2.dp.toPx()
    val lineBottom = size.height - bottomPad
    // BEEP first, so shot chips draw over it when they crowd the beep.
    m.beepMs?.let { b ->
        val x = window.xOf(b, size.width)
        if (x < 0 || x > size.width) return@let
        drawRect(Tc.Ink.copy(alpha = 0.8f), Offset(x - lineW / 2, chipH), Size(lineW, lineBottom - chipH))
        val tl = measurer.measure(beepLabel, style.copy(color = Tc.Bg, letterSpacing = 1.sp))
        val w = tl.size.width + 12.dp.toPx()
        // Keep the label inside the view (it was cut off at the left edge at default zoom).
        val left = (x - w / 2).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
        drawRoundRect(Tc.Ink, Offset(left, 0f), Size(w, chipH), CornerRadius(chipH / 2))
        drawText(tl, topLeft = Offset(left + (w - tl.size.width) / 2f, (chipH - tl.size.height) / 2f))
    }
    val xs = m.shotsMs.map { window.xOf(it, size.width) }
    val labelled = Waveform.labelled(xs, chipH + 4.dp.toPx(), highlight)
    val order = xs.indices.sortedBy { if (it == highlight) 1 else 0 }
    for (i in order) {
        val x = xs[i]
        if (x < -chipH || x > size.width + chipH) continue
        val n = m.shotNumber(i)
        val color = if (n == null) Tc.Dim else Tc.Live
        val hot = i == highlight
        drawRect(color.copy(alpha = if (hot) 1f else 0.6f), Offset(x - lineW / 2, chipH), Size(lineW, lineBottom - chipH))
        if (labelled[i]) {
            val label = n?.toString() ?: "×"
            val tl = measurer.measure(label, style.copy(color = if (n == null) Tc.Ink else Tc.OnLive))
            val w = maxOf(chipH, tl.size.width + 8.dp.toPx())
            drawRoundRect(color, Offset(x - w / 2, 0f), Size(w, chipH), CornerRadius(chipH / 2))
            if (i == selected) {
                drawRoundRect(Tc.Ink, Offset(x - w / 2 - 1.5.dp.toPx(), 0f), Size(w + 3.dp.toPx(), chipH), CornerRadius(chipH / 2), style = Stroke(2.dp.toPx()))
            }
            drawText(tl, topLeft = Offset(x - tl.size.width / 2f, (chipH - tl.size.height) / 2f))
        } else {
            // Crowded: a small knob instead of an unreadable number.
            drawCircle(color, radius = 3.dp.toPx(), center = Offset(x, chipH - 4.dp.toPx()))
        }
        if (i in flagged) {
            // "Check this one": a red ring on the line just under the chip row (visible even when crowded).
            val c = Offset(x, chipH + 7.dp.toPx())
            drawCircle(Tc.Bad, radius = 5.dp.toPx(), center = c)
            drawRect(Tc.Ink, Offset(x - 0.75.dp.toPx(), c.y - 3.dp.toPx()), Size(1.5.dp.toPx(), 3.5.dp.toPx()))
            drawRect(Tc.Ink, Offset(x - 0.75.dp.toPx(), c.y + 1.2.dp.toPx()), Size(1.5.dp.toPx(), 1.5.dp.toPx()))
        }
    }
}
