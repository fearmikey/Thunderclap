package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PriorityHigh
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Hud
import com.fearmikey.thunderclap.core.HudLayout
import com.fearmikey.thunderclap.core.MarkerHint
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.core.VideoMarkers
import com.fearmikey.thunderclap.core.WaveWindow
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.AnalysisIssue
import com.fearmikey.thunderclap.video.ExportState
import com.fearmikey.thunderclap.video.LoadPhase
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.math.roundToInt

/** s7: player with live HUD, beep status, waveform with markers, split chips, style/export. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalysisScreen(
    vm: VideoAnalysisViewModel,
    clock: PlayerClock,
    pane: @Composable (PaneArgs) -> Unit,
    onBack: () -> Unit,
    onPick: () -> Unit,
    onScoredVideos: () -> Unit,
    onStyle: () -> Unit,
    onExport: () -> Unit,
) {
    val st by vm.state.collectAsState()
    val hints by vm.hints.collectAsState()
    val pos = clock.position.longValue
    val duration = st.info?.durationMs?.takeIf { it > 0 } ?: vm.player.duration.coerceAtLeast(1)
    val string = st.string
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    val landscape = LocalWindowInfo.current.containerSize.let { it.width > it.height }

    var window by remember(st.uri) { mutableStateOf<WaveWindow?>(null) }
    LaunchedEffect(st.uri, st.phase) {
        if (st.phase == LoadPhase.READY && window == null) {
            window = WaveWindow.around(st.markers.beepMs, st.markers.shotsMs.lastOrNull(), duration)
        }
    }
    // Playing: the window scrolls along. Paused: a jump (split chip, selection, seek) brings the
    // playhead into view; panning by hand doesn't move the playhead, so it isn't undone.
    LaunchedEffect(pos, clock.playing) {
        val w = window ?: return@LaunchedEffect
        window = if (clock.playing) w.following(pos, duration) else w.showing(pos, duration)
    }
    var showBeepDialog by rememberSaveable { mutableStateOf(false) }
    var showParDialog by rememberSaveable { mutableStateOf(false) }
    var confirmPreset by rememberSaveable { mutableStateOf<DetectionPreset?>(null) }
    var confirmStartOver by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    // Selected shot marker, by its media time (indices shift when markers are added or removed).
    var selectedMs by rememberSaveable(st.uri) { mutableStateOf<Long?>(null) }
    val selected = selectedMs?.let { st.markers.shotsMs.indexOf(it) } ?: -1
    // The snackbar's Undo only applies to the edit that showed it: any other change dismisses it.
    var undoFor by remember { mutableStateOf<VideoMarkers?>(null) }
    LaunchedEffect(st.markers) {
        if (undoFor != null && st.markers != undoFor) {
            undoFor = null
            snackbar.currentSnackbarData?.dismiss()
        }
    }

    fun seek(ms: Long) {
        vm.player.seekTo(ms)
        clock.position.longValue = ms
    }

    fun undoSnackbar(message: String) {
        val after = vm.state.value.markers
        undoFor = after
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            // No close button: it sat right on "Add shot", and a tap meant for it after the bar faded
            // added a shot. The bar sits over the video now and goes away by itself.
            val r = snackbar.showSnackbar(message, res.getString(R.string.video_undo), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.undoIfCurrent(after)
            if (undoFor == after) undoFor = null
        }
    }

    fun addShot(atMs: Long, seekToIt: Boolean = false) {
        val i = vm.addShot(atMs)
        val m = vm.state.value.markers
        selectedMs = m.shotsMs.getOrNull(i)
        if (seekToIt) m.shotsMs.getOrNull(i)?.let { vm.player.pause(); seek(it) }
        val n = m.shotNumber(i)
        if (n != null) undoSnackbar(res.getString(R.string.video_shot_added, n))
    }

    fun deleteSelected() {
        val i = selected.takeIf { it >= 0 } ?: return
        val n = st.markers.shotNumber(i)
        vm.removeShot(i)
        selectedMs = null
        undoSnackbar(if (n != null) res.getString(R.string.video_shot_removed, n) else res.getString(R.string.video_marker_removed))
    }

    LaunchedEffect(st.restoredAtMs) {
        val at = st.restoredAtMs ?: return@LaunchedEffect
        vm.consumeRestored()
        val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))
        // Not in this effect's coroutine: consuming the flag restarts the effect and would cancel it.
        scope.launch {
            snackbar.showSnackbar(res.getString(R.string.video_restored, whenText), withDismissAction = true, duration = SnackbarDuration.Long)
        }
    }

    val imeVisible = WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = Tc.Bg,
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
                        DropdownMenuItem(text = { Text(stringResource(R.string.video_list_title)) }, onClick = { menu = false; onScoredVideos() })
                        if (st.phase == LoadPhase.READY) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.video_start_over)) }, onClick = { menu = false; confirmStartOver = true })
                        }
                    }
                }
            }
        },
        bottomBar = {
            // Hidden while typing (official time), so the field stays in view above the keyboard.
            if (!imeVisible) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, top = if (landscape) 4.dp else 8.dp, bottom = if (landscape) 4.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RoundAction(Icons.Filled.Palette, stringResource(R.string.video_style), onStyle, compact = landscape)
                    when (val e = st.export) {
                        is ExportState.Running -> ExportProgressPill(e.percent, e.etaMs, onExport, Modifier.weight(1f), height = if (landscape) 44.dp else 60.dp)
                        ExportState.Saving -> ExportProgressPill(100, null, onExport, Modifier.weight(1f), height = if (landscape) 44.dp else 60.dp)
                        else -> GoButton(
                            stringResource(R.string.video_export), Icons.Filled.Movie, onExport,
                            Modifier.weight(1f), enabled = st.markers.beepMs != null, height = if (landscape) 44.dp else 60.dp,
                        )
                    }
                }
            }
        },
    ) { pad ->
        // s7 shows Timer + splits over the player (the timeline would sit under the controls).
        val previewStyle = if (st.style.layout == HudLayout.FULL) st.style.copy(layout = HudLayout.TIMER_SPLITS) else st.style
        val paneArgs = PaneArgs(
            string, st.markers.beepMs, previewStyle, showControls = true, score = st.score, gauge = st.gauge,
            caption = if (st.exporting) stringResource(R.string.video_preview_paused) else null,
        )
        val scroll = rememberScrollState()
        val focusManager = LocalFocusManager.current
        val content: @Composable () -> Unit = {
            // A tap on an empty part of the screen leaves the official time field (which applies it).
            Column(
                Modifier.pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
                    .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp),
            ) {
                if (st.pickedExport) PickedExportCard(onPick = onPick, onKeep = vm::dismissPickedExport)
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
                                IconButton(onClick = { vm.undo() }, Modifier.size(32.dp), enabled = st.canUndo) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.video_undo_edit), tint = if (st.canUndo) Tc.Ink else Tc.Dim, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { window = w.zoomed(2.0, w.zoomAnchor(selectedMs, pos), duration) }, Modifier.size(32.dp)) {
                                    Icon(Icons.Outlined.ZoomOut, stringResource(R.string.video_zoom_out), tint = Tc.Muted, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { window = w.zoomed(0.5, w.zoomAnchor(selectedMs, pos), duration) }, Modifier.size(32.dp)) {
                                    Icon(Icons.Outlined.ZoomIn, stringResource(R.string.video_zoom_in), tint = Tc.Muted, modifier = Modifier.size(20.dp))
                                }
                            }
                            WaveformScrubber(
                                envelope = vm.envelope,
                                envelopeStartMs = vm.envelopeStartMs,
                                window = w,
                                durationMs = duration,
                                markers = st.markers,
                                playheadMs = pos,
                                selected = selected,
                                flagged = hints.keys,
                                onSeek = { selectedMs = null; seek(it) },
                                onSelectShot = { i ->
                                    val t = st.markers.shotsMs[i]
                                    selectedMs = t
                                    vm.player.pause()
                                    seek(t)
                                },
                                onAddShotAt = { addShot(it, seekToIt = true) },
                                onMoveShot = { i, t, first ->
                                    val ni = vm.moveShot(i, t, first)
                                    selectedMs = vm.state.value.markers.shotsMs.getOrNull(ni)
                                    ni
                                },
                                onMoveShotEnd = { i ->
                                    val ni = vm.snapShot(i)
                                    selectedMs = vm.state.value.markers.shotsMs.getOrNull(ni)
                                },
                                onMoveBeep = { t, first -> vm.moveBeep(t, first) },
                                onWindow = { window = it },
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            fun selectMarker(i: Int) {
                                val t = st.markers.shotsMs.getOrNull(i) ?: return
                                selectedMs = t
                                vm.player.pause()
                                seek(t)
                            }
                            val flaggedOrder = hints.keys.sorted()
                            fun nextFlagged() {
                                val next = flaggedOrder.firstOrNull { it > selected } ?: flaggedOrder.firstOrNull() ?: return
                                selectMarker(next)
                            }
                            if (selected >= 0) {
                                SelectedShotBar(
                                    st.markers, selected, hints[selected],
                                    onDelete = { deleteSelected() }, onClose = { selectedMs = null },
                                    onNext = if (flaggedOrder.size > 1 || (flaggedOrder.size == 1 && hints[selected] == null)) ({ nextFlagged() }) else null,
                                )
                            } else if (hints.isNotEmpty()) {
                                HintsRow(hints.size, onNext = { nextFlagged() })
                            } else {
                                Text(
                                    stringResource(R.string.video_splits_hint), fontSize = 12.sp, color = Tc.Muted,
                                    modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.video_splits), Modifier.weight(1f))
                        SmallButton(stringResource(R.string.video_add_shot_short), { addShot(pos) }, icon = Icons.Filled.Add)
                    }
                    val fired = if (st.markers.beepMs != null) Hud.at(string, pos - st.markers.beepMs!!).shotsFired else 0
                    val beforeBeep = st.markers.beepMs?.let { b -> st.markers.shotsMs.count { it < b } } ?: 0
                    SplitChips(
                        splits = string.splitsMs,
                        current = fired - 1,
                        selected = selected - beforeBeep,
                        flagged = hints.keys.map { it - beforeBeep }.toSet(),
                        onChip = { i ->
                            st.markers.beepMs?.let { b ->
                                val t = b + string.shotsMs[i]
                                selectedMs = st.markers.shotsMs.firstOrNull { it == t }
                                seek(t)
                            }
                        },
                        onAdd = { addShot(pos) },
                    )

                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.video_detection), Modifier.weight(1f))
                        fun pickPreset(p: DetectionPreset) {
                            if (p == st.preset) return
                            if (st.markersEdited) confirmPreset = p else vm.setPreset(p)
                        }
                        PresetChip(stringResource(R.string.video_preset_outdoor), st.preset == DetectionPreset.OUTDOOR, st.hasAudio) { pickPreset(DetectionPreset.OUTDOOR) }
                        Spacer(Modifier.width(8.dp))
                        PresetChip(stringResource(R.string.video_preset_indoor), st.preset == DetectionPreset.INDOOR, st.hasAudio) { pickPreset(DetectionPreset.INDOOR) }
                    }
                    val par = st.parTimesMs.lastOrNull()
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.video_par_row), Modifier.weight(1f))
                        Text(
                            if (par != null) stringResource(R.string.video_par_value, TimeFormat.seconds(par)) else stringResource(R.string.video_par_not_set),
                            style = if (par != null) Digits.style(18) else TextStyle(fontSize = 14.sp),
                            color = if (par != null) Tc.Ink else Tc.Muted,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                        SmallButton(stringResource(if (par != null) R.string.video_par_change else R.string.video_par_set), { showParDialog = true })
                    }

                    ScoringCard(
                        score = st.score,
                        string = string,
                        fieldKey = st.uri,
                        onPowerFactor = vm::setPowerFactor,
                        onHit = vm::addHit,
                        onSetHits = vm::setHits,
                        onOfficialPreview = vm::previewOfficialTime,
                        onOfficialTime = { ms ->
                            val removed = vm.setOfficialTime(ms)
                            if (removed > 0 && ms != null) {
                                undoSnackbar(res.getString(R.string.video_official_snapped, TimeFormat.seconds(ms)))
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
        if (landscape) {
            // Landscape: video on the left, everything else scrolls on the right.
            Row(Modifier.padding(pad).imePadding().fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { pane(paneArgs) }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll)) { content() }
            }
        } else {
            Column(Modifier.padding(pad).imePadding().fillMaxSize().verticalScroll(scroll)) {
                pane(paneArgs)
                content()
            }
        }
    }
    // Undo bar over the top of the video (the left pane in landscape), never over the splits and
    // "Add shot": the video there takes no taps, so a tap after the bar fades can't add a shot.
    SnackbarHost(
        snackbar,
        Modifier.align(Alignment.TopStart).statusBarsPadding().padding(top = 60.dp)
            .then(if (landscape) Modifier.fillMaxWidth(0.5f) else Modifier.fillMaxWidth()),
    ) { Snackbar(it, containerColor = Tc.Surface3, contentColor = Tc.Ink, actionColor = Tc.Live) }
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
    confirmPreset?.let { p ->
        val name = stringResource(if (p == DetectionPreset.INDOOR) R.string.video_preset_indoor else R.string.video_preset_outdoor)
        AlertDialog(
            onDismissRequest = { confirmPreset = null },
            containerColor = Tc.Surface1,
            title = { Text(stringResource(R.string.video_redetect_title)) },
            text = { Text(stringResource(R.string.video_redetect_body, name)) },
            confirmButton = {
                TextButton(onClick = { confirmPreset = null; selectedMs = null; vm.setPreset(p) }) { Text(stringResource(R.string.video_redetect_confirm), color = Tc.Live) }
            },
            dismissButton = { TextButton(onClick = { confirmPreset = null }) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) } },
        )
    }
    if (confirmStartOver) {
        AlertDialog(
            onDismissRequest = { confirmStartOver = false },
            containerColor = Tc.Surface1,
            title = { Text(stringResource(R.string.video_start_over_title)) },
            text = { Text(stringResource(R.string.video_start_over_body)) },
            confirmButton = {
                TextButton(onClick = { confirmStartOver = false; selectedMs = null; vm.startOver() }) { Text(stringResource(R.string.video_start_over), color = Tc.Bad) }
            },
            dismissButton = { TextButton(onClick = { confirmStartOver = false }) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) } },
        )
    }
}

/** Under the waveform while a marker is selected: what it is, and the only way to delete it. */
@Composable
private fun hintText(h: MarkerHint): String = stringResource(
    when (h) {
        MarkerHint.AFTER_OFFICIAL -> R.string.video_hint_after_official
        MarkerHint.AFTER_STRING -> R.string.video_hint_after_string
        MarkerHint.ECHO -> R.string.video_hint_echo
        MarkerHint.QUIET -> R.string.video_hint_quiet
        MarkerHint.SHORT_SPLIT -> R.string.video_hint_short_split
    },
)

/** Under the waveform when markers are flagged and none is selected: how many, and a way to step through them. */
@Composable
private fun HintsRow(count: Int, onNext: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Bad.copy(alpha = 0.10f))
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HintBadge()
        Text(
            pluralStringResource(R.plurals.video_hints_count, count, count), fontSize = 13.sp, color = Tc.Ink,
            modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 2,
        )
        TextButton(onClick = onNext) { Text(stringResource(R.string.video_hints_show), color = Tc.Live, fontWeight = FontWeight.SemiBold) }
    }
}

/** The small "!" a flagged marker carries (same mark on the waveform and the split chips). */
@Composable
internal fun HintBadge(modifier: Modifier = Modifier) {
    Box(Modifier.then(modifier).size(16.dp).clip(RoundedCornerShape(8.dp)).background(Tc.Bad), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PriorityHigh, null, tint = Tc.Ink, modifier = Modifier.size(12.dp))
    }
}

@Composable
private fun SelectedShotBar(markers: VideoMarkers, index: Int, hint: MarkerHint?, onDelete: () -> Unit, onClose: () -> Unit, onNext: (() -> Unit)?) {
    val t = markers.shotsMs[index]
    val n = markers.shotNumber(index)
    val text = if (n != null) {
        val s = markers.toShotString()
        stringResource(R.string.video_selected_shot, n, MediaTime.precise(t), TimeFormat.seconds(s.splitsMs[n - 1]))
    } else {
        stringResource(R.string.video_selected_marker, MediaTime.precise(t))
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = Tc.Bad, fontWeight = FontWeight.SemiBold) }
            IconButton(onClick = onClose, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.video_clear_selection), tint = Tc.Muted, modifier = Modifier.size(20.dp)) }
        }
        if (hint != null || onNext != null) {
            Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hint != null) {
                    HintBadge()
                    Text(
                        stringResource(R.string.video_hint_check, hintText(hint)), fontSize = 13.sp, color = Tc.Ink,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (onNext != null) {
                    TextButton(onClick = onNext) { Text(stringResource(R.string.video_hints_next), color = Tc.Live, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** The picked clip is one of our own exports: say so before it gets a second HUD. */
@Composable
private fun PickedExportCard(onPick: () -> Unit, onKeep: () -> Unit) {
    TcCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(warn = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.video_picked_export_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Tc.Ink)
                    Text(stringResource(R.string.video_picked_export_body), fontSize = 13.sp, color = Tc.Muted)
                }
            }
            Row(Modifier.align(Alignment.End).padding(top = 8.dp)) {
                TextButton(onClick = onKeep) { Text(stringResource(R.string.video_picked_export_keep), color = Tc.Muted) }
                SmallButton(stringResource(R.string.video_picked_export_pick), onPick, Modifier.padding(start = 8.dp), accent = true)
            }
        }
    }
}

/** Bottom bar while an export renders: progress in place of the Export button; tap opens the overlay screen. */
@Composable
private fun ExportProgressPill(percent: Int, etaMs: Long?, onClick: () -> Unit, modifier: Modifier, height: androidx.compose.ui.unit.Dp) {
    val label = if (etaMs != null) stringResource(R.string.video_exporting_bar_eta, percent, MediaTime.whole(etaMs + 999))
    else stringResource(R.string.video_exporting_bar, percent)
    Box(
        modifier.height(height).clip(RoundedCornerShape(height / 2)).background(Tc.Surface2)
            .border(1.dp, Tc.Live.copy(alpha = 0.6f), RoundedCornerShape(height / 2)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Tc.Live.copy(alpha = 0.22f), size = size.copy(width = size.width * percent / 100f)) })
        Text(label, style = Digits.style(18, FontWeight.SemiBold), color = Tc.Ink, maxLines = 1)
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
private fun SplitChips(splits: List<Long>, current: Int, selected: Int, flagged: Set<Int>, onChip: (Int) -> Unit, onAdd: () -> Unit) {
    val addLabel = stringResource(R.string.video_add_shot)
    val list = rememberLazyListState()
    // Keep the playing / selected split in view.
    val focus = if (selected in splits.indices) selected else current
    LaunchedEffect(focus) { if (focus in splits.indices) list.animateScrollToItem((focus - 1).coerceAtLeast(0)) }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 0.dp)) {
        itemsIndexed(splits) { i, s ->
            val cur = i == current
            val sel = i == selected
            Box {
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (cur) Tc.Live.copy(alpha = 0.12f) else Tc.Surface1)
                    .border(if (sel) 2.dp else 1.dp, if (sel) Tc.Ink else if (cur) Tc.Live.copy(alpha = 0.7f) else Tc.Line, RoundedCornerShape(10.dp))
                    .clickable { onChip(i) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${i + 1}", style = Digits.label.copy(fontSize = 11.sp, letterSpacing = 1.1.sp), color = Tc.Muted)
                Text(TimeFormat.seconds(s), style = Digits.style(20), color = if (cur) Tc.Live else Tc.Ink)
            }
            if (i in flagged) HintBadge(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp))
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
internal fun ParDialog(current: Long?, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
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
