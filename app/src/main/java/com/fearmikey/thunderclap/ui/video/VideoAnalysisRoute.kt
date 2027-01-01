package com.fearmikey.thunderclap.ui.video

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.PlaybackSpeed
import com.fearmikey.thunderclap.core.VideoFullscreen
import com.fearmikey.thunderclap.core.VideoSession
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.ExportState
import com.fearmikey.thunderclap.video.LoadPhase
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel
import java.text.DateFormat
import java.util.Date

/**
 * Entry point of the video analysis flow (pick video -> detect beep + shots -> edit -> overlay -> export).
 * Contract for the app navigation: call this as a full screen; it calls [onBack] to leave.
 * [parTimesMs] preselects the par used for the overlay's par result (empty = none).
 * [startInList] opens on the scored videos list (from History); Back from a clip returns to it.
 */
@Composable
fun VideoAnalysisRoute(onBack: () -> Unit, parTimesMs: List<Long> = emptyList(), startInList: Boolean = false) {
    val vm: VideoAnalysisViewModel = viewModel()
    val st by vm.state.collectAsState()
    val resumable by vm.resumable.collectAsState()
    val videos by vm.videos.collectAsState()
    // The list is what shows while no clip is open (instead of the intro).
    var listOpen by rememberSaveable { mutableStateOf(startInList) }
    var leaveToList by rememberSaveable { mutableStateOf(false) }
    var missing by remember { mutableStateOf<VideoSession?>(null) }
    var overlay by rememberSaveable { mutableStateOf(false) }
    var askedPicker by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(parTimesMs) { vm.setCallerPar(parTimesMs) }

    // The ViewModel may be scoped to the activity: forget the clip when this screen really closes.
    DisposableEffect(vm) {
        onDispose {
            val changing = (context as? Activity)?.isChangingConfigurations == true
            if (!changing) vm.reset()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { overlay = false; fullscreen = false; vm.open(uri) }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))

    // First visit: the intro explains the feature (the picker used to open over it). Later visits
    // go straight to the picker, unless there are scored videos to go back to.
    LaunchedEffect(Unit) {
        val scored = vm.loadVideos()
        if (listOpen || askedPicker || st.phase != LoadPhase.EMPTY) return@LaunchedEffect
        askedPicker = true
        val first = vm.takeFirstVisit()
        vm.findResumable()
        if (!first && scored.isEmpty() && vm.state.value.phase == LoadPhase.EMPTY) pick()
    }

    // No "saved" notification while the screen is visible; the result card shows it.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> vm.setScreenVisible(true)
                Lifecycle.Event.ON_STOP -> vm.setScreenVisible(false)
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); vm.setScreenVisible(false) }
    }

    // Exports take minutes: ask once for the notification that shows progress (Android 13+),
    // then export whatever the answer.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.startExport() }
    fun export() {
        val needsAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsk) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.startExport()
    }

    val exporting = st.export is ExportState.Running || st.export is ExportState.Saving
    /** Closes the clip: back to the list when that is where it was opened (or asked for), else out. */
    fun close() {
        if (leaveToList) { listOpen = true; leaveToList = false }
        if (!listOpen || st.phase == LoadPhase.EMPTY) return onBack()
        overlay = false
        fullscreen = false
        vm.reset()
        vm.setCallerPar(parTimesMs)
    }
    fun leave() { if (exporting) confirmLeave = true else close() }
    fun leaveList() { if (startInList) onBack() else listOpen = false }
    fun resume(s: VideoSession) { overlay = false; fullscreen = false; vm.resume(s) { missing = s } }
    BackHandler {
        when {
            st.phase == LoadPhase.EMPTY && listOpen -> leaveList()
            overlay -> overlay = false
            else -> leave()
        }
    }
    BackHandler(enabled = fullscreen) { fullscreen = false }

    // One player view moved between the two screens (movableContentOf keeps the same TextureView),
    // so switching screens never swaps the decoder's output surface.
    val clock = rememberPlayerClock(vm.player)
    val duration = st.info?.durationMs?.takeIf { it > 0 } ?: 1L
    val aspect = st.info?.aspect ?: (16f / 9f)
    val playLabel = stringResource(R.string.video_play)
    val speed by vm.speed.collectAsState()
    LaunchedEffect(speed, overlay) { vm.applySpeed(if (overlay) PlaybackSpeed.NORMAL else speed) }
    val pane = remember(vm) {
        movableContentOf { args: PaneArgs, dur: Long, asp: Float ->
            val paneSpeed by vm.speed.collectAsState()
            VideoPane(
                vm.player, clock, asp, dur, args.string, args.beepMs, args.style,
                showControls = args.showControls,
                score = args.score,
                gauge = args.gauge,
                fill = args.fill,
                onFullscreen = args.onFullscreen,
                speed = paneSpeed,
                onSpeed = vm::nextSpeed,
                caption = args.caption,
                modifier = if (args.onTap != null) Modifier.clickable(onClickLabel = playLabel, onClick = args.onTap) else Modifier,
            )
        }
    }
    val showFullscreen = fullscreen && st.phase != LoadPhase.EMPTY && !overlay
    // While fullscreen is open the pane lives there; the analysis screen keeps a black placeholder
    // (and all of its own state) underneath.
    val paneSlot: @Composable (PaneArgs) -> Unit = { args ->
        if (showFullscreen) Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
        else pane(args.copy(onFullscreen = if (args.showControls) ({ fullscreen = true }) else null), duration, aspect)
    }

    Box(Modifier.fillMaxSize()) {
        // The covered screen stays composed (keeps its state) but leaves the accessibility tree.
        Box(Modifier.fillMaxSize().then(if (showFullscreen) Modifier.clearAndSetSemantics { } else Modifier)) {
            when {
                st.phase == LoadPhase.EMPTY && listOpen -> ScoredVideosScreen(
                    vm, videos,
                    onBack = { leaveList() },
                    onPick = { pick() },
                    onOpen = { resume(it) },
                )
                st.phase == LoadPhase.EMPTY -> EmptyScreen(
                    resumable = resumable,
                    scored = videos?.size ?: 0,
                    onScoredVideos = { listOpen = true },
                    onBack = onBack,
                    onPick = { pick() },
                    onContinue = { resume(it) },
                )
                overlay -> OverlayScreen(vm, paneSlot, onBack = { overlay = false }, onExport = { export() })
                else -> AnalysisScreen(
                    vm, clock, paneSlot,
                    onBack = { leave() },
                    onPick = { pick() },
                    onScoredVideos = { leaveToList = true; leave() },
                    onStyle = { vm.player.pause(); overlay = true },
                    onExport = {
                        vm.player.pause()
                        overlay = true
                        if (!exporting && st.export !is ExportState.Saved) export()
                    },
                )
            }
        }
        if (showFullscreen) {
            FullscreenPlayer(
                player = vm.player,
                clock = clock,
                durationMs = duration,
                markers = st.markers,
                landscapeVideo = st.info?.let { VideoFullscreen.wantsLandscape(it.width, it.height) } == true,
                speed = speed,
                onSpeed = vm::nextSpeed,
                onExit = { fullscreen = false },
            ) {
                pane(PaneArgs(st.string, st.markers.beepMs, st.style, showControls = false, score = st.score, gauge = st.gauge, fill = true), duration, aspect)
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false; leaveToList = false },
            containerColor = Tc.Surface1,
            title = { Text(stringResource(R.string.video_leave_title)) },
            text = { Text(stringResource(R.string.video_leave_body)) },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; vm.cancelExport(); close() }) {
                    Text(stringResource(R.string.video_leave_stop), color = Tc.Bad)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false; leaveToList = false }) { Text(stringResource(R.string.video_keep_rendering), color = Tc.Ink) }
            },
        )
    }

    missing?.let { MissingClipDialog(onPick = { missing = null; pick() }, onDismiss = { missing = null }) }
}

@Composable
private fun EmptyScreen(resumable: VideoSession?, scored: Int, onScoredVideos: () -> Unit, onBack: () -> Unit, onPick: () -> Unit, onContinue: (VideoSession) -> Unit) {
    Scaffold(containerColor = Tc.Bg, topBar = { VideoTopBar(stringResource(R.string.video_title_default), null, onBack) }) { pad ->
        // Centered while it fits; scrolls with large text, so the buttons can always be reached.
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.VideoLibrary, null, Modifier.size(56.dp), tint = Tc.Live)
            Text(stringResource(R.string.video_empty_title), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, textAlign = TextAlign.Center)
            Text(stringResource(R.string.video_empty_body), fontSize = 14.sp, color = Tc.Muted, textAlign = TextAlign.Center)
            SmallButton(stringResource(R.string.video_pick), onPick, accent = resumable == null, icon = Icons.Filled.VideoLibrary)
            if (resumable != null) {
                val shots = pluralStringResource(R.plurals.video_shots, resumable.shotCount, resumable.shotCount)
                val saved = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(resumable.savedAtMs))
                TcCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.video_continue_title), fontWeight = FontWeight.SemiBold, color = Tc.Ink)
                            Text(stringResource(R.string.video_continue_body, shots, saved), fontSize = 13.sp, color = Tc.Muted)
                        }
                        SmallButton(stringResource(R.string.video_continue), { onContinue(resumable) }, Modifier.padding(start = 8.dp), accent = true)
                    }
                }
            }
            if (scored > 0) {
                TextButton(onClick = onScoredVideos) {
                    Text(stringResource(R.string.video_list_link, scored), color = Tc.Ink, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
