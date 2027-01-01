@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.ui.video

import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.HitFactorTimeline
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PlaybackSpeed
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.VideoFullscreen
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.video.HudLabels
import com.fearmikey.thunderclap.video.HudRenderer
import kotlinx.coroutines.delay

/** Player position (ms) and playing flag, polled at ~30 fps while playing. */
class PlayerClock(val position: MutableLongState, playing: Boolean) {
    var playing by mutableStateOf(playing)
}

@Composable
fun rememberPlayerClock(player: Player): PlayerClock {
    val clock = remember(player) { PlayerClock(mutableLongStateOf(player.currentPosition), player.isPlaying) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                clock.playing = isPlaying
                clock.position.longValue = player.currentPosition
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                clock.position.longValue = new.positionMs
            }

            override fun onPlaybackStateChanged(state: Int) {
                clock.position.longValue = player.currentPosition
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player, clock.playing) {
        while (clock.playing) {
            clock.position.longValue = player.currentPosition
            delay(33)
        }
    }
    return clock
}

/** What a screen wants the shared video pane to show (see [VideoAnalysisRoute]'s movable pane). */
data class PaneArgs(
    val string: ShotString,
    val beepMs: Long?,
    val style: OverlayStyle,
    val showControls: Boolean,
    /** Entered hits: the HUD draws the hit factor panel after the last shot. */
    val score: Scorecard? = null,
    /** The running hit factor: non-null draws the hit factor gauge. */
    val gauge: HitFactorTimeline? = null,
    /** Tap on the video (the overlay screen has no controls bar: tap toggles playback). */
    val onTap: (() -> Unit)? = null,
    /** Fill the parent (fullscreen player) instead of the 16:9 frame. */
    val fill: Boolean = false,
    /** Shows the fullscreen button in the controls bar. */
    val onFullscreen: (() -> Unit)? = null,
    /** Centered note over the video (the preview is stopped while an export renders). */
    val caption: String? = null,
)

/**
 * Mockup `.vid`: a 16:9 black frame with the video fitted inside and the HUD drawn over the
 * video rect by the same [HudRenderer] the export uses.
 */
@Composable
fun VideoPane(
    player: Player,
    clock: PlayerClock,
    videoAspect: Float,
    durationMs: Long,
    string: ShotString,
    beepMs: Long?,
    style: OverlayStyle,
    modifier: Modifier = Modifier,
    showControls: Boolean = true,
    score: Scorecard? = null,
    gauge: HitFactorTimeline? = null,
    fill: Boolean = false,
    onFullscreen: (() -> Unit)? = null,
    caption: String? = null,
    speed: PlaybackSpeed = PlaybackSpeed.NORMAL,
    onSpeed: () -> Unit = {},
) {
    val context = LocalContext.current
    val renderer = remember(context) { HudRenderer(HudLabels.from(context)) }
    // Moving the pane to the other screen (or rotating) gives it a new TextureView; a paused player
    // shows nothing there until it renders a frame again, so seek in place once the view is back
    // (seen on the emulator), and again when the new surface reports its size.
    fun showFrame() {
        if (player.isPlaying) return
        // At the very end (ended, or past the last frame when the audio runs longer) a seek in place
        // renders nothing: rotating fullscreen there left the picture black. Step back to the last frame.
        val lastFrame = (if (durationMs > 1) durationMs else player.duration) - END_STEP_BACK_MS
        val at = player.currentPosition
        player.seekTo(if (player.playbackState == Player.STATE_ENDED || (lastFrame > 0 && at > lastFrame)) lastFrame.coerceAtLeast(0) else at)
    }
    LaunchedEffect(showControls, fill) {
        repeat(2) {
            delay(600)
            showFrame()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                if (width > 0 && height > 0) showFrame()
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    // A landscape clip fills the pane, so controls drawn over it would cover the HUD's bottom panels:
    // they go under the video. A portrait clip leaves room beside it and keeps them in the frame.
    val controlsBelow = showControls && !fill && VideoFullscreen.controlsBelow(videoAspect)
    Box(
        (if (fill) modifier.fillMaxSize() else modifier.fillMaxWidth()).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // With the phone sideways the height runs out first: the frame gets smaller instead of being cut off.
        val frame = if (fill) Modifier.fillMaxSize()
        else Modifier.padding(bottom = if (controlsBelow) CONTROLS_HEIGHT else 0.dp).aspectRatio(16f / 9f)
        Box(frame, contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(videoAspect.coerceIn(0.2f, 5f))) {
                PlayerSurface(player, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
                val pos = clock.position.longValue
                Canvas(Modifier.fillMaxSize()) {
                    drawIntoCanvas { c ->
                        renderer.draw(c.nativeCanvas, size.width.toInt(), size.height.toInt(), string, pos - (beepMs ?: 0), style, beepMs != null, score, gauge)
                    }
                }
            }
            if (caption != null) {
                Text(
                    caption, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (showControls) {
            val shade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))
            PaneControls(
                player, clock, durationMs, speed, onSpeed, onFullscreen,
                Modifier.align(Alignment.BottomCenter).then(if (controlsBelow) Modifier else Modifier.background(shade)),
            )
        }
    }
}

private val CONTROLS_HEIGHT = 40.dp

/** Play/pause, position, playback speed and the full screen button. */
@Composable
private fun PaneControls(
    player: Player,
    clock: PlayerClock,
    durationMs: Long,
    speed: PlaybackSpeed,
    onSpeed: () -> Unit,
    onFullscreen: (() -> Unit)?,
    modifier: Modifier,
) {
    Row(modifier.fillMaxWidth().height(CONTROLS_HEIGHT).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val playLabel = stringResource(if (clock.playing) R.string.video_pause else R.string.video_play)
        Box(
            Modifier.size(36.dp).clickable {
                if (player.isPlaying) player.pause()
                else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.play()
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (clock.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, playLabel, tint = Color.White)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            stringResource(R.string.video_position, MediaTime.precise(clock.position.longValue.coerceIn(0, durationMs)), MediaTime.whole(durationMs)),
            style = Digits.style(13, FontWeight.SemiBold),
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Takes what is left, so large text can't push the buttons out of the row.
            modifier = Modifier.weight(1f),
        )
        SpeedButton(speed, onSpeed, height = CONTROLS_HEIGHT)
        if (onFullscreen != null) {
            Box(Modifier.size(40.dp).clickable(onClick = onFullscreen), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Fullscreen, stringResource(R.string.video_fullscreen), tint = Color.White)
            }
        }
    }
}

/** How far before the end a paused, finished player is put back so its view shows the last frame. */
private const val END_STEP_BACK_MS = 100L
