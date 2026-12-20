package com.fearmikey.thunderclap.ui.setup

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.data.DryOverConfirm
import com.fearmikey.thunderclap.audio.LevelMonitor
import com.fearmikey.thunderclap.audio.meterLevel
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.DrillInfo
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.ParText
import com.fearmikey.thunderclap.core.StartMode
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.core.TimerConfig
import com.fearmikey.thunderclap.core.VolumeCheck
import com.fearmikey.thunderclap.data.AppSettings
import com.fearmikey.thunderclap.ui.components.MeterBars
import com.fearmikey.thunderclap.ui.components.Pill
import com.fearmikey.thunderclap.ui.components.SecondaryButton
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcSlider
import com.fearmikey.thunderclap.ui.components.TcSwitch
import com.fearmikey.thunderclap.ui.components.TcTint
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.ui.timer.Fmt
import com.fearmikey.thunderclap.ui.timer.drillSummary
import com.fearmikey.thunderclap.ui.timer.presetLabel
import kotlin.math.roundToInt

@Composable
private fun StepColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
}

// ---- SAFETY (g5) ----

@Composable
fun SafetyStep(checks: Int, dryOver: DryOverConfirm, onToggle: (Int) -> Unit) = StepColumn {
    StepHeading(stringResource(R.string.safety_title), stringResource(R.string.safety_sub))
    TcCard(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        val rows = listOf(
            R.string.safety_unloaded to R.string.safety_unloaded_sub,
            R.string.safety_no_ammo to R.string.safety_no_ammo_sub,
            R.string.safety_backstop to R.string.safety_backstop_sub,
        )
        rows.forEachIndexed { i, (t, s) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Tc.Line))
            val bit = 1 shl i
            CheckRow(checks and bit != 0, stringResource(t), stringResource(s)) { onToggle(bit) }
        }
    }
    when (dryOver) {
        DryOverConfirm.SAY -> WarnCard(stringResource(R.string.safety_warning), Modifier.padding(top = 14.dp))
        DryOverConfirm.TAP -> WarnCard(stringResource(R.string.safety_warning_tap), Modifier.padding(top = 14.dp))
        DryOverConfirm.OFF -> Unit
    }
}

// ---- HEAR (g2) ----

@Composable
fun HearStep(
    settings: AppSettings,
    meter: LevelMonitor.State,
    micAllowed: Boolean,
    listening: Boolean,
    heard: Int,
    calSens: Int?,
    onPreset: (DetectionPreset) -> Unit,
    onAllowMic: () -> Unit,
    onStartOver: () -> Unit,
) = StepColumn {
    StepHeading(stringResource(R.string.hear_title), stringResource(R.string.hear_sub))
    TcCard(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (!micAllowed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MicOff, null, tint = Tc.Bad)
                    Text(stringResource(R.string.hear_no_mic_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, modifier = Modifier.padding(start = 10.dp))
                }
                Text(stringResource(R.string.hear_no_mic_body), fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Muted, modifier = Modifier.padding(top = 8.dp))
                SecondaryButton(stringResource(R.string.mic_allow_meter), onAllowMic, Modifier.padding(top = 12.dp), icon = Icons.Rounded.Mic, iconTint = Tc.Live)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.hear_calibrate_label), Modifier.weight(1f))
                if (listening && meter.running) Pill(stringResource(R.string.pill_listening), Tc.Live, TcTint.Live, icon = Icons.Rounded.Mic)
            }
            MeterBars(
                if (listening) meter.bars else emptyList(), meterLevel(DetectionConfig(sensitivity = 10).thresholdDbfs),
                Modifier.padding(top = 12.dp).height(90.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                for (i in 1..3) ShotPip(i, i <= heard)
            }
            Text(
                if (calSens != null) stringResource(R.string.hear_done, calSens) else stringResource(R.string.hear_progress, heard),
                fontSize = 13.sp, color = Tc.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            if (meter.failed && listening) {
                Text(stringResource(R.string.mic_failed_meter), fontSize = 13.sp, color = Tc.Bad, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            if (calSens == null) {
                Text(
                    stringResource(R.string.hear_later_note, presetLabel(settings.livePreset), settings.liveDetection.sensitivity),
                    fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Muted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            if (calSens != null) {
                Text(
                    stringResource(R.string.hear_start_over), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tc.Live,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clickable(role = Role.Button, onClick = onStartOver).padding(6.dp),
                )
            }
        }
    }
    Text(stringResource(R.string.hear_where), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val indoor = settings.livePreset == DetectionPreset.INDOOR
        OptionCard(!indoor, FireMode.LIVE, stringResource(R.string.preset_outdoor), { onPreset(DetectionPreset.OUTDOOR) }, Modifier.weight(1f), stringResource(R.string.hear_outdoor_sub), padding = 12.dp)
        OptionCard(indoor, FireMode.LIVE, stringResource(R.string.preset_indoor), { onPreset(DetectionPreset.INDOOR) }, Modifier.weight(1f), stringResource(R.string.hear_indoor_sub), padding = 12.dp)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun ShotPip(n: Int, on: Boolean) {
    val m = Modifier.size(54.dp).clip(CircleShape)
    Box(
        if (on) m.background(TcTint.Live).border(2.dp, Tc.Live, CircleShape) else m.dashedBorder(Tc.Line, 27.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 18.sp), color = if (on) Tc.Live else Tc.Dim)
    }
}

// ---- MODE (g6) ----

@Composable
fun ModeStep(
    drill: Drill,
    settings: AppSettings,
    meter: LevelMonitor.State,
    micAllowed: Boolean,
    clickDb: Int?,
    onClick: (Boolean) -> Unit,
    onAutoRepeat: (Boolean) -> Unit,
    onRest: (Long) -> Unit,
    onAllowMic: () -> Unit,
) = StepColumn {
    StepHeading(stringResource(R.string.mode_title), stringResource(R.string.mode_sub))
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OptionCard(drill.clickDetection, FireMode.DRY, stringResource(R.string.mode_click), { onClick(true) }, Modifier.fillMaxWidth(), stringResource(R.string.mode_click_sub), trailing = Icons.Rounded.Hearing)
        OptionCard(!drill.clickDetection, FireMode.DRY, stringResource(R.string.mode_par), { onClick(false) }, Modifier.fillMaxWidth(), stringResource(R.string.mode_par_sub), trailing = Icons.Rounded.Notifications)
    }
    if (drill.clickDetection) {
        TcCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(stringResource(R.string.mode_test_label), Modifier.weight(1f))
                    if (clickDb != null) Pill(stringResource(R.string.mode_heard), Tc.Dry, TcTint.Dry, icon = Icons.Rounded.CheckCircle)
                }
                if (!micAllowed) {
                    SecondaryButton(stringResource(R.string.mic_allow_meter), onAllowMic, Modifier.padding(top = 12.dp), icon = Icons.Rounded.Mic, iconTint = Tc.Dry)
                } else {
                    MeterBars(meter.bars, 0f, Modifier.padding(top = 12.dp).height(60.dp), hotColor = Tc.Dry, showThreshold = false)
                    val sens = settings.dryDetection.sensitivity
                    Text(
                        if (clickDb != null) stringResource(R.string.mode_heard_at, kotlin.math.abs(clickDb), sens) else stringResource(R.string.mode_waiting, sens),
                        fontSize = 13.sp, color = Tc.Muted, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
    TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.mode_auto_repeat), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tc.Ink)
                val restS = (drill.restMs / 1000).toInt()
                Text(
                    if (drill.autoRepeat) stringResource(R.string.mode_auto_repeat_sub, restS) else stringResource(R.string.mode_auto_repeat_off),
                    fontSize = 13.sp, color = Tc.Muted,
                )
            }
            TcSwitch(drill.autoRepeat, onAutoRepeat, description = stringResource(R.string.mode_auto_repeat), color = Tc.Dry)
        }
        if (drill.autoRepeat) {
            // 2-30 s rest between reps.
            TcSlider(
                ((drill.restMs / 1000f) - 2f) / 28f, { v -> onRest(((2 + v * 28).roundToInt() * 1000).toLong()) },
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), color = Tc.Dry,
                description = stringResource(R.string.mode_auto_repeat),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
}

// ---- DRILL (g3) ----

@Composable
fun DrillStep(
    mode: FireMode,
    drills: List<Drill>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onEditPar: (String) -> Unit,
    onEditDrill: () -> Unit,
    onBuildOwn: () -> Unit,
) = StepColumn {
    StepHeading(stringResource(R.string.drill_step_title), stringResource(R.string.drill_step_sub))
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        drills.forEach { d -> DrillChoice(d, d.id == selectedId, mode, onClick = { onSelect(d.id) }, onEditPar = { onSelect(d.id); onEditPar(d.id) }) }
    }
    val selected = drills.firstOrNull { it.id == selectedId }
    if (selected != null) {
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).clickable(role = Role.Button, onClick = onEditDrill).padding(horizontal = 4.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Edit, null, tint = accentOf(mode))
            Text(
                stringResource(R.string.drill_edit_selected, selected.name), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = accentOf(mode), modifier = Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onBuildOwn).padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, null, tint = accentOf(mode))
        Text(stringResource(R.string.drill_build_own), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = accentOf(mode), modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
fun drillDescription(d: Drill): String = when (DrillInfo.preset(d)?.id) {
    DrillPresets.billDrill.id -> stringResource(R.string.drill_desc_bill)
    DrillPresets.fast.id -> stringResource(R.string.drill_desc_fast)
    DrillPresets.elPresidente.id -> stringResource(R.string.drill_desc_elpres)
    DrillPresets.mozambique.id -> stringResource(R.string.drill_desc_moz)
    DrillPresets.drawFirstShot.id -> stringResource(R.string.drill_desc_draw)
    DrillPresets.freeTimer.id -> stringResource(R.string.drill_desc_free, (TimerConfig().silenceTimeoutMs / 1000).toInt())
    else -> drillSummary(d).text
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrillChoice(d: Drill, selected: Boolean, mode: FireMode, onClick: () -> Unit, onEditPar: () -> Unit) {
    val accent = accentOf(mode)
    val shape = RoundedCornerShape(16.dp)
    // The mode's last drill may sit below the fold (dry fire defaults to the last preset): show it on entry.
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { if (selected) view.bringIntoView() }
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(view).clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Tc.Surface1)
            .border(1.5.dp, if (selected) accent else Tc.Line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, modifier = Modifier.weight(1f))
            // The par is its own button: tap it to change the goal right here.
            val par = d.parTimesMs.lastOrNull()
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Tc.Surface2).border(1.dp, Tc.Line, RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.cd_edit_par), onClick = onEditPar)
                    .padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    par?.let { ParText.of(d.parTimesMs) } ?: stringResource(R.string.drill_no_par_value),
                    style = Digits.style(20), color = if (par != null) Tc.Good else Tc.Muted,
                )
                Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp), tint = Tc.Muted)
            }
        }
        Text(drillDescription(d), fontSize = 13.sp, lineHeight = 17.sp, color = Tc.Muted, modifier = Modifier.padding(top = 3.dp))
        val tags = buildList {
            add(if (d.expectedShots > 0) pluralStringResource(R.plurals.tag_shots, d.expectedShots, d.expectedShots) else stringResource(R.string.tag_any))
            add(
                stringResource(
                    when (d.startMode) {
                        StartMode.RANDOM -> R.string.tag_random_start
                        StartMode.FIXED -> R.string.tag_fixed_start
                        StartMode.INSTANT -> R.string.tag_instant_start
                    }
                )
            )
            if (DrillInfo.hasReload(d)) add(stringResource(R.string.tag_reload))
            if (d.autoRepeat) add(stringResource(R.string.tag_auto_reps))
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach {
                Text(
                    it, color = Tc.Muted, maxLines = 1,
                    style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.9.sp),
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Tc.Surface2).padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
    }
}

// ---- GO (g4) ----

@Composable
fun GoStep(
    mode: FireMode,
    drill: Drill,
    settings: AppSettings,
    showTip: Boolean,
    testPlaying: Boolean,
    mediaVolume: Float,
    onEditDrill: () -> Unit,
    onEditPar: () -> Unit,
    onCalibrate: () -> Unit,
    onTestBeep: () -> Unit,
    onStart: () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    // The mockup's 200 dp START fits a 915 dp tall screen; shorter phones get a smaller one so the hint stays visible.
    val short = maxHeight < 720.dp
    Column(Modifier.fillMaxWidth()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        StepHeading(stringResource(if (mode == FireMode.LIVE) R.string.go_title else R.string.go_title_dry))
        val accent = accentOf(mode)
        val shape = RoundedCornerShape(22.dp)
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(shape).background(Tc.Surface1).border(1.dp, Tc.Line, shape)
                .padding(horizontal = 18.dp, vertical = 7.dp),
        ) {
            ReadyRow(stringResource(R.string.go_row_drill), drill.name, first = true, link = stringResource(R.string.go_edit), linkColor = accent, onLink = onEditDrill)
            val par = drill.parTimesMs
            // Par is one tap away, like the par button on a hardware timer: the whole row opens the editor.
            ReadyRow(
                stringResource(R.string.go_row_par),
                if (par.isEmpty()) stringResource(R.string.go_par_none) else stringResource(R.string.go_par_value, par.joinToString(" / ") { TimeFormat.seconds(it) }),
                big = par.isNotEmpty(),
                link = stringResource(R.string.go_change), linkColor = accent, onLink = onEditPar, rowClick = true,
            )
            val start = when (drill.startMode) {
                StartMode.INSTANT -> stringResource(R.string.drill_start_instant)
                StartMode.FIXED -> stringResource(R.string.drill_start_fixed, Fmt.delay(drill.fixedDelayMs))
                StartMode.RANDOM -> Fmt.delayRange(drill.randomMinMs, drill.randomMaxMs).let { (a, b) -> stringResource(R.string.drill_start_random, a, b) }
            }
            ReadyRow(
                stringResource(R.string.go_row_beep), stringResource(R.string.go_beep_value, start, (settings.beep.volume * 100).roundToInt()),
                link = stringResource(if (testPlaying) R.string.go_test_playing else R.string.go_test), linkColor = if (testPlaying) Tc.Good else accent,
                linkIcon = if (testPlaying) Icons.AutoMirrored.Rounded.VolumeUp else null, onLink = onTestBeep,
            )
            val det = settings.detection(mode)
            val label = if (mode == FireMode.LIVE) presetLabel(settings.preset(mode)) else stringResource(R.string.go_click_detection)
            val calibrate = mode == FireMode.LIVE && !settings.calibrated(mode)
            val detection = when {
                mode == FireMode.DRY && !drill.clickDetection -> stringResource(R.string.go_par_only)
                settings.calibrated(mode) -> stringResource(R.string.go_calibrated, label, det.sensitivity)
                // Next to the Calibrate link the long form gets cut off on narrow phones.
                calibrate -> stringResource(R.string.go_sensitivity_short, label, det.sensitivity)
                else -> stringResource(R.string.go_sensitivity, label, det.sensitivity)
            }
            ReadyRow(
                stringResource(R.string.go_row_detection), detection,
                link = if (calibrate) stringResource(R.string.go_calibrate) else null, linkColor = accent, onLink = onCalibrate,
            )
            if (mode == FireMode.DRY) {
                ReadyRow(
                    stringResource(R.string.go_row_reps),
                    if (drill.autoRepeat) stringResource(R.string.go_reps_auto, (drill.restMs / 1000).toInt()) else stringResource(R.string.go_reps_manual),
                )
            }
        }
        VolumeWarning(VolumeCheck.level(mediaVolume), (mediaVolume * 100).roundToInt(), Modifier.padding(top = 10.dp))
        // Par beeps only + no par: nothing would end a rep. Say so here; START opens the par editor.
        if (drill.needsPar) WarnCard(stringResource(R.string.go_par_needed), Modifier.padding(top = 10.dp))
        BigStart(
            mode, stringResource(R.string.action_start), onStart,
            Modifier.align(Alignment.CenterHorizontally).padding(top = if (short) 26.dp else 34.dp),
            diameter = if (short) 160.dp else 200.dp,
        )
        val silence = (TimerConfig().silenceTimeoutMs / 1000).toInt()
        val stops = when {
            drill.needsPar -> stringResource(R.string.go_stops_needs_par)
            !drill.listens -> stringResource(R.string.go_stops_after_par)
            drill.expectedShots > 0 -> pluralStringResource(R.plurals.go_stops_after_shots, drill.expectedShots, drill.expectedShots)
            else -> stringResource(R.string.go_stops_after_silence, silence)
        }
        val lead = stringResource(R.string.go_hint_lead)
        val em = stringResource(R.string.go_hint_em)
        val tail = stringResource(R.string.go_hint_tail)
        Text(
            buildAnnotatedString {
                append(lead)
                withStyle(SpanStyle(color = Tc.Ink, fontWeight = FontWeight.SemiBold)) { append(em) }
                append(tail)
                append("\n")
                append(stops)
            },
            fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = if (short) 28.dp else 36.dp, bottom = 12.dp),
        )
    }
    if (showTip) TipCard(Icons.Rounded.TipsAndUpdates, stringResource(R.string.go_tip), Modifier.padding(top = 8.dp, bottom = 6.dp))
    }
}

@Composable
private fun ReadyRow(
    label: String,
    value: String,
    first: Boolean = false,
    big: Boolean = false,
    link: String? = null,
    linkColor: androidx.compose.ui.graphics.Color = Tc.Live,
    linkIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onLink: () -> Unit = {},
    rowClick: Boolean = false,
) {
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(Tc.Line))
    Row(
        Modifier.fillMaxWidth().then(if (rowClick) Modifier.clickable(role = Role.Button, onClick = onLink) else Modifier).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = Tc.Muted, maxLines = 1)
        Text(
            value, color = Tc.Ink, maxLines = 1, textAlign = TextAlign.End, overflow = TextOverflow.Ellipsis,
            style = if (big) Digits.style(20) else TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (link != null) {
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onLink).padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (linkIcon != null) Icon(linkIcon, null, Modifier.size(16.dp).padding(end = 2.dp), tint = linkColor)
                Text(link, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = linkColor)
            }
        }
    }
}

/** The big round START (200 dp) with two soft rings in the accent color. */
@Composable
fun BigStart(mode: FireMode, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, diameter: Dp = 200.dp) {
    val accent = accentOf(mode)
    val fg = onAccentOf(mode)
    Box(
        modifier.size(diameter).drawBehind {
            drawCircle(accent.copy(alpha = 0.05f), radius = size.minDimension / 2 + 30.dp.toPx())
            drawCircle(accent.copy(alpha = 0.12f), radius = size.minDimension / 2 + 14.dp.toPx())
        }.clip(CircleShape).background(accent).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(if (diameter < 200.dp) 48.dp else 56.dp), tint = fg)
            Text(label, color = fg, style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = 4.7.sp))
        }
    }
}
