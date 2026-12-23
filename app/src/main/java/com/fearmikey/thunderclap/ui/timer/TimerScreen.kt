package com.fearmikey.thunderclap.ui.timer

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HearingDisabled
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.audio.meterLevel
import com.fearmikey.thunderclap.core.BackDialog
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.EndFlow
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.ParSuggest
import com.fearmikey.thunderclap.core.ParSuggestion
import com.fearmikey.thunderclap.core.ParText
import com.fearmikey.thunderclap.core.Phase
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.StartMode
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.core.TimerConfig
import com.fearmikey.thunderclap.data.DryOverConfirm
import com.fearmikey.thunderclap.data.Session
import com.fearmikey.thunderclap.timer.EngineSnapshot
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.CardShape
import com.fearmikey.thunderclap.ui.components.GoButton
import com.fearmikey.thunderclap.ui.components.GoStyle
import com.fearmikey.thunderclap.ui.components.MeterBars
import com.fearmikey.thunderclap.ui.components.Pill
import com.fearmikey.thunderclap.ui.components.RoundAction
import com.fearmikey.thunderclap.ui.components.RowDivider
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.StringTimeline
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcText
import com.fearmikey.thunderclap.ui.components.TcTint
import com.fearmikey.thunderclap.ui.components.rememberMicPermission
import com.fearmikey.thunderclap.ui.drill.QuickParDialog
import com.fearmikey.thunderclap.ui.setup.DryOverDialog
import com.fearmikey.thunderclap.ui.setup.SmallButton
import com.fearmikey.thunderclap.ui.setup.StopConfirmDialog
import com.fearmikey.thunderclap.ui.setup.accentOf
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Running and result screen (mockups s1-s3, g7). The fire mode comes from the home screen; the top bar
 * shows it as a pill. Back returns home (asking first while a string runs); ending a dry session shows the
 * "dry fire is over" reminder unless it is switched off, then the session's summary ([onSummary]).
 */
@Composable
fun TimerScreen(
    vm: TimerViewModel,
    onHome: () -> Unit,
    onSummary: (String) -> Unit,
    onReview: (String) -> Unit,
    onChangeDrill: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val drill by vm.drill.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val session by vm.currentSession.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val pausedByNothingHeard by vm.pausedByNothingHeard.collectAsStateWithLifecycle()
    val leftScreen by vm.stoppedWhenLeft.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    // Portrait only: the big digits, splits and buttons need the height, and a phone on a belt or bench
    // shouldn't relayout mid-string when it tips over. Restored when the screen closes (not on recreation).
    LockPortrait()

    // Keep the screen on while a string (or the auto-repeat rest) is running.
    val view = LocalView.current
    DisposableEffect(snap.active) {
        view.keepScreenOn = snap.active
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(snap.micFailed) {
        if (snap.micFailed) Toast.makeText(context, resources.getString(R.string.mic_failed), Toast.LENGTH_LONG).show()
    }

    var backDialog by rememberSaveable { mutableStateOf(BackDialog.CLOSED) }
    var ending by rememberSaveable { mutableStateOf(false) }
    var dryOver by rememberSaveable { mutableStateOf(false) }
    var editPar by rememberSaveable { mutableStateOf(false) }
    val mic = rememberMicPermission()
    /** Par-only dry fire needs a par to end each rep: ask for one instead of starting a rep that never ends. */
    val needsPar = {
        val missing = drill.needsPar
        if (missing) {
            Toast.makeText(context, resources.getString(R.string.par_needed_toast), Toast.LENGTH_LONG).show()
            editPar = true
        }
        missing
    }
    val start = { if (!needsPar()) { if (vm.needsMicPermission()) mic.request(onGranted = vm::start) else vm.start() } }

    val dry = drill.fireMode == FireMode.DRY
    /** End session: a new session starts next time; dry fire reminds you to say it's over, then the summary. */
    val endSession = {
        if (!ending) {
            vm.endSession()
            if (dry && settings.dryOver != DryOverConfirm.OFF) dryOver = true
            ending = true
        }
    }
    LaunchedEffect(ending, dryOver) {
        if (!ending) return@LaunchedEffect
        val next = vm.sessionEnd.map { EndFlow.step(confirmOpen = dryOver, end = it) }.first { it != EndFlow.Step.Wait }
        ending = false
        vm.sessionEndHandled()
        if (next is EndFlow.Step.Summary) onSummary(next.sessionId) else onHome()
    }
    /** Back: live keeps the session (Quick start continues it); leaving dry fire ends it. */
    val leave = { if (dry) endSession() else onHome() }
    val back = { backDialog = BackDialog.onBack(snap.active); if (!backDialog.open) leave() }
    BackHandler { back() }
    // The string (or rep) can end by itself behind the dialog: the words change, the way out stays.
    LaunchedEffect(snap.active) { backDialog = backDialog.onActive(snap.active) }
    if (backDialog.open) {
        StopConfirmDialog(
            dry = dry,
            ended = backDialog == BackDialog.ENDED,
            onStop = { backDialog = BackDialog.CLOSED; if (dry) endSession() else { vm.stop(); onHome() } },
            onKeep = { backDialog = BackDialog.CLOSED },
        )
    }
    if (dryOver) DryOverDialog(settings.dryOver) { dryOver = false }
    if (editPar) QuickParDialog(drill, onDismiss = { editPar = false }, onSet = { ms -> vm.setPar(drill.id, ms) })

    val running = snap.timer.phase == Phase.DELAY || snap.timer.phase == Phase.RUNNING
    val presetName = presetLabel(settings.preset(drill.fireMode))
    val mine = session?.takeIf { it.drillId == drill.id && it.fireMode == drill.fireMode }
    val suggestion = if (snap.active) null else mine?.let { s -> ParSuggest.of(s.strings.map { it.string.totalMs }, drill.parTimesMs.lastOrNull()) }
    val actions = NextActions(
        runAgain = if (dry && paused) ({ if (!needsPar()) vm.nextRep() }) else start,
        seeSplits = { mine?.let { onReview(it.id) } ?: onOpenHistory() },
        changeDrill = onChangeDrill,
        endSession = endSession,
    )
    val onSetPar = { ms: Long ->
        vm.setLastPar(ms)
        Toast.makeText(context, resources.getString(R.string.par_set_toast, TimeFormat.seconds(ms)), Toast.LENGTH_SHORT).show()
    }
    /** "Adjust sensitivity" from the not-hearing hint: stop what runs (nothing was heard) and open Beep & detection. */
    val adjustSensitivity = {
        if (snap.active) { if (dry) vm.pause() else vm.stopForLeaving() }
        onOpenSettings()
    }
    // While something else has the mic, the notice says why nothing is heard; sensitivity can't help.
    val showHint = !snap.micSilenced && snap.timer.showNoShotHint(snap.nowMs, drill)

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        AppBar(
            drill, running = snap.active, listening = snap.listening,
            onBack = back,
            onDrill = if (snap.active) null else onChangeDrill,
            onHistory = if (snap.active) null else onOpenHistory,
        )
        if (!snap.active) ParBar(drill, onEdit = { editPar = true })
        if (snap.micLost && !snap.active) Notice(stringResource(R.string.mic_lost))
        else if (snap.micSilenced) Notice(stringResource(R.string.mic_silenced), Icons.Rounded.MicOff, Tc.Bad)
        if (leftScreen && !snap.active) Notice(stringResource(if (dry) R.string.left_screen_paused else R.string.left_screen_stopped))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                dry -> DryContent(
                    drill, snap, mine, settings.detection(FireMode.DRY).sensitivity, suggestion, onSetPar, actions,
                    paused = paused, pausedByNothingHeard = pausedByNothingHeard, showHint = showHint, onAdjust = adjustSensitivity,
                )
                running -> RunningContent(drill, snap, presetName, settings.detection(FireMode.LIVE).thresholdDbfs, showHint, adjustSensitivity)
                else -> ResultContent(drill, snap, mine, suggestion, onSetPar, actions, adjustSensitivity)
            }
        }
        BottomActions(
            dry = dry,
            phase = snap.timer.phase,
            hasStrings = !mine?.strings.isNullOrEmpty(),
            paused = paused,
            onStart = start,
            onStop = vm::stop,
            onPause = vm::pause,
            onEnd = endSession,
            onNextRep = {
                if (!needsPar()) { if (vm.needsMicPermission()) mic.request(onGranted = vm::nextRep) else vm.nextRep() }
            },
        )
    }
}

/**
 * Keeps the timer screen in portrait while it is shown and restores the previous orientation when it
 * closes (not when the activity is only recreated). A deliberate lock: the running clock, splits and the
 * big STOP need the height, and the layout must not jump when a phone on a belt or bench tips over.
 */
@SuppressLint("SourceLockedOrientationActivity")
@Composable
private fun LockPortrait() {
    val activity = LocalActivity.current
    var originalOrientation by rememberSaveable { mutableIntStateOf(Int.MIN_VALUE) }
    DisposableEffect(activity) {
        if (activity != null) {
            if (originalOrientation == Int.MIN_VALUE) originalOrientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        onDispose {
            if (activity != null && !activity.isChangingConfigurations && originalOrientation != Int.MIN_VALUE) {
                activity.requestedOrientation = originalOrientation
            }
        }
    }
}

/** The four "What next?" actions (g7). */
class NextActions(
    val runAgain: () -> Unit,
    val seeSplits: () -> Unit,
    val changeDrill: () -> Unit,
    val endSession: () -> Unit,
)

@Composable
fun presetLabel(p: DetectionPreset): String = stringResource(
    when (p) {
        DetectionPreset.OUTDOOR -> R.string.preset_outdoor
        DetectionPreset.INDOOR -> R.string.preset_indoor
        DetectionPreset.DRY_FIRE -> R.string.preset_dry_fire
        DetectionPreset.CUSTOM -> R.string.preset_custom
    }
)

@Composable
private fun Brand(compact: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Bolt, null, Modifier.size(24.dp), tint = Tc.Live)
        Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
        Text(
            stringResource(R.string.brand_title), maxLines = 1, softWrap = false,
            style = TextStyle(
                fontFamily = Condensed, fontWeight = FontWeight.Bold,
                fontSize = if (compact) 17.sp else 21.sp, letterSpacing = if (compact) 0.8.sp else 1.7.sp,
            ),
            color = Tc.Ink,
        )
    }
}

@Composable
private fun AppBar(d: Drill, running: Boolean, listening: Boolean, onBack: () -> Unit, onDrill: (() -> Unit)?, onHistory: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The mockups are 412 dp wide; on narrower phones the brand gets tighter.
        val compact = maxWidth < 400.dp
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 2.dp, end = if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = Tc.Ink) }
            // Narrow phones between strings: the drill pill and History need the room more than the brand.
            if (!compact || onHistory == null) Brand(compact)
            val live = d.fireMode == FireMode.LIVE
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (running && live) {
                if (listening) Pill(stringResource(R.string.pill_listening), Tc.Live, TcTint.Live, icon = Icons.Rounded.Mic)
                else Pill(stringResource(R.string.pill_par_only), Tc.Muted, Tc.Surface2)
            } else {
                // "LIVE · BILL DRILL": the mode picked on the home screen and the drill; tap it to change the drill.
                val text = stringResource(R.string.mode_pill, stringResource(if (live) R.string.mode_live else R.string.mode_dry), d.name.uppercase())
                Pill(
                    text, if (live) Tc.Live else Tc.Dry, if (live) TcTint.Live else TcTint.Dry,
                    icon = if (live) Icons.Rounded.LocalFireDepartment else Icons.Rounded.AcUnit,
                    modifier = if (onDrill != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(
                        role = Role.Button, onClickLabel = stringResource(R.string.next_change_drill), onClick = onDrill,
                    ) else Modifier,
                )
            }
            }
            if (onHistory != null) {
                IconButton(onClick = onHistory) { Icon(Icons.Rounded.History, stringResource(R.string.cd_history), tint = Tc.Ink) }
            }
        }
    }
}

/** Between strings: the par, one tap from an editor (the par button on a hardware timer). */
@Composable
private fun ParBar(d: Drill, onEdit: () -> Unit) {
    val par = d.parTimesMs.lastOrNull()
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier.clip(shape).background(Tc.Surface1).border(1.dp, Tc.Line, shape)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.cd_edit_par), onClick = onEdit)
                .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel(stringResource(R.string.go_row_par).uppercase())
            Text(
                par?.let { stringResource(R.string.go_par_value, ParText.of(d.parTimesMs)) } ?: stringResource(R.string.go_par_none),
                style = Digits.style(18), color = if (par != null) Tc.Good else Tc.Muted,
            )
            Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp), tint = Tc.Muted)
        }
    }
}

/** One-line note under the top bar (e.g. stopped because the app left the screen). */
@Composable
private fun Notice(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.Info, tint: Color = Tc.Muted) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Ink)
    }
}

/** "Not hearing your shots?" with the way to sensitivity and calibration. */
@Composable
private fun NotHearingCard(title: String, body: String, accent: Color, onAdjust: () -> Unit, modifier: Modifier = Modifier) {
    TcCard(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.HearingDisabled, null, tint = accent)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink)
                Text(body, fontSize = 13.sp, lineHeight = 18.sp, color = Tc.Muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), contentAlignment = Alignment.CenterEnd) {
            SmallButton(stringResource(R.string.hint_adjust), onAdjust)
        }
    }
}

/** "6 shots · Random 1.5–3.0 s · Par 2.00" with the par value emphasized. */
@Composable
fun drillSummary(d: Drill): androidx.compose.ui.text.AnnotatedString {
    val parts = ArrayList<Pair<String, String?>>() // plain text, emphasized tail
    // One-shot drills (draw to first shot) read better without "1 shot".
    if (d.expectedShots > 1) parts += pluralStringResource(R.plurals.drill_shots, d.expectedShots, d.expectedShots) to null
    parts += when (d.startMode) {
        StartMode.INSTANT -> stringResource(R.string.drill_start_instant)
        StartMode.FIXED -> stringResource(R.string.drill_start_fixed, Fmt.delay(d.fixedDelayMs))
        StartMode.RANDOM -> Fmt.delayRange(d.randomMinMs, d.randomMaxMs).let { (a, b) -> stringResource(R.string.drill_start_random, a, b) }
    } to null
    if (d.parTimesMs.isNotEmpty()) {
        val v = ParText.of(d.parTimesMs)
        val full = stringResource(R.string.drill_par, v)
        parts += full.removeSuffix(v) to v
    } else parts += stringResource(R.string.drill_no_par) to null
    if (d.autoRepeat) parts += "" to stringResource(R.string.drill_auto_repeat)
    val sep = stringResource(R.string.drill_sep)
    return buildAnnotatedString {
        parts.forEachIndexed { i, (plain, em) ->
            if (i > 0) append(sep)
            append(plain)
            if (em != null) withStyle(SpanStyle(color = Tc.Ink)) { append(em) }
        }
    }
}

/** Big tabular seconds with a smaller unit, shrunk to fit the width. */
@Composable
private fun BigTime(text: String, maxSp: Int, unitSp: Int, modifier: Modifier = Modifier, color: Color = Tc.Ink) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Condensed digits are about 0.52 em wide; leave room for the unit.
        val fit = ((maxWidth.value - unitSp * 0.9f) / (text.length * 0.53f)).toInt()
        val size = minOf(maxSp, fit).coerceAtLeast(48)
        val unit = (unitSp * size / maxSp).coerceAtLeast(18)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text, color = color, maxLines = 1,
                style = Digits.style(size).copy(lineHeight = (size * 0.9).sp, letterSpacing = (-0.01 * size).sp),
            )
            Text(
                stringResource(R.string.unit_seconds), color = Tc.Muted, maxLines = 1,
                modifier = Modifier.padding(start = 6.dp, bottom = (size * 0.1).dp),
                style = Digits.style(unit, FontWeight.Medium),
            )
        }
    }
}

@Composable
private fun ResultContent(
    d: Drill,
    snap: EngineSnapshot,
    session: Session?,
    suggestion: ParSuggestion?,
    onSetPar: (Long) -> Unit,
    actions: NextActions,
    onAdjust: () -> Unit,
) {
    val rec = session?.strings?.lastOrNull()
    val str = rec?.string ?: ShotString(emptyList(), d.parTimesMs)
    val number = session?.strings?.size ?: 0
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp, end = 4.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(if (rec != null) stringResource(R.string.hero_total_string, number) else stringResource(R.string.hero_ready), Modifier.weight(1f))
            val delta = str.parDeltaMs
            if (delta != null) {
                when {
                    delta < 0 -> Pill(stringResource(R.string.pill_under_par, TimeFormat.seconds(-delta)), Tc.Good, TcTint.Good, icon = Icons.Rounded.CheckCircle)
                    delta == 0L -> Pill(stringResource(R.string.pill_on_par), Tc.Good, TcTint.Good, icon = Icons.Rounded.CheckCircle)
                    else -> Pill(stringResource(R.string.pill_over_par, TimeFormat.seconds(delta)), Tc.Bad, TcTint.Bad, icon = Icons.Rounded.Cancel)
                }
            }
        }
        BigTime(TimeFormat.seconds(str.totalMs ?: 0), 150, 46, modifier = Modifier.padding(top = 4.dp))
        if (snap.timer.phase == Phase.REST) {
            val left = (((snap.timer.nextStartAtMs ?: 0) - snap.nowMs) / 1000 + 1).coerceAtLeast(0)
            Text(stringResource(R.string.rest_next_in, left.toInt()), style = TcText.rowSub.copy(color = Tc.Live), modifier = Modifier.padding(start = 4.dp))
        }
        StatsRow(str)
        if (rec != null && rec.shotsMs.isEmpty() && d.listens && !snap.micSilenced && snap.timer.phase != Phase.REST) {
            NotHearingCard(
                stringResource(R.string.hint_none_title), stringResource(R.string.hint_none_body), Tc.Live, onAdjust,
                Modifier.padding(top = 16.dp),
            )
        }
        if (suggestion != null) BestCard(suggestion, onSetPar)
        if (rec != null && snap.timer.phase != Phase.REST) WhatNext(FireMode.LIVE, actions)
        StringTimeline(
            shotsMs = str.shotsMs, parMs = str.parTimesMs.lastOrNull(), fillMs = str.totalMs ?: 0,
            beepLabel = stringResource(R.string.tl_beep),
            parLabel = str.parTimesMs.lastOrNull()?.let { stringResource(R.string.tl_par, TimeFormat.seconds(it)) },
            earlierParsMs = str.parTimesMs.dropLast(1),
            firstShotLabel = str.firstShotMs?.let(TimeFormat::seconds),
            modifier = Modifier.padding(top = 18.dp, bottom = 4.dp, start = 2.dp, end = 2.dp),
        )
        SplitsTable(str, rec == null)
        Spacer(Modifier.height(8.dp))
    }
}

/** "Best of today. 0.12 faster than string 1. Try par 1.90?" with Set. */
@Composable
private fun BestCard(s: ParSuggestion, onSetPar: (Long) -> Unit) {
    TcCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, tint = Tc.Good)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Tc.Ink, fontWeight = FontWeight.SemiBold)) { append(stringResource(R.string.best_today)) }
                    append(" ")
                    append(stringResource(R.string.best_today_body, TimeFormat.seconds(s.fasterByMs), s.comparedToString, TimeFormat.seconds(s.suggestedParMs)))
                },
                fontSize = 14.sp, lineHeight = 19.sp, color = Tc.Muted, modifier = Modifier.weight(1f),
            )
            SmallButton(stringResource(R.string.best_today_set), { onSetPar(s.suggestedParMs) })
        }
    }
}

/** "What next?" 2x2: run it again (Resume while paused), see splits, change drill, end session. */
@Composable
private fun WhatNext(mode: FireMode, a: NextActions, resume: Boolean = false) {
    Text(
        stringResource(R.string.what_next), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 10.dp),
    )
    val items = listOf(
        Triple(if (resume) Icons.Rounded.PlayArrow else Icons.Rounded.Replay, if (resume) R.string.next_resume else R.string.next_run_again, a.runAgain),
        Triple(Icons.AutoMirrored.Rounded.ListAlt, R.string.next_see_splits, a.seeSplits),
        Triple(Icons.Rounded.SwapHoriz, R.string.next_change_drill, a.changeDrill),
        Triple(Icons.Rounded.Flag, R.string.next_end_session, a.endSession),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { i, (icon, label, onClick) ->
                    TcCard(Modifier.weight(1f).clip(CardShape).clickable(role = Role.Button, onClick = onClick)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(icon, null, tint = if (label == R.string.next_run_again || label == R.string.next_resume) accentOf(mode) else Tc.Ink)
                            Text(stringResource(label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsRow(str: ShotString) {
    Column(Modifier.padding(top = 16.dp)) {
        RowDivider()
        Row(Modifier.height(IntrinsicSize.Min)) {
            Stat(stringResource(R.string.stat_first_shot), str.firstShotMs, Tc.Live, Modifier.weight(1f), first = true)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Tc.Line))
            Stat(stringResource(R.string.stat_best_split), str.bestSplitMs, Tc.Good, Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Tc.Line))
            Stat(stringResource(R.string.stat_avg_split), str.avgSplitMs, Tc.Ink, Modifier.weight(1f))
        }
        RowDivider()
    }
}

@Composable
private fun Stat(label: String, ms: Long?, color: Color, modifier: Modifier, first: Boolean = false) {
    Column(modifier.padding(start = if (first) 0.dp else 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)) {
        SectionLabel(label)
        Text(
            ms?.let(TimeFormat::seconds) ?: stringResource(R.string.stat_empty),
            style = Digits.style(30), color = color, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SplitsTable(str: ShotString, empty: Boolean) {
    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp)) {
            SectionLabel(stringResource(R.string.splits_col_num), Modifier.width(40.dp))
            Spacer(Modifier.weight(1f))
            SectionLabel(stringResource(R.string.splits_col_split), Modifier.width(74.dp), textAlignEnd = true)
            SectionLabel(stringResource(R.string.splits_col_time), Modifier.width(64.dp), textAlignEnd = true)
        }
        if (str.shotsMs.isEmpty()) {
            RowDivider()
            Text(
                stringResource(if (empty) R.string.result_hint_first else R.string.result_no_shots),
                style = TcText.rowSub, modifier = Modifier.padding(vertical = 14.dp, horizontal = 4.dp),
            )
            return
        }
        val splits = str.splitsMs
        val maxSplit = splits.maxOrNull()?.coerceAtLeast(1) ?: 1
        val best = str.bestSplitIndex
        splits.forEachIndexed { i, s ->
            RowDivider()
            Row(Modifier.height(37.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(40.dp), fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Tc.Muted)
                val barColor = when (i) { 0 -> Tc.Live; best -> Tc.Good; else -> Tc.Ink.copy(alpha = 0.85f) }
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Tc.Surface3)) {
                    Box(Modifier.fillMaxWidth(s.toFloat() / maxSplit).height(6.dp).clip(RoundedCornerShape(3.dp)).background(barColor))
                }
                Text(
                    TimeFormat.seconds(s), Modifier.width(74.dp), textAlign = TextAlign.End,
                    style = Digits.style(21), color = when (i) { 0 -> Tc.Live; best -> Tc.Good; else -> Tc.Ink },
                )
                Text(
                    TimeFormat.seconds(str.shotsMs[i]), Modifier.width(64.dp), textAlign = TextAlign.End,
                    style = Digits.style(18, FontWeight.Medium), color = Tc.Muted,
                )
            }
        }
    }
}

@Composable
private fun RunningContent(d: Drill, snap: EngineSnapshot, presetName: String, thresholdDbfs: Double, showHint: Boolean, onAdjust: () -> Unit) {
    val t = snap.timer
    val str = ShotString(t.shotsMs, d.parTimesMs)
    val delay = t.phase == Phase.DELAY
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Tc.Live.copy(alpha = 0.18f)))
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (delay) Tc.Dim else Tc.Live))
            }
            Spacer(Modifier.width(6.dp))
            SectionLabel(
                if (delay) stringResource(R.string.run_stand_by)
                else stringResource(R.string.run_head, d.name.uppercase(), t.stringNumber),
                color = Tc.Ink,
            )
        }
        BigTime(TimeFormat.seconds(snap.elapsedMs), 196, 58, color = if (delay) Tc.Dim else Tc.Ink, modifier = Modifier.padding(top = 22.dp))
        StringTimeline(
            shotsMs = t.shotsMs, parMs = d.parTimesMs.lastOrNull(), fillMs = snap.elapsedMs,
            beepLabel = stringResource(R.string.tl_beep),
            parLabel = d.parTimesMs.lastOrNull()?.let { stringResource(R.string.tl_par, TimeFormat.seconds(it)) },
            earlierParsMs = d.parTimesMs.dropLast(1),
            modifier = Modifier.padding(top = 18.dp, start = 2.dp, end = 2.dp),
        )
        val cfg = TimerConfig()
        // Nothing heard yet: the hint takes the place of the empty "0 / 6" and "–" cards, next to the meter.
        if (showHint) NotHearingCard(
            stringResource(R.string.hint_title), stringResource(R.string.hint_body, ((cfg.noShotEndAt(d) ?: 0) / 1000).toInt()),
            Tc.Live, onAdjust, Modifier.padding(top = 18.dp),
        ) else Row(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TcCard(Modifier.weight(1f)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SectionLabel(stringResource(R.string.kv_shots))
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 4.dp)) {
                        Text("${t.shotsMs.size}", style = Digits.style(58).copy(lineHeight = 56.sp), color = Tc.Ink)
                        if (d.expectedShots > 0) {
                            Text(
                                stringResource(R.string.kv_shots_of, d.expectedShots), style = Digits.style(28, FontWeight.Medium),
                                color = Tc.Muted, modifier = Modifier.padding(bottom = 6.dp, start = 4.dp),
                            )
                        }
                    }
                }
            }
            TcCard(Modifier.weight(1f)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SectionLabel(stringResource(R.string.kv_last_split))
                    Text(
                        str.splitsMs.lastOrNull()?.let(TimeFormat::seconds) ?: stringResource(R.string.stat_empty),
                        style = Digits.style(58).copy(lineHeight = 56.sp), color = Tc.Ink, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (snap.listening) {
            TcCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(stringResource(R.string.input_level), Modifier.weight(1f))
                        Pill(stringResource(R.string.preset_mode_pill, presetName.uppercase(), stringResource(R.string.mode_live)), Tc.Live, TcTint.Live)
                    }
                    MeterBars(
                        snap.bars, meterLevel(thresholdDbfs), Modifier.padding(top = 10.dp).height(64.dp),
                        thresholdLabel = stringResource(R.string.threshold),
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        val silence = (cfg.silenceTimeoutMs / 1000).toInt()
        if (!showHint) {
            Text(
                when {
                    !d.listens -> stringResource(R.string.stops_after_par)
                    d.expectedShots > 0 -> pluralStringResource(R.plurals.stops_after_shots_or_silence, d.expectedShots, d.expectedShots, silence)
                    else -> stringResource(R.string.stops_after_silence, silence)
                },
                style = TcText.rowSub.copy(fontSize = 14.sp), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun DryContent(
    d: Drill,
    snap: EngineSnapshot,
    session: Session?,
    sensitivity: Int,
    suggestion: ParSuggestion?,
    onSetPar: (Long) -> Unit,
    actions: NextActions,
    paused: Boolean,
    pausedByNothingHeard: Boolean,
    showHint: Boolean,
    onAdjust: () -> Unit,
) {
    val t = snap.timer
    val active = t.phase == Phase.DELAY || t.phase == Phase.RUNNING
    val reps = session?.strings.orEmpty()
    val rep = if (active) t.stringNumber else reps.size
    val par = d.parTimesMs.lastOrNull()
    val shown = when (t.phase) {
        Phase.RUNNING -> snap.elapsedMs
        Phase.DELAY -> 0L
        else -> reps.lastOrNull()?.string?.totalMs ?: 0L
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(
                if (paused && !snap.active) stringResource(R.string.dry_paused) else stringResource(R.string.rep_n, rep.coerceAtLeast(1)),
                Modifier.weight(1f), color = if (paused && !snap.active) Tc.Dry else Tc.Ink,
            )
            if (d.clickDetection) {
                val level = stringResource(
                    when { sensitivity >= 8 -> R.string.level_high; sensitivity >= 5 -> R.string.level_medium; else -> R.string.level_low }
                )
                Pill(stringResource(R.string.click_detect_level, level), Tc.Dry, TcTint.Dry, icon = Icons.Rounded.Hearing)
            } else {
                Pill(stringResource(R.string.pill_par_only), Tc.Dry, TcTint.Dry)
            }
        }
        Box(Modifier.padding(top = 18.dp).size(300.dp).align(Alignment.CenterHorizontally), contentAlignment = Alignment.Center) {
            val progress = if (par != null && par > 0) (shown.toFloat() / par).coerceIn(0f, 1f) else if (shown > 0) 1f else 0f
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 14.dp.toPx()
                val inset = stroke / 2 + 6.dp.toPx()
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(Tc.Surface3, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                drawArc(Tc.Dry, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                val r = arcSize.width / 2
                drawCircle(Tc.Ink, 6.dp.toPx(), Offset(size.width / 2, inset))
                drawCircle(Tc.Dry, 3.dp.toPx(), Offset(size.width / 2, inset))
                if (r <= 0) return@Canvas
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // The phase in words, so it reads from a few steps away: wait for the beep, rest, paused.
                val (phaseText, phaseColor) = when {
                    t.phase == Phase.DELAY -> stringResource(R.string.dry_wait_beep) to Tc.Dry
                    t.phase == Phase.REST -> {
                        val left = (((t.nextStartAtMs ?: 0) - snap.nowMs) / 1000 + 1).coerceAtLeast(0)
                        stringResource(R.string.dry_rest_in, left.toInt()) to Tc.Dry
                    }
                    paused && !snap.active -> stringResource(R.string.dry_paused) to Tc.Dry
                    else -> stringResource(R.string.elapsed) to Tc.Muted
                }
                SectionLabel(phaseText, color = phaseColor)
                Text(TimeFormat.seconds(shown), style = Digits.style(104).copy(lineHeight = 96.sp), color = if (t.phase == Phase.DELAY) Tc.Dim else Tc.Ink)
                SectionLabel(
                    if (par != null) stringResource(R.string.par_beep_at, ParText.of(d.parTimesMs)) else stringResource(R.string.no_par_set),
                    color = Tc.Dry,
                )
            }
        }
        if (showHint) {
            val endS = ((TimerConfig().noShotEndAt(d) ?: 0) / 1000).toInt()
            NotHearingCard(
                stringResource(R.string.hint_title_click), stringResource(R.string.hint_body_click, endS), Tc.Dry, onAdjust,
                Modifier.padding(top = 12.dp),
            )
        } else if (!snap.active && !snap.micSilenced && d.clickDetection && reps.lastOrNull()?.shotsMs?.isEmpty() == true && (!paused || pausedByNothingHeard)) {
            // Only about the rep that heard nothing: not after a Pause the user chose.
            NotHearingCard(
                stringResource(R.string.hint_none_title_click),
                stringResource(if (pausedByNothingHeard) R.string.hint_none_body_click else R.string.hint_none_body_click_manual),
                Tc.Dry, onAdjust, Modifier.padding(top = 12.dp),
            )
        }
        if (!snap.active && reps.isNotEmpty()) {
            if (suggestion != null) BestCard(suggestion, onSetPar)
            WhatNext(FireMode.DRY, actions, resume = paused)
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp, start = 4.dp, end = 4.dp, bottom = 6.dp)) {
            SectionLabel(stringResource(R.string.reps_col_rep), Modifier.weight(1f))
            // Par-only reps have no click time: show the par they ran with instead of a column of dashes.
            SectionLabel(stringResource(if (d.clickDetection) R.string.reps_col_click else R.string.reps_col_par), Modifier.padding(end = 36.dp))
        }
        reps.withIndex().reversed().forEach { (i, r) ->
            RowDivider()
            val total = r.string.totalMs
            val parOnlyRep = total == null && !d.clickDetection && r.parTimesMs.isNotEmpty()
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(62.dp), fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Tc.Ink)
                Text(stringResource(R.string.reps_delay, Fmt.oneDecimal(r.delayMs)), Modifier.weight(1f), fontSize = 14.sp, color = Tc.Muted)
                Text(
                    when {
                        total != null -> TimeFormat.seconds(total)
                        parOnlyRep -> ParText.of(r.parTimesMs)
                        else -> stringResource(R.string.stat_empty)
                    },
                    style = Digits.style(22), color = if (parOnlyRep) Tc.Muted else Tc.Ink, textAlign = TextAlign.End, modifier = Modifier.width(70.dp),
                )
                Box(Modifier.width(36.dp), contentAlignment = Alignment.CenterEnd) {
                    val under = r.string.underPar
                    if (under == true) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.cd_under_par), tint = Tc.Good, modifier = Modifier.size(22.dp))
                    else if (under == false) Icon(Icons.Rounded.Cancel, stringResource(R.string.cd_over_par), tint = Tc.Bad, modifier = Modifier.size(22.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun BottomActions(
    dry: Boolean,
    phase: Phase,
    hasStrings: Boolean,
    paused: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPause: () -> Unit,
    onEnd: () -> Unit,
    onNextRep: () -> Unit,
) {
    val active = phase == Phase.DELAY || phase == Phase.RUNNING || phase == Phase.REST
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when {
            dry && active -> {
                RoundAction(Icons.Rounded.Pause, stringResource(R.string.action_pause), onPause)
                GoButton(stringResource(R.string.action_next_rep), Icons.Rounded.SkipNext, GoStyle.DRY, onNextRep, Modifier.weight(1f))
                RoundAction(Icons.Rounded.StopCircle, stringResource(R.string.action_end), onEnd)
            }
            // Dry fire between reps or paused: END stays where it was, the big button resumes.
            dry && (paused || hasStrings) -> {
                GoButton(
                    stringResource(if (paused) R.string.action_resume else R.string.action_next_rep),
                    Icons.Rounded.PlayArrow, GoStyle.DRY, onNextRep, Modifier.weight(1f),
                )
                RoundAction(Icons.Rounded.StopCircle, stringResource(R.string.action_end), onEnd)
            }
            active -> GoButton(stringResource(R.string.action_stop), Icons.Rounded.Stop, GoStyle.STOP, onStop, Modifier.weight(1f))
            else -> GoButton(
                stringResource(
                    when {
                        !hasStrings -> R.string.action_start
                        dry -> R.string.action_next_rep
                        else -> R.string.action_next_string
                    }
                ),
                Icons.Rounded.PlayArrow, if (dry) GoStyle.DRY else GoStyle.LIVE, onStart, Modifier.weight(1f),
            )
        }
    }
}

