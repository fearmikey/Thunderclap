package com.fearmikey.thunderclap.timer

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.thunderclap.audio.BeepPlayer
import com.fearmikey.thunderclap.audio.LevelMonitor
import com.fearmikey.thunderclap.audio.MicSources
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.SessionEnd
import com.fearmikey.thunderclap.core.withLastPar
import com.fearmikey.thunderclap.core.withQuickPar
import com.fearmikey.thunderclap.data.AppSettings
import com.fearmikey.thunderclap.data.BeepSettings
import com.fearmikey.thunderclap.data.DrillStore
import com.fearmikey.thunderclap.data.DryOverConfirm
import com.fearmikey.thunderclap.data.Session
import com.fearmikey.thunderclap.data.SessionCsv
import com.fearmikey.thunderclap.data.SessionRules
import com.fearmikey.thunderclap.data.SessionStore
import com.fearmikey.thunderclap.data.SettingsStore
import com.fearmikey.thunderclap.data.StringRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * App-wide state holder (activity scoped): settings, drills, sessions, the live engine and the
 * level monitor. Screens read its StateFlows and call its actions.
 */
class TimerViewModel(app: Application) : AndroidViewModel(app) {
    val settingsStore = SettingsStore(app)
    val drillStore = DrillStore(app)
    val sessionStore = SessionStore(app)
    private val statePrefs = app.getSharedPreferences("timer_state", Context.MODE_PRIVATE)

    val settings: StateFlow<AppSettings> = settingsStore.state
    val drills: StateFlow<List<Drill>> = drillStore.drills
    val sessions: StateFlow<List<Session>> = sessionStore.sessions

    private val engine = TimerEngine { MicSources.create(app, settings.value.debugFileMic) }
    val snapshot: StateFlow<EngineSnapshot> = engine.snapshot

    val levelMonitor = LevelMonitor { MicSources.create(app, settings.value.debugFileMic) }

    private val _currentSessionId = MutableStateFlow(statePrefs.getString("current_session", null))

    /** The session the timer screen shows (null before the first string). */
    val currentSession: StateFlow<Session?> =
        combine(sessions, _currentSessionId) { list, id -> list.firstOrNull { it.id == id } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, sessionStore.get(_currentSessionId.value ?: ""))

    /** The selected drill, with the timer's LIVE/DRY switch applied. */
    val drill: StateFlow<Drill> = combine(drills, settings) { list, s -> resolveDrill(list, s) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, resolveDrill(drills.value, settings.value))

    private var runSession: Session? = null
    private var forceNewSession = false

    private val _paused = MutableStateFlow(false)
    /** Dry fire: the session is paused (Pause, nothing heard with auto-repeat on, or the app left the screen). */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _pausedByNothingHeard = MutableStateFlow(false)
    /** The pause came from a rep that heard no click (not from Pause): only then does "No click heard" show. */
    val pausedByNothingHeard: StateFlow<Boolean> = _pausedByNothingHeard.asStateFlow()

    private val _leftScreen = MutableStateFlow(false)
    /** The run was stopped because the app left the screen; the timer screen says so until the next start. */
    val stoppedWhenLeft: StateFlow<Boolean> = _leftScreen.asStateFlow()

    private val _testBeepPlaying = MutableStateFlow(false)
    /** True while Test beep plays, so the button can show it. */
    val testBeepPlaying: StateFlow<Boolean> = _testBeepPlaying.asStateFlow()

    init {
        viewModelScope.launch {
            engine.finished.collect { f -> onFinished(f) }
        }
    }

    private fun resolveDrill(list: List<Drill>, s: AppSettings): Drill {
        val d = list.firstOrNull { it.id == s.lastDrillId } ?: list.firstOrNull() ?: DrillPresets.billDrill
        return d.copy(fireMode = s.fireMode)
    }

    // ---- timer ----

    /** True when Start needs the RECORD_AUDIO permission first. */
    fun needsMicPermission(): Boolean {
        val ctx = getApplication<Application>()
        val fileMic = settings.value.debugFileMic && MicSources.isDebuggable(ctx)
        return drill.value.listens && !fileMic && !MicSources.hasPermission(ctx)
    }

    fun start() {
        if (engine.isRunning) return
        levelMonitor.stop()
        val d = drill.value
        val s = settings.value
        val cur = currentSession.value
        val continued = cur.takeIf { !forceNewSession && SessionRules.continues(it, d, System.currentTimeMillis()) }
        forceNewSession = false
        val session = continued ?: Session(
            id = "s" + System.currentTimeMillis(),
            drillId = d.id, drillName = d.name,
            startedAtEpochMs = System.currentTimeMillis(),
            fireMode = d.fireMode, preset = s.preset(d.fireMode),
        )
        runSession = session
        _paused.value = false
        _pausedByNothingHeard.value = false
        _leftScreen.value = false
        if (continued == null) setCurrentSession(null)
        engine.start(
            RunParams(
                drill = d, detection = s.detection(d.fireMode), beep = s.beep, btDelayMs = s.btDelayMs,
                lastStringNumber = session.strings.size,
            )
        )
    }

    /** Live STOP: ends the string; a string with no shots is kept too, so History matches what happened. */
    fun stop() = engine.stop(keepEmpty = true)

    /** Stop before leaving the screen: shots heard so far are kept, an empty string is dropped. */
    fun stopForLeaving() = engine.stop(keepEmpty = false)

    fun nextRep() {
        _paused.value = false; _pausedByNothingHeard.value = false; _leftScreen.value = false
        if (engine.isRunning) engine.nextRep() else start()
    }

    /** Dry fire PAUSE: stops the rep in progress (dropped if nothing was heard yet) and waits for Resume or End. */
    fun pause() {
        engine.stop(keepEmpty = false)
        _paused.value = true
        _pausedByNothingHeard.value = false
    }

    private val _sessionEnd = MutableStateFlow<SessionEnd>(SessionEnd.Idle)
    /** Progress of [endSession]; the timer screen moves on to the summary (or home) once it has ended. */
    val sessionEnd: StateFlow<SessionEnd> = _sessionEnd.asStateFlow()

    /**
     * End session: stop; the strings stay on screen and the next Start begins a new session. The rep in
     * progress is saved by the engine thread, so [sessionEnd] turns to Ended only after that has arrived.
     */
    fun endSession() {
        if (_sessionEnd.value == SessionEnd.Stopping) return
        _sessionEnd.value = SessionEnd.Stopping
        engine.stop(keepEmpty = false)
        forceNewSession = true
        _paused.value = false
        _pausedByNothingHeard.value = false
        viewModelScope.launch {
            engine.awaitStopped()
            // Ended stays ended after the app was closed: the next Start must not pick this session up again.
            statePrefs.edit { remove("current_session") }
            val id = runSession?.id ?: _currentSessionId.value
            _sessionEnd.value = SessionEnd.Ended(id?.takeIf { sessionStore.get(it)?.strings?.isNotEmpty() == true })
        }
    }

    /** The timer screen has moved on after [endSession]. */
    fun sessionEndHandled() { _sessionEnd.value = SessionEnd.Idle }

    /**
     * The app left the screen (Home, another app, screen off) while a string or auto reps ran: stop rather
     * than keep beeping and listening unseen (Android also hands background apps a silent microphone).
     * Live fire keeps the interrupted string like STOP does (once its beep has played), so the session is in
     * History as the notice promises; dry fire pauses.
     */
    fun onLeftScreen() {
        if (!engine.isRunning) return
        if (drill.value.fireMode == FireMode.DRY) pause() else engine.stop(keepEmpty = true)
        _leftScreen.value = true
    }

    /** Reset: clear the shown result; the next Start begins a new session. */
    fun reset() {
        if (engine.isRunning) engine.stop()
        setCurrentSession(null)
        runSession = null
        engine.clear(0)
    }

    private fun setCurrentSession(id: String?) {
        _currentSessionId.value = id
        statePrefs.edit { putString("current_session", id) }
    }

    private fun onFinished(f: FinishedString) {
        val base = runSession ?: return
        // Pause/End/leaving before any shot: the interrupted string is not worth keeping.
        if (f.discard) return
        // Nothing heard with auto reps on: the reps stop and wait, so a deaf mic doesn't fill History.
        if (f.heardNothing && drill.value.autoRepeat && drill.value.fireMode == FireMode.DRY) {
            _paused.value = true
            _pausedByNothingHeard.value = true
        }
        val latest = sessionStore.get(base.id) ?: base
        val rec = StringRecord(
            atEpochMs = System.currentTimeMillis(),
            shotsMs = f.shotsMs,
            parTimesMs = f.parTimesMs,
            delayMs = f.delayMs,
            beepSource = when (f.beepSource) {
                BeepSource.MIC -> "mic"; BeepSource.TIMESTAMP -> "timestamp"; BeepSource.NONE -> ""
            },
        )
        val next = latest.copy(strings = latest.strings + rec)
        runSession = next
        sessionStore.save(next)
        setCurrentSession(next.id)
    }

    // ---- settings ----

    /** Home screen mode pick: switches the fire mode and brings that mode's last drill back. */
    fun enterMode(m: FireMode) { if (!engine.isRunning) settingsStore.update { it.enterMode(m) } }

    /** Selects a drill for the current fire mode (the mode comes from the home screen, not the drill). */
    fun selectDrill(id: String, edit: ((Drill) -> Drill)? = null) {
        val d = drillStore.get(id) ?: return
        // Dry-fire setup carries the MODE step's choice (click detection, auto-repeat) over to the picked drill.
        if (edit != null) edit(d).let { if (it != d) drillStore.save(it) }
        settingsStore.update { it.withLastDrill(id) }
    }

    fun saveDrill(d: Drill) {
        drillStore.save(d)
        settingsStore.update { it.withLastDrill(d.id) }
    }

    /** Edits the selected drill in place (dry-fire MODE step, par suggestion). */
    fun updateDrill(f: (Drill) -> Drill) {
        val cur = drill.value
        val next = f(cur)
        if (next != cur) saveDrill(next)
    }

    /** "Try par 1.90?" -> Set: the drill's last par becomes [ms]. */
    fun setLastPar(ms: Long) = updateDrill { it.withLastPar(ms) }

    /** Quick par editor (GO, drill cards, timer screen): [ms] replaces the drill's last par, null removes it. */
    fun setPar(drillId: String, ms: Long?) {
        val d = drillStore.get(drillId) ?: return
        val next = d.withQuickPar(ms)
        if (next != d) drillStore.save(next)
    }

    fun deleteDrill(id: String) {
        drillStore.delete(id)
        if (settings.value.lastDrillId == id) settingsStore.update { it.withLastDrill(drills.value.first().id) }
    }

    // ---- guided setup ----

    /** START on GO: this mode's setup counts as done and Quick start offers it from now on. */
    fun completeSetup(m: FireMode) = settingsStore.update {
        if (m == FireMode.LIVE) it.copy(liveSetupDone = true, quickStartMode = m) else it.copy(drySetupDone = true, quickStartMode = m)
    }

    /** Settings: "Show setup steps again". */
    fun resetSetupSteps() = settingsStore.update { it.copy(liveSetupDone = false, drySetupDone = false) }

    fun setDrySafetyChecklist(on: Boolean) = settingsStore.update { it.copy(drySafetyChecklist = on) }
    fun setDryOver(mode: DryOverConfirm) = settingsStore.update { it.copy(dryOver = mode) }

    /** Calibration result from the HEAR step or the dry test click: keeps the preset, sets the sensitivity. */
    fun setCalibratedSensitivity(m: FireMode, sensitivity: Int) = settingsStore.update {
        it.withDetection(it.preset(m), it.detection(m).copy(sensitivity = sensitivity.coerceIn(1, 10)), m, calibrated = true)
    }

    /** Outdoor/Indoor on the HEAR step. */
    fun setLivePreset(p: DetectionPreset) = settingsStore.update {
        if (it.livePreset == p) it else it.withDetection(p, DetectionConfig.preset(p, it.liveDetection), FireMode.LIVE)
    }

    fun updateBeep(f: (BeepSettings) -> BeepSettings) = settingsStore.update { it.copy(beep = f(it.beep)) }
    fun setBtDelay(ms: Int) = settingsStore.update { it.copy(btDelayMs = ms.coerceIn(0, 1_000)) }

    fun setPreset(p: DetectionPreset) = settingsStore.update {
        it.withDetection(p, DetectionConfig.preset(p, it.detection()))
    }

    fun setDetection(c: DetectionConfig) = settingsStore.update { it.withDetection(DetectionPreset.CUSTOM, c) }

    fun setDebugFileMic(on: Boolean) = settingsStore.update { it.copy(debugFileMic = on) }

    private var testBeepBusy = false
    fun testBeep() {
        if (testBeepBusy || engine.isRunning) return
        testBeepBusy = true
        _testBeepPlaying.value = true
        val beep = settings.value.beep
        viewModelScope.launch(Dispatchers.Default) {
            val p = BeepPlayer(beep)
            if (p.open()) {
                p.play()
                delay(beep.durationMs + 300L)
                p.close()
            } else delay(600)
            _testBeepPlaying.value = false
            testBeepBusy = false
        }
    }

    /** The phone's media volume (the beep plays on the media stream), 0..1. */
    fun mediaVolume(): Float {
        val am = getApplication<Application>().getSystemService(AudioManager::class.java) ?: return 1f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return if (max <= 0) 1f else am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }

    // ---- history ----

    fun updateString(sessionId: String, index: Int, f: (StringRecord) -> StringRecord) {
        val s = sessionStore.get(sessionId) ?: return
        val rec = s.strings.getOrNull(index) ?: return
        val next = s.copy(strings = s.strings.toMutableList().also { it[index] = f(rec) })
        sessionStore.save(next)
        if (runSession?.id == sessionId) runSession = next
    }

    fun deleteSession(id: String) {
        sessionStore.delete(id)
        if (_currentSessionId.value == id) reset()
    }

    /** Writes the sessions as CSV to a CreateDocument Uri. */
    suspend fun exportCsv(uri: Uri, sessionIds: List<String>): Boolean = withContext(Dispatchers.IO) {
        val list = sessionIds.mapNotNull { sessionStore.get(it) }
        val text = SessionCsv.format(list, ZoneId.systemDefault())
        runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                ?: error("no stream")
        }.isSuccess
    }

    override fun onCleared() {
        engine.stop()
        levelMonitor.stop()
    }
}
