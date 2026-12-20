package com.fearmikey.thunderclap.core

/** Steps of the guided setup. Live: HEAR · DRILL · GO. Dry: SAFETY · MODE · DRILL · GO. */
enum class SetupStep { SAFETY, HEAR, MODE, DRILL, GO }

/**
 * Where the user is in the guided setup: the steps this visit walks ([path]) and the current one.
 * The first visit per mode walks every step; once that mode's setup has been completed, a visit
 * goes straight to GO (dry fire still asks the safety checklist first while it is switched on).
 */
data class SetupFlow(val mode: FireMode, val path: List<SetupStep>, val index: Int = 0) {
    init {
        require(path.isNotEmpty() && path.last() == SetupStep.GO) { "path must end at GO" }
        require(index in path.indices)
    }

    val step: SetupStep get() = path[index]
    val isFirst: Boolean get() = index == 0

    /** The steps shown in the stepper for this mode (the full walk, whatever this visit skips). */
    fun stepperSteps(safetyChecklist: Boolean): List<SetupStep> = steps(mode, safetyChecklist)

    fun next(): SetupFlow = copy(index = minOf(index + 1, path.lastIndex))

    /** One step back; null when this is the first step (leaving the setup). */
    fun back(): SetupFlow? = if (index == 0) null else copy(index = index - 1)

    /**
     * Jump to [target] (the Edit links on GO). A step this visit skipped is put back in front of GO,
     * so Back from it returns to the step before.
     */
    fun edit(target: SetupStep): SetupFlow {
        val at = path.indexOf(target)
        if (at >= 0) return copy(index = at)
        val before = path.dropLast(1)
        return copy(path = before + target + SetupStep.GO, index = before.size)
    }

    /** "Change setup": walk every step again from the start. */
    fun restart(safetyChecklist: Boolean): SetupFlow = SetupFlow(mode, steps(mode, safetyChecklist))

    /** Text form for rememberSaveable. */
    fun encode(): String = "${mode.name}|${path.joinToString(",") { it.name }}|$index"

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
            val (m, p, i) = s.split('|')
            SetupFlow(FireMode.valueOf(m), p.split(',').map { SetupStep.valueOf(it) }, i.toInt())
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

/** Built-in drills the guided setup describes with their own text; edited copies get a generated summary. */
object DrillInfo {
    private val reloads = setOf(DrillPresets.fast.id, DrillPresets.elPresidente.id)

    /** The preset [d] still matches (same id, name, shot count and pars), or null for custom/edited drills. */
    fun preset(d: Drill): Drill? = DrillPresets.all.firstOrNull {
        it.id == d.id && it.name == d.name && it.expectedShots == d.expectedShots && it.parTimesMs == d.parTimesMs
    }

    fun hasReload(d: Drill): Boolean = preset(d)?.id in reloads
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
