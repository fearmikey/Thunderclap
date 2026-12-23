package com.fearmikey.thunderclap.ui.history

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.TableView
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.data.Session
import com.fearmikey.thunderclap.data.SessionCsv
import com.fearmikey.thunderclap.data.StringRecord
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.RowDivider
import com.fearmikey.thunderclap.ui.components.SecondaryButton
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcText
import com.fearmikey.thunderclap.ui.components.TcTint
import com.fearmikey.thunderclap.ui.components.TopBar
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import com.fearmikey.thunderclap.ui.timer.Fmt
import com.fearmikey.thunderclap.ui.timer.presetLabel
import com.fearmikey.thunderclap.video.VideoSessionStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.ceil

/** "Today, 9:31 AM" / "Yesterday, ..." / "Dec 3, 2026, ...". */
@Composable
fun sessionWhen(epochMs: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(epochMs).atZone(zone)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(dt)
    val today = LocalDate.now(zone)
    val day = when (dt.toLocalDate()) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(dt)
    }
    return "$day, $time"
}

@Composable
private fun modeLabel(s: Session): String =
    if (s.fireMode == FireMode.LIVE) stringResource(R.string.mode_label_live, presetLabel(s.preset))
    else stringResource(R.string.mode_label_dry)

/** "3 strings" live, "16 reps" dry fire. */
@Composable
private fun countLabel(s: Session): String = pluralStringResource(
    if (s.fireMode == FireMode.LIVE) R.plurals.strings_count else R.plurals.reps_count, s.strings.size, s.strings.size,
)

/** History list: one card per session, newest first. Long-press deletes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(vm: TimerViewModel, onBack: () -> Unit, onOpen: (String) -> Unit, onScoredVideos: () -> Unit) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Session?>(null) }
    val context = LocalContext.current
    val videos by produceState(0) { value = withContext(Dispatchers.IO) { VideoSessionStore(context).count() } }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.history_title), onBack)
        if (videos > 0) ScoredVideosLink(videos, onScoredVideos, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        if (sessions.isEmpty()) {
            Text(stringResource(R.string.history_empty), style = TcText.rowSub, modifier = Modifier.padding(24.dp))
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(sessions, key = { it.id }) { s ->
                TcCard(
                    Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(s.id) }, onLongClick = { deleting = s })
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.drillName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, maxLines = 1)
                            Text(
                                stringResource(R.string.history_row_meta, sessionWhen(s.startedAtEpochMs), modeLabel(s), countLabel(s)),
                                fontSize = 13.sp, color = Tc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        s.bestTotalMs?.let {
                            Text(stringResource(R.string.history_best, TimeFormat.seconds(it)), style = Digits.style(18), color = Tc.Ink)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tc.Muted)
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.session_delete_confirm, s.drillName)) },
            confirmButton = { TextButton({ vm.deleteSession(s.id); deleting = null }) { Text(stringResource(R.string.action_delete), color = Tc.Bad) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Tc.Surface2,
        )
    }
}

/** Videos scored without a timer session have their own list; this is the way there from History. */
@Composable
private fun ScoredVideosLink(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TcCard(modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.VideoLibrary, null, tint = Tc.Live)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.video_list_title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink)
                Text(pluralStringResource(R.plurals.video_list_count, count, count), fontSize = 13.sp, color = Tc.Muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tc.Muted)
        }
    }
}

/** Session review (mockup s6): editable shot timeline of one string + the session's strings. */
@Composable
fun ReviewScreen(vm: TimerViewModel, sessionId: String, onBack: () -> Unit, onAnalyzeVideo: (List<Long>) -> Unit) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val session = sessions.firstOrNull { it.id == sessionId }
    if (session == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) { TopBar(stringResource(R.string.history_title), onBack) }
        return
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable(sessionId) { mutableIntStateOf(session.strings.lastIndex) }
    val sel = selected.coerceIn(-1, session.strings.lastIndex)
    var confirmDelete by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = vm.exportCsv(uri, listOf(sessionId))
            Toast.makeText(context, resources.getString(if (ok) R.string.export_done else R.string.export_failed), Toast.LENGTH_SHORT).show()
        }
    }
    val meta = stringResource(R.string.review_meta, sessionWhen(session.startedAtEpochMs), modeLabel(session), countLabel(session))
    val shareText = shareText(session)
    // Par-only dry fire has no shot times: no timeline to edit, nothing to tap.
    val hasShots = session.strings.any { it.shotsMs.isNotEmpty() }
    // Every timeline edit can be undone for a few seconds: History is the shooter's record.
    var undoRec by remember { mutableStateOf<StringRecord?>(null) }
    var undoIndex by remember { mutableIntStateOf(-1) }
    var undoMsg by remember { mutableIntStateOf(0) }
    var undoSeq by remember { mutableIntStateOf(0) }
    fun edit(msg: Int, f: (StringRecord) -> StringRecord) {
        val before = session.strings.getOrNull(sel) ?: return
        undoRec = before; undoIndex = sel; undoMsg = msg; undoSeq++
        vm.updateString(sessionId, sel, f)
    }
    LaunchedEffect(undoSeq) {
        if (undoRec != null) { delay(UNDO_MS); undoRec = null }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(session.drillName, onBack, subtitle = meta) {
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                context.startActivity(Intent.createChooser(send, null))
            }) { Icon(Icons.Rounded.IosShare, stringResource(R.string.cd_share), tint = Tc.Ink) }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            if (sel >= 0 && (hasShots || session.fireMode == FireMode.LIVE)) {
                val rec = session.strings[sel]
                item(key = "tl-head") {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.Bottom) {
                        SectionLabel(stringResource(R.string.review_string_timeline, sel + 1), Modifier.weight(1f).padding(bottom = 4.dp), color = Tc.Ink)
                        Text(rec.string.totalMs?.let(TimeFormat::seconds) ?: stringResource(R.string.stat_empty), style = Digits.style(34), color = Tc.Ink)
                    }
                }
                item(key = "tl-$sel") {
                    ShotTimeline(
                        string = rec.string,
                        onRemove = { i -> edit(R.string.review_undo_removed) { r -> r.copy(shotsMs = r.string.withShotRemoved(i).shotsMs) } },
                        onAdd = { t -> edit(R.string.review_undo_added) { r -> r.copy(shotsMs = r.string.withShotAdded(t).shotsMs) } },
                        onMove = { i, t -> edit(R.string.review_undo_moved) { r -> r.copy(shotsMs = r.string.withShotMoved(i, t).shotsMs) } },
                        onEmptyTap = { Toast.makeText(context, resources.getString(R.string.review_add_hint), Toast.LENGTH_SHORT).show() },
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Row(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TouchApp, null, Modifier.size(20.dp), tint = Tc.Muted)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.review_hint), style = TcText.rowSub.copy(fontSize = 13.sp))
                    }
                }
            }
            item(key = "session-head") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp, start = 4.dp, end = 4.dp)) {
                    SectionLabel(stringResource(R.string.section_session), Modifier.weight(1f))
                    val best = session.bestTotalMs
                    val avg = session.avgTotalMs
                    if (best != null && avg != null) {
                        SectionLabel(stringResource(R.string.session_best_avg, TimeFormat.seconds(best), TimeFormat.seconds(avg)), color = Tc.Ink)
                    }
                }
                Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                    SectionLabel(stringResource(R.string.splits_col_num), Modifier.width(34.dp))
                    SectionLabel(stringResource(R.string.col_total), Modifier.weight(1f))
                    SectionLabel(stringResource(R.string.col_first), Modifier.width(62.dp), textAlignEnd = true)
                    SectionLabel(stringResource(R.string.col_best), Modifier.width(62.dp), textAlignEnd = true)
                    SectionLabel(stringResource(R.string.col_par), Modifier.width(70.dp), textAlignEnd = true)
                }
            }
            val indices = session.strings.indices.reversed().toList()
            items(indices, key = { "row-$it" }) { i ->
                val str = session.strings[i].string
                val isSel = i == sel
                if (!isSel && i + 1 != sel) RowDivider() else Spacer(Modifier.height(1.dp))
                Row(
                    Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (isSel) Tc.Surface1 else Tc.Bg)
                        .clickable { selected = i }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", Modifier.width(34.dp), fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = if (isSel) Tc.Live else Tc.Muted)
                    Text(str.totalMs?.let(TimeFormat::seconds) ?: stringResource(R.string.stat_empty), Modifier.weight(1f), style = Digits.style(24), color = Tc.Ink)
                    Text(str.firstShotMs?.let(TimeFormat::seconds) ?: "", Modifier.width(62.dp), style = Digits.style(17, FontWeight.Medium), color = Tc.Muted, textAlign = TextAlign.End)
                    Text(str.bestSplitMs?.let(TimeFormat::seconds) ?: "", Modifier.width(62.dp), style = Digits.style(17, FontWeight.Medium), color = Tc.Muted, textAlign = TextAlign.End)
                    Box(Modifier.width(70.dp), contentAlignment = Alignment.CenterEnd) {
                        val delta = str.parDeltaMs
                        val par = str.parTimesMs.lastOrNull()
                        if (delta != null) {
                            val good = delta <= 0
                            Text(
                                TimeFormat.signedSeconds(delta),
                                Modifier.clip(RoundedCornerShape(8.dp)).background(if (good) TcTint.Good else TcTint.Bad).padding(horizontal = 8.dp, vertical = 3.dp),
                                style = Digits.style(15, FontWeight.Bold), color = if (good) Tc.Good else Tc.Bad,
                            )
                        } else if (par != null) {
                            // No shot to compare: show the par the string ran with.
                            Text(TimeFormat.seconds(par), style = Digits.style(17, FontWeight.Medium), color = Tc.Muted, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            item(key = "delete") {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.cd_delete_session), color = Tc.Bad)
                }
            }
        }
        undoRec?.let { before ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(undoMsg), fontSize = 14.sp, color = Tc.Ink, modifier = Modifier.weight(1f))
                TextButton({ vm.updateString(sessionId, undoIndex) { before }; undoRec = null }) {
                    Text(stringResource(R.string.review_undo), color = Tc.Live, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val fileName = SessionCsv.fileName(session, ZoneId.systemDefault())
            SecondaryButton(stringResource(R.string.export_csv), { export.launch(fileName) }, Modifier.weight(1f), icon = Icons.Rounded.TableView)
            SecondaryButton(
                stringResource(R.string.analyze_video),
                { onAnalyzeVideo(session.strings.getOrNull(sel)?.parTimesMs ?: emptyList()) },
                Modifier.weight(1f), icon = Icons.Rounded.VideoLibrary,
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.session_delete_confirm, session.drillName)) },
            confirmButton = {
                TextButton({ confirmDelete = false; vm.deleteSession(sessionId); onBack() }) { Text(stringResource(R.string.action_delete), color = Tc.Bad) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Tc.Surface2,
        )
    }
}

@Composable
private fun shareText(s: Session): String {
    val head = stringResource(R.string.share_text_header, s.drillName.trim(), sessionWhen(s.startedAtEpochMs))
    val live = s.fireMode == FireMode.LIVE
    val lines = s.strings.mapIndexed { i, r ->
        val str = r.string
        val total = str.totalMs
        when {
            // No shot (or par-only rep): say so instead of "String 1: - s ()".
            total == null -> stringResource(if (live) R.string.share_text_string_empty else R.string.share_text_rep_empty, i + 1)
            live -> stringResource(
                R.string.share_text_string, i + 1, TimeFormat.seconds(total), str.splitsMs.joinToString(" ") { TimeFormat.seconds(it) },
            )
            else -> stringResource(R.string.share_text_rep, i + 1, TimeFormat.seconds(total))
        }
    }
    return (listOf(head) + lines).joinToString("\n")
}

private const val UNDO_MS = 8_000L

/**
 * Shot markers on a time axis (stands in for the waveform: raw audio is never stored).
 * Tap a marker to remove it (it stays as a dashed ghost; tap the ghost to restore), long-press the line
 * to add a shot there (a plain tap only says how, so scrolling can't add one), drag a marker to move it.
 */
@Composable
private fun ShotTimeline(
    string: ShotString,
    onRemove: (Int) -> Unit,
    onAdd: (Long) -> Unit,
    onMove: (Int, Long) -> Unit,
    onEmptyTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ghosts = remember { mutableStateListOf<Long>() }
    val shots by rememberUpdatedState(string.shotsMs)
    // A ghost whose shot came back (Undo) is no longer a ghost.
    LaunchedEffect(string.shotsMs) { ghosts.removeAll { it in string.shotsMs } }
    val remove by rememberUpdatedState(onRemove)
    val add by rememberUpdatedState(onAdd)
    val move by rememberUpdatedState(onMove)
    val emptyTap by rememberUpdatedState(onEmptyTap)
    val par = string.parTimesMs.lastOrNull()
    val endMs = maxOf(string.totalMs ?: 0, par ?: 0, ghosts.maxOrNull() ?: 0, 1_000)
    val scaleMs = (ceil(endMs * 1.08 / 500.0) * 500).toLong()
    val scale by rememberUpdatedState(scaleMs)
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragMs by remember { mutableLongStateOf(0L) }
    val density = LocalDensity.current
    val markerColor = Tc.Live

    TcCard(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(180.dp).padding(horizontal = 16.dp)) {
            val wPx = with(density) { maxWidth.toPx() }
            val hit = with(density) { 18.dp.toPx() }
            fun xOf(ms: Long) = wPx * ms / scale.toFloat()
            fun msOf(x: Float) = (x / wPx * scale).toLong().coerceIn(0, scale)
            fun nearest(x: Float, list: List<Long>): Int {
                var best = -1; var bd = Float.MAX_VALUE
                list.forEachIndexed { i, t -> val d = abs(xOf(t) - x); if (d < bd) { bd = d; best = i } }
                return if (bd <= hit) best else -1
            }
            val shown = if (dragIndex >= 0 && dragIndex < string.shotsMs.size)
                string.shotsMs.toMutableList().also { it[dragIndex] = dragMs } else string.shotsMs
            Canvas(
                Modifier.matchParentSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { o ->
                                val lower = o.y > size.height * 0.62f
                                val g = if (lower) nearest(o.x, ghosts) else -1
                                when {
                                    g >= 0 -> { add(ghosts[g]); ghosts.removeAt(g) }
                                    else -> {
                                        val i = nearest(o.x, shots)
                                        if (i >= 0) { ghosts += shots[i]; remove(i) } else emptyTap()
                                    }
                                }
                            },
                            onLongPress = { o ->
                                if (nearest(o.x, shots) < 0) add(msOf(o.x))
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o -> dragIndex = nearest(o.x, shots); if (dragIndex >= 0) dragMs = shots[dragIndex] },
                            onDragEnd = { if (dragIndex >= 0) move(dragIndex, dragMs); dragIndex = -1 },
                            onDragCancel = { dragIndex = -1 },
                        ) { c, _ -> if (dragIndex >= 0) { c.consume(); dragMs = msOf(c.position.x) } }
                    }
            ) {
                val top = 34.dp.toPx()
                val baseY = size.height - 26.dp.toPx()
                // axis + half-second grid
                drawLine(Tc.Line, Offset(0f, baseY), Offset(size.width, baseY), 1.dp.toPx())
                var g = 500L
                while (g < scale) {
                    drawLine(Tc.Line, Offset(xOf(g), top), Offset(xOf(g), baseY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
                    g += 500
                }
                // beep block at 0
                drawRect(Tc.Muted.copy(alpha = 0.55f), Offset(0f, baseY - 40.dp.toPx()), androidx.compose.ui.geometry.Size(8.dp.toPx(), 40.dp.toPx()))
                if (par != null) drawLine(Tc.Good, Offset(xOf(par), top - 8.dp.toPx()), Offset(xOf(par), baseY), 2.dp.toPx())
                shown.forEach { t ->
                    val x = xOf(t)
                    drawLine(markerColor.copy(alpha = 0.7f), Offset(x, top), Offset(x, baseY), 2.dp.toPx())
                    drawCircle(markerColor, 11.dp.toPx(), Offset(x, top - 10.dp.toPx()))
                }
                ghosts.forEach { t ->
                    val x = xOf(t)
                    drawLine(Tc.Muted.copy(alpha = 0.5f), Offset(x, baseY - 30.dp.toPx()), Offset(x, baseY), 2.dp.toPx())
                    drawCircle(Tc.Surface3, 10.dp.toPx(), Offset(x, baseY - 36.dp.toPx()))
                    drawCircle(
                        Tc.Muted, 10.dp.toPx(), Offset(x, baseY - 36.dp.toPx()),
                        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))),
                    )
                    val c = Offset(x, baseY - 36.dp.toPx())
                    val k = 3.5.dp.toPx()
                    drawLine(Tc.Muted, c + Offset(-k, -k), c + Offset(k, k), 1.5.dp.toPx())
                    drawLine(Tc.Muted, c + Offset(-k, k), c + Offset(k, -k), 1.5.dp.toPx())
                }
            }
            // marker numbers and ghost crosses
            shown.forEachIndexed { i, t ->
                Text(
                    "${i + 1}", Modifier.offset(x = with(density) { xOf(t).toDp() } - 11.dp, y = 16.dp).width(22.dp),
                    style = Digits.style(12, FontWeight.Bold), color = Tc.OnLive, textAlign = TextAlign.Center,
                )
            }
            // axis labels
            Text(stringResource(R.string.tl_beep), Modifier.align(Alignment.BottomStart).padding(bottom = 6.dp), style = TcText.axis)
            var l = 500L
            while (l < scale) {
                val label = if (l + 500 >= scale) stringResource(R.string.seconds_value, Fmt.oneDecimal(l)) else Fmt.oneDecimal(l)
                Text(
                    label, Modifier.align(Alignment.BottomStart).offset(x = with(density) { xOf(l).toDp() } - 20.dp).padding(bottom = 6.dp).width(40.dp),
                    style = TcText.axis, textAlign = TextAlign.Center,
                )
                l += 500
            }
        }
    }
}
