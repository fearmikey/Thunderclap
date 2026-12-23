package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.HitFactor
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.core.VideoSession
import com.fearmikey.thunderclap.ui.history.sessionWhen
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.video.ClipPreview
import com.fearmikey.thunderclap.video.VideoAnalysisViewModel

/** Every scored video, newest work first: tap reopens it, the bin forgets it (confirm, then Undo). */
@Composable
internal fun ScoredVideosScreen(
    vm: VideoAnalysisViewModel,
    videos: List<VideoSession>?,
    onBack: () -> Unit,
    onPick: () -> Unit,
    onOpen: (VideoSession) -> Unit,
) {
    val deleted by vm.deletedVideo.collectAsState()
    var deleting by remember { mutableStateOf<VideoSession?>(null) }
    // Clips can be deleted in the gallery while the app is in the background: look again on return.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }

    Scaffold(
        containerColor = Tc.Bg,
        topBar = { VideoTopBar(stringResource(R.string.video_list_title), null, onBack) },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (deleted != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2)
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.video_list_deleted), fontSize = 14.sp, color = Tc.Ink, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::undoDeleteVideo) {
                            Text(stringResource(R.string.video_undo), color = Tc.Live, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                GoButton(stringResource(R.string.video_list_new), Icons.Filled.VideoLibrary, onPick, Modifier.fillMaxWidth())
            }
        },
    ) { pad ->
        if (videos?.isEmpty() == true) {
            Text(stringResource(R.string.video_list_empty), fontSize = 14.sp, color = Tc.Muted, modifier = Modifier.padding(pad).padding(24.dp))
        }
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(videos.orEmpty(), key = { it.uri }) { s ->
                val preview by produceState<ClipPreview?>(null, s.uri, visit) { value = vm.preview(s) }
                VideoRow(s, preview, onOpen = { onOpen(s) }, onDelete = { deleting = s })
            }
        }
    }

    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Tc.Surface1,
            title = { Text(stringResource(R.string.video_list_delete_title)) },
            text = { Text(stringResource(R.string.video_list_delete_body)) },
            confirmButton = {
                TextButton(onClick = { deleting = null; vm.deleteVideo(s) }) { Text(stringResource(R.string.action_delete), color = Tc.Bad) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel), color = Tc.Ink) } },
        )
    }
}

@Composable
private fun VideoRow(s: VideoSession, preview: ClipPreview?, onOpen: () -> Unit, onDelete: () -> Unit) {
    val gone = preview?.available == false
    TcCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 84.dp, height = 64.dp).clip(RoundedCornerShape(10.dp)).background(Tc.Surface2),
                contentAlignment = Alignment.Center,
            ) {
                val thumb = preview?.thumbnail
                if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(if (gone) Icons.Filled.VideocamOff else Icons.Filled.Movie, null, tint = Tc.Muted)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val time = s.timeMs?.let { stringResource(R.string.video_par_value, TimeFormat.seconds(it)) } ?: stringResource(R.string.video_score_none)
                    Text(time, Modifier.alignByBaseline(), style = Digits.style(24), color = Tc.Ink, maxLines = 1)
                    s.hitFactor?.let {
                        Text(
                            stringResource(R.string.video_list_hf, HitFactor.format(it)), Modifier.alignByBaseline(),
                            style = Digits.style(17), color = Tc.Live, maxLines = 1,
                        )
                    }
                }
                Text(pluralStringResource(R.plurals.video_shots, s.shotCount, s.shotCount), fontSize = 13.sp, color = Tc.Ink)
                Text(
                    if (gone) stringResource(R.string.video_list_gone) else sessionWhen(s.savedAtMs),
                    fontSize = 13.sp, color = if (gone) Tc.Warn else Tc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (gone) Text(sessionWhen(s.savedAtMs), fontSize = 13.sp, color = Tc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, stringResource(R.string.video_list_delete), tint = Tc.Muted) }
        }
    }
}

/** The clip was deleted or its access is gone. Picking the same file again reconnects the saved work. */
@Composable
internal fun MissingClipDialog(onPick: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tc.Surface1,
        title = { Text(stringResource(R.string.video_gone_title)) },
        text = { Text(stringResource(R.string.video_gone_body)) },
        confirmButton = { TextButton(onClick = onPick) { Text(stringResource(R.string.video_pick), color = Tc.Live) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.video_gone_close), color = Tc.Ink) } },
    )
}
