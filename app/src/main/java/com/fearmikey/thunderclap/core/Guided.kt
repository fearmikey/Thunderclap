package com.fearmikey.thunderclap.core

/** Steps of the guided setup. Live: HEAR · DRILL · GO. Dry: SAFETY · MODE · DRILL · GO. */
enum class SetupStep { SAFETY, HEAR, MODE, DRILL, GO }

/**
 * Where the user is in the guided setup: the steps this visit walks ([path]) and the current one.
 * The first visit per mode walks every step; once that mode's setup has been completed, a visit
 * goes straight to GO (dry fire still asks the safety checklist first while it is switched on).
 */
data class SetupFlow(
    val mode: FireMode,
    val path: List<SetupStep>,
    val index: Int = 0,
    /** Opened from an Edit or Calibrate link on GO: Next and Back both return to GO. */
    val returnToGo: Boolean = false,
    /** The step [edit] put in front of GO for this visit; it is taken out again on the way back. */
    val inserted: SetupStep? = null,
) {
    init {
        require(path.isNotEmpty() && path.last() == SetupStep.GO) { "path must end at GO" }
        require(index in path.indices)
    }

    val step: SetupStep get() = path[index]
    val isFirst: Boolean get() = index == 0 && !returnToGo

    /** The steps shown in the stepper for this mode (the full walk, whatever this visit skips). */
    fun stepperSteps(safetyChecklist: Boolean): List<SetupStep> = steps(mode, safetyChecklist)

    fun next(): SetupFlow =
        if (returnToGo) backToGo() else copy(index = minOf(index + 1, path.lastIndex))

    /** One step back (straight to GO after an edit from GO); null on the first step (leaving the setup). */
    fun back(): SetupFlow? = when {
        returnToGo -> backToGo()
        index == 0 -> null
        else -> copy(index = index - 1)
    }

    private fun backToGo(): SetupFlow {
        val p = if (inserted != null) path - inserted else path
        return SetupFlow(mode, p, p.lastIndex)
    }

    /**
     * Jump to [target] (the Edit and Calibrate links on GO). A step this visit skipped is put in front of GO
     * for the edit. Next or Back from it returns to GO, so the user doesn't lose their place.
     */
    fun edit(target: SetupStep): SetupFlow {
        if (target == SetupStep.GO) return backToGo()
        val at = path.indexOf(target)
        if (at >= 0) return copy(index = at, returnToGo = true)
        val before = path.dropLast(1)
        return SetupFlow(mode, before + target + SetupStep.GO, before.size, returnToGo = true, inserted = target)
    }

    /** "Change setup": walk every step again from the start. */
    fun restart(safetyChecklist: Boolean): SetupFlow = SetupFlow(mode, steps(mode, safetyChecklist))

    /** Text form for rememberSaveable. */
    fun encode(): String = "${mode.name}|${path.joinToString(",") { it.name }}|$index" +
        if (returnToGo) "|go:${inserted?.name.orEmpty()}" else ""

    companion object {
        fun steps(mode: FireMode, safetyChecklist: Boolean): List<SetupStep> = when (mode) {
            FireMode.LIVE -> listOf(SetupStep.HEAR, SetupStep.DRILL, SetupStep.GO)
            FireMode.DRY -> listOfNotNull(
                SetupStep.SAFETY.takeIf { safetyChecklist }, SetupStep.MODE, SetupStep.DRILL, SetupStep.GO,
            )
        }

        /** Entry from the home screen (mode card or Quick start). */
        fun start(mode: FireMode, setupDone: Boolean, safetyChecklist: Boolean): SetupFlow {
            val all = steps(mode, safetyChecklist)
            val path = if (setupDone) all.filter { it == SetupStep.SAFETY || it == SetupStep.GO } else all
            return SetupFlow(mode, path)
        }

        /** "Change drill" after a string: pick a drill, then GO; the session's checklist was already done. */
        fun changeDrill(mode: FireMode): SetupFlow = SetupFlow(mode, listOf(SetupStep.DRILL, SetupStep.GO))

        fun decode(s: String): SetupFlow? = runCatching {
            val parts = s.split('|')
            require(parts.size == 3 || parts.size == 4)
            val (m, p, i) = parts
            val edit = parts.getOrNull(3)?.takeIf { it.startsWith("go:") }?.removePrefix("go:")
            SetupFlow(
                FireMode.valueOf(m), p.split(',').map { SetupStep.valueOf(it) }, i.toInt(),
                returnToGo = edit != null, inserted = edit?.takeIf { it.isNotEmpty() }?.let { SetupStep.valueOf(it) },
            )
        }.getOrNull()
    }
}

/** Which mode the home screen's Quick start card offers, if any. */
object QuickStart {
    /** The last mode a string was started in, once that mode's setup has been completed. */
    fun mode(lastMode: FireMode?, liveSetupDone: Boolean, drySetupDone: Boolean): FireMode? = when (lastMode) {
        FireMode.LIVE -> lastMode.takeIf { liveSetupDone }
        FireMode.DRY -> lastMode.takeIf { drySetupDone }
        null -> null
    }
}

/** "Best of today. 0.12 faster than string 1. Try par 1.90?" */
data class ParSuggestion(
    val bestMs: Long,
    val fasterByMs: Long,
    /** 1-based number of the previous best string. */
    val comparedToString: Int,
    val suggestedParMs: Long,
)

object ParSuggest {
    const val STEP_MS = 50L

    /** Rounds down to the 0.05 s grid. */
    fun roundDown(ms: Long, stepMs: Long = STEP_MS): Long = ms / stepMs * stepMs

    /**
     * Suggests a tighter par when the latest string ([totals] in string order, null = no shots) is the
     * best of the session (at least two strings with a time), beats every earlier one and is under [parMs].
     */
    fun of(totals: List<Long?>, parMs: Long?): ParSuggestion? {
        if (parMs == null || totals.size < 2) return null
        val last = totals.last() ?: return null
        val prevBest = totals.dropLast(1).withIndex()
            .mapNotNull { (i, t) -> t?.let { i to it } }
            .minByOrNull { it.second } ?: return null
        if (last >= prevBest.second || last >= parMs) return null
        val suggested = roundDown(last)
        if (suggested <= 0 || suggested >= parMs) return null
        return ParSuggestion(last, prevBest.second - last, prevBest.first + 1, suggested)
    }
}

/** Replaces the drill's last par (the one the result is judged against), keeping earlier pars that stay below it. */
fun Drill.withLastPar(ms: Long): Drill {
    require(ms > 0)
    return copy(parTimesMs = parTimesMs.dropLast(1).filter { it < ms } + ms)
}

/** Quick par editor: [ms] replaces the last par, null removes it. */
fun Drill.withQuickPar(ms: Long?): Drill = if (ms == null) copy(parTimesMs = parTimesMs.dropLast(1)) else withLastPar(ms)

/** Par times as text: "4.00", or "3.00 / 4.00" for a drill with more than one par beep. */
object ParText {
    fun of(parTimesMs: List<Long>): String = parTimesMs.joinToString(" / ") { TimeFormat.seconds(it) }
}

/**
 * Microphone permission: what to tell the user after Android answered a request. Android stops showing its
 * prompt after the second "Don't allow" (shouldShowRequestPermissionRationale turns false again), so from
 * then on the only way back is the app's page in system settings.
 */
object MicAccess {
    enum class Outcome {
        GRANTED,
        /** Denied, but Android will still ask: explain and offer to try again. */
        DENIED,
        /** Android won't show its prompt any more: offer to open the app's settings. */
        BLOCKED,
    }

    /**
     * @param shouldShowRationale Android's shouldShowRequestPermissionRationale right after the answer.
     * @param deniedBefore the user already denied once (the app remembers it). A first answer without a
     *   rationale is a dismissed prompt, not a block.
     */
    fun afterRequest(granted: Boolean, shouldShowRationale: Boolean, deniedBefore: Boolean): Outcome = when {
        granted -> Outcome.GRANTED
        shouldShowRationale || !deniedBefore -> Outcome.DENIED
        else -> Outcome.BLOCKED
    }

    /** Before asking: Android is known to ignore a new request (denied before, no rationale), so go to settings. */
    fun blocked(granted: Boolean, shouldShowRationale: Boolean, deniedBefore: Boolean): Boolean =
        !granted && deniedBefore && !shouldShowRationale
}

/** Typed par times. */
object ParInput {
    const val MIN_MS = 100L
    const val MAX_MS = 300_000L

    /** "2.5" / "2,50" / " 4 " seconds -> ms; null unless between 0.10 and 300 s. */
    fun parse(text: String): Long? =
        text.trim().replace(',', '.').toDoubleOrNull()?.let { Math.round(it * 1000) }?.takeIf { it in MIN_MS..MAX_MS }
}

/** The beep plays on the media stream: warn on GO / Beep & detection when the phone's media volume is low. */
object VolumeCheck {
    enum class Level { OK, LOW, MUTED }

    const val LOW_BELOW = 0.3f

    fun level(mediaFraction: Float): Level = when {
        mediaFraction <= 0f -> Level.MUTED
        mediaFraction < LOW_BELOW -> Level.LOW
        else -> Level.OK
    }
}

/**
 * Built-in drills. Their description and tags stay while the name and shot count are unchanged (a new par
 * or start delay doesn't make F.A.S.T. a different drill); edits can always be reset to the default.
 */
object DrillInfo {
    private val reloads = setOf(DrillPresets.fast.id, DrillPresets.elPresidente.id)

    /** The built-in drill with [id], or null for drills the user made. */
    fun builtIn(id: String): Drill? = DrillPresets.all.firstOrNull { it.id == id }

    fun isBuiltIn(d: Drill): Boolean = builtIn(d.id) != null

    /** The preset [d] still is (same id, name and shot count), or null for custom drills and renamed/reshaped presets. */
    fun preset(d: Drill): Drill? = builtIn(d.id)?.takeIf { it.name == d.name && it.expectedShots == d.expectedShots }

    fun hasReload(d: Drill): Boolean = preset(d)?.id in reloads

    /** [d] is a built-in drill that differs from its default (fire mode aside: that comes from the home screen). */
    fun isModified(d: Drill): Boolean = builtIn(d.id)?.let { it.copy(fireMode = d.fireMode) != d } ?: false

    /** The default of built-in [d] (keeping its fire mode), or [d] itself for custom drills. */
    fun resetToDefault(d: Drill): Drill = builtIn(d.id)?.copy(fireMode = d.fireMode) ?: d

    /**
     * Name for a new drill: [pattern] with the number of the user's own drills + 1 ("My drill 1" for the first),
     * skipping numbers whose name is already taken.
     */
    fun newDrillName(drills: List<Drill>, pattern: (Int) -> String): String {
        val names = drills.map { it.name }.toSet()
        var n = drills.count { !isBuiltIn(it) } + 1
        while (pattern(n) in names) n++
        return pattern(n)
    }
}

/** Dry-fire MODE step: sets the click sensitivity from test clicks heard at full sensitivity. */
object ClickTest {
    /** Hits quieter than the loudest by more than this are echo tails or room noise. */
    const val SPREAD_DB = 12.0

    /**
     * The peak the sensitivity is set from: the quietest hit within [spreadDb] of the loudest, so one
     * quiet echo can't push the sensitivity to 10. Null when nothing was heard.
     */
    fun calibrationPeak(peaksDbfs: List<Double>, spreadDb: Double = SPREAD_DB): Double? {
        val loudest = peaksDbfs.maxOrNull() ?: return null
        return peaksDbfs.filter { it >= loudest - spreadDb }.min()
    }
}
