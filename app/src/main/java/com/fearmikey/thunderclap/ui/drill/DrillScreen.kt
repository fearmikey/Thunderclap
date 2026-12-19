package com.fearmikey.thunderclap.ui.drill

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.StartMode
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.AccentButton
import com.fearmikey.thunderclap.ui.components.RowDivider
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.SegmentedRow
import com.fearmikey.thunderclap.ui.components.SettingRow
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcChip
import com.fearmikey.thunderclap.ui.components.TcRangeSlider
import com.fearmikey.thunderclap.ui.components.TcSlider
import com.fearmikey.thunderclap.ui.components.TcSwitch
import com.fearmikey.thunderclap.ui.components.TcText
import com.fearmikey.thunderclap.ui.components.TcTint
import com.fearmikey.thunderclap.ui.components.TopBar
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.ui.timer.Fmt
import kotlin.math.roundToLong

private const val MAX_DELAY_MS = 10_000L

/** Drill setup (mockup s4): presets as chips, start signal, par times, string options. */
@Composable
fun DrillScreen(vm: TimerViewModel, onBack: () -> Unit) {
    val drills by vm.drills.collectAsStateWithLifecycle()
    val current by vm.drill.collectAsStateWithLifecycle()
    var edit by remember(current.id) { mutableStateOf(current) }
    var parDialog by remember { mutableIntStateOf(-2) } // -2 closed, -1 new, else index
    var confirmDelete by remember { mutableStateOf(false) }
    val newName = stringResource(R.string.drill_new_name, drills.size + 1)

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar(stringResource(R.string.drill_title), onBack) {
            AccentButton(stringResource(R.string.action_save), onClick = { vm.saveDrill(edit); onBack() })
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val list = if (drills.none { it.id == edit.id }) drills + edit else drills
            list.forEach { d ->
                val on = d.id == edit.id
                TcChip(
                    d.name, on, onClick = { if (drills.any { it.id == d.id }) vm.selectDrill(d.id) },
                    icon = if (on) Icons.Rounded.Bookmark else null,
                )
            }
            TcChip(stringResource(R.string.drill_new), false, onClick = {
                edit = edit.copy(id = "d" + System.currentTimeMillis(), name = newName)
            }, icon = Icons.Rounded.Add)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Header(stringResource(R.string.drill_name).uppercase())
            TcCard(Modifier.fillMaxWidth()) {
                BasicTextField(
                    value = edit.name,
                    onValueChange = { edit = edit.copy(name = it.take(40)) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tc.Ink),
                    cursorBrush = SolidColor(Tc.Live),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }

            Header(stringResource(R.string.section_start_signal))
            TcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    SegmentedRow(
                        listOf(stringResource(R.string.start_instant), stringResource(R.string.start_fixed), stringResource(R.string.start_random)),
                        edit.startMode.ordinal,
                        { edit = edit.copy(startMode = StartMode.entries[it]) },
                    )
                    Spacer(Modifier.height(18.dp))
                    when (edit.startMode) {
                        StartMode.INSTANT -> Text(stringResource(R.string.delay_instant), style = TcText.rowSub)
                        StartMode.FIXED -> {
                            ValueHeader(stringResource(R.string.delay_fixed), stringResource(R.string.seconds_value, Fmt.oneDecimal(edit.fixedDelayMs)))
                            TcSlider(
                                edit.fixedDelayMs / MAX_DELAY_MS.toFloat(),
                                { edit = edit.copy(fixedDelayMs = snap100(it)) },
                                Modifier.padding(top = 8.dp), ticks = delayTicks(),
                            )
                        }
                        StartMode.RANDOM -> {
                            ValueHeader(
                                stringResource(R.string.delay_range),
                                stringResource(R.string.seconds_range, Fmt.oneDecimal(edit.randomMinMs), Fmt.oneDecimal(edit.randomMaxMs)),
                            )
                            TcRangeSlider(
                                edit.randomMinMs / MAX_DELAY_MS.toFloat(), edit.randomMaxMs / MAX_DELAY_MS.toFloat(),
                                { a, b ->
                                    val lo = snap100(a); val hi = maxOf(lo, snap100(b))
                                    edit = edit.copy(randomMinMs = lo, randomMaxMs = hi)
                                },
                                Modifier.padding(top = 8.dp), ticks = delayTicks(),
                            )
                        }
                    }
                }
            }

            Header(stringResource(R.string.section_par_times))
            TcCard(Modifier.fillMaxWidth()) {
                edit.parTimesMs.forEachIndexed { i, p ->
                    if (i > 0) RowDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable { parDialog = i }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val first = i == 0
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(if (first) TcTint.Good else TcTint.Live),
                            contentAlignment = Alignment.Center,
                        ) { Text("${i + 1}", style = Digits.style(15, FontWeight.Bold), color = if (first) Tc.Good else Tc.Live) }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.par_n, i + 1), style = TcText.rowTitle)
                            Text(stringResource(R.string.par_beep_after, TimeFormat.seconds(p)), style = TcText.rowSub)
                        }
                        Text(TimeFormat.seconds(p), style = Digits.style(28), color = Tc.Ink)
                    }
                }
                if (edit.parTimesMs.isNotEmpty()) RowDivider()
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { parDialog = -1 }.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, tint = Tc.Live)
                    Text(stringResource(R.string.par_add), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Tc.Live)
                }
            }

            Header(stringResource(R.string.section_string))
            TcCard(Modifier.fillMaxWidth()) {
                SettingRow(
                    stringResource(R.string.expected_shots),
                    subtitle = stringResource(if (edit.expectedShots > 0) R.string.expected_shots_sub else R.string.expected_shots_none),
                ) {
                    Stepper(edit.expectedShots, { edit = edit.copy(expectedShots = it.coerceIn(0, 99)) })
                }
                RowDivider()
                SettingRow(stringResource(R.string.auto_repeat), subtitle = stringResource(R.string.auto_repeat_sub, (edit.restMs / 1000).toInt())) {
                    TcSwitch(edit.autoRepeat, { edit = edit.copy(autoRepeat = it) }, description = stringResource(R.string.auto_repeat))
                }
                if (edit.autoRepeat) {
                    TcSlider(
                        ((edit.restMs - 2_000) / 58_000f).coerceIn(0f, 1f),
                        { edit = edit.copy(restMs = 2_000 + (it * 58).roundToLong() * 1_000) },
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    )
                }
                RowDivider()
                SettingRow(stringResource(R.string.hit_factor), subtitle = stringResource(R.string.hit_factor_sub)) {
                    TcSwitch(edit.hitFactor, { edit = edit.copy(hitFactor = it) }, description = stringResource(R.string.hit_factor))
                }
                if (edit.fireMode == FireMode.DRY) {
                    RowDivider()
                    SettingRow(stringResource(R.string.click_detection), subtitle = stringResource(R.string.click_detection_sub)) {
                        TcSwitch(edit.clickDetection, { edit = edit.copy(clickDetection = it) }, description = stringResource(R.string.click_detection))
                    }
                }
            }
            if (drills.size > 1 && drills.any { it.id == edit.id }) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.drill_delete), color = Tc.Bad)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (parDialog != -2) {
        val idx = parDialog
        ParDialog(
            number = if (idx >= 0) idx + 1 else edit.parTimesMs.size + 1,
            initialMs = if (idx >= 0) edit.parTimesMs[idx] else (edit.parTimesMs.lastOrNull() ?: 0L) + 2_000,
            canDelete = idx >= 0,
            onDismiss = { parDialog = -2 },
            onDelete = { edit = edit.copy(parTimesMs = edit.parTimesMs.filterIndexed { i, _ -> i != idx }); parDialog = -2 },
            onSave = { ms ->
                val list = edit.parTimesMs.toMutableList()
                if (idx >= 0) list[idx] = ms else list += ms
                edit = edit.copy(parTimesMs = list.distinct().sorted())
                parDialog = -2
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.drill_delete_confirm, edit.name)) },
            confirmButton = { TextButton({ confirmDelete = false; vm.deleteDrill(edit.id) }) { Text(stringResource(R.string.action_delete), color = Tc.Bad) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Tc.Surface2,
        )
    }
}

private fun snap100(f: Float): Long = ((f * MAX_DELAY_MS) / 100).roundToLong() * 100

@Composable
private fun delayTicks() = listOf(
    0f to stringResource(R.string.axis_0), 0.5f to stringResource(R.string.axis_5), 1f to stringResource(R.string.axis_10s),
)

@Composable
private fun Header(text: String) {
    SectionLabel(text, Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
private fun ValueHeader(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TcText.rowTitle, modifier = Modifier.weight(1f))
        Text(value, style = TcText.value)
    }
}

@Composable
private fun Stepper(value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(Icons.Rounded.Remove, stringResource(R.string.cd_minus)) { onChange(value - 1) }
        Text(
            if (value > 0) value.toString() else stringResource(R.string.expected_shots_any),
            style = Digits.style(22), color = Tc.Ink,
            modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        StepButton(Icons.Rounded.Add, stringResource(R.string.cd_plus)) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, cd: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Tc.Surface2).border(1.dp, Tc.Line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, cd, tint = Tc.Ink) }
}

@Composable
private fun ParDialog(
    number: Int,
    initialMs: Long,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var text by remember { mutableStateOf(TimeFormat.seconds(initialMs)) }
    val ms = text.replace(',', '.').toDoubleOrNull()?.let { (it * 1000).roundToLong() }
    val valid = ms != null && ms in 100..300_000
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.par_edit_title, number)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(7) },
                singleLine = true,
                label = { Text(stringResource(R.string.par_edit_hint)) },
                isError = !valid,
                supportingText = { if (!valid) Text(stringResource(R.string.par_invalid)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton({ if (valid) onSave(ms!!) }, enabled = valid) { Text(stringResource(R.string.action_save)) } },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onDelete) { Text(stringResource(R.string.action_delete), color = Tc.Bad) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        containerColor = Tc.Surface2,
    )
}
