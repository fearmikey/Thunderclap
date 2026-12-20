package com.fearmikey.thunderclap.ui.video

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.HudCorner
import com.fearmikey.thunderclap.core.HudLayout
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.ExportState
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel
import kotlin.math.roundToInt

/** s8: overlay layout, corner, size, par result, keep audio, export progress + cancel. */
@Composable
internal fun OverlayScreen(
    vm: VideoAnalysisViewModel,
    pane: @Composable (PaneArgs) -> Unit,
    onBack: () -> Unit,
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
    val exportPhase = st.export::class
    LaunchedEffect(exportPhase) {
        if (st.export !is ExportState.Idle) scroll.animateScrollTo(scroll.maxValue)
    }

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
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 10.dp)) {
                    GoButton(
                        stringResource(R.string.video_export), Icons.Filled.Movie, { vm.startExport() },
                        Modifier.weight(1f), enabled = st.markers.beepMs != null,
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(scroll)) {
            // No controls bar here (it would cover the HUD timeline): tap the preview to play or pause.
            pane(
                PaneArgs(st.string, st.markers.beepMs, style, showControls = false, score = st.score) {
                    if (vm.player.isPlaying) vm.player.pause() else {
                        if (vm.player.playbackState == Player.STATE_ENDED) vm.player.seekTo(0)
                        vm.player.play()
                    }
                },
            )
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 16.dp)) {
                SectionLabel(stringResource(R.string.video_layout), Modifier.padding(start = 4.dp, bottom = 8.dp))
                LayoutSegments(style.layout, enabled = !running) { vm.setStyle(style.copy(layout = it)) }

                TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column {
                        SettingRow(stringResource(R.string.video_position_title), stringResource(R.string.video_position_hint)) {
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
                            TcSwitch(style.showParResult && par != null, { vm.setStyle(style.copy(showParResult = it)) }, enabled = par != null && !running)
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
                        val audio = st.hasAudio && st.info?.hasAudio != false
                        SettingRow(stringResource(R.string.video_keep_audio), if (audio) null else stringResource(R.string.video_keep_audio_none)) {
                            TcSwitch(style.keepAudio && audio, { vm.setStyle(style.copy(keepAudio = it)) }, enabled = audio && !running)
                        }
                    }
                }

                val info = st.info?.qualityLabel?.takeIf { it.isNotEmpty() }
                    ?.let { stringResource(R.string.video_export_info, it) } ?: stringResource(R.string.video_export_info_short)
                when (val e = st.export) {
                    is ExportState.Running -> ProgressCard(
                        title = stringResource(R.string.video_rendering, e.percent),
                        eta = e.etaMs?.let { stringResource(R.string.video_left, MediaTime.whole(it + 999)) },
                        progress = e.percent / 100f, info = info,
                        action = stringResource(R.string.video_cancel_export), onAction = { vm.cancelExport() },
                    )
                    ExportState.Saving -> ProgressCard(stringResource(R.string.video_saving), null, 1f, info, null) {}
                    is ExportState.Saved -> ResultCard(stringResource(R.string.video_saved), info, stringResource(R.string.video_open)) {
                        val i = Intent(Intent.ACTION_VIEW).setDataAndType(e.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try { context.startActivity(i) } catch (_: ActivityNotFoundException) { }
                    }
                    is ExportState.Failed -> ResultCard(stringResource(R.string.video_export_failed), e.message, stringResource(R.string.video_try_again), error = true) {
                        vm.clearExportResult(); vm.startExport()
                    }
                    ExportState.Idle -> Text(info, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
                }
            }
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
private fun ResultCard(title: String, body: String, action: String, error: Boolean = false, onAction: () -> Unit) {
    TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = if (error) Tc.Bad else Tc.Good)
                Text(body, fontSize = 12.sp, color = Tc.Muted, modifier = Modifier.padding(top = 4.dp))
            }
            SmallButton(action, onAction)
        }
    }
}
