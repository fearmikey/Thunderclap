package com.fearmikey.thunderclap.core

/**
 * Timer state machine, pure and clock-free: the audio engine feeds it events with times from
 * one monotonic clock (ms) and acts on the returned state (play beeps, start/stop listening).
 */
enum class Phase { IDLE, DELAY, RUNNING, DONE, REST }

data class TimerConfig(
    /** Stop after this long without a shot (once at least one shot happened); 0 = never. */
    val silenceTimeoutMs: Long = 3_000,
    /** Hard stop after this long since the beep (safety for no-shot strings). */
    val maxStringMs: Long = 120_000,
    /** Shots earlier than this after the beep are impossible (human reaction) and ignored. */
    val minReactionMs: Long = 80,
    /** A listening string with no shot yet shows the "Not hearing your shots?" hint after this long. */
    val noShotHintMs: Long = 5_000,
    /**
     * A listening string that hears nothing ends by itself after this long (or 3 s after the last par
     * beep, whichever is later) and doesn't auto-repeat; 0 = never.
     */
    val noShotEndMs: Long = 15_000,
) {
    /** When a string of [drill] that hears no shot ends by itself (ms after the beep), or null if never. */
    fun noShotEndAt(drill: Drill): Long? =
        if (!drill.listens || noShotEndMs <= 0) null
        else maxOf(noShotEndMs, (drill.parTimesMs.lastOrNull() ?: 0) + silenceTimeoutMs)
}

data class TimerState(
    val phase: Phase = Phase.IDLE,
    /** Clock time the start beep is due (DELAY) or was played (RUNNING/DONE). */
    val beepAtMs: Long? = null,
    /** Shot times relative to the beep. */
    val shotsMs: List<Long> = emptyList(),
    /** Indices of par beeps already played. */
    val parsPlayed: Int = 0,
    /** REST: clock time the next auto-repeat string starts. */
    val nextStartAtMs: Long? = null,
    val stringNumber: Int = 0,
    /** The string ended by itself because no shot (or click) was heard. */
    val heardNothing: Boolean = false,
) {
    /** True while a listening string has run [TimerConfig.noShotHintMs] without a shot. */
    fun showNoShotHint(nowMs: Long, drill: Drill, cfg: TimerConfig = TimerConfig()): Boolean =
        phase == Phase.RUNNING && drill.listens && shotsMs.isEmpty() && elapsedMs(nowMs) >= cfg.noShotHintMs

    fun elapsedMs(nowMs: Long): Long = when (phase) {
        Phase.RUNNING -> (nowMs - (beepAtMs ?: nowMs)).coerceAtLeast(0)
        Phase.DONE, Phase.REST -> shotsMs.lastOrNull() ?: 0
        else -> 0
    }

    fun toShotString(drill: Drill) = ShotString(shotsMs, drill.parTimesMs)
}

sealed interface TimerEvent {
    data class Start(val nowMs: Long, val delayMs: Long) : TimerEvent
    /** The engine reports the start beep's real playback time (from audio timestamps). */
    data class BeepPlayed(val atMs: Long) : TimerEvent
    data class Shot(val atMs: Long) : TimerEvent
    data class Tick(val nowMs: Long) : TimerEvent
    data class Stop(val nowMs: Long) : TimerEvent
    data object Reset : TimerEvent
}

/** What the engine should do after a reduce step. */
sealed interface TimerEffect {
    data class PlayStartBeep(val atMs: Long) : TimerEffect
    data class PlayParBeep(val index: Int) : TimerEffect
    data object StringFinished : TimerEffect
}

object TimerMachine {
    fun reduce(
        s: TimerState,
        e: TimerEvent,
        drill: Drill,
        cfg: TimerConfig = TimerConfig(),
    ): Pair<TimerState, List<TimerEffect>> = when (e) {
        is TimerEvent.Reset -> TimerState() to emptyList()

        is TimerEvent.Start -> {
            if (s.phase == Phase.DELAY || s.phase == Phase.RUNNING) s to emptyList()
            else {
                val at = e.nowMs + e.delayMs
                TimerState(Phase.DELAY, beepAtMs = at, stringNumber = s.stringNumber + 1) to
                    listOf(TimerEffect.PlayStartBeep(at))
            }
        }

        is TimerEvent.BeepPlayed ->
            if (s.phase == Phase.DELAY || s.phase == Phase.RUNNING)
                s.copy(phase = Phase.RUNNING, beepAtMs = e.atMs) to emptyList()
            else s to emptyList()

        is TimerEvent.Shot -> {
            val beep = s.beepAtMs
            if (s.phase != Phase.RUNNING || beep == null || !drill.listens) s to emptyList()
            else {
                val rel = e.atMs - beep
                if (rel < cfg.minReactionMs) s to emptyList()
                else {
                    val shots = (s.shotsMs + rel).sorted()
                    val next = s.copy(shotsMs = shots)
                    if (drill.expectedShots > 0 && shots.size >= drill.expectedShots) finish(next, e.atMs, drill)
                    else next to emptyList()
                }
            }
        }

        is TimerEvent.Tick -> tick(s, e.nowMs, drill, cfg)

        is TimerEvent.Stop ->
            when (s.phase) {
                Phase.RUNNING -> finish(s, e.nowMs, drill.copy(autoRepeat = false))
                // Stopped before its start beep: that string never began, so it doesn't take a number.
                Phase.DELAY -> s.copy(phase = Phase.IDLE, nextStartAtMs = null, stringNumber = (s.stringNumber - 1).coerceAtLeast(0)) to emptyList()
                Phase.REST -> s.copy(phase = Phase.IDLE, nextStartAtMs = null) to emptyList()
                else -> s to emptyList()
            }
    }

    private fun tick(s: TimerState, now: Long, drill: Drill, cfg: TimerConfig): Pair<TimerState, List<TimerEffect>> {
        if (s.phase == Phase.REST) {
            val at = s.nextStartAtMs ?: return s to emptyList()
            return if (now >= at) reduce(s, TimerEvent.Start(now, drill.pickDelayMs()), drill, cfg) else s to emptyList()
        }
        if (s.phase != Phase.RUNNING) return s to emptyList()
        val beep = s.beepAtMs ?: return s to emptyList()
        val rel = now - beep
        val effects = ArrayList<TimerEffect>()
        var parsPlayed = s.parsPlayed
        while (parsPlayed < drill.parTimesMs.size && rel >= drill.parTimesMs[parsPlayed]) {
            effects += TimerEffect.PlayParBeep(parsPlayed)
            parsPlayed++
        }
        var next = s.copy(parsPlayed = parsPlayed)
        val lastShot = s.shotsMs.lastOrNull()
        // Silence ends the string only after every par beep has played.
        val silent = cfg.silenceTimeoutMs > 0 && lastShot != null && parsPlayed == drill.parTimesMs.size &&
            rel - maxOf(lastShot, drill.parTimesMs.lastOrNull() ?: 0) >= cfg.silenceTimeoutMs
        // Par-only (no listening): the string ends shortly after the last par beep.
        val parOnlyDone = !drill.listens && drill.parTimesMs.isNotEmpty() && parsPlayed == drill.parTimesMs.size &&
            rel >= drill.parTimesMs.last() + 500
        // Par-only with no par at all (the UI asks for one first): end the rep like an unheard one would,
        // so auto reps keep cycling and the rep reaches history instead of running forever.
        val parOnlyNoPar = drill.needsPar && cfg.noShotEndMs > 0 && rel >= cfg.noShotEndMs
        // Nothing heard at all: end the string (no auto-repeat) so a deaf mic doesn't run forever.
        val endAt = cfg.noShotEndAt(drill)
        if (endAt != null && lastShot == null && parsPlayed == drill.parTimesMs.size && rel >= endAt) {
            val (fin, fx) = finish(next.copy(heardNothing = true), now, drill.copy(autoRepeat = false))
            return fin to (effects + fx)
        }
        if (silent || parOnlyDone || parOnlyNoPar || rel >= cfg.maxStringMs) {
            val (fin, fx) = finish(next, now, drill)
            next = fin; effects += fx
        }
        return next to effects
    }

    private fun finish(s: TimerState, now: Long, drill: Drill): Pair<TimerState, List<TimerEffect>> {
        val st = if (drill.autoRepeat) s.copy(phase = Phase.REST, nextStartAtMs = now + drill.restMs)
        else s.copy(phase = Phase.DONE)
        return st to listOf(TimerEffect.StringFinished)
    }
}

/** What the video overlay shows at a given time after the beep. */
data class HudFrame(
    val elapsedMs: Long,
    val shotsFired: Int,
    /** Splits of the shots fired so far (first = draw). */
    val splitsMs: List<Long>,
    /** Set once the last shot has happened and the string has a par. */
    val parDeltaMs: Long?,
    val finished: Boolean,
)

object Hud {
    /** @param tMs time since the start beep; negative = before the beep. */
    fun at(string: ShotString, tMs: Long): HudFrame {
        if (tMs < 0) return HudFrame(0, 0, emptyList(), null, false)
        val fired = string.shotsMs.count { it <= tMs }
        val total = string.totalMs
        val finished = total != null && tMs >= total
        val elapsed = if (finished) total!! else tMs
        return HudFrame(
            elapsedMs = elapsed,
            shotsFired = fired,
            splitsMs = string.splitsMs.take(fired),
            parDeltaMs = if (finished) string.parDeltaMs else null,
            finished = finished,
        )
    }
}
