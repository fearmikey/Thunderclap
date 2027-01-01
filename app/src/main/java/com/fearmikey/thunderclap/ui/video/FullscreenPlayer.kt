package com.fearmikey.thunderclap.ui.video

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.PlaybackSpeed
import com.fearmikey.thunderclap.core.VideoFullscreen
import com.fearmikey.thunderclap.core.VideoMarkers
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import kotlinx.coroutines.delay

/**
 * Fullscreen player (mockup s9): the shared video pane filling the screen with the live HUD in the
 * export style, play/pause, speed, a scrub bar with beep and shot ticks, and exit. A landscape clip turns
 * the screen to landscape; the system bars hide while it is open. State lives in the ViewModel's
 * player and the route's saveable flag, so a rotation keeps position and play state.
 */
@Composable
internal fun FullscreenPlayer(
    player: Player,
    clock: PlayerClock,
    durationMs: Long,
    markers: VideoMarkers,
    landscapeVideo: Boolean,
    speed: PlaybackSpeed,
    onSpeed: () -> Unit,
    onExit: () -> Unit,
    pane: @Composable () -> Unit,
) {
    FullscreenWindow(landscapeVideo, keepScreenOn = clock.playing)

    var controls by rememberSaveable { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    fun touched() { lastTouch = System.currentTimeMillis() }

    LaunchedEffect(controls, clock.playing, scrubMs, lastTouch) {
        while (controls) {
            val since = System.currentTimeMillis() - lastTouch
            if (VideoFullscreen.shouldHide(clock.playing, scrubMs != null, since)) { controls = false; break }
            delay(250)
        }
    }

    fun togglePlay() {
        touched()
        if (player.isPlaying) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        pane()
        // Tap shows/hides the controls; double tap plays/pauses (like most phone players).
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controls = !controls; touched() },
                    onDoubleTap = { togglePlay(); controls = true },
                )
            },
        )
        AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(4.dp),
                ) {
                    ControlButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.video_exit_fullscreen), onExit)
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    // The player can report a little past the end (audio longer than video): never show more than the clip.
                    val pos = (scrubMs ?: clock.position.longValue).coerceIn(0, durationMs)
                    val scrub: @Composable (Modifier) -> Unit = { m ->
                        ScrubBar(
                            fraction = VideoFullscreen.fraction(pos, durationMs),
                            ticks = VideoFullscreen.ticks(markers, durationMs),
                            onScrub = { f ->
                                touched()
                                val ms = VideoFullscreen.scrubMs(f, durationMs)
                                scrubMs = ms
                                player.seekTo(ms)
                                clock.position.longValue = ms
                            },
                            onScrubEnd = { scrubMs = null; touched() },
                            modifier = m,
                        )
                    }
                    // Sideways there is little height: one row, so the bar stays off the gauge and the score.
                    val oneRow = LocalWindowInfo.current.containerSize.let { it.width > it.height }
                    if (!oneRow) scrub(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ControlButton(
                            if (clock.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            stringResource(if (clock.playing) R.string.video_pause else R.string.video_play),
                            ::togglePlay,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.video_position, MediaTime.precise(pos), MediaTime.whole(durationMs)),
                            style = Digits.style(15, FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            // Upright it takes what is left, so large text can't push the buttons out of the row.
                            modifier = if (oneRow) Modifier else Modifier.weight(1f),
                        )
                        if (oneRow) scrub(Modifier.weight(1f).padding(horizontal = 12.dp))
                        SpeedButton(speed, { touched(); onSpeed() }, height = 48.dp)
                        ControlButton(Icons.Filled.FullscreenExit, stringResource(R.string.video_exit_fullscreen), onExit)
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White)
    }
}

/** Slider with tick marks drawn over its track (beep white, shots blaze orange, dark edges for contrast). */
@Composable
private fun ScrubBar(fraction: Float, ticks: List<Float>, onScrub: (Float) -> Unit, onScrubEnd: () -> Unit, modifier: Modifier) {
    val scrubLabel = stringResource(R.string.video_scrub)
    Box(modifier.height(48.dp), contentAlignment = Alignment.Center) {
        Slider(
            value = fraction,
            onValueChange = onScrub,
            onValueChangeFinished = onScrubEnd,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = scrubLabel },
            colors = SliderDefaults.colors(
                thumbColor = Tc.Live, activeTrackColor = Tc.Live,
                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
            ),
        )
        // Drawn after the slider so its opaque track can't hide them; the Canvas takes no touches.
        // Material's slider insets its track by about half the thumb width on each side.
        Canvas(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 10.dp)) {
            ticks.forEachIndexed { i, f ->
                val x = size.width * f
                drawLine(Color.Black.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 5.dp.toPx())
                drawLine(if (i == 0) Color.White else Tc.Live, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

/**
 * Window side of fullscreen: hides the system bars, keeps the screen on while playing and, for a
 * landscape clip, asks for a landscape screen. Everything is restored on exit; a rotation in between
 * re-runs this with the remembered original orientation.
 */
@Composable
private fun FullscreenWindow(landscapeVideo: Boolean, keepScreenOn: Boolean) {
    val activity = LocalActivity.current
    val view = LocalView.current
    var original by rememberSaveable { mutableIntStateOf(Int.MIN_VALUE) }
    DisposableEffect(activity, landscapeVideo) {
        val window = activity?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, view) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        if (activity != null) {
            if (original == Int.MIN_VALUE) original = activity.requestedOrientation
            if (landscapeVideo) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            insets?.show(WindowInsetsCompat.Type.systemBars())
            if (activity != null && !activity.isChangingConfigurations && original != Int.MIN_VALUE) {
                activity.requestedOrientation = original
            }
        }
    }
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
}
