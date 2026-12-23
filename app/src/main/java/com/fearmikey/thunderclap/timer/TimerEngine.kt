package com.fearmikey.thunderclap.timer

import android.os.Process
import android.util.Log
import com.fearmikey.thunderclap.audio.BeepPlayer
import com.fearmikey.thunderclap.audio.MeterBar
import com.fearmikey.thunderclap.audio.MeterHistory
import com.fearmikey.thunderclap.audio.MicSource
import com.fearmikey.thunderclap.core.BeepAlign
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.MuteWindows
import com.fearmikey.thunderclap.core.Phase
import com.fearmikey.thunderclap.core.SampleClock
import com.fearmikey.thunderclap.core.SampleRing
import com.fearmikey.thunderclap.core.ShotDetector
import com.fearmikey.thunderclap.core.TimerConfig
import com.fearmikey.thunderclap.core.TimerEffect
import com.fearmikey.thunderclap.core.TimerEvent
import com.fearmikey.thunderclap.core.TimerMachine
import com.fearmikey.thunderclap.core.TimerState
import com.fearmikey.thunderclap.core.ToneCheck
import com.fearmikey.thunderclap.data.BeepSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/** How the start beep was placed on the mic clock. */
enum class BeepSource { NONE, MIC, TIMESTAMP }

/** One finished string, handed to the ViewModel for history. */
data class FinishedString(
    val stringNumber: Int,
    val shotsMs: List<Long>,
    val parTimesMs: List<Long>,
    val delayMs: Long,
    val beepSource: BeepSource,
    /** Ended by itself because nothing was heard. */
    val heardNothing: Boolean = false,
    /** Interrupted by the user (Pause, End, leaving) before any shot: not worth keeping. */
    val discard: Boolean = false,
)

/** What the timer screen draws. [nowMs] is the engine clock for the running elapsed time. */
data class EngineSnapshot(
    val timer: TimerState = TimerState(),
    val nowMs: Long = 0,
    val bars: List<MeterBar> = emptyList(),
    val listening: Boolean = false,
    val micFailed: Boolean = false,
    /** The microphone died while a string ran: the string ended there, keeping what was timed. */
    val micLost: Boolean = false,
    /** Android fed this string silence (a call, another app or the mic privacy switch has the microphone). */
    val micSilenced: Boolean = false,
    val beepSource: BeepSource = BeepSource.NONE,
    /** Delay (ms) of the string in progress, known once the start beep is scheduled. */
    val delayMs: Long = 0,
) {
    val elapsedMs: Long get() = timer.elapsedMs(nowMs)
    val active: Boolean get() = timer.phase == Phase.DELAY || timer.phase == Phase.RUNNING || timer.phase == Phase.REST
}

data class RunParams(
    val drill: Drill,
    val detection: DetectionConfig,
    val beep: BeepSettings,
    val btDelayMs: Int,
    /** Number of the last string of the session; the next string is +1. */
    val lastStringNumber: Int,
)

/**
 * The live timer engine. One worker thread per run (Start until DONE/IDLE): it reads the mic,
 * runs [ShotDetector], plays beeps and feeds [TimerMachine] with times on the mic sample clock
 * (no mic for par-only dry fire: then a monotonic nanoTime clock, no shots).
 *
 * Start beep timing (docs/DESIGN.md): right after playing it, the beep's mic position is
 * estimated from AudioTrack/AudioRecord timestamps plus the Bluetooth delay ([BeepSource.TIMESTAMP]);
 * once the beep has finished, [BeepAlign] looks for it in the recorded audio and, when heard,
 * replaces the estimate ([BeepSource.MIC]). Shots are held back until the beep is placed.
 */
class TimerEngine(private val micFactory: () -> MicSource) {
    private sealed interface Cmd {
        /** [keepEmpty]: a string stopped before any shot is still kept (live STOP), else discarded. */
        data class Stop(val keepEmpty: Boolean) : Cmd
        data object NextRep : Cmd
    }

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    private val _finished = MutableSharedFlow<FinishedString>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val finished: SharedFlow<FinishedString> = _finished.asSharedFlow()

    private val cmds = ConcurrentLinkedQueue<Cmd>()
    @Volatile private var worker: Thread? = null

    val isRunning: Boolean get() = worker?.isAlive == true

    fun start(p: RunParams) {
        if (isRunning) return
        cmds.clear()
        // Show STAND BY at once: the worker needs a moment to open the mic, and the old READY screen
        // with its START button flashing in between looked like a second press was needed.
        _snapshot.value = EngineSnapshot(
            timer = TimerState(phase = Phase.DELAY, stringNumber = p.lastStringNumber + 1),
            listening = p.drill.listens,
        )
        worker = thread(name = "tc-engine") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try { Run(p).loop() } catch (e: Exception) {
                Log.e(TAG, "engine crashed", e)
                _snapshot.value = _snapshot.value.copy(timer = _snapshot.value.timer.copy(phase = Phase.IDLE), listening = false)
            }
        }
    }

    fun stop(keepEmpty: Boolean = true) { cmds += Cmd.Stop(keepEmpty) }
    fun nextRep() { cmds += Cmd.NextRep }

    /** Waits until a stopped run has ended and handed over its last string. */
    suspend fun awaitStopped() = withContext(Dispatchers.IO) { worker?.join(STOP_WAIT_MS) }

    /** Clears the shown string (Reset). Ignored while a run is active. */
    fun clear(lastStringNumber: Int) {
        if (isRunning) return
        _snapshot.value = EngineSnapshot(timer = TimerState(stringNumber = lastStringNumber))
    }

    private inner class Run(private val p: RunParams) {
        private val drill = p.drill
        private val cfg = TimerConfig()
        private val mic: MicSource? = if (drill.listens) micFactory() else null
        private val sr = mic?.sampleRate ?: 48_000
        private val player = BeepPlayer(p.beep)
        private val detector = ShotDetector(sr, p.detection)
        private val ring = SampleRing(sr * 4)
        private val mute = MuteWindows()
        /** Where par beeps play: onsets there are checked for tonality before they count. */
        private val parWindows = MuteWindows()
        private val deferred = ArrayList<Long>()
        private val checkSamples = SampleClock.sampleOf(ToneCheck.WINDOW_MS.toLong(), sr)
        private val meter = MeterHistory(samplesPerBar = sr / 40)
        private val buf = FloatArray(sr / 100)
        private val startNanos = System.nanoTime()

        private var samplePos = 0L
        private var state = TimerState(stringNumber = p.lastStringNumber)
        private var lastReadNanos = startNanos

        // per string
        private var scheduledBeepMs: Long? = null
        private var delayMs = 0L
        private var beepStartFrame = -1L
        private var playCallSample = 0L
        private var playCallNanos = 0L
        private var fallbackSample: Long? = null
        private var alignDeadline: Long? = null
        private var resolved = false
        private var beepSample = 0L
        private var beepSource = BeepSource.NONE
        private var latencyMs = 0L
        private val pending = ArrayList<Long>()
        private var lastPublish = 0L
        private var micLost = false
        private var micSilenced = false
        private var lastSilencedCheck = 0L
        /** Set while a user Stop is dispatched: whether a string without shots is kept. */
        private var stopKeepsEmpty: Boolean? = null

        private fun nowMs(): Long =
            if (mic != null) SampleClock.msOf(samplePos, sr) else (System.nanoTime() - startNanos) / 1_000_000

        /** Mic sample that was captured at monotonic [nanos]. */
        private fun sampleAt(nanos: Long): Long {
            if (mic == null) return SampleClock.sampleOf((nanos - startNanos) / 1_000_000, sr)
            val ts = mic.timestamp()
            return if (ts != null) SampleClock.sampleAtNanos(ts.frame, ts.nanos, nanos, sr)
            else SampleClock.sampleAtNanos(samplePos, lastReadNanos, nanos, sr)
        }

        fun loop() {
            val micOk = mic?.start() ?: true
            if (!micOk) {
                _snapshot.value = _snapshot.value.copy(timer = state.copy(phase = Phase.IDLE), micFailed = true, listening = false)
                return
            }
            player.open()
            try {
                dispatch(TimerEvent.Start(nowMs(), drill.pickDelayMs()))
                publish(force = true)
                while (true) {
                    if (mic != null) {
                        val n = mic.read(buf)
                        if (n < 0) {
                            // Ending the loop alone left the screen "running" forever and lost the string.
                            Log.w(TAG, "mic read failed: $n")
                            micLost = true
                            handle(Cmd.Stop(keepEmpty = true))
                            break
                        }
                        lastReadNanos = System.nanoTime()
                        if (n > 0) {
                            ring.write(buf, n)
                            samplePos += n
                            val onsets = detector.process(buf, n)
                            meter.add(n, detector.lastPeakDbfs, onsets.any { !mute.contains(it.sample) })
                            onsets.forEach { onOnset(it.sample) }
                            checkDeferred()
                        }
                        checkSilenced(mic)
                    } else {
                        Thread.sleep(5)
                    }
                    var cmd = cmds.poll()
                    while (cmd != null) {
                        handle(cmd)
                        cmd = cmds.poll()
                    }
                    serviceStartBeep()
                    if (state.phase == Phase.IDLE || state.phase == Phase.DONE) break
                    dispatch(TimerEvent.Tick(nowMs() + latencyMs))
                    if (state.phase == Phase.IDLE || state.phase == Phase.DONE) break
                    publish()
                }
            } finally {
                mic?.stop()
                player.close()
                publish(force = true, listening = false)
            }
        }

        /** Latched per string, so the result can say why nothing was heard. */
        private fun checkSilenced(mic: MicSource) {
            if (micSilenced || lastReadNanos - lastSilencedCheck < 500_000_000L) return
            lastSilencedCheck = lastReadNanos
            if (mic.silenced()) { micSilenced = true; Log.w(TAG, "mic silenced by the system") }
        }

        private fun handle(c: Cmd) {
            when (c) {
                is Cmd.Stop -> {
                    if (state.phase == Phase.RUNNING && !resolved) resolveBeep(final = true)
                    stopKeepsEmpty = c.keepEmpty
                    dispatch(TimerEvent.Stop(nowMs()))
                }
                Cmd.NextRep -> {
                    if (state.phase == Phase.RUNNING) {
                        if (!resolved) resolveBeep(final = true)
                        stopKeepsEmpty = false
                        dispatch(TimerEvent.Stop(nowMs()))
                    }
                    if (state.phase != Phase.DELAY && state.phase != Phase.RUNNING) {
                        dispatch(TimerEvent.Start(nowMs(), drill.pickDelayMs()))
                    }
                }
            }
        }

        private fun onOnset(sample: Long) {
            if (mute.contains(sample)) return
            if (state.phase != Phase.RUNNING && scheduledBeepMs == null) return
            if (parWindows.contains(sample)) { deferred += sample; return }
            accept(sample)
        }

        private fun accept(sample: Long) {
            if (!resolved) pending += sample
            else dispatch(TimerEvent.Shot(SampleClock.msOf(sample, sr)))
        }

        /** Onsets during a par beep: a shot unless the first ms after it are our pure tone. */
        private fun checkDeferred() {
            if (deferred.isEmpty()) return
            val ready = deferred.filter { it + checkSamples <= samplePos }
            for (o in ready) {
                deferred.remove(o)
                val slice = ring.slice(o, o + checkSamples)?.second
                val tone = slice != null && ToneCheck.isTone(slice, sr, p.beep.pitchHz.toDouble())
                if (!tone) accept(o)
            }
        }

        private fun serviceStartBeep() {
            val due = scheduledBeepMs
            if (due != null && beepStartFrame < 0 && playCallNanos == 0L && nowMs() + latencyGuess() >= due) {
                playCallNanos = System.nanoTime()
                playCallSample = if (mic != null) samplePos else SampleClock.sampleOf(nowMs(), sr)
                beepStartFrame = player.play()
                // Provisional beep time so the display starts at once; refined below.
                val provisional = playCallSample + SampleClock.sampleOf(latencyMs + p.btDelayMs, sr)
                beepSample = provisional
                dispatch(TimerEvent.BeepPlayed(SampleClock.msOf(provisional, sr)))
            }
            if (playCallNanos != 0L && fallbackSample == null) {
                val started = if (beepStartFrame >= 0) player.beepStartNanos(beepStartFrame) else null
                val waited = (System.nanoTime() - playCallNanos) / 1_000_000
                if (started != null || waited > 400) {
                    val heardNanos = (started ?: playCallNanos) + p.btDelayMs * 1_000_000L
                    val fb = maxOf(playCallSample, sampleAt(heardNanos))
                    fallbackSample = fb
                    beepSample = fb
                    beepSource = BeepSource.TIMESTAMP
                    latencyMs = SampleClock.msOf(fb - playCallSample, sr).coerceIn(0, 1_000)
                    Log.i(TAG, "beep fallback at sample $fb (ts=${started != null}, latency ${latencyMs} ms)")
                    dispatch(TimerEvent.BeepPlayed(SampleClock.msOf(fb, sr)))
                    if (mic == null) {
                        resolved = true
                    } else {
                        alignDeadline = BeepAlign.window(playCallSample, fb, player.durationMs, sr).to
                    }
                }
            }
            val deadline = alignDeadline
            if (!resolved && deadline != null && samplePos >= deadline) resolveBeep(final = false)
        }

        /** Before the first beep of a run there is no measurement: assume nothing. */
        private fun latencyGuess(): Long = latencyMs

        private fun resolveBeep(final: Boolean) {
            val fb = fallbackSample
            if (fb != null && mic != null) {
                val w = BeepAlign.window(playCallSample, fb, player.durationMs, sr)
                val slice = ring.slice(w.from, minOf(w.to, samplePos))
                val found = slice?.let { (start, data) ->
                    BeepAlign.find(data, start, sr, p.beep.pitchHz.toDouble(), player.durationMs, fb)
                }
                if (found != null) {
                    beepSample = found
                    beepSource = BeepSource.MIC
                    latencyMs = SampleClock.msOf(found - playCallSample, sr).coerceIn(0, 1_000)
                    Log.i(TAG, "beep heard at sample $found (fallback was $fb, diff ${SampleClock.msOf(found - fb, sr)} ms)")
                    dispatch(TimerEvent.BeepPlayed(SampleClock.msOf(found, sr)))
                } else {
                    Log.i(TAG, "beep not heard, keeping the timestamp estimate")
                }
                mute.add(beepSample - SampleClock.sampleOf(10, sr), beepSample + SampleClock.sampleOf(player.durationMs + 60L, sr))
            } else if (!final) {
                return
            }
            resolved = true
            alignDeadline = null
            val shots = pending.filterNot { mute.contains(it) || it < beepSample }
            pending.clear()
            shots.forEach { dispatch(TimerEvent.Shot(SampleClock.msOf(it, sr))) }
        }

        private fun dispatch(e: TimerEvent) {
            val (next, effects) = TimerMachine.reduce(state, e, drill, cfg)
            state = next
            for (fx in effects) when (fx) {
                is TimerEffect.PlayStartBeep -> {
                    // A new string: reset the per-string beep bookkeeping.
                    scheduledBeepMs = fx.atMs
                    delayMs = fx.atMs - nowMs()
                    beepStartFrame = -1; playCallNanos = 0; fallbackSample = null; alignDeadline = null
                    resolved = false; pending.clear(); deferred.clear(); beepSource = BeepSource.NONE
                    micSilenced = false
                    mute.prune(samplePos); parWindows.prune(samplePos)
                }
                is TimerEffect.PlayParBeep -> {
                    player.play()
                    val at = samplePos + SampleClock.sampleOf(latencyMs, sr)
                    parWindows.add(at - SampleClock.sampleOf(30, sr), at + SampleClock.sampleOf(player.durationMs + 80L, sr))
                }
                TimerEffect.StringFinished -> {
                    val byUser = stopKeepsEmpty != null
                    val discard = byUser && stopKeepsEmpty == false && state.shotsMs.isEmpty()
                    _finished.tryEmit(
                        FinishedString(
                            state.stringNumber, state.shotsMs, drill.parTimesMs, delayMs, beepSource,
                            heardNothing = state.heardNothing,
                            discard = discard,
                        )
                    )
                    // A dropped string isn't in history, so the next one takes its number (REP 3 after 2 kept reps).
                    if (discard) state = state.copy(stringNumber = (state.stringNumber - 1).coerceAtLeast(0))
                    scheduledBeepMs = null
                }
            }
            stopKeepsEmpty = null
        }

        private fun publish(force: Boolean = false, listening: Boolean = mic != null) {
            val now = System.nanoTime()
            if (!force && now - lastPublish < 30_000_000L) return
            lastPublish = now
            _snapshot.value = EngineSnapshot(
                timer = state,
                nowMs = nowMs(),
                bars = meter.snapshot(),
                listening = listening && mic != null,
                micFailed = false,
                micLost = micLost,
                micSilenced = micSilenced,
                beepSource = beepSource,
                delayMs = delayMs,
            )
        }
    }

    companion object {
        const val TAG = "ThunderclapEngine"
        private const val STOP_WAIT_MS = 3_000L
    }
}
