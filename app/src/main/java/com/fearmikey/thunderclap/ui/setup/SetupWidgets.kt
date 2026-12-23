package com.fearmikey.thunderclap.ui.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import com.fearmikey.thunderclap.core.VolumeCheck
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.data.DryOverConfirm
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.SetupStep
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Tc

/** Orange for live fire, cyan for dry fire. */
fun accentOf(mode: FireMode): Color = if (mode == FireMode.LIVE) Tc.Live else Tc.Dry
fun onAccentOf(mode: FireMode): Color = if (mode == FireMode.LIVE) Tc.OnLive else Tc.OnDry

/** Pale red text of the safety warning card (the mockups' #ffb3ae). */
private val WarnInk = Tc.Bad.copy(alpha = 0.45f).compositeOverInk()

private fun Color.compositeOverInk(): Color {
    val a = alpha
    return Color(red * a + Tc.Ink.red * (1 - a), green * a + Tc.Ink.green * (1 - a), blue * a + Tc.Ink.blue * (1 - a))
}

@Composable
fun stepLabel(s: SetupStep): String = stringResource(
    when (s) {
        SetupStep.SAFETY -> R.string.step_safety
        SetupStep.HEAR -> R.string.step_hear
        SetupStep.MODE -> R.string.step_mode
        SetupStep.DRILL -> R.string.step_drill
        SetupStep.GO -> R.string.step_go
    }
)

private val stepText = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.3.sp)

/** "1 HEAR ——— 2 DRILL ——— 3 GO": done steps get a check (a dash when skipped), the current one the mode's accent. */
@Composable
fun Stepper(steps: List<SetupStep>, current: SetupStep, mode: FireMode, skipped: Set<SetupStep> = emptySet()) {
    val at = steps.indexOf(current)
    // Four labeled steps need the mockups' 412 dp; narrower phones label only the current step.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val compact = steps.size > 3 && maxWidth < 400.dp
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        steps.forEachIndexed { i, s ->
            if (i > 0) Box(Modifier.weight(1f).height(2.dp).clip(RoundedCornerShape(1.dp)).background(if (i <= at) Tc.Surface3 else Tc.Line))
            val done = i < at
            val on = i == at
            val label = stepLabel(s)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val circle = Modifier.size(22.dp).clip(CircleShape)
                Box(
                    when {
                        on -> circle.background(accentOf(mode))
                        done -> circle.background(Tc.Surface3)
                        else -> circle.border(1.5.dp, Tc.Line, CircleShape)
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    if (done && s in skipped) Icon(Icons.Rounded.Remove, stringResource(R.string.cd_step_skipped, label), Modifier.size(15.dp), tint = Tc.Muted)
                    else if (done) Icon(Icons.Rounded.Check, stringResource(R.string.cd_step_done, label), Modifier.size(15.dp), tint = Tc.Ink)
                    else Text("${i + 1}", style = stepText.copy(fontSize = 12.sp, letterSpacing = 0.sp), color = if (on) onAccentOf(mode) else Tc.Dim)
                }
                if (on || !compact) {
                    Text(label, style = stepText, color = when { on -> Tc.Ink; done -> Tc.Muted; else -> Tc.Dim }, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    }
}

@Composable
fun StepHeading(title: String, sub: String? = null) {
    Text(
        title, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, lineHeight = 33.sp, color = Tc.Ink,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
    )
    if (sub != null) Text(sub, fontSize = 15.sp, lineHeight = 20.sp, color = Tc.Muted, modifier = Modifier.padding(horizontal = 4.dp))
}

/** Radio card (Outdoor/Indoor, click detection/par only). */
@Composable
fun OptionCard(
    selected: Boolean,
    mode: FireMode,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: ImageVector? = null,
    padding: Dp = 16.dp,
) {
    val accent = accentOf(mode)
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Tc.Surface1)
            .border(1.5.dp, if (selected) accent else Tc.Line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = padding, vertical = if (padding < 16.dp) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(22.dp).border(2.dp, if (selected) accent else Tc.Dim, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(accent)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = Tc.Muted, modifier = Modifier.padding(top = 1.dp))
        }
        if (trailing != null) Icon(trailing, null, tint = if (selected) accent else Tc.Muted)
    }
}

/** Safety checklist row with a cyan check box. */
@Composable
fun CheckRow(checked: Boolean, title: String, subtitle: String, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClick = onToggle).padding(horizontal = 16.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier.padding(top = 1.dp).size(26.dp).clip(shape)
                .then(if (checked) Modifier.background(Tc.Dry) else Modifier.border(2.dp, Tc.Line, shape)),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = Tc.OnDry) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink)
            Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = Tc.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun WarnCard(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Tc.Bad.copy(alpha = 0.1f))
            .border(1.dp, Tc.Bad.copy(alpha = 0.35f), shape).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Warning, null, Modifier.size(20.dp), tint = Tc.Bad)
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = WarnInk)
    }
}

@Composable
fun TipCard(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Tc.Surface1).border(1.dp, Tc.Line, shape).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = Tc.Ink)
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Muted)
    }
}

/** Bottom of a setup step: optional ghost action (Skip/Back) and the big call to action. */
@Composable
fun SetupBottomBar(
    mode: FireMode,
    cta: String,
    enabled: Boolean,
    onCta: () -> Unit,
    ghost: String? = null,
    onGhost: () -> Unit = {},
    arrow: Boolean = enabled,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ghost != null) {
            Box(
                Modifier.height(60.dp).clip(RoundedCornerShape(30.dp)).clickable(role = Role.Button, onClick = onGhost).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text(ghost, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Muted) }
        }
        val shape = RoundedCornerShape(30.dp)
        Row(
            Modifier.weight(1f).height(60.dp).clip(shape)
                .background(if (enabled) accentOf(mode) else Tc.Surface2)
                .clickable(enabled = enabled, role = Role.Button, onClick = onCta),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (enabled) onAccentOf(mode) else Tc.Dim
            Text(
                cta, color = fg, maxLines = 1, softWrap = false,
                style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 21.sp, letterSpacing = 2.9.sp),
            )
            if (arrow) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = fg)
            }
        }
    }
}

/**
 * HEAR before 3 shots were heard: what it's waiting for as plain status text (a disabled pill read as a
 * button that did nothing) and a real "Do this later" button.
 */
@Composable
fun HearBottomBar(status: String, listening: Boolean, later: String, onLater: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 10.dp, bottom = 14.dp).height(60.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (listening) Tc.Live else Tc.Dim))
        Text(
            status, color = Tc.Muted, maxLines = 2, modifier = Modifier.weight(1f),
            style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.5.sp),
        )
        val shape = RoundedCornerShape(30.dp)
        Box(
            Modifier.height(52.dp).clip(shape).border(1.5.dp, Tc.Live, shape)
                .clickable(role = Role.Button, onClick = onLater).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text(later, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, maxLines = 1) }
    }
}

/** "Phone media volume is low" note: the start beep plays on the media stream, so a muted phone is silent. */
@Composable
fun VolumeWarning(level: VolumeCheck.Level, percent: Int, modifier: Modifier = Modifier) {
    if (level == VolumeCheck.Level.OK) return
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Tc.Live.copy(alpha = 0.12f))
            .border(1.dp, Tc.Live.copy(alpha = 0.4f), shape).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val muted = level == VolumeCheck.Level.MUTED
        Icon(
            if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeDown, null,
            Modifier.size(20.dp), tint = Tc.Live,
        )
        Text(
            if (muted) stringResource(R.string.volume_muted) else stringResource(R.string.volume_low, percent),
            fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Ink,
        )
    }
}

/** The phone's media volume (0..1), re-read every second while shown (cheap; no receiver needed). */
@Composable
fun rememberMediaVolume(read: () -> Float): State<Float> = produceState(read()) {
    while (true) {
        value = read()
        delay(1_000)
    }
}

/** Dashed card outline (Quick start). */
fun Modifier.dashedBorder(color: Color, radius: Dp): Modifier = drawBehind {
    val stroke = 1.dp.toPx()
    drawRoundRect(
        color, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
    )
}

/**
 * End of a dry session. [DryOverConfirm.SAY]: "Say it out loud before you reload." with OK.
 * [DryOverConfirm.TAP]: the confirmation itself is a deliberate press on "Dry fire is over"; tapping
 * outside or Back doesn't count (onDismissRequest is ignored), so it can't be skipped by accident.
 */
@Composable
fun DryOverDialog(mode: DryOverConfirm, onOk: () -> Unit) {
    val tap = mode == DryOverConfirm.TAP
    AlertDialog(
        onDismissRequest = { if (!tap) onOk() },
        icon = { Icon(Icons.Rounded.Warning, null, tint = Tc.Bad) },
        title = { Text(stringResource(R.string.dry_over_title)) },
        text = { Text(stringResource(if (tap) R.string.dry_over_body_tap else R.string.dry_over_body)) },
        confirmButton = {
            if (tap) {
                androidx.compose.material3.Button(
                    onOk,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Tc.Dry, contentColor = Tc.OnDry),
                ) { Text(stringResource(R.string.dry_over_confirm), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
            } else {
                TextButton(onOk) { Text(stringResource(R.string.dry_over_ok)) }
            }
        },
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = !tap, dismissOnClickOutside = !tap),
        containerColor = Tc.Surface2,
    )
}

/**
 * Back while a string or rep runs. Live: stop the string (kept, like STOP) and leave; the session goes on.
 * Dry fire: leaving ends the session, so the dialog says that, in rep words. [ended]: the live string ended by
 * itself meanwhile, so it only asks whether to leave (the dry question stays true either way).
 */
@Composable
fun StopConfirmDialog(dry: Boolean, ended: Boolean, onStop: () -> Unit, onKeep: () -> Unit) {
    val (title, body, stop) = when {
        dry -> Triple(R.string.stop_confirm_title_dry, R.string.stop_confirm_body_dry, R.string.stop_confirm_end_dry)
        ended -> Triple(R.string.stop_confirm_title_ended, R.string.stop_confirm_body_ended, R.string.stop_confirm_leave)
        else -> Triple(R.string.stop_confirm_title, R.string.stop_confirm_body, R.string.stop_confirm_stop)
    }
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(title)) },
        // Same size whatever the words, so the button doesn't move from under a finger when the string ends.
        text = { Text(stringResource(body), Modifier.fillMaxWidth(), minLines = 2) },
        confirmButton = { TextButton(onStop) { Text(stringResource(stop)) } },
        dismissButton = { TextButton(onKeep) { Text(stringResource(if (ended && !dry) R.string.stop_confirm_stay else R.string.stop_confirm_keep)) } },
        containerColor = Tc.Surface2,
    )
}

/** Small outlined pill button ("Set" on the par suggestion, "Go" on Quick start uses the filled variant). */
@Composable
fun SmallButton(text: String, onClick: () -> Unit, filled: Color? = null, fg: Color = Tc.Ink) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.clip(shape)
            .then(if (filled != null) Modifier.background(filled) else Modifier.background(Tc.Surface2).border(BorderStroke(1.dp, Tc.Line), shape))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg) }
}
