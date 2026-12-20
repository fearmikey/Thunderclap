package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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

/**
 * SCORING card on the analysis screen: power factor, hit counters, optional official time and the
 * resulting points / time / hit factor. Works on any clip; no timer session needed.
 * [onOfficialTime] gets the parsed official time (null = cleared) when the field is committed.
 */
@Composable
internal fun ScoringCard(
    score: Scorecard,
    string: ShotString,
    fieldKey: Any?,
    onPowerFactor: (PowerFactor) -> Unit,
    onHit: (HitZone, Int) -> Unit,
    onOfficialTime: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    TcCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.video_scoring), Modifier.weight(1f).padding(start = 4.dp))
                PowerFactorSegments(score.powerFactor, onPowerFactor)
            }
            val zones = HitZone.entries
            zones.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { z -> HitCounter(z, score.hits.count(z), onHit, Modifier.weight(1f)) }
                }
            }
            OfficialTimeField(score.officialTimeMs, string.totalMs, fieldKey, onOfficialTime)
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

/** Tap = +1, long press or the minus strip = -1. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HitCounter(zone: HitZone, count: Int, onHit: (HitZone, Int) -> Unit, modifier: Modifier = Modifier) {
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
                .combinedClickable(onLongClick = { onHit(zone, -1) }) { onHit(zone, 1) }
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

@Composable
private fun OfficialTimeField(officialMs: Long?, videoMs: Long?, key: Any?, onCommit: (Long?) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(officialMs?.let { TimeFormat.seconds(it) } ?: "") }
    val parsed = OfficialTime.parse(text)
    val invalid = text.isNotBlank() && parsed == null
    val focus = LocalFocusManager.current
    fun commit() {
        if (text.isBlank()) { if (officialMs != null) onCommit(null) }
        else if (parsed != null && parsed != officialMs) onCommit(parsed)
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            // Clearing returns to the video time right away; a typed time applies on Done / leaving the field.
            if (it.isBlank() && officialMs != null) onCommit(null)
        },
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).onFocusChanged { if (!it.isFocused) commit() },
        label = { Text(stringResource(R.string.video_official_time)) },
        placeholder = { Text(videoMs?.let { TimeFormat.seconds(it) } ?: "", style = Digits.style(20), color = Tc.Dim) },
        supportingText = { Text(stringResource(R.string.video_official_hint)) },
        isError = invalid,
        singleLine = true,
        textStyle = Digits.style(20),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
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
