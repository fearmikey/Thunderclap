package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.Drill
import kotlin.math.abs

/** Whether the next string belongs to the session that is already open. */
object SessionRules {
    /** A break longer than this starts a new session, so today's strings don't land in last week's. */
    const val MAX_GAP_MS = 6 * 60 * 60 * 1_000L

    fun continues(current: Session?, drill: Drill, nowMs: Long): Boolean {
        if (current == null || current.drillId != drill.id || current.fireMode != drill.fireMode) return false
        val lastAt = current.strings.lastOrNull()?.atEpochMs ?: current.startedAtEpochMs
        return abs(nowMs - lastAt) <= MAX_GAP_MS
    }
}

/** The numbers shown when a session ends. Best and average are the ones History shows (strings with a time). */
data class SessionSummary(
    val count: Int,
    /** Strings (reps) with at least one shot (click). */
    val timed: Int,
    val bestMs: Long?,
    /** 1-based number of the best string. */
    val bestNumber: Int?,
    val avgMs: Long?,
    val firstShotAvgMs: Long?,
    val bestSplitMs: Long?,
    /** The last par, when every string ran with the same one. */
    val parMs: Long?,
    /** Timed strings that had a par, and how many of them made it. */
    val withPar: Int,
    val underPar: Int,
) {
    companion object {
        /** Null when nothing was recorded. */
        fun of(s: Session): SessionSummary? {
            if (s.strings.isEmpty()) return null
            val strings = s.strings.map { it.string }
            val firsts = strings.mapNotNull { it.firstShotMs }
            val best = s.bestTotalMs
            return SessionSummary(
                count = strings.size,
                timed = firsts.size,
                bestMs = best,
                bestNumber = best?.let { b -> strings.indexOfFirst { it.totalMs == b } + 1 },
                avgMs = s.avgTotalMs,
                firstShotAvgMs = if (firsts.isEmpty()) null else Math.round(firsts.average()),
                bestSplitMs = strings.mapNotNull { it.bestSplitMs }.minOrNull(),
                parMs = strings.map { it.parTimesMs.lastOrNull() }.distinct().singleOrNull(),
                withPar = strings.count { it.underPar != null },
                underPar = strings.count { it.underPar == true },
            )
        }
    }
}
