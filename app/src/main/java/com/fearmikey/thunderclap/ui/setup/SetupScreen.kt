package com.fearmikey.thunderclap.ui.setup

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.audio.MicSources
import com.fearmikey.thunderclap.core.ClickTest
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.SetupFlow
import com.fearmikey.thunderclap.core.SetupStep
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.TopBar
import com.fearmikey.thunderclap.ui.drill.QuickParDialog
import com.fearmikey.thunderclap.ui.theme.Tc
import kotlin.math.roundToInt

/** How the setup was opened: from the home screen (mode card / Quick start) or "Change drill" after a string. */
enum class SetupEntry { HOME, CHANGE_DRILL }

/**
 * Guided setup (mockups g2-g6): live HEAR · DRILL · GO, dry SAFETY · MODE · DRILL · GO.
 * System back walks back a step; leaving the first step (or the top bar arrow) calls [onExit].
 */
@Composable
fun SetupScreen(
    vm: TimerViewModel,
    mode: FireMode,
    entry: SetupEntry,
    onExit: () -> Unit,
    onOpenDrillEditor: (String?) -> Unit,
    onStarted: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val drill by vm.drill.collectAsStateWithLifecycle()
    val drills by vm.drills.collectAsStateWithLifecycle()
    val meter by vm.levelMonitor.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    var flowText by rememberSaveable {
        val s = vm.settings.value
        mutableStateOf(
            when (entry) {
                SetupEntry.HOME -> SetupFlow.start(mode, s.setupDone(mode), s.drySafetyChecklist)
                SetupEntry.CHANGE_DRILL -> SetupFlow.changeDrill(mode)
            }.encode()
        )
    }
    val flow = SetupFlow.decode(flowText) ?: SetupFlow.start(mode, false, settings.drySafetyChecklist)
    fun go(f: SetupFlow) { flowText = f.encode() }

    // The mode comes from the home screen; switch to it (and its last drill) once per visit.
    var entered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!entered && entry == SetupEntry.HOME) vm.enterMode(mode)
        entered = true
    }

    BackHandler { flow.back()?.let(::go) ?: onExit() }

    // ---- microphone ----
    fun micOk() = MicSources.hasPermission(context) || (settings.debugFileMic && MicSources.isDebuggable(context))
    var micAllowed by rememberSaveable { mutableStateOf(micOk()) }
    var showRationale by rememberSaveable { mutableStateOf(false) }
    var askedMic by rememberSaveable { mutableStateOf(false) }
    var startAfterGrant by rememberSaveable { mutableStateOf(false) }
    val start = {
        vm.completeSetup(mode)
        onStarted()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micAllowed = granted || micOk()
        if (startAfterGrant) {
            startAfterGrant = false
            if (granted) start() else Toast.makeText(context, resources.getString(R.string.mic_denied), Toast.LENGTH_LONG).show()
        }
    }
    LifecycleResumeEffect(settings.debugFileMic) {
        micAllowed = micOk()
        onPauseOrDispose { }
    }

    // ---- step state ----
    var checks by rememberSaveable { mutableIntStateOf(0) } // SAFETY bitmask
    var calSens by rememberSaveable { mutableStateOf<Int?>(null) } // HEAR result
    var clickDb by rememberSaveable { mutableStateOf<Int?>(null) } // MODE test click
    var modeWalked by rememberSaveable { mutableStateOf(false) }
    var hearSkipped by rememberSaveable { mutableStateOf(false) } // "Do this later": nothing calibrated
    var parFor by rememberSaveable { mutableStateOf<String?>(null) } // quick par editor for this drill id
    val testPlaying by vm.testBeepPlaying.collectAsStateWithLifecycle()
    LaunchedEffect(flow.step) { if (flow.step == SetupStep.MODE) modeWalked = true }

    // The level monitor runs while HEAR is calibrating or MODE tests the click.
    val step = flow.step
    val listening = micAllowed && (step == SetupStep.HEAR || (step == SetupStep.MODE && drill.clickDetection))
    LifecycleResumeEffect(listening, step) {
        if (listening) {
            val base = settings.detection(mode)
            // Same as the calibration dialog: listen at full sensitivity, then set it from the peaks.
            vm.levelMonitor.setConfig(base.copy(sensitivity = 10))
            vm.levelMonitor.start()
        }
        onPauseOrDispose { if (listening) vm.levelMonitor.stop() }
    }
    val peaks = if (listening && meter.running) meter.hitPeaks else emptyList()
    LaunchedEffect(step, peaks.size) {
        if (step == SetupStep.HEAR && calSens == null && peaks.size >= 3) {
            calSens = DetectionConfig.sensitivityForPeak(peaks.take(3).min())
        }
        if (step == SetupStep.MODE && peaks.isNotEmpty()) {
            val quietest = ClickTest.calibrationPeak(peaks)!!
            clickDb = quietest.roundToInt()
            vm.setCalibratedSensitivity(FireMode.DRY, DetectionConfig.sensitivityForPeak(quietest))
        }
    }

    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false; startAfterGrant = false },
            icon = { Icon(Icons.Rounded.Mic, null) },
            title = { Text(stringResource(R.string.mic_rationale_title)) },
            text = { Text(stringResource(R.string.mic_rationale_body)) },
            confirmButton = {
                TextButton({ showRationale = false; permission.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text(stringResource(R.string.mic_rationale_allow))
                }
            },
            dismissButton = { TextButton({ showRationale = false; startAfterGrant = false }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Tc.Surface2,
        )
    }
    // Live fire asks for the microphone on HEAR, with the rationale first.
    LaunchedEffect(step, micAllowed) {
        if (step == SetupStep.HEAR && !micAllowed && !askedMic) {
            askedMic = true
            showRationale = true
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(
            stringResource(if (mode == FireMode.LIVE) R.string.setup_live_title else R.string.setup_dry_title),
            onBack = onExit,
        ) {
            if (step == SetupStep.GO && settings.setupDone(mode)) {
                TextButton({ go(flow.restart(settings.drySafetyChecklist)) }) {
                    Text(stringResource(R.string.change_setup), color = accentOf(mode), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        Stepper(flow.stepperSteps(settings.drySafetyChecklist), step, mode, skipped = if (hearSkipped) setOf(SetupStep.HEAR) else emptySet())
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            when (step) {
                SetupStep.SAFETY -> SafetyStep(checks, settings.dryOver) { bit -> checks = checks xor bit }
                SetupStep.HEAR -> HearStep(
                    settings = settings, meter = meter, micAllowed = micAllowed, listening = listening,
                    heard = calSens?.let { 3 } ?: peaks.size.coerceAtMost(3), calSens = calSens,
                    onPreset = vm::setLivePreset,
                    onAllowMic = { permission.launch(Manifest.permission.RECORD_AUDIO) },
                    onStartOver = { calSens = null; vm.levelMonitor.resetHits() },
                )
                SetupStep.MODE -> ModeStep(
                    drill = drill, settings = settings, meter = meter, micAllowed = micAllowed, clickDb = clickDb,
                    onClick = { on -> vm.updateDrill { it.copy(clickDetection = on) } },
                    onAutoRepeat = { on -> vm.updateDrill { it.copy(autoRepeat = on) } },
                    onRest = { ms -> vm.updateDrill { it.copy(restMs = ms) } },
                    onAllowMic = { permission.launch(Manifest.permission.RECORD_AUDIO) },
                )
                SetupStep.DRILL -> DrillStep(
                    mode = mode, drills = drills, selectedId = drill.id,
                    onSelect = { id ->
                        val cur = drill
                        if (mode == FireMode.DRY && modeWalked) {
                            vm.selectDrill(id) { it.copy(clickDetection = cur.clickDetection, autoRepeat = cur.autoRepeat, restMs = cur.restMs) }
                        } else vm.selectDrill(id)
                    },
                    onEditPar = { id -> parFor = id },
                    onEditDrill = { onOpenDrillEditor(drill.id) },
                    onBuildOwn = { onOpenDrillEditor(null) },
                )
                SetupStep.GO -> {
                    val vol by rememberMediaVolume(vm::mediaVolume)
                    GoStep(
                        mode = mode, drill = drill, settings = settings,
                        showTip = !settings.setupDone(mode),
                        testPlaying = testPlaying,
                        mediaVolume = vol,
                        onEditDrill = { go(flow.edit(SetupStep.DRILL)) },
                        onEditPar = { parFor = drill.id },
                        onCalibrate = { hearSkipped = false; go(flow.edit(SetupStep.HEAR)) },
                        onTestBeep = vm::testBeep,
                        onStart = {
                            if (vm.needsMicPermission()) { startAfterGrant = true; showRationale = true } else start()
                        },
                    )
                }
            }
        }
        val back = if (flow.isFirst) null else stringResource(R.string.action_back)
        when (step) {
            SetupStep.SAFETY -> {
                val n = Integer.bitCount(checks)
                SetupBottomBar(
                    mode, if (n == 3) stringResource(R.string.action_next) else stringResource(R.string.safety_progress, n),
                    enabled = n == 3, onCta = { go(flow.next()) },
                )
            }
            SetupStep.HEAR -> {
                val heard = calSens?.let { 3 } ?: peaks.size.coerceAtMost(3)
                if (heard >= 3) {
                    SetupBottomBar(
                        mode, stringResource(R.string.action_next), enabled = true,
                        onCta = { calSens?.let { vm.setCalibratedSensitivity(FireMode.LIVE, it) }; hearSkipped = false; go(flow.next()) },
                    )
                } else {
                    HearBottomBar(
                        status = if (heard == 0) stringResource(R.string.hear_fire_three) else pluralStringResource(R.plurals.hear_fire_more, 3 - heard, 3 - heard),
                        listening = listening && meter.running,
                        later = stringResource(R.string.hear_later),
                        onLater = { hearSkipped = true; go(flow.next()) },
                    )
                }
            }
            SetupStep.MODE, SetupStep.DRILL -> SetupBottomBar(
                mode, stringResource(R.string.action_next), enabled = true, onCta = { go(flow.next()) },
                ghost = back, onGhost = { flow.back()?.let(::go) },
            )
            SetupStep.GO -> Unit
        }
    }
    parFor?.let { id ->
        drills.firstOrNull { it.id == id }?.let { d ->
            QuickParDialog(d, onDismiss = { parFor = null }, onSet = { ms -> vm.setPar(id, ms) })
        }
    }
}
