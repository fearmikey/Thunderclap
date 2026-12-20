package com.fearmikey.thunderclap.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.audio.MeterBar
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc

/** Translucent tints used by pills/chips (the mockups' --accbg/--goodbg/... at 12%). */
object TcTint {
    val Live = Tc.Live.copy(alpha = 0.12f)
    val Dry = Tc.Dry.copy(alpha = 0.12f)
    val Good = Tc.Good.copy(alpha = 0.12f)
    val Bad = Tc.Bad.copy(alpha = 0.12f)
}

val CardShape = RoundedCornerShape(18.dp)

@Composable
fun TcCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(CardShape)
            .background(Tc.Surface1)
            .border(1.dp, Tc.Line, CardShape),
        content = content,
    )
}

/** Divider line between rows inside a card. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Tc.Line))
}

/** Uppercase section label ("START BEEP"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Tc.Muted, textAlignEnd: Boolean = false) {
    Text(text, modifier, style = Digits.label, color = color, maxLines = 1, textAlign = if (textAlignEnd) TextAlign.End else null)
}

/** Body text styles of the mockups (Barlow there; system sans here). */
object TcText {
    val rowTitle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tc.Ink)
    val rowSub = TextStyle(fontSize = 13.sp, color = Tc.Muted)
    val value = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, fontFeatureSettings = "tnum", color = Tc.Ink)
    val pill = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)
    val axis = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = Tc.Dim)
}

@Composable
fun Pill(text: String, color: Color, background: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(background).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = color)
        Text(text, style = TcText.pill, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Round icon button with a caption under it (RESET / REVIEW / PAUSE / END). */
@Composable
fun RoundAction(icon: ImageVector, caption: String, onClick: () -> Unit, enabled: Boolean = true) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(Tc.Surface2)
                .border(1.dp, Tc.Line, CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = caption },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (enabled) Tc.Ink else Tc.Dim) }
        Text(
            caption, Modifier.padding(top = 4.dp),
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
            color = Tc.Muted,
        )
    }
}

enum class GoStyle { LIVE, DRY, STOP }

/** The big pill button (START / STOP / NEXT REP). */
@Composable
fun GoButton(text: String, icon: ImageVector, style: GoStyle, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(38.dp)
    val (bg, fg) = when (style) {
        GoStyle.LIVE -> Tc.Live to Tc.OnLive
        GoStyle.DRY -> Tc.Dry to Tc.OnDry
        GoStyle.STOP -> Color.Transparent to Tc.Ink
    }
    var m = modifier.height(76.dp)
    m = if (style == GoStyle.STOP) m.clip(shape).border(BorderStroke(2.dp, Tc.Ink), shape)
    else m.shadow(16.dp, shape, ambientColor = bg, spotColor = bg).clip(shape).background(bg)
    Row(
        m.clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(32.dp), tint = fg)
        Spacer(Modifier.width(12.dp))
        // Longer labels ("NEXT REP") get a smaller size so they stay on one line on narrow phones.
        val long = text.length > 5
        Text(
            text, color = fg, maxLines = 1, softWrap = false,
            style = TextStyle(
                fontFamily = Condensed, fontWeight = FontWeight.Bold,
                fontSize = if (long) 22.sp else 26.sp, letterSpacing = if (long) 2.6.sp else 4.7.sp,
            ),
        )
    }
}

/** Equal-width segmented control with a light selected segment (Instant/Fixed/Random, durations). */
@Composable
fun SegmentedRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) Tc.Ink else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) Tc.Bg else Tc.Muted)
            }
        }
    }
}

@Composable
fun TcChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (selected) TcTint.Live else Tc.Surface1)
            .border(1.dp, if (selected) Tc.Live.copy(alpha = 0.6f) else Tc.Line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = if (selected) Tc.Live else Tc.Ink)
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Tc.Live else Tc.Ink, maxLines = 1)
    }
}

/** The mockups' toggle (46x28, orange when on; cyan [color] on dry-fire screens). */
@Composable
fun TcSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    color: Color = Tc.Live,
) {
    Box(
        modifier
            .size(46.dp, 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (checked) color else Tc.Surface3)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .semantics { if (description != null) contentDescription = description },
    ) {
        Box(
            Modifier
                .offset(x = if (checked) 22.dp else 4.dp, y = 4.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) Tc.OnLive else Tc.Muted)
        )
    }
}

/** A settings row: title + optional subtitle on the left, [trailing] on the right. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    leading: ImageVector? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leading != null) Icon(leading, null, tint = Tc.Live, modifier = Modifier.padding(end = 4.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = TcText.rowTitle)
            if (subtitle != null) Text(subtitle, style = TcText.rowSub, modifier = Modifier.padding(top = 1.dp))
        }
        trailing()
    }
}

/**
 * Slider in the mockups' style (4 dp rail, orange fill, light thumb with an orange halo).
 * [value] and the callback are 0..1; [ticks] are labels under the rail at fractions.
 */
@Composable
fun TcSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
    ticks: List<Pair<Float, String>> = emptyList(),
    description: String? = null,
    color: Color = Tc.Live,
) {
    TcRangeSliderImpl(null, value, { _, b -> onValueChange(b) }, modifier, onValueChangeFinished, ticks, description, color)
}

@Composable
fun TcRangeSlider(
    low: Float,
    high: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
    ticks: List<Pair<Float, String>> = emptyList(),
    description: String? = null,
) {
    TcRangeSliderImpl(low, high, { a, b -> onChange(a ?: 0f, b) }, modifier, onValueChangeFinished, ticks, description, Tc.Live)
}

@Composable
private fun TcRangeSliderImpl(
    low: Float?,
    high: Float,
    onChange: (Float?, Float) -> Unit,
    modifier: Modifier,
    onFinished: () -> Unit,
    ticks: List<Pair<Float, String>>,
    description: String?,
    color: Color,
) {
    val lo by rememberUpdatedState(low)
    val hi by rememberUpdatedState(high)
    val change by rememberUpdatedState(onChange)
    val finished by rememberUpdatedState(onFinished)
    val thumbR = 10.dp
    val density = LocalDensity.current
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .semantics { if (description != null) contentDescription = description }
        ) {
            val wPx = with(density) { maxWidth.toPx() }
            val rPx = with(density) { thumbR.toPx() }
            fun frac(x: Float) = ((x - rPx) / (wPx - 2 * rPx)).coerceIn(0f, 1f)
            // which thumb a gesture moves: 0 = low, 1 = high
            var active = 1
            fun apply(x: Float) {
                val f = frac(x)
                val l = lo
                if (l == null) change(null, f)
                else if (active == 0) change(minOf(f, hi), hi) else change(l, maxOf(f, l))
            }
            fun pick(x: Float) {
                val f = frac(x)
                val l = lo
                active = if (l == null) 1 else if (kotlin.math.abs(f - l) < kotlin.math.abs(f - hi) || (f < l)) 0 else 1
            }
            Canvas(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        detectTapGestures { o -> pick(o.x); apply(o.x); finished() }
                    }
                    .pointerInput(Unit) {
                        // Horizontal only: a vertical swipe that starts on a slider must scroll the screen.
                        detectHorizontalDragGestures(
                            onDragStart = { o -> pick(o.x); apply(o.x) },
                            onDragEnd = { finished() },
                            onDragCancel = { finished() },
                        ) { change, _ -> change.consume(); apply(change.position.x) }
                    }
            ) {
                val cy = size.height / 2
                val rail = 4.dp.toPx()
                val x0 = rPx
                val x1 = size.width - rPx
                fun xAt(f: Float) = x0 + (x1 - x0) * f
                drawRoundRect(Tc.Surface3, Offset(0f, cy - rail / 2), Size(size.width, rail), CornerRadius(rail / 2))
                val a = xAt(lo ?: 0f)
                val b = xAt(hi)
                drawRoundRect(color, Offset(if (lo == null) 0f else a, cy - rail / 2), Size(b - (if (lo == null) 0f else a), rail), CornerRadius(rail / 2))
                val thumbs = if (lo == null) listOf(b) else listOf(a, b)
                for (x in thumbs) {
                    drawCircle(color.copy(alpha = 0.22f), radius = rPx + 5.dp.toPx(), center = Offset(x, cy))
                    drawCircle(Tc.Ink, radius = rPx, center = Offset(x, cy))
                }
            }
        }
        if (ticks.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
                val w = maxWidth - thumbR * 2
                ticks.forEach { (f, label) ->
                    val align = when {
                        f <= 0.01f -> TextAlign.Start
                        f >= 0.99f -> TextAlign.End
                        else -> TextAlign.Center
                    }
                    val x: Dp = thumbR + w * f
                    val boxW = 60.dp
                    val left = when (align) {
                        TextAlign.Start -> x - 6.dp
                        TextAlign.End -> x - boxW + 6.dp
                        else -> x - boxW / 2
                    }
                    Text(label, Modifier.offset(x = left).width(boxW), style = TcText.axis, textAlign = align)
                }
            }
        }
    }
}

/**
 * Horizontal string timeline (s1/s2): rail from the beep, orange fill up to [fillMs], a white tick
 * per shot, a green par line with its label.
 */
@Composable
fun StringTimeline(
    shotsMs: List<Long>,
    parMs: Long?,
    fillMs: Long,
    beepLabel: String,
    parLabel: String?,
    modifier: Modifier = Modifier,
    firstShotLabel: String? = null,
    /** Par beeps before the last one (multi-par drills): thinner lines without a label. */
    earlierParsMs: List<Long> = emptyList(),
) {
    val scale = maxOf(parMs ?: 0L, shotsMs.lastOrNull() ?: 0L, fillMs, 1_000L) * 1.04f
    Box(modifier.fillMaxWidth().height(46.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val railY = 18.dp.toPx()
            val rail = 4.dp.toPx()
            fun x(ms: Long) = size.width * (ms / scale).coerceIn(0f, 1f)
            drawRoundRect(Tc.Surface3, Offset(0f, railY), Size(size.width, rail), CornerRadius(rail / 2))
            val fx = x(fillMs)
            if (fx > 0f) {
                drawRoundRect(
                    Brush.horizontalGradient(listOf(Tc.Live, Tc.LiveBright), 0f, fx.coerceAtLeast(1f)),
                    Offset(0f, railY), Size(fx, rail), CornerRadius(rail / 2),
                )
            }
            for (p in earlierParsMs) {
                val px = x(p)
                drawLine(Tc.Good.copy(alpha = 0.7f), Offset(px, 8.dp.toPx()), Offset(px, 32.dp.toPx()), strokeWidth = 1.5.dp.toPx())
            }
            if (parMs != null) {
                val px = x(parMs)
                drawLine(Tc.Good, Offset(px, 4.dp.toPx()), Offset(px, 36.dp.toPx()), strokeWidth = 2.dp.toPx())
            }
            for (t in shotsMs) {
                val sx = x(t)
                drawLine(Tc.Ink, Offset(sx, 11.dp.toPx()), Offset(sx, 29.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Text(beepLabel, Modifier.align(Alignment.TopStart).offset(y = 30.dp), style = TcText.axis)
        BoxWithConstraints(Modifier.matchParentSize()) {
            if (parMs != null && parLabel != null) {
                val px = maxWidth * (parMs / scale).coerceIn(0f, 1f)
                Text(
                    parLabel,
                    Modifier.offset(x = (px - 64.dp).coerceAtLeast(0.dp), y = (-2).dp).width(60.dp),
                    style = TcText.axis.copy(color = Tc.Good, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp),
                    textAlign = TextAlign.End,
                )
            }
            val first = shotsMs.firstOrNull()
            if (first != null && firstShotLabel != null) {
                val fx = maxWidth * (first / scale).coerceIn(0f, 1f)
                Text(
                    firstShotLabel, Modifier.offset(x = fx - 30.dp, y = 30.dp).width(60.dp),
                    style = TcText.axis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Input meter bars with a dashed threshold line (s2 running, s5 sensitivity). */
@Composable
fun MeterBars(
    bars: List<MeterBar>,
    threshold: Float,
    modifier: Modifier = Modifier,
    thresholdLabel: String? = null,
    hotColor: Color = Tc.Live,
    showThreshold: Boolean = true,
) {
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            if (bars.isEmpty()) return@Canvas
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (bars.size - 1)) / bars.size
            bars.forEachIndexed { i, b ->
                val h = maxOf(3.dp.toPx(), size.height * (if (b.hot) maxOf(b.level, threshold + 0.08f).coerceAtMost(1f) else b.level))
                drawRoundRect(
                    if (b.hot) hotColor else Tc.Surface3,
                    Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(2.dp.toPx()),
                )
            }
            if (!showThreshold) return@Canvas
            val ty = size.height * (1 - threshold)
            drawLine(
                Tc.Ink.copy(alpha = 0.8f), Offset(0f, ty), Offset(size.width, ty), strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
        }
        if (thresholdLabel != null) {
            BoxWithConstraints(Modifier.matchParentSize()) {
                Text(
                    thresholdLabel,
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = maxHeight * (1 - threshold) - 20.dp)
                        .background(Tc.Surface1)
                        .padding(horizontal = 4.dp),
                    style = TcText.pill.copy(fontSize = 12.sp),
                    color = Tc.Ink,
                )
            }
        }
    }
}
