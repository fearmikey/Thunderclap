package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.HitFactor
import com.fearmikey.thunderclap.core.HitZone
import com.fearmikey.thunderclap.core.OfficialTime
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import kotlinx.coroutines.delay

/**
 * SCORING card on the analysis screen: power factor, hit counters, optional official time and the
 * resulting points / time / hit factor. Works on any clip; no timer session needed.
 * [onOfficialPreview] follows the field while typing (TIME and HF update at once); [onOfficialTime]
 * gets the parsed official time (null = cleared) when the field is committed (Done, Back, leaving it).
 */
@Composable
internal fun ScoringCard(
    score: Scorecard,
    string: ShotString,
    fieldKey: Any?,
    onPowerFactor: (PowerFactor) -> Unit,
    onHit: (HitZone, Int) -> Unit,
    onSetHits: (HitZone, Int) -> Unit,
    onOfficialPreview: (Long?) -> Unit,
    onOfficialTime: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editZone by rememberSaveable { mutableStateOf<HitZone?>(null) }
    TcCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.video_scoring), Modifier.weight(1f).padding(start = 4.dp))
                PowerFactorSegments(score.powerFactor, onPowerFactor)
            }
            val zones = HitZone.entries
            zones.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { z -> HitCounter(z, score.hits.count(z), onHit, { editZone = z }, Modifier.weight(1f)) }
                }
            }
            OfficialTimeField(score.officialTimeMs, string.totalMs, fieldKey, onOfficialPreview, onOfficialTime)
            val official = score.officialTimeMs
            val video = string.totalMs
            if (official != null && video != null && TimeFormat.seconds(official) != TimeFormat.seconds(video)) {
                Text(
                    stringResource(R.string.video_official_note, TimeFormat.seconds(official), TimeFormat.seconds(video)),
                    fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
            }
            ScoreSummary(score, string)
        }
    }
    editZone?.let { z ->
        HitCountDialog(zoneName(z), score.hits.count(z), onSave = { onSetHits(z, it); editZone = null }, onDismiss = { editZone = null })
    }
}

/** Long press on a hit zone: type the count (16 A's shouldn't take 16 taps). */
@Composable
private fun HitCountDialog(title: String, current: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    // The current count starts selected, so typing replaces it.
    var field by remember { mutableStateOf(TextFieldValue(current.toString(), TextRange(0, current.toString().length))) }
    val text = field.text
    val parsed = text.trim().toIntOrNull()?.takeIf { it in 0..999 }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tc.Surface1,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field, onValueChange = { v -> field = v.copy(text = v.text.filter(Char::isDigit).take(3)) },
                label = { Text(stringResource(R.string.video_set_hits_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { parsed?.let(onSave) }),
                textStyle = Digits.style(22),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onSave) }, enabled = parsed != null) { Text(stringResource(R.string.action_save), color = Tc.Live) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) } },
    )
}

@Composable
private fun PowerFactorSegments(selected: PowerFactor, onPick: (PowerFactor) -> Unit) {
    val items = listOf(PowerFactor.MINOR to stringResource(R.string.video_pf_minor), PowerFactor.MAJOR to stringResource(R.string.video_pf_major))
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(3.dp)) {
        items.forEach { (pf, label) ->
            val on = pf == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) Tc.Ink else Tc.Surface2)
                    .selectable(on, role = Role.Tab) { onPick(pf) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (on) Tc.Bg else Tc.Muted, maxLines = 1) }
        }
    }
}

private fun zoneColor(z: HitZone): Color = when (z) {
    HitZone.A -> Tc.Good
    HitZone.C, HitZone.D -> Tc.Ink
    HitZone.MISS, HitZone.NO_SHOOT, HitZone.PROCEDURAL -> Tc.Bad
}

@Composable
private fun zoneLabel(z: HitZone): String = stringResource(
    when (z) {
        HitZone.A -> R.string.video_zone_a
        HitZone.C -> R.string.video_zone_c
        HitZone.D -> R.string.video_zone_d
        HitZone.MISS -> R.string.video_zone_m
        HitZone.NO_SHOOT -> R.string.video_zone_ns
        HitZone.PROCEDURAL -> R.string.video_zone_p
    },
)

@Composable
private fun zoneName(z: HitZone): String = stringResource(
    when (z) {
        HitZone.A -> R.string.video_zone_a_name
        HitZone.C -> R.string.video_zone_c_name
        HitZone.D -> R.string.video_zone_d_name
        HitZone.MISS -> R.string.video_zone_m_name
        HitZone.NO_SHOOT -> R.string.video_zone_ns_name
        HitZone.PROCEDURAL -> R.string.video_zone_p_name
    },
)

/** Tap = +1, the minus strip = -1, long press = type the count. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HitCounter(zone: HitZone, count: Int, onHit: (HitZone, Int) -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val color = zoneColor(zone)
    val name = zoneName(zone)
    val shape = RoundedCornerShape(12.dp)
    val active = count > 0
    Row(
        modifier
            .height(64.dp)
            .clip(shape)
            .background(if (active) color.copy(alpha = 0.10f) else Tc.Surface2)
            .border(1.dp, if (active) color.copy(alpha = 0.55f) else Tc.Line, shape),
    ) {
        val addDesc = stringResource(R.string.video_zone_add, name)
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics { contentDescription = addDesc; stateDescription = count.toString() }
                .combinedClickable(onLongClick = onEdit) { onHit(zone, 1) }
                .padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(zoneLabel(zone), style = Digits.label.copy(fontSize = 13.sp), color = color)
            Text(count.toString(), style = Digits.style(26), color = if (active) Tc.Ink else Tc.Muted)
        }
        val removeDesc = stringResource(R.string.video_zone_remove, name)
        Box(
            Modifier
                .width(36.dp)
                .fillMaxHeight()
                .semantics { contentDescription = removeDesc }
                .clickable(enabled = count > 0) { onHit(zone, -1) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Remove, null, tint = if (count > 0) Tc.Muted else Tc.Dim)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun OfficialTimeField(officialMs: Long?, videoMs: Long?, key: Any?, onPreview: (Long?) -> Unit, onCommit: (Long?) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(officialMs?.let { TimeFormat.seconds(it) } ?: "") }
    val parsed = OfficialTime.parse(text)
    val invalid = text.isNotBlank() && parsed == null
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // Typed since the field got focus: only then does leaving it commit (and snap the markers).
    var edited by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    fun commit() {
        if (!edited) return
        edited = false
        if (text.isBlank()) onCommit(null)
        else if (parsed != null) onCommit(parsed)
    }
    // Closing the keyboard with Back (or the gesture) leaves the field focused: that must apply the
    // time too, or the hit factor silently keeps the video time.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible, focused) {
        if (focused && imeVisible) {
            imeWasVisible = true
            // Keep the field above the keyboard (the screen resizes once the keyboard is up).
            delay(250)
            bring.bringIntoView()
        } else if (focused && imeWasVisible) {
            imeWasVisible = false
            focus.clearFocus()
        } else if (!focused) {
            imeWasVisible = false
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            edited = true
            // TIME and HF follow the typed time right away (tapping away used to leave the video time
            // showing); snapping the last shot to it waits for Done, closing the keyboard or leaving.
            val p = OfficialTime.parse(it)
            if (it.isBlank()) onPreview(null) else if (p != null) onPreview(p)
        },
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).bringIntoViewRequester(bring)
            .onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused },
        label = { Text(stringResource(R.string.video_official_time)) },
        placeholder = { Text(videoMs?.let { TimeFormat.seconds(it) } ?: "", style = Digits.style(20), color = Tc.Dim) },
        supportingText = { Text(stringResource(R.string.video_official_hint)) },
        isError = invalid,
        singleLine = true,
        textStyle = Digits.style(20),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Tc.Live, focusedLabelColor = Tc.Live, cursorColor = Tc.Live),
    )
}

@Composable
private fun ScoreSummary(score: Scorecard, string: ShotString) {
    val empty = score.hits.isEmpty
    val time = score.timeMs(string)
    val hf = if (empty) null else score.hitFactor(string)
    val dash = stringResource(R.string.video_score_none)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Stat(stringResource(R.string.video_score_points), if (empty) dash else score.points.toString(), Tc.Ink, Modifier.weight(1f))
        Stat(stringResource(R.string.video_score_time), time?.let { TimeFormat.seconds(it) } ?: dash, Tc.Ink, Modifier.weight(1f))
        Stat(stringResource(R.string.video_score_hf), hf?.let { HitFactor.format(it) } ?: dash, Tc.Live, Modifier.weight(1.4f), big = true)
    }
    val mismatch = score.roundsMismatch(string)
    val hint = when {
        empty -> stringResource(R.string.video_score_empty)
        mismatch != null && mismatch != 0 -> stringResource(
            R.string.video_rounds_mismatch,
            pluralStringResource(R.plurals.video_shots, string.shotCount, string.shotCount),
            pluralStringResource(R.plurals.video_rounds, score.hits.rounds, score.hits.rounds),
        )
        else -> null
    }
    if (hint != null) {
        Text(hint, fontSize = 12.sp, color = if (empty) Tc.Muted else Tc.Bad, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier = Modifier, big: Boolean = false) {
    Column(modifier) {
        Text(label.uppercase(), style = Digits.label.copy(fontSize = 11.sp), color = Tc.Muted, maxLines = 1)
        Text(value, style = Digits.style(if (big) 28 else 22), color = color, maxLines = 1)
    }
}
