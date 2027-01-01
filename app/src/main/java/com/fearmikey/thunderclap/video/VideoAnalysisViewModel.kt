@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.video

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.fearmikey.thunderclap.core.BeepCandidate
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.ClipRange
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.EtaEstimator
import com.fearmikey.thunderclap.core.ExportSize
import com.fearmikey.thunderclap.core.ExportSizing
import com.fearmikey.thunderclap.core.ExportTrim
import com.fearmikey.thunderclap.core.HitZone
import com.fearmikey.thunderclap.core.HitFactorTimeline
import com.fearmikey.thunderclap.core.Hits
import com.fearmikey.thunderclap.core.MarkerHint
import com.fearmikey.thunderclap.core.MarkerHints
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.PlaybackSpeed
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.VideoAnalysis
import com.fearmikey.thunderclap.core.VideoAudio
import com.fearmikey.thunderclap.core.VideoMarkers
import com.fearmikey.thunderclap.core.VideoSession
import com.fearmikey.thunderclap.core.VideoShotDetector
import com.fearmikey.thunderclap.core.Waveform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LoadPhase { EMPTY, DECODING, READY }

/** Why the analysis has no automatic result (the screen offers "Set beep at playhead"). */
enum class AnalysisIssue { NO_AUDIO, NO_BEEP, TOO_LONG }

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int, val etaMs: Long?) : ExportState
    data object Saving : ExportState
    data class Saved(val uri: Uri) : ExportState
    data class Failed(val message: String) : ExportState
    /** Stopped by the user; nothing was saved. */
    data object Cancelled : ExportState
}

data class VideoUiState(
    val phase: LoadPhase = LoadPhase.EMPTY,
    val uri: Uri? = null,
    val info: VideoInfo? = null,
    val decodeProgress: Float = 0f,
    val issue: AnalysisIssue? = null,
    val beepCandidates: List<BeepCandidate> = emptyList(),
    /** Index into [beepCandidates], or -1 when the beep was set by hand. */
    val beepIndex: Int = -1,
    val markers: VideoMarkers = VideoMarkers(),
    val preset: DetectionPreset = DetectionPreset.OUTDOOR,
    val parTimesMs: List<Long> = emptyList(),
    val style: OverlayStyle = OverlayStyle(),
    val export: ExportState = ExportState.Idle,
    val exportSize: ExportSize = ExportSize.DEFAULT,
    val canUndo: Boolean = false,
    val sampleRate: Int = 0,
    /** Hits, power factor and official time entered for this clip (not tied to a timer session). */
    val score: Scorecard = Scorecard(),
    /** With [AnalysisIssue.TOO_LONG]: about the longest clip this phone can analyze (0 = unknown). */
    val maxMinutes: Int = 0,
    /** Markers were changed by hand since the last detection (re-detecting would replace them). */
    val markersEdited: Boolean = false,
    /** Set once when earlier work on this clip was restored (the screen says so, then clears it). */
    val restoredAtMs: Long? = null,
    /** Export only the run (2 s before the beep to 3 s after the last shot) instead of the whole clip. */
    val trimToRun: Boolean = true,
    /** The picked clip looks like a Thunderclap export (it already has a HUD burned in). */
    val pickedExport: Boolean = false,
    /** "Hit factor gauge" on the overlay screen (per clip, off by default; needs hits). */
    val hfGauge: Boolean = false,
) {
    val string: ShotString get() = markers.toShotString(parTimesMs)

    /** The running hit factor the gauge draws, or null when it is off or there are no hits. */
    val gauge: HitFactorTimeline? get() = if (hfGauge) HitFactorTimeline.of(string, score) else null
    val beepFreqHz: Double? get() = beepCandidates.getOrNull(beepIndex)?.freqHz
    val hasAudio: Boolean get() = issue != AnalysisIssue.NO_AUDIO
    val exporting: Boolean get() = export is ExportState.Running || export is ExportState.Saving

    /** The part of the clip an export would contain (null = the whole clip). */
    val exportRange: ClipRange?
        get() {
            if (!trimToRun) return null
            val beep = markers.beepMs ?: return null
            return ExportTrim.range(beep, string.totalMs?.let { beep + it }, info?.durationMs ?: 0)
        }

    /** Everything an export depends on: a saved export no longer matches once this changes. */
    internal val exportSignature: List<Any?> get() = listOf(uri, markers, parTimesMs, style, score, exportSize, exportRange, hfGauge)
}

/** One undo step: the markers and the detection choice that produced them. */
private data class UndoEntry(val markers: VideoMarkers, val preset: DetectionPreset, val beepIndex: Int)

/**
 * Video analysis state: picked clip, decoded audio, editable markers, overlay style and export.
 * Owns the preview ExoPlayer so it survives configuration changes. The work on each clip is saved
 * ([VideoSessionStore]) as it changes, so leaving the screen never loses it.
 */
class VideoAnalysisViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = OverlayPrefs(app)
    private val sessions = VideoSessionStore(app)
    private val clips = ScoredClips(app)

    private val _state = MutableStateFlow(
        VideoUiState(
            style = prefs.load(),
            score = Scorecard(powerFactor = prefs.loadPowerFactor()),
            preset = prefs.loadPreset(),
            exportSize = prefs.loadExportSize(),
            trimToRun = prefs.loadTrimToRun(),
        ),
    )
    val state: StateFlow<VideoUiState> = _state.asStateFlow()

    /** The last clip worked on, when it can still be opened (the intro screen offers to continue it). */
    private val _resumable = MutableStateFlow<VideoSession?>(null)
    val resumable: StateFlow<VideoSession?> = _resumable.asStateFlow()

    /** Every scored clip, newest first; null until loaded. */
    private val _videos = MutableStateFlow<List<VideoSession>?>(null)
    val videos: StateFlow<List<VideoSession>?> = _videos.asStateFlow()

    /** The video just deleted from the list, while Undo is offered. */
    private val _deletedVideo = MutableStateFlow<VideoSession?>(null)
    val deletedVideo: StateFlow<VideoSession?> = _deletedVideo.asStateFlow()
    private var deleteJob: Job? = null

    /**
     * Markers worth a second look (marker index -> reason), from the splits, each marker's loudness,
     * the official time and the rounds scored. Recomputed when one of those changes.
     */
    val hints: StateFlow<Map<Int, MarkerHint>> = _state
        .map { HintInput(it.markers, autoMarkers, it.score.officialTimeMs, it.score.hits.rounds.takeIf { r -> r > 0 }, it.phase == LoadPhase.READY) }
        .distinctUntilChanged()
        .map { k ->
            if (!k.ready) return@map emptyMap()
            val a = audio
            val env = shotEnvelope
            fun levels(m: VideoMarkers) =
                if (a != null && env != null) m.shotsMs.map { MarkerHints.levelDb(env, a.sampleAt(it), a.sampleRate) } else emptyList()
            val now = MarkerHints.find(k.markers, levels(k.markers), k.officialMs, k.rounds)
            // What detection itself flagged stays flagged while that marker is there: deleting the other
            // shots of a late group must not make its last one look fine.
            val detected = k.auto?.takeIf { it.beepMs == k.markers.beepMs }?.let { auto ->
                MarkerHints.find(auto, levels(auto), null, null).mapNotNull { (i, h) ->
                    k.markers.shotsMs.indexOf(auto.shotsMs[i]).takeIf { it >= 0 }?.let { it to h }
                }.toMap()
            }.orEmpty()
            detected + now
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private data class HintInput(
        val markers: VideoMarkers,
        val auto: VideoMarkers?,
        val officialMs: Long?,
        val rounds: Int?,
        val ready: Boolean,
    )

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setRenderersFactory(
            DefaultRenderersFactory(app)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(CodecFallback.selector),
        )
        .build()
        .apply {
            addListener(object : Player.Listener {
                // A decoder that fails mid-stream is skipped and playback resumes with the next one.
                override fun onPlayerError(error: PlaybackException) {
                    val bad = CodecFallback.failedDecoder(error) ?: return
                    if (CodecFallback.markFailed(bad) || playerRetries++ < 1) {
                        val at = currentPosition
                        prepare()
                        seekTo(at)
                    }
                }
            })
        }
    private var playerRetries = 0

    private val _speed = MutableStateFlow(PlaybackSpeed.NORMAL)
    /** Preview speed picked with the speed button; every clip starts at normal speed. */
    val speed: StateFlow<PlaybackSpeed> = _speed.asStateFlow()

    fun nextSpeed() = _speed.update { it.next() }

    /** Sets what the preview plays at (the overlay screen has no speed button and always plays at 1x). */
    fun applySpeed(s: PlaybackSpeed) {
        player.playbackParameters = PlaybackParameters(s.factor, s.pitch)
    }

    /** 1 ms peak envelope of the decoded audio (index 0 = [envelopeStartMs]). */
    var envelope: FloatArray? = null
        private set
    var envelopeStartMs: Long = 0
        private set

    private var audio: VideoAudio? = null
    /** High-band envelope for the shot detector, computed once per clip (beep and preset changes reuse it). */
    private var shotEnvelope: VideoShotDetector.Envelope? = null
    private var loadJob: Job? = null
    private var exportJob: Job? = null
    private var saveJob: Job? = null
    private val exporter = OverlayExporter(app)
    private val undo = ArrayDeque<UndoEntry>()
    /** What the last export was made from (a Saved result is cleared when the work changes). */
    private var savedSignature: List<Any?>? = null
    private var parFromCaller: List<Long> = emptyList()
    /** What the last detection found; markers that differ were edited by hand. */
    private var autoMarkers: VideoMarkers? = null
    /** Preview position to return to after an export (the player is stopped while it renders). */
    private var resumeAtMs: Long? = null

    init {
        ExportNotifier.onCancel = { cancelExport() }
        // A saved export stops being "the" export once the markers, hits or style change: the bottom
        // bar offers Export again instead of Open/Share for an outdated file.
        viewModelScope.launch {
            _state.collect { st ->
                val sig = savedSignature ?: return@collect
                if (st.export is ExportState.Saved && st.exportSignature != sig) {
                    savedSignature = null
                    setExport(ExportState.Idle)
                }
            }
        }
        viewModelScope.launch {
            var last: VideoSession? = null
            _state.collect { st ->
                val s = sessionOf(st) ?: return@collect
                if (last?.sameWork(s) == true) return@collect
                last = s
                saveJob?.cancel()
                saveJob = launch(Dispatchers.IO) {
                    delay(400)
                    sessions.save(s)
                }
            }
        }
    }

    /** Par handed in by the caller (drill); applied when it changes or nothing was set yet. */
    fun setCallerPar(par: List<Long>) {
        if (par != parFromCaller) {
            parFromCaller = par
            _state.update { it.copy(parTimesMs = par) }
        }
    }

    fun open(uri: Uri) {
        cancelExport()
        flushSave()
        loadJob?.cancel()
        audio = null; envelope = null; shotEnvelope = null; undo.clear(); playerRetries = 0; autoMarkers = null
        resumeAtMs = null
        _speed.value = PlaybackSpeed.NORMAL
        val app = getApplication<Application>()
        // Keep read access to the clip across restarts, so the work on it can be continued later.
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        _state.update {
            VideoUiState(
                phase = LoadPhase.DECODING, uri = uri, preset = it.preset, parTimesMs = it.parTimesMs, style = it.style,
                score = Scorecard(powerFactor = it.score.powerFactor), exportSize = it.exportSize, trimToRun = it.trimToRun,
            )
        }
        savedSignature = null
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.pause()
        loadJob = viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { VideoProbe.read(app, uri) }
            val saved = withContext(Dispatchers.IO) { sessions.find(uri, info.fingerprint.takeIf { info.sizeBytes > 0 }) }
            _state.update { it.copy(info = info, pickedExport = info.thunderclapExport) }
            val t0 = SystemClock.elapsedRealtime()
            val decoded = try {
                withContext(Dispatchers.Default) {
                    AudioDecoder.decode(app, uri) { p -> _state.update { s -> s.copy(decodeProgress = p) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ClipTooLongException) {
                Log.w(TAG, "audio too long for the heap (max ~${e.maxMinutes} min)")
                _state.update { it.copy(phase = LoadPhase.READY, issue = AnalysisIssue.TOO_LONG, maxMinutes = e.maxMinutes) }
                saved?.let { restore(it, emptyList()) }
                return@launch
            } catch (e: Exception) {
                Log.i(TAG, "no decodable audio: $e")
                null
            }
            if (decoded == null) {
                _state.update { it.copy(phase = LoadPhase.READY, issue = AnalysisIssue.NO_AUDIO) }
                saved?.let { restore(it, emptyList()) }
                return@launch
            }
            val t1 = SystemClock.elapsedRealtime()
            audio = decoded
            val (env, cands) = withContext(Dispatchers.Default) {
                shotEnvelope = VideoShotDetector.envelope(decoded.samples, decoded.sampleRate)
                Waveform.envelope(decoded.samples, decoded.sampleRate) to VideoAnalysis.beepCandidates(decoded)
            }
            val rt = Runtime.getRuntime()
            Log.i(
                TAG,
                "decoded ${decoded.samples.size} samples @ ${decoded.sampleRate} Hz, start ${decoded.startMs} ms, " +
                    "${decoded.samples.size * 4L / 1_000_000} MB, decode ${t1 - t0} ms, envelopes+beeps " +
                    "${SystemClock.elapsedRealtime() - t1} ms, heap ${(rt.totalMemory() - rt.freeMemory()) / 1_000_000}/" +
                    "${rt.maxMemory() / 1_000_000} MB, ${cands.size} beep candidate(s)",
            )
            envelope = env
            envelopeStartMs = decoded.startMs
            _state.update { it.copy(beepCandidates = cands, sampleRate = decoded.sampleRate) }
            when {
                saved != null && saved.markers.beepMs != null -> {
                    restore(saved, cands)
                    _state.update { it.copy(phase = LoadPhase.READY) }
                }
                cands.isEmpty() -> {
                    _state.update { it.copy(issue = AnalysisIssue.NO_BEEP) }
                    saved?.let { restore(it, cands) } // hits entered without a beep
                    _state.update { it.copy(phase = LoadPhase.READY) }
                }
                else -> {
                    analyzeFrom(cands[0], 0, pushUndo = false)
                    _state.update { it.copy(phase = LoadPhase.READY) }
                }
            }
        }
    }

    /** Puts saved work back: markers, preset, par, hits and official time. */
    private fun restore(s: VideoSession, cands: List<BeepCandidate>) {
        Log.i(TAG, "restored session from ${s.savedAtMs}: beep ${s.markers.beepMs}, ${s.markers.shotsMs.size} shots")
        autoMarkers = if (s.edited) null else s.markers
        _state.update {
            it.copy(
                markers = s.markers,
                beepIndex = s.beepIndex.takeIf { i -> i in cands.indices } ?: -1,
                preset = s.preset,
                parTimesMs = if (s.parTimesMs.isEmpty() && parFromCaller.isNotEmpty()) parFromCaller else s.parTimesMs,
                score = s.score,
                issue = if (s.markers.beepMs != null && it.issue != AnalysisIssue.NO_AUDIO) null else it.issue,
                markersEdited = s.edited,
                restoredAtMs = s.savedAtMs,
                hfGauge = s.hfGauge,
            )
        }
    }

    fun consumeRestored() = _state.update { it.copy(restoredAtMs = null) }

    /**
     * Opens the clip of [s] again ("Continue", scored videos list). When the file is gone or can't be
     * read any more, nothing is opened (that would overwrite the saved work) and [onMissing] is called.
     */
    fun resume(s: VideoSession, onMissing: () -> Unit) {
        viewModelScope.launch { if (clips.canOpen(s.uri)) open(s.uri.toUri()) else onMissing() }
    }

    // ---- scored videos list

    suspend fun preview(s: VideoSession): ClipPreview = clips.preview(s.uri)

    suspend fun loadVideos(): List<VideoSession> =
        withContext(Dispatchers.IO) { sessions.all() }.also { _videos.value = it }

    /** Forgets the work on a clip (the video itself is never touched); [undoDeleteVideo] brings it back. */
    fun deleteVideo(s: VideoSession) {
        deleteJob?.cancel()
        sessions.remove(s.uri)
        _videos.update { l -> l?.filterNot { it.uri == s.uri } }
        _deletedVideo.value = s
        refreshResumable()
        deleteJob = viewModelScope.launch {
            delay(UNDO_DELETE_MS)
            _deletedVideo.value = null
            withContext(Dispatchers.IO) { clips.releaseUnused(sessions.all(), _state.value.uri) }
        }
    }

    fun undoDeleteVideo() {
        val s = _deletedVideo.value ?: return
        deleteJob?.cancel()
        _deletedVideo.value = null
        // The clip may have been picked and scored again meanwhile: the newer work stays.
        if (sessions.find(s.uri.toUri(), s.fingerprint) == null) sessions.save(s)
        viewModelScope.launch { loadVideos() }
        refreshResumable()
    }

    /** Overflow "Start over": detects the beep and shots again and clears hits and official time. */
    fun startOver() {
        val st = _state.value
        _state.update { it.copy(score = Scorecard(powerFactor = it.score.powerFactor)) }
        val c = st.beepCandidates.firstOrNull()
        if (c != null) viewModelScope.launch { analyzeFrom(c, 0) }
        else setMarkers(VideoMarkers()) { it.copy(beepIndex = -1) }
    }

    private suspend fun analyzeFrom(beep: BeepCandidate, index: Int, pushUndo: Boolean = true) {
        val a = audio ?: return
        val st = _state.value
        val cands = if (index >= 0) st.beepCandidates else listOf(beep)
        val m = withContext(Dispatchers.Default) {
            VideoAnalysis.markersFromBeep(a, beep, cands, DetectionConfig.preset(st.preset), env = envelopeFor(a))
        }
        Log.i(TAG, "markers: beep ${m.beepMs} ms, shots ${m.shotsMs} (${st.preset})")
        autoMarkers = m
        setMarkers(m, pushUndo) { it.copy(beepIndex = index, issue = null) }
    }

    private fun envelopeFor(a: VideoAudio): VideoShotDetector.Envelope =
        shotEnvelope ?: VideoShotDetector.envelope(a.samples, a.sampleRate).also { shotEnvelope = it }

    /** "Change" -> another detected candidate: re-detects the shots after it. */
    fun pickBeep(index: Int) {
        val c = _state.value.beepCandidates.getOrNull(index) ?: return
        viewModelScope.launch { analyzeFrom(c, index) }
    }

    /**
     * "Set beep at playhead": with audio, shots are re-detected after it; without audio the beep
     * just moves and shots are added by hand.
     */
    fun setBeepAt(ms: Long) {
        val a = audio
        if (a == null) {
            setMarkers(_state.value.markers.withBeep(ms)) { it.copy(beepIndex = -1, issue = it.issue.takeIf { i -> i == AnalysisIssue.NO_AUDIO }) }
            return
        }
        viewModelScope.launch { analyzeFrom(VideoAnalysis.manualBeep(a, ms), -1) }
    }

    /** Dragging the BEEP marker: shots stay where they were heard. */
    fun moveBeep(ms: Long, pushUndo: Boolean) =
        setMarkers(_state.value.markers.withBeep(ms), pushUndo) { it.copy(beepIndex = -1) }

    /** Switches Outdoor/Indoor and detects again (the screen asks first when markers were edited; Undo brings them back). */
    fun setPreset(p: DetectionPreset) {
        val old = _state.value.preset
        if (p == old) return
        _state.update { it.copy(preset = p) }
        prefs.savePreset(p)
        val st = _state.value
        val a = audio ?: return
        val beepMs = st.markers.beepMs ?: return
        val beep = st.beepCandidates.getOrNull(st.beepIndex) ?: VideoAnalysis.manualBeep(a, beepMs)
        viewModelScope.launch {
            undoPreset = old
            try { analyzeFrom(beep, st.beepIndex) } finally { undoPreset = null }
        }
    }

    /** While a preset switch re-detects: the preset its undo step returns to. */
    private var undoPreset: DetectionPreset? = null

    fun setPar(par: List<Long>) = _state.update { it.copy(parTimesMs = par) }

    /** Adds a shot at [ms], snapped to the shot heard nearest to it. Returns the new marker's index. */
    fun addShot(ms: Long): Int {
        val cur = _state.value.markers
        // Never stack a second marker on one that is already there: then the time is used as given.
        val t = snapped(ms, VideoAnalysis.ADD_SNAP_MS).takeIf { s -> cur.shotsMs.none { kotlin.math.abs(it - s) < 10 } } ?: ms
        val m = cur.withShotAdded(t)
        setMarkers(m)
        return m.shotsMs.indexOf(t.coerceAtLeast(0))
    }

    fun removeShot(index: Int) = setMarkers(_state.value.markers.withShotRemoved(index))

    /** Returns the dragged marker's new index. */
    fun moveShot(index: Int, ms: Long, pushUndo: Boolean): Int {
        val (m, i) = _state.value.markers.withShotMoved(index, ms)
        setMarkers(m, pushUndo)
        return i
    }

    /** End of a drag: the marker snaps to the shot heard within a few ms (no extra undo step). Returns its index. */
    fun snapShot(index: Int): Int {
        val cur = _state.value.markers.shotsMs.getOrNull(index) ?: return index
        val t = snapped(cur)
        if (t == cur) return index
        val (m, i) = _state.value.markers.withShotMoved(index, t)
        setMarkers(m, pushUndo = false)
        return i
    }

    private fun snapped(ms: Long, radiusMs: Long = VideoAnalysis.SNAP_MS): Long {
        val a = audio ?: return ms
        return VideoAnalysis.snapToShot(a, envelopeFor(a), ms, radiusMs)
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        // A re-detect is undone with its Outdoor/Indoor switch, so the toggle matches the markers again.
        if (prev.preset != _state.value.preset) prefs.savePreset(prev.preset)
        _state.update {
            it.copy(
                markers = prev.markers, preset = prev.preset, beepIndex = prev.beepIndex,
                canUndo = undo.isNotEmpty(), markersEdited = prev.markers != autoMarkers,
            )
        }
    }

    /** Snackbar "Undo": only while the markers are still what that one edit left (never a later edit). */
    fun undoIfCurrent(after: VideoMarkers) {
        if (_state.value.markers == after) undo()
    }

    private fun setMarkers(m: VideoMarkers, pushUndo: Boolean = true, extra: (VideoUiState) -> VideoUiState = { it }) {
        if (pushUndo && m != _state.value.markers) {
            val cur = _state.value
            undo.addLast(UndoEntry(cur.markers, undoPreset ?: cur.preset, cur.beepIndex))
            while (undo.size > 50) undo.removeFirst()
        }
        _state.update { extra(it.copy(markers = m, canUndo = undo.isNotEmpty(), markersEdited = m != autoMarkers)) }
    }

    // ---- scoring

    /** Tap on a hit zone: +1, the small minus: -1 (never below 0). */
    fun addHit(zone: HitZone, delta: Int) =
        _state.update { it.copy(score = it.score.copy(hits = it.score.hits.plus(zone, delta))) }

    /** Long press on a hit zone: type the count. */
    fun setHits(zone: HitZone, count: Int) =
        _state.update { it.copy(score = it.score.copy(hits = it.score.hits.plus(zone, count.coerceIn(0, 999) - it.score.hits.count(zone)))) }

    fun setPowerFactor(pf: PowerFactor) {
        _state.update { it.copy(score = it.score.copy(powerFactor = pf)) }
        prefs.savePowerFactor(pf)
    }

    /**
     * Official time from the RO's timer (null = use the video time). When a shot lies within
     * [OfficialTime.nearestShot]'s tolerance, it becomes the last shot and later markers are removed
     * (one undoable edit). Returns the number of removed shots.
     */
    /** While typing: TIME and HF follow the official time at once; the markers change only on commit. */
    fun previewOfficialTime(ms: Long?) {
        if (ms != _state.value.score.officialTimeMs) _state.update { it.copy(score = it.score.copy(officialTimeMs = ms)) }
    }

    fun setOfficialTime(ms: Long?): Int {
        val m = _state.value.markers
        val snapped = ms?.let { m.snappedToOfficial(it) }
        val removed = if (snapped != null) m.shotsMs.size - snapped.shotsMs.size else 0
        if (snapped != null && removed > 0) setMarkers(snapped)
        _state.update { it.copy(score = it.score.copy(officialTimeMs = ms)) }
        return removed
    }

    fun setStyle(s: OverlayStyle) {
        _state.update { it.copy(style = s) }
        prefs.save(s)
    }

    fun setHfGauge(on: Boolean) = _state.update { it.copy(hfGauge = on) }

    fun setExportSize(s: ExportSize) {
        _state.update { it.copy(exportSize = s) }
        prefs.saveExportSize(s)
    }

    fun setTrimToRun(on: Boolean) {
        _state.update { it.copy(trimToRun = on) }
        prefs.saveTrimToRun(on)
    }

    fun dismissPickedExport() = _state.update { it.copy(pickedExport = false) }

    // ---- export

    fun startExport() {
        val st = _state.value
        val uri = st.uri ?: return
        val beep = st.markers.beepMs ?: return
        if (exporter.running) return
        // The preview's decoder and surfaces are released while the export renders: two full-size
        // decoders at once is what runs a phone (or the emulator) out of codec instances and memory.
        resumeAtMs = player.currentPosition
        player.stop()
        val info = st.info
        val target = if (info != null) ExportSizing.targetShortSide(info.width, info.height, st.exportSize) else st.exportSize.shortSide
        val job = OverlayExporter.Job(
            source = uri, string = st.string, beepMs = beep, style = st.style, score = st.score,
            hasAudio = st.hasAudio && info?.hasAudio != false, transcodeAudio = info?.matroska == true,
            outputShortSide = target, clip = st.exportRange, gauge = st.gauge,
        )
        val signature = st.exportSignature
        // Where the HUD changes on every frame, relative to the export's first frame (see EtaEstimator).
        val from = job.clip?.startMs ?: 0
        val length = job.clip?.durationMs ?: (info?.durationMs ?: 0)
        val eta = EtaEstimator(length, beep - from, beep + (st.string.totalMs ?: 0) - from)
        setExport(ExportState.Running(0, null))
        ExportService.start(getApplication())
        Log.i(TAG, "export: ${info?.width}x${info?.height} -> short side ${target ?: "source"}, clip ${job.clip ?: "whole"}")
        exporter.start(job) { file, error ->
            exportJob?.cancel()
            restorePlayer()
            if (file == null) {
                Log.w(TAG, "export failed after ${exporter.elapsedMs()} ms: $error")
                setExport(ExportState.Failed(error ?: ""))
                return@start
            }
            setExport(ExportState.Saving)
            Log.i(TAG, "export rendered in ${exporter.elapsedMs()} ms, ${file.length() / 1000} kB")
            exportJob = viewModelScope.launch {
                val r = exporter.saveToMovies(file, exportName())
                setExport(
                    when (r) {
                        is OverlayExporter.Result.Saved -> ExportState.Saved(r.uri).also { savedSignature = signature }
                        is OverlayExporter.Result.Failed -> ExportState.Failed(r.message)
                        OverlayExporter.Result.Cancelled -> ExportState.Cancelled
                    },
                )
            }
        }
        exportJob = viewModelScope.launch {
            while (isActive && exporter.running) {
                val p = exporter.progress()
                if (p != null) {
                    val left = eta.add(exporter.elapsedMs(), p)
                    if (_state.value.export is ExportState.Running) setExport(ExportState.Running(p, left))
                }
                delay(250)
            }
        }
    }

    private fun setExport(e: ExportState) {
        _state.update { it.copy(export = e) }
        val notice = when (e) {
            is ExportState.Running -> ExportNotice.Running(e.percent, e.etaMs)
            ExportState.Saving -> ExportNotice.Saving
            is ExportState.Saved -> ExportNotice.Saved(e.uri)
            is ExportState.Failed -> ExportNotice.Failed
            ExportState.Cancelled, ExportState.Idle -> ExportNotice.Gone
        }
        // The notification only changes with the percentage (the ETA ticks every 250 ms).
        val cur = ExportNotifier.notice.value
        if (!(notice is ExportNotice.Running && cur is ExportNotice.Running && cur.percent == notice.percent)) {
            ExportNotifier.notice.value = notice
        }
    }

    private fun restorePlayer() {
        val at = resumeAtMs ?: return
        resumeAtMs = null
        if (_state.value.uri == null) return
        player.prepare()
        player.seekTo(at)
    }

    fun cancelExport() {
        val wasRunning = _state.value.exporting
        if (exporter.running) exporter.cancel()
        exportJob?.cancel()
        restorePlayer()
        if (wasRunning) setExport(ExportState.Cancelled)
    }

    fun clearExportResult() = setExport(ExportState.Idle)

    /** The video screen became visible / hidden (no "saved" notification while it is visible). */
    fun setScreenVisible(visible: Boolean) {
        ExportNotifier.screenVisible = visible
        if (visible) ExportService.clearDone(getApplication())
    }

    /** Leaving the screen for good: stop everything and forget the clip (its work stays saved). */
    fun reset() {
        cancelExport()
        flushSave()
        loadJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _speed.value = PlaybackSpeed.NORMAL
        audio = null; envelope = null; shotEnvelope = null; undo.clear(); autoMarkers = null
        _state.update {
            VideoUiState(style = it.style, score = Scorecard(powerFactor = it.score.powerFactor), preset = prefs.loadPreset(), exportSize = it.exportSize, trimToRun = it.trimToRun)
        }
        parFromCaller = emptyList()
        if (ExportNotifier.notice.value !is ExportNotice.Gone) ExportNotifier.notice.value = ExportNotice.Gone
        refreshResumable()
        viewModelScope.launch { loadVideos() }
    }

    /** Writes the current clip's work right away (leaving the screen or opening another clip). */
    private fun flushSave() {
        val s = sessionOf(_state.value) ?: return
        saveJob?.cancel()
        sessions.save(s)
    }

    private fun sessionOf(st: VideoUiState): VideoSession? {
        val uri = st.uri ?: return null
        if (st.phase != LoadPhase.READY) return null
        if (st.markers.beepMs == null && st.score.hits == Hits() && st.score.officialTimeMs == null) return null
        return VideoSession(
            uri = uri.toString(),
            fingerprint = st.info?.takeIf { it.sizeBytes > 0 }?.fingerprint.orEmpty(),
            savedAtMs = System.currentTimeMillis(),
            markers = st.markers,
            beepIndex = st.beepIndex,
            preset = st.preset,
            parTimesMs = st.parTimesMs,
            score = st.score,
            edited = st.markersEdited,
            hfGauge = st.hfGauge,
        )
    }

    private fun refreshResumable() {
        viewModelScope.launch { findResumable() }
    }

    /** The last clip worked on that can still be opened; also published as [resumable]. */
    suspend fun findResumable(): VideoSession? =
        withContext(Dispatchers.IO) { sessions.all() }.firstOrNull { clips.canOpen(it.uri) }.also { _resumable.value = it }

    /** First visit: show the intro instead of jumping straight into the photo picker. */
    fun takeFirstVisit(): Boolean {
        val first = !prefs.introSeen
        if (first) prefs.introSeen = true
        return first
    }

    override fun onCleared() {
        cancelExport()
        flushSave()
        if (ExportNotifier.onCancel != null) ExportNotifier.onCancel = null
        player.release()
    }

    private companion object {
        const val TAG = "TcVideo"
        const val UNDO_DELETE_MS = 8_000L
    }

    /** The photo picker hides the original file name, so exports are named by date. */
    private fun exportName(): String =
        OverlayExporter.NAME_PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"
}
