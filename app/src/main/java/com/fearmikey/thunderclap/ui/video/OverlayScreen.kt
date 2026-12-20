package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.ExportSize
import com.fearmikey.thunderclap.core.ExportSizing
import com.fearmikey.thunderclap.core.HudCorner
import com.fearmikey.thunderclap.core.HudLayout
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.ExportState
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel
import com.fearmikey.thunderclap.video.VideoShare
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** s8: overlay layout, corner, size, par result, keep audio, export progress + cancel. */
@Composable
internal fun OverlayScreen(
    vm: VideoAnalysisViewModel,
    pane: @Composable (PaneArgs) -> Unit,
    onBack: () -> Unit,
    onExport: () -> Unit,
) {
    val st by vm.state.collectAsState()
    val style = st.style
    val running = st.export is ExportState.Running || st.export is ExportState.Saving
    val context = LocalContext.current

    // Show the finished string (full HUD with the par result) like the mockup, unless already past it.
    LaunchedEffect(Unit) {
        val beep = st.markers.beepMs
        val total = st.string.totalMs
        if (beep != null && total != null && !vm.player.isPlaying && vm.player.currentPosition < beep + total) {
            vm.player.seekTo(beep + total + 300)
        }
    }
    val scroll = rememberScrollState()
    // Scroll to the progress card when an export starts (also when Export on the analysis screen
    // opened this screen), not when coming back to a finished one.
    val exportPhase = st.export::class
    var lastPhase by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(exportPhase) {
        val first = lastPhase == null
        val show = if (first) running else exportPhase != lastPhase && st.export !is ExportState.Idle
        lastPhase = exportPhase
        if (show) {
            delay(150) // let the card lay out first
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    var showParDialog by rememberSaveable { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        containerColor = Tc.Bg,
        topBar = { VideoTopBar(stringResource(R.string.video_overlay_title), null, onBack) },
        bottomBar = {
            if (!running) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val saved = st.export as? ExportState.Saved
                    if (saved != null) {
                        // Right after a save, Open and Share are what you want (they were hidden under the
                        // Export button); "Export again" is on the result card.
                        RoundAction(Icons.Filled.PlayArrow, stringResource(R.string.video_open), { VideoShare.open(context, saved.uri) })
                        GoButton(stringResource(R.string.video_share), Icons.Filled.Share, { VideoShare.share(context, saved.uri) }, Modifier.weight(1f))
                    } else {
                        GoButton(
                            stringResource(R.string.video_export), Icons.Filled.Movie, onExport,
                            Modifier.weight(1f), enabled = st.markers.beepMs != null,
                        )
                    }
                }
            }
        },
    ) { pad ->
        val landscape = LocalWindowInfo.current.containerSize.let { it.width > it.height }
        val paneArgs = PaneArgs(
            st.string, st.markers.beepMs, style, showControls = false, score = st.score, gauge = st.gauge,
            caption = if (running) stringResource(R.string.video_preview_paused) else null,
            onTap = {
                if (vm.player.isPlaying) vm.player.pause() else {
                    if (vm.player.playbackState == Player.STATE_ENDED) vm.player.seekTo(0)
                    vm.player.play()
                }
            },
        )
        val settings: @Composable () -> Unit = {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 16.dp)) {
                SectionLabel(stringResource(R.string.video_layout), Modifier.padding(start = 4.dp, bottom = 8.dp))
                LayoutSegments(style.layout, enabled = !running) { vm.setStyle(style.copy(layout = it)) }

                TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column {
                        SettingRow(
                            stringResource(R.string.video_position_title),
                            stringResource(if (style.showsSplits) R.string.video_position_hint else R.string.video_position_hint_timer),
                        ) {
                            CornerPicker(style.corner, enabled = !running) { vm.setStyle(style.copy(corner = it)) }
                        }
                        RowDivider()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.video_size), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tc.Ink, modifier = Modifier.weight(1f))
                                Text(stringResource(R.string.video_size_value, style.sizePercent), style = Digits.style(22), color = Tc.Ink)
                            }
                            val steps = (OverlayStyle.MAX_SIZE - OverlayStyle.MIN_SIZE) / OverlayStyle.SIZE_STEP - 1
                            val sliderColors = SliderDefaults.colors(
                                thumbColor = Tc.Ink, activeTrackColor = Tc.Live, inactiveTrackColor = Tc.Surface3,
                                activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
                                disabledThumbColor = Tc.Muted, disabledActiveTrackColor = Tc.Live.copy(alpha = 0.5f),
                                disabledInactiveTrackColor = Tc.Surface3,
                                disabledActiveTickColor = Color.Transparent, disabledInactiveTickColor = Color.Transparent,
                            )
                            val range = OverlayStyle.MIN_SIZE.toFloat()..OverlayStyle.MAX_SIZE.toFloat()
                            val sliderState = remember { SliderState(style.sizePercent.toFloat(), steps, trackRange = range) }
                            sliderState.value = style.sizePercent.toFloat()
                            Slider(
                                state = sliderState,
                                onValueChange = {
                                    val v = ((it / OverlayStyle.SIZE_STEP).roundToInt() * OverlayStyle.SIZE_STEP)
                                        .coerceIn(OverlayStyle.MIN_SIZE, OverlayStyle.MAX_SIZE)
                                    sliderState.value = v.toFloat()
                                    if (v != style.sizePercent) vm.setStyle(style.copy(sizePercent = v))
                                },
                                enabled = !running,
                                colors = sliderColors,
                                // Mockup slider: thin rail, round light thumb with an orange halo.
                                thumb = { _: SliderState ->
                                    Box(
                                        Modifier.size(30.dp).clip(CircleShape).background(Tc.Live.copy(alpha = 0.22f)),
                                        contentAlignment = Alignment.Center,
                                    ) { Box(Modifier.size(20.dp).clip(CircleShape).background(Tc.Ink)) }
                                },
                                track = { state: SliderState ->
                                    SliderDefaults.Track(
                                        sliderState = state, colors = sliderColors, enabled = !running,
                                        modifier = Modifier.height(4.dp),
                                        drawStopIndicator = null, drawTick = { _, _ -> }, thumbTrackGapSize = 0.dp,
                                        trackInsideCornerSize = 2.dp,
                                    )
                                },
                            )
                        }
                        RowDivider()
                        val par = st.parTimesMs.lastOrNull()
                        SettingRow(
                            stringResource(R.string.video_par_result),
                            if (par != null) stringResource(R.string.video_par_result_uses, TimeFormat.seconds(par)) else stringResource(R.string.video_par_result_none),
                        ) {
                            if (par != null) {
                                TcSwitch(style.showParResult, { vm.setStyle(style.copy(showParResult = it)) }, enabled = !running)
                            } else {
                                SmallButton(stringResource(R.string.video_set_par), { if (!running) showParDialog = true })
                            }
                        }
                        RowDivider()
                        val hasHits = !st.score.hits.isEmpty
                        SettingRow(
                            stringResource(R.string.video_score_result),
                            stringResource(if (hasHits) R.string.video_score_result_on else R.string.video_score_result_none),
                        ) {
                            TcSwitch(style.showScore && hasHits, { vm.setStyle(style.copy(showScore = it)) }, enabled = hasHits && !running)
                        }
                        RowDivider()
                        SettingRow(
                            stringResource(R.string.video_hf_gauge),
                            stringResource(if (hasHits) R.string.video_hf_gauge_on else R.string.video_hf_gauge_none),
                        ) {
                            TcSwitch(st.hfGauge && hasHits, vm::setHfGauge, enabled = hasHits && !running)
                        }
                        RowDivider()
                        SettingRow(stringResource(R.string.video_brand), stringResource(R.string.video_brand_hint)) {
                            TcSwitch(style.showBrand, { vm.setStyle(style.copy(showBrand = it)) }, enabled = !running)
                        }
                        RowDivider()
                        val audio = st.hasAudio && st.info?.hasAudio != false
                        SettingRow(stringResource(R.string.video_keep_audio), if (audio) null else stringResource(R.string.video_keep_audio_none)) {
                            TcSwitch(style.keepAudio && audio, { vm.setStyle(style.copy(keepAudio = it)) }, enabled = audio && !running)
                        }
                        RowDivider()
                        val clipMs = st.info?.durationMs ?: 0
                        val range = st.exportRange
                        SettingRow(
                            stringResource(R.string.video_trim),
                            when {
                                !st.trimToRun -> stringResource(R.string.video_trim_off, MediaTime.whole(clipMs))
                                range == null -> stringResource(R.string.video_trim_whole)
                                else -> stringResource(R.string.video_trim_on, MediaTime.whole(range.durationMs + 500), MediaTime.whole(clipMs))
                            },
                        ) {
                            TcSwitch(st.trimToRun, vm::setTrimToRun, enabled = !running)
                        }
                        RowDivider()
                        val i = st.info
                        if (i != null && ExportSizing.offersChoice(i.width, i.height)) {
                            SettingRow(stringResource(R.string.video_export_size), stringResource(R.string.video_export_size_hint)) {
                                SizeSegments(st.exportSize, enabled = !running, onPick = vm::setExportSize)
                            }
                        } else {
                            SettingRow(
                                stringResource(R.string.video_export_size),
                                stringResource(R.string.video_export_size_same, i?.let { ExportSizing.label(it.width, it.height) }.orEmpty()),
                            ) {}
                        }
                    }
                }

                val outLabel = st.info?.let { i ->
                    val (w, h) = ExportSizing.outputSize(i.width, i.height, st.exportSize)
                    ExportSizing.label(w, h).takeIf { it.isNotEmpty() }?.let { if (i.frameRate > 0 && it.endsWith("p")) "$it${i.frameRate}" else it }
                }
                val info = outLabel?.let { stringResource(R.string.video_export_info, it) } ?: stringResource(R.string.video_export_info_short)
                when (val e = st.export) {
                    is ExportState.Running -> ProgressCard(
                        title = stringResource(R.string.video_rendering, e.percent),
                        eta = e.etaMs?.let { stringResource(R.string.video_left, MediaTime.whole(it + 999)) },
                        progress = e.percent / 100f, info = info,
                        action = stringResource(R.string.video_cancel_export), onAction = { vm.cancelExport() },
                    )
                    ExportState.Saving -> ProgressCard(stringResource(R.string.video_saving), null, 1f, info, null) {}
                    is ExportState.Saved -> ResultCard(
                        stringResource(R.string.video_saved), info,
                        stringResource(R.string.video_export_again), { vm.clearExportResult(); onExport() },
                    )
                    is ExportState.Failed -> ResultCard(stringResource(R.string.video_export_failed), e.message, stringResource(R.string.video_try_again), {
                        vm.clearExportResult(); onExport()
                    }, error = true)
                    ExportState.Cancelled -> ResultCard(
                        stringResource(R.string.video_export_cancelled), stringResource(R.string.video_export_cancelled_body),
                        stringResource(R.string.video_export_again), { vm.clearExportResult(); onExport() }, muted = true,
                    )
                    ExportState.Idle -> Text(info, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
                }
            }
        }
        // The preview stays put while the settings scroll under it (it scrolled away before).
        if (landscape) {
            Row(Modifier.padding(pad).fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { pane(paneArgs) }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll)) { settings() }
            }
        } else {
            Column(Modifier.padding(pad).fillMaxSize()) {
                pane(paneArgs)
                Column(Modifier.weight(1f).verticalScroll(scroll)) { settings() }
            }
        }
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
private fun SizeSegments(selected: ExportSize, enabled: Boolean, onPick: (ExportSize) -> Unit) {
    val items = listOf(ExportSize.HD_720 to stringResource(R.string.video_size_720), ExportSize.FULL_HD_1080 to stringResource(R.string.video_size_1080))
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(3.dp)) {
        items.forEach { (s, label) ->
            val on = s == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) Tc.Ink else Tc.Surface2)
                    .selectable(on, enabled = enabled, role = Role.Tab) { onPick(s) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (on) Tc.Bg else Tc.Muted, maxLines = 1) }
        }
    }
}

@Composable
private fun LayoutSegments(selected: HudLayout, enabled: Boolean, onPick: (HudLayout) -> Unit) {
    val items = listOf(
        HudLayout.TIMER to stringResource(R.string.video_layout_timer),
        HudLayout.TIMER_SPLITS to stringResource(R.string.video_layout_splits),
        HudLayout.FULL to stringResource(R.string.video_layout_full),
    )
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tc.Surface2).padding(3.dp)) {
        items.forEach { (l, label) ->
            val on = l == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) Tc.Ink else Tc.Surface2)
                    .selectable(on, enabled = enabled, role = Role.Tab) { onPick(l) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (on) Tc.Bg else Tc.Muted, maxLines = 1) }
        }
    }
}

@Composable
private fun CornerPicker(selected: HudCorner, enabled: Boolean, onPick: (HudCorner) -> Unit) {
    val names = mapOf(
        HudCorner.TOP_LEFT to stringResource(R.string.video_corner_tl),
        HudCorner.TOP_RIGHT to stringResource(R.string.video_corner_tr),
        HudCorner.BOTTOM_LEFT to stringResource(R.string.video_corner_bl),
        HudCorner.BOTTOM_RIGHT to stringResource(R.string.video_corner_br),
    )
    Column(
        Modifier.size(width = 92.dp, height = 56.dp).clip(RoundedCornerShape(10.dp)).background(Tc.Surface2).padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(listOf(HudCorner.TOP_LEFT, HudCorner.TOP_RIGHT), listOf(HudCorner.BOTTOM_LEFT, HudCorner.BOTTOM_RIGHT)).forEach { row ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { c ->
                    val on = c == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (on) Tc.Live else Tc.Surface3)
                            .semantics { contentDescription = names.getValue(c) }
                            .selectable(on, enabled = enabled, role = Role.RadioButton) { onPick(c) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressCard(title: String, eta: String?, progress: Float, info: String, action: String?, onAction: () -> Unit) {
    TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, color = Tc.Ink, modifier = Modifier.weight(1f))
                if (eta != null) Text(eta, fontSize = 13.sp, color = Tc.Muted)
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Tc.Live, trackColor = Tc.Surface3, drawStopIndicator = {}, gapSize = 0.dp,
            )
            Text(info, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(top = 8.dp))
            if (action != null) {
                TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) { Text(action, color = Tc.Ink) }
            }
        }
    }
}

@Composable
private fun ResultCard(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    error: Boolean = false,
    muted: Boolean = false,
    primary: String? = null,
    onPrimary: () -> Unit = {},
) {
    TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        if (primary != null) {
            // Two actions: text on top, buttons below (side by side they squeezed the title).
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = if (error) Tc.Bad else if (muted) Tc.Ink else Tc.Good)
                Text(body, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.align(Alignment.End).padding(top = 10.dp)) {
                    SmallButton(action, onAction)
                    SmallButton(primary, onPrimary, Modifier.padding(start = 8.dp), icon = Icons.Filled.Share, accent = true)
                }
            }
            return@TcCard
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = if (error) Tc.Bad else if (muted) Tc.Ink else Tc.Good)
                Text(body, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(top = 4.dp))
            }
            SmallButton(action, onAction)
        }
    }
}
