package com.fearmikey.thunderclap.ui.settings

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.audio.MicSources
import com.fearmikey.thunderclap.audio.meterLevel
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.ToneSynth
import com.fearmikey.thunderclap.core.VolumeCheck
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.setup.VolumeWarning
import com.fearmikey.thunderclap.ui.setup.rememberMediaVolume
import com.fearmikey.thunderclap.ui.components.MeterBars
import com.fearmikey.thunderclap.ui.components.RowDivider
import com.fearmikey.thunderclap.ui.components.SecondaryButton
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.SegmentedRow
import com.fearmikey.thunderclap.data.BeepSettings
import com.fearmikey.thunderclap.data.DryOverConfirm
import com.fearmikey.thunderclap.ui.components.SettingRow
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcChip
import com.fearmikey.thunderclap.ui.components.TcSlider
import com.fearmikey.thunderclap.ui.components.TcSwitch
import com.fearmikey.thunderclap.ui.components.TcText
import com.fearmikey.thunderclap.ui.components.TopBar
import com.fearmikey.thunderclap.ui.components.rememberMicPermission
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.ui.timer.Fmt
import com.fearmikey.thunderclap.ui.timer.presetLabel
import kotlin.math.ln
import kotlin.math.roundToInt

private val DURATIONS = listOf(150, 300, 500)

/** Beep & detection (mockup s5). Edits the detection settings of the current fire mode. */
@Composable
fun SettingsScreen(vm: TimerViewModel, onBack: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val meter by vm.levelMonitor.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val det = s.detection()
    var micAllowed by remember { mutableStateOf(MicSources.hasPermission(context) || (s.debugFileMic && MicSources.isDebuggable(context))) }
    var btDialog by remember { mutableStateOf(false) }
    var calibrating by remember { mutableStateOf(false) }
    var confirmChecklistOff by remember { mutableStateOf(false) }
    val testPlaying by vm.testBeepPlaying.collectAsStateWithLifecycle()
    val mediaVolume by rememberMediaVolume(vm::mediaVolume)
    val mic = rememberMicPermission(onResult = { micAllowed = it })
    val allowMic = { mic.request(onGranted = { micAllowed = true }) }

    // The live meter runs only while this screen is in the foreground.
    LifecycleResumeEffect(micAllowed, s.debugFileMic) {
        // Back from the app's system settings: the mic may have been turned on there.
        micAllowed = MicSources.hasPermission(context) || (s.debugFileMic && MicSources.isDebuggable(context))
        if (micAllowed) vm.levelMonitor.start()
        onPauseOrDispose { vm.levelMonitor.stop() }
    }
    LaunchedEffect(det, calibrating) { if (!calibrating) vm.levelMonitor.setConfig(det) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.settings_title), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Header(stringResource(R.string.section_start_beep))
            TcCard(Modifier.fillMaxWidth()) {
                SliderBlock(
                    stringResource(R.string.volume), stringResource(R.string.percent_value, (s.beep.volume * 100).roundToInt()),
                    s.beep.volume, { v -> vm.updateBeep { it.copy(volume = (v * 100).roundToInt() / 100f) } },
                )
                RowDivider()
                val pitchFrac = (ln(s.beep.pitchHz / 800.0) / ln(5.0)).toFloat()
                SliderBlock(
                    stringResource(R.string.pitch), stringResource(R.string.hz_value, Fmt.grouped(s.beep.pitchHz)),
                    pitchFrac, { v -> vm.updateBeep { it.copy(pitchHz = BeepSettings.snapPitch(ToneSynth.pitchForSlider(v.toDouble()))) } },
                    ticks = listOf(0f to stringResource(R.string.pitch_min), 1f to stringResource(R.string.pitch_max)),
                )
                RowDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.duration), style = TcText.rowTitle)
                    Spacer(Modifier.height(10.dp))
                    SegmentedRow(
                        DURATIONS.map { stringResource(R.string.ms_value, it) },
                        DURATIONS.indexOf(s.beep.durationMs).coerceAtLeast(0),
                        { i -> vm.updateBeep { it.copy(durationMs = DURATIONS[i]) } },
                    )
                }
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryButton(
                        stringResource(if (testPlaying) R.string.test_beep_playing else R.string.test_beep), vm::testBeep,
                        icon = Icons.AutoMirrored.Rounded.VolumeUp, iconTint = if (testPlaying) Tc.Good else Tc.Live,
                    )
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { btDialog = true }.padding(4.dp)) {
                        Text(stringResource(R.string.bt_delay), style = TcText.rowSub)
                        Text(stringResource(R.string.ms_value, s.btDelayMs), style = TcText.value.copy(fontSize = 20.sp))
                    }
                }
                VolumeWarning(
                    VolumeCheck.level(mediaVolume), (mediaVolume * 100).roundToInt(),
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            Header(stringResource(R.string.section_shot_detection))
            TcCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DetectionPreset.entries.forEach { p ->
                        TcChip(presetLabel(p), s.preset() == p, onClick = { vm.setPreset(p) })
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    ValueHeader(stringResource(R.string.sensitivity), stringResource(R.string.sensitivity_value, det.sensitivity))
                    TcSlider(
                        (det.sensitivity - 1) / 9f,
                        { v -> vm.setDetection(det.copy(sensitivity = 1 + (v * 9).roundToInt())) },
                        Modifier.padding(top = 6.dp),
                    )
                    if (micAllowed) {
                        MeterBars(meter.bars, meterLevel(det.thresholdDbfs), Modifier.padding(top = 8.dp).height(44.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text(stringResource(R.string.live_input_hint), style = TcText.rowSub, modifier = Modifier.weight(1f))
                            Text(
                                pluralStringResource(R.plurals.hits, meter.hits, meter.hits),
                                style = TcText.rowSub.copy(color = Tc.Live, fontWeight = FontWeight.SemiBold),
                            )
                        }
                    } else {
                        SecondaryButton(
                            stringResource(R.string.mic_allow_meter), allowMic,
                            Modifier.padding(top = 10.dp), icon = Icons.Rounded.Mic, iconTint = Tc.Live,
                        )
                    }
                }
                RowDivider()
                SliderBlock(
                    stringResource(R.string.echo_rejection), stringResource(R.string.ms_value, det.echoMs),
                    det.echoMs / 200f, { v -> vm.setDetection(det.copy(echoMs = ((v * 200) / 5).roundToInt() * 5)) },
                )
                RowDivider()
                SettingRow(
                    stringResource(R.string.calibrate), subtitle = stringResource(R.string.calibrate_sub), leading = Icons.Rounded.AutoFixHigh,
                    onClick = if (micAllowed) ({ calibrating = true }) else ({ mic.request(onGranted = { micAllowed = true; calibrating = true }) }),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tc.Muted)
                }
            }
            Header(stringResource(R.string.section_dry_fire))
            TcCard(Modifier.fillMaxWidth()) {
                SettingRow(stringResource(R.string.setting_safety_checklist), subtitle = stringResource(R.string.setting_safety_checklist_sub)) {
                    TcSwitch(
                        s.drySafetyChecklist, { on -> if (on) vm.setDrySafetyChecklist(true) else confirmChecklistOff = true },
                        description = stringResource(R.string.setting_safety_checklist), color = Tc.Dry,
                    )
                }
                RowDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.setting_dry_over), style = TcText.rowTitle)
                    Text(
                        stringResource(
                            when (s.dryOver) {
                                DryOverConfirm.SAY -> R.string.setting_dry_over_sub_say
                                DryOverConfirm.TAP -> R.string.setting_dry_over_sub_tap
                                DryOverConfirm.OFF -> R.string.setting_dry_over_sub_off
                            },
                        ),
                        style = TcText.rowSub,
                    )
                    Spacer(Modifier.height(10.dp))
                    SegmentedRow(
                        listOf(
                            stringResource(R.string.dry_over_mode_say),
                            stringResource(R.string.dry_over_mode_tap),
                            stringResource(R.string.dry_over_mode_off),
                        ),
                        DryOverConfirm.entries.indexOf(s.dryOver),
                        { i -> vm.setDryOver(DryOverConfirm.entries[i]) },
                    )
                }
            }
            Header(stringResource(R.string.section_setup))
            TcCard(Modifier.fillMaxWidth()) {
                val done = stringResource(R.string.setting_show_steps_done)
                SettingRow(
                    stringResource(R.string.setting_show_steps), subtitle = stringResource(R.string.setting_show_steps_sub),
                    leading = Icons.Rounded.Replay,
                    onClick = {
                        vm.resetSetupSteps()
                        Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tc.Muted)
                }
            }
            if (MicSources.isDebuggable(context)) {
                Spacer(Modifier.height(12.dp))
                TcCard(Modifier.fillMaxWidth()) {
                    SettingRow(stringResource(R.string.debug_file_mic)) {
                        TcSwitch(s.debugFileMic, { on ->
                            vm.setDebugFileMic(on)
                            micAllowed = MicSources.hasPermission(context) || on
                            vm.levelMonitor.stop()
                        }, description = stringResource(R.string.debug_file_mic))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (btDialog) BtDelayDialog(s.btDelayMs, onDismiss = { btDialog = false }, onSet = vm::setBtDelay)
    if (calibrating) CalibrationDialog(vm, det, onDismiss = { calibrating = false })
    if (confirmChecklistOff) {
        AlertDialog(
            onDismissRequest = { confirmChecklistOff = false },
            title = { Text(stringResource(R.string.checklist_off_title)) },
            text = { Text(stringResource(R.string.checklist_off_body)) },
            confirmButton = {
                TextButton({ confirmChecklistOff = false; vm.setDrySafetyChecklist(false) }) {
                    Text(stringResource(R.string.checklist_off_confirm), color = Tc.Bad)
                }
            },
            dismissButton = { TextButton({ confirmChecklistOff = false }) { Text(stringResource(R.string.checklist_keep)) } },
            containerColor = Tc.Surface2,
        )
    }
}

@Composable
private fun Header(text: String) {
    SectionLabel(text, Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp))
}

@Composable
private fun ValueHeader(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TcText.rowTitle, modifier = Modifier.weight(1f))
        Text(value, style = TcText.value)
    }
}

@Composable
private fun SliderBlock(
    title: String,
    value: String,
    fraction: Float,
    onChange: (Float) -> Unit,
    ticks: List<Pair<Float, String>> = emptyList(),
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        ValueHeader(title, value)
        TcSlider(fraction, onChange, Modifier.padding(top = 6.dp), ticks = ticks, description = title)
    }
}

@Composable
private fun BtDelayDialog(current: Int, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var v by remember { mutableIntStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bt_delay_title)) },
        text = {
            Column {
                Text(stringResource(R.string.bt_delay_body), style = TcText.rowSub)
                Text(
                    stringResource(R.string.ms_value, v), style = TcText.value, textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                TcSlider(v / 500f, { v = ((it * 500) / 10).roundToInt() * 10 })
            }
        },
        confirmButton = { TextButton({ onSet(v); onDismiss() }) { Text(stringResource(R.string.action_done)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = Tc.Surface2,
    )
}

/** Fire 3 shots; the sensitivity is set so the quietest one is 6 dB over the threshold. */
@Composable
private fun CalibrationDialog(vm: TimerViewModel, det: DetectionConfig, onDismiss: () -> Unit) {
    val meter by vm.levelMonitor.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        vm.levelMonitor.setConfig(det.copy(sensitivity = 10))
        vm.levelMonitor.resetHits()
        onDispose { vm.levelMonitor.setConfig(det) }
    }
    val peaks = meter.hitPeaks.take(3)
    val done = peaks.size >= 3
    val sens = if (done) DetectionConfig.sensitivityForPeak(peaks.min()) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AutoFixHigh, null, tint = Tc.Live) },
        title = { Text(stringResource(R.string.calibrate_title)) },
        text = {
            Column {
                Text(stringResource(R.string.calibrate_body), style = TcText.rowSub)
                MeterBars(meter.bars, meterLevel(DetectionConfig(sensitivity = 10).thresholdDbfs), Modifier.padding(top = 12.dp).height(44.dp))
                Text(
                    if (sens != null) stringResource(R.string.calibrate_result, sens, peaks.min().roundToInt())
                    else stringResource(R.string.calibrate_progress, peaks.size),
                    style = TcText.value, modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton({ sens?.let { vm.setDetection(det.copy(sensitivity = it)) }; onDismiss() }, enabled = sens != null) {
                Text(stringResource(R.string.calibrate_apply))
            }
        },
        dismissButton = {
            Row {
                TextButton({ vm.levelMonitor.resetHits() }) { Text(stringResource(R.string.calibrate_restart)) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        containerColor = Tc.Surface2,
    )
}
