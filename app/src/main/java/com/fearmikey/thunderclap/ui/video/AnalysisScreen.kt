package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Hud
import com.fearmikey.thunderclap.core.HudLayout
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.core.WaveWindow
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.AnalysisIssue
import com.fearmikey.thunderclap.video.LoadPhase
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.roundToInt

/** s7: player with live HUD, beep status, waveform with markers, split chips, style/export. */
@Composable
internal fun AnalysisScreen(
    vm: VideoAnalysisViewModel,
    clock: PlayerClock,
    pane: @Composable (PaneArgs) -> Unit,
    onBack: () -> Unit,
    onPick: () -> Unit,
    onStyle: () -> Unit,
    onExport: () -> Unit,
) {
    val st by vm.state.collectAsState()
    val pos = clock.position.longValue
    val duration = st.info?.durationMs?.takeIf { it > 0 } ?: vm.player.duration.coerceAtLeast(1)
    val string = st.string
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current

    var window by remember(st.uri) { mutableStateOf<WaveWindow?>(null) }
    LaunchedEffect(st.uri, st.phase) {
        if (st.phase == LoadPhase.READY && window == null) {
            window = WaveWindow.around(st.markers.beepMs, st.markers.shotsMs.lastOrNull(), duration)
        }
    }
    LaunchedEffect(pos, clock.playing) {
        val w = window ?: return@LaunchedEffect
        if (clock.playing) window = w.following(pos, duration)
    }
    var showBeepDialog by rememberSaveable { mutableStateOf(false) }
    var showParDialog by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    fun seek(ms: Long) {
        vm.player.seekTo(ms)
        clock.position.longValue = ms
    }

    Scaffold(
        containerColor = Tc.Bg,
        snackbarHost = {
            SnackbarHost(snackbar) { Snackbar(it, containerColor = Tc.Surface3, contentColor = Tc.Ink, actionColor = Tc.Live) }
        },
        topBar = {
            VideoTopBar(
                title = stringResource(R.string.video_title_default),
                subtitle = st.info?.let { i ->
                    if (i.qualityLabel.isEmpty()) stringResource(R.string.video_subtitle_short, MediaTime.whole(i.durationMs))
                    else stringResource(R.string.video_subtitle, MediaTime.whole(i.durationMs), i.qualityLabel)
                },
                onBack = onBack,
            ) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.video_more), tint = Tc.Ink) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.video_pick_another)) }, onClick = { menu = false; onPick() })
                    }
                }
            }
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RoundAction(Icons.Filled.Palette, stringResource(R.string.video_style), onStyle)
                GoButton(
                    stringResource(R.string.video_export), Icons.Filled.Movie, onExport,
                    Modifier.weight(1f), enabled = st.markers.beepMs != null,
                )
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            // s7 shows Timer + splits over the player (the timeline would sit under the controls).
            val previewStyle = if (st.style.layout == HudLayout.FULL) st.style.copy(layout = HudLayout.TIMER_SPLITS) else st.style
            pane(PaneArgs(string, st.markers.beepMs, previewStyle, showControls = true, score = st.score))
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)) {
                when {
                    st.phase == LoadPhase.DECODING -> DecodingCard(st.decodeProgress)
                    st.issue != null && st.markers.beepMs == null -> IssueCard(st.issue!!, st.maxMinutes) { vm.setBeepAt(pos) }
                    st.markers.beepMs != null -> BeepCard(
                        beepMs = st.markers.beepMs!!,
                        freqHz = st.beepFreqHz,
                        shots = string.shotCount,
                        totalMs = string.totalMs,
                        onChange = { showBeepDialog = true },
                    )
                }
                if (st.phase == LoadPhase.READY) {
                    val w = window ?: WaveWindow.around(st.markers.beepMs, st.markers.shotsMs.lastOrNull(), duration)
                    TcCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SectionLabel(stringResource(R.string.video_audio_window, MediaTime.whole(w.startMs + 500), MediaTime.whole(w.endMs + 500)), Modifier.weight(1f))
                                IconButton(onClick = { window = w.zoomed(2.0, pos, duration) }, Modifier.size(32.dp)) {
                                    Icon(Icons.Outlined.ZoomOut, stringResource(R.string.video_zoom_out), tint = Tc.Muted, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { window = w.zoomed(0.5, pos, duration) }, Modifier.size(32.dp)) {
                                    Icon(Icons.Outlined.ZoomIn, stringResource(R.string.video_zoom_in), tint = Tc.Muted, modifier = Modifier.size(20.dp))
                                }
                            }
                            WaveformScrubber(
                                envelope = vm.envelope,
                                envelopeStartMs = vm.envelopeStartMs,
                                window = w,
                                markers = st.markers,
                                playheadMs = pos,
                                onSeek = { seek(it) },
                                onRemoveShot = { i ->
                                    val n = st.markers.shotNumber(i)
                                    vm.removeShot(i)
                                    scope.launch {
                                        snackbar.currentSnackbarData?.dismiss()
                                        val msg = if (n != null) res.getString(R.string.video_shot_removed, n) else res.getString(R.string.video_marker_removed)
                                        val r = snackbar.showSnackbar(msg, res.getString(R.string.video_undo), withDismissAction = false)
                                        if (r == SnackbarResult.ActionPerformed) vm.undo()
                                    }
                                },
                                onMoveShot = { i, t, first -> vm.moveShot(i, t, first) },
                                onMoveBeep = { t, first -> vm.moveBeep(t, first) },
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.video_splits), Modifier.weight(1f))
                        Text(stringResource(R.string.video_splits_hint), fontSize = 12.sp, color = Tc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val fired = if (st.markers.beepMs != null) Hud.at(string, pos - st.markers.beepMs!!).shotsFired else 0
                    SplitChips(
                        splits = string.splitsMs,
                        current = fired - 1,
                        onChip = { i -> st.markers.beepMs?.let { b -> seek(b + string.shotsMs[i]) } },
                        onAdd = { vm.addShot(pos) },
                    )

                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.video_detection))
                        Spacer(Modifier.width(10.dp))
                        PresetChip(stringResource(R.string.video_preset_outdoor), st.preset == DetectionPreset.OUTDOOR, st.hasAudio) { vm.setPreset(DetectionPreset.OUTDOOR) }
                        Spacer(Modifier.width(8.dp))
                        PresetChip(stringResource(R.string.video_preset_indoor), st.preset == DetectionPreset.INDOOR, st.hasAudio) { vm.setPreset(DetectionPreset.INDOOR) }
                        Spacer(Modifier.weight(1f))
                        val par = st.parTimesMs.lastOrNull()
                        PresetChip(
                            if (par != null) stringResource(R.string.video_par_chip, TimeFormat.seconds(par)) else stringResource(R.string.video_par_none),
                            par != null, true,
                        ) { showParDialog = true }
                    }

                    ScoringCard(
                        score = st.score,
                        string = string,
                        fieldKey = st.uri,
                        onPowerFactor = vm::setPowerFactor,
                        onHit = vm::addHit,
                        onOfficialTime = { ms ->
                            val removed = vm.setOfficialTime(ms)
                            if (removed > 0 && ms != null) {
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    val msg = res.getString(R.string.video_official_snapped, TimeFormat.seconds(ms))
                                    val r = snackbar.showSnackbar(msg, res.getString(R.string.video_undo), withDismissAction = false, duration = SnackbarDuration.Long)
                                    if (r == SnackbarResult.ActionPerformed) vm.undo()
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
    }

    if (showBeepDialog) {
        BeepDialog(
            candidates = st.beepCandidates.map { MediaTime.precise(it.startMs(st.sampleRate.coerceAtLeast(1)) + vm.envelopeStartMs) to it.freqHz },
            selected = st.beepIndex,
            onPick = { vm.pickBeep(it); showBeepDialog = false },
            onHere = { vm.setBeepAt(pos); showBeepDialog = false },
            onDismiss = { showBeepDialog = false },
        )
    }
    if (showParDialog) {
        ParDialog(
            current = st.parTimesMs.lastOrNull(),
            onSave = { vm.setPar(if (it == null) emptyList() else listOf(it)); showParDialog = false },
            onDismiss = { showParDialog = false },
        )
    }
}

@Composable
internal fun VideoTopBar(title: String, subtitle: String?, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Tc.Bg).statusBarsPadding().height(60.dp).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Tc.Ink) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = Tc.Muted, maxLines = 1)
        }
        actions()
    }
}

@Composable
private fun DecodingCard(progress: Float) {
    TcCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(stringResource(R.string.video_decoding, (progress * 100).roundToInt()), fontWeight = FontWeight.SemiBold, color = Tc.Ink)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Tc.Live, trackColor = Tc.Surface3, drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun StatusIcon(warn: Boolean) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background((if (warn) Tc.Bad else Tc.Good).copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (warn) Icons.Filled.WarningAmber else Icons.Filled.NotificationsActive, null, tint = if (warn) Tc.Bad else Tc.Good, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun BeepCard(beepMs: Long, freqHz: Double?, shots: Int, totalMs: Long?, onChange: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    TcCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusIcon(warn = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val t = MediaTime.precise(beepMs)
                BasicText(
                    stringResource(if (freqHz != null) R.string.video_beep_found else R.string.video_beep_set, t),
                    style = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Tc.Ink),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
                )
                val shotsText = pluralStringResource(R.plurals.video_shots, shots, shots)
                val source = if (freqHz != null) stringResource(R.string.video_hz, NumberFormat.getIntegerInstance(locale).format(freqHz.roundToInt()))
                else stringResource(R.string.video_beep_manual)
                val detail = if (totalMs == null) stringResource(R.string.video_beep_detail_no_shots, source)
                else stringResource(R.string.video_beep_detail, source, shotsText, TimeFormat.seconds(totalMs))
                BasicText(
                    detail,
                    style = TextStyle(fontSize = 13.sp, color = Tc.Muted),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
                )
            }
            SmallButton(stringResource(R.string.video_change), onChange)
        }
    }
}

@Composable
private fun IssueCard(issue: AnalysisIssue, maxMinutes: Int, onSetBeep: () -> Unit) {
    val title = when (issue) {
        AnalysisIssue.NO_AUDIO -> stringResource(R.string.video_no_audio_title)
        AnalysisIssue.NO_BEEP -> stringResource(R.string.video_no_beep_title)
        AnalysisIssue.TOO_LONG -> stringResource(R.string.video_too_long_title)
    }
    val body = when (issue) {
        AnalysisIssue.NO_AUDIO -> stringResource(R.string.video_no_audio_body)
        AnalysisIssue.NO_BEEP -> stringResource(R.string.video_no_beep_body)
        AnalysisIssue.TOO_LONG ->
            if (maxMinutes > 0) pluralStringResource(R.plurals.video_too_long_body, maxMinutes, maxMinutes)
            else stringResource(R.string.video_too_long_body_unknown)
    }
    TcCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(warn = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Tc.Ink)
                    Text(body, fontSize = 13.sp, color = Tc.Muted)
                }
            }
            SmallButton(stringResource(R.string.video_set_beep_here), onSetBeep, Modifier.padding(top = 10.dp).align(Alignment.End), accent = true)
        }
    }
}

@Composable
private fun SplitChips(splits: List<Long>, current: Int, onChip: (Int) -> Unit, onAdd: () -> Unit) {
    val addLabel = stringResource(R.string.video_add_shot)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 0.dp)) {
        itemsIndexed(splits) { i, s ->
            val cur = i == current
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (cur) Tc.Live.copy(alpha = 0.12f) else Tc.Surface1)
                    .border(1.dp, if (cur) Tc.Live.copy(alpha = 0.7f) else Tc.Line, RoundedCornerShape(10.dp))
                    .clickable { onChip(i) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${i + 1}", style = Digits.label.copy(fontSize = 11.sp, letterSpacing = 1.1.sp), color = Tc.Muted)
                Text(TimeFormat.seconds(s), style = Digits.style(20), color = if (cur) Tc.Live else Tc.Ink)
            }
        }
        item {
            Box(
                Modifier
                    .size(width = 56.dp, height = 52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .drawBehind {
                        drawRoundRect(
                            Tc.Line, cornerRadius = CornerRadius(10.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, addLabel, tint = Tc.Muted) }
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Tc.Surface1, labelColor = Tc.Ink,
            selectedContainerColor = Tc.Live.copy(alpha = 0.12f), selectedLabelColor = Tc.Live,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled, selected = selected,
            borderColor = Tc.Line, selectedBorderColor = Tc.Live.copy(alpha = 0.6f), borderWidth = 1.dp, selectedBorderWidth = 1.dp,
        ),
    )
}

@Composable
private fun BeepDialog(
    candidates: List<Pair<String, Double>>,
    selected: Int,
    onPick: (Int) -> Unit,
    onHere: () -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tc.Surface1,
        title = { Text(stringResource(R.string.video_change_beep_title)) },
        text = {
            Column {
                candidates.forEachIndexed { i, (t, hz) ->
                    Text(
                        stringResource(R.string.video_candidate, t, NumberFormat.getIntegerInstance(locale).format(hz.roundToInt())),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (i == selected) Tc.Live.copy(alpha = 0.12f) else Tc.Surface1)
                            .clickable { onPick(i) }.padding(horizontal = 12.dp, vertical = 12.dp),
                        color = if (i == selected) Tc.Live else Tc.Ink,
                        style = Digits.style(18, FontWeight.Medium),
                    )
                }
                SmallButton(stringResource(R.string.video_set_beep_here), onHere, Modifier.padding(top = 12.dp), accent = true)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) } },
    )
}

@Composable
private fun ParDialog(current: Long?, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.let { TimeFormat.seconds(it) } ?: "") }
    val parsed = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 1000 }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tc.Surface1,
        title = { Text(stringResource(R.string.video_par_title)) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                label = { Text(stringResource(R.string.video_par_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = Digits.style(22),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(parsed?.let { Math.round(it * 1000) }) },
                enabled = text.isBlank() || parsed != null,
            ) { Text(stringResource(R.string.action_save), color = Tc.Live) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.video_par_clear), color = Tc.Muted) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) }
            }
        },
    )
}
