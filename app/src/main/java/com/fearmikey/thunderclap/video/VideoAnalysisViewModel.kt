@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.video

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.fearmikey.thunderclap.core.BeepCandidate
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.HitZone
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.VideoAnalysis
import com.fearmikey.thunderclap.core.VideoAudio
import com.fearmikey.thunderclap.core.VideoMarkers
import com.fearmikey.thunderclap.core.VideoShotDetector
import com.fearmikey.thunderclap.core.Waveform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val canUndo: Boolean = false,
    val sampleRate: Int = 0,
    /** Hits, power factor and official time entered for this clip (not tied to a timer session). */
    val score: Scorecard = Scorecard(),
    /** With [AnalysisIssue.TOO_LONG]: about the longest clip this phone can analyze (0 = unknown). */
    val maxMinutes: Int = 0,
) {
    val string: ShotString get() = markers.toShotString(parTimesMs)
    val beepFreqHz: Double? get() = beepCandidates.getOrNull(beepIndex)?.freqHz
    val hasAudio: Boolean get() = issue != AnalysisIssue.NO_AUDIO
}

/**
 * Video analysis state: picked clip, decoded audio, editable markers, overlay style and export.
 * Owns the preview ExoPlayer so it survives configuration changes.
 */
class VideoAnalysisViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(
        OverlayPrefs(app).let { VideoUiState(style = it.load(), score = Scorecard(powerFactor = it.loadPowerFactor())) },
    )
    val state: StateFlow<VideoUiState> = _state.asStateFlow()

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
    private val exporter = OverlayExporter(app)
    private val prefs = OverlayPrefs(app)
    private val undo = ArrayDeque<VideoMarkers>()
    private var parFromCaller: List<Long> = emptyList()

    /** Par handed in by the caller (drill); applied when it changes or nothing was set yet. */
    fun setCallerPar(par: List<Long>) {
        if (par != parFromCaller) {
            parFromCaller = par
            _state.update { it.copy(parTimesMs = par) }
        }
    }

    fun open(uri: Uri) {
        cancelExport()
        loadJob?.cancel()
        audio = null; envelope = null; shotEnvelope = null; undo.clear(); playerRetries = 0
        _state.update {
            VideoUiState(
                phase = LoadPhase.DECODING, uri = uri, preset = it.preset, parTimesMs = it.parTimesMs, style = it.style,
                score = Scorecard(powerFactor = it.score.powerFactor),
            )
        }
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.pause()
        val app = getApplication<Application>()
        loadJob = viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { VideoProbe.read(app, uri) }
            _state.update { it.copy(info = info) }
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
                return@launch
            } catch (e: Exception) {
                Log.i(TAG, "no decodable audio: $e")
                null
            }
            if (decoded == null) {
                _state.update { it.copy(phase = LoadPhase.READY, issue = AnalysisIssue.NO_AUDIO) }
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
            if (cands.isEmpty()) {
                _state.update { it.copy(phase = LoadPhase.READY, issue = AnalysisIssue.NO_BEEP) }
            } else {
                analyzeFrom(cands[0], 0, pushUndo = false)
                _state.update { it.copy(phase = LoadPhase.READY) }
            }
        }
    }

    private suspend fun analyzeFrom(beep: BeepCandidate, index: Int, pushUndo: Boolean = true) {
        val a = audio ?: return
        val st = _state.value
        val cands = if (index >= 0) st.beepCandidates else listOf(beep)
        val m = withContext(Dispatchers.Default) {
            val env = shotEnvelope ?: VideoShotDetector.envelope(a.samples, a.sampleRate).also { shotEnvelope = it }
            VideoAnalysis.markersFromBeep(a, beep, cands, DetectionConfig.preset(st.preset), env = env)
        }
        Log.i(TAG, "markers: beep ${m.beepMs} ms, shots ${m.shotsMs} (${st.preset})")
        setMarkers(m, pushUndo) { it.copy(beepIndex = index, issue = null) }
    }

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

    fun setPreset(p: DetectionPreset) {
        if (p == _state.value.preset) return
        _state.update { it.copy(preset = p) }
        val st = _state.value
        val a = audio ?: return
        val beepMs = st.markers.beepMs ?: return
        val beep = st.beepCandidates.getOrNull(st.beepIndex) ?: VideoAnalysis.manualBeep(a, beepMs)
        viewModelScope.launch { analyzeFrom(beep, st.beepIndex) }
    }

    fun setPar(par: List<Long>) = _state.update { it.copy(parTimesMs = par) }

    fun addShot(ms: Long) = setMarkers(_state.value.markers.withShotAdded(ms))

    fun removeShot(index: Int) = setMarkers(_state.value.markers.withShotRemoved(index))

    /** Returns the dragged marker's new index. */
    fun moveShot(index: Int, ms: Long, pushUndo: Boolean): Int {
        val (m, i) = _state.value.markers.withShotMoved(index, ms)
        setMarkers(m, pushUndo)
        return i
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        _state.update { it.copy(markers = prev, canUndo = undo.isNotEmpty()) }
    }

    private fun setMarkers(m: VideoMarkers, pushUndo: Boolean = true, extra: (VideoUiState) -> VideoUiState = { it }) {
        if (pushUndo) {
            undo.addLast(_state.value.markers)
            while (undo.size > 50) undo.removeFirst()
        }
        _state.update { extra(it.copy(markers = m, canUndo = undo.isNotEmpty())) }
    }

    // ---- scoring

    /** Tap on a hit zone: +1, the small minus: -1 (never below 0). */
    fun addHit(zone: HitZone, delta: Int) =
        _state.update { it.copy(score = it.score.copy(hits = it.score.hits.plus(zone, delta))) }

    fun setPowerFactor(pf: PowerFactor) {
        _state.update { it.copy(score = it.score.copy(powerFactor = pf)) }
        prefs.savePowerFactor(pf)
    }

    /**
     * Official time from the RO's timer (null = use the video time). When a shot lies within
     * [OfficialTime.nearestShot]'s tolerance, it becomes the last shot and later markers are removed
     * (one undoable edit). Returns the number of removed shots.
     */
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

    // ---- export

    fun startExport() {
        val st = _state.value
        val uri = st.uri ?: return
        val beep = st.markers.beepMs ?: return
        if (exporter.running) return
        player.pause()
        _state.update { it.copy(export = ExportState.Running(0, null)) }
        exporter.start(uri, st.string, beep, st.style, st.score, st.hasAudio && st.info?.hasAudio != false, st.info?.matroska == true) { file, error ->
            exportJob?.cancel()
            if (file == null) {
                Log.w(TAG, "export failed after ${exporter.elapsedMs()} ms: $error")
                _state.update { it.copy(export = ExportState.Failed(error ?: "")) }
                return@start
            }
            _state.update { it.copy(export = ExportState.Saving) }
            Log.i(TAG, "export rendered in ${exporter.elapsedMs()} ms, ${file.length() / 1000} kB")
            exportJob = viewModelScope.launch {
                val r = exporter.saveToMovies(file, exportName())
                _state.update {
                    it.copy(
                        export = when (r) {
                            is OverlayExporter.Result.Saved -> ExportState.Saved(r.uri)
                            is OverlayExporter.Result.Failed -> ExportState.Failed(r.message)
                            OverlayExporter.Result.Cancelled -> ExportState.Idle
                        },
                    )
                }
            }
        }
        exportJob = viewModelScope.launch {
            while (isActive && exporter.running) {
                val p = exporter.progress()
                if (p != null) {
                    val eta = com.fearmikey.thunderclap.core.MediaTime.etaMs(exporter.elapsedMs(), p)
                    _state.update { s -> if (s.export is ExportState.Running) s.copy(export = ExportState.Running(p, eta)) else s }
                }
                delay(250)
            }
        }
    }

    fun cancelExport() {
        if (exporter.running) exporter.cancel()
        exportJob?.cancel()
        _state.update { if (it.export is ExportState.Running) it.copy(export = ExportState.Idle) else it }
    }

    fun clearExportResult() = _state.update { it.copy(export = ExportState.Idle) }

    /** Leaving the screen for good: stop everything and forget the clip. */
    fun reset() {
        cancelExport()
        loadJob?.cancel()
        player.stop()
        player.clearMediaItems()
        audio = null; envelope = null; shotEnvelope = null; undo.clear()
        _state.update { VideoUiState(style = it.style, score = Scorecard(powerFactor = it.score.powerFactor)) }
        parFromCaller = emptyList()
    }

    override fun onCleared() {
        cancelExport()
        player.release()
    }

    private companion object {
        const val TAG = "TcVideo"
    }

    /** The photo picker hides the original file name, so exports are named by date. */
    private fun exportName(): String =
        "Thunderclap_" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"
}
