package com.fearmikey.thunderclap.core

/**
 * One timed string: shot times in milliseconds after the start beep, plus the drill's par times.
 * Pure data: the timer screen, history, review and the video overlay all read the same numbers.
 */
data class ShotString(
    val shotsMs: List<Long>,
    val parTimesMs: List<Long> = emptyList(),
) {
    init {
        require(shotsMs.zipWithNext().all { (a, b) -> a <= b }) { "shots must be sorted" }
    }

    /** First entry is the draw/first shot (beep to shot 1); the rest are shot-to-shot splits. */
    val splitsMs: List<Long>
        get() = shotsMs.mapIndexed { i, t -> if (i == 0) t else t - shotsMs[i - 1] }

    val shotCount: Int get() = shotsMs.size
    val totalMs: Long? get() = shotsMs.lastOrNull()
    val firstShotMs: Long? get() = shotsMs.firstOrNull()

    /** Fastest shot-to-shot split (the first shot is not a split). */
    val bestSplitMs: Long? get() = splitsMs.drop(1).minOrNull()

    /** Index (0-based, into [splitsMs]) of the best split, or -1. */
    val bestSplitIndex: Int
        get() {
            val best = bestSplitMs ?: return -1
            return splitsMs.withIndex().drop(1).first { it.value == best }.index
        }

    val avgSplitMs: Long?
        get() {
            val s = splitsMs.drop(1)
            return if (s.isEmpty()) null else Math.round(s.average())
        }

    /** Total minus the last par time; negative means under par. Null without shots or pars. */
    val parDeltaMs: Long?
        get() {
            val total = totalMs ?: return null
            val par = parTimesMs.lastOrNull() ?: return null
            return total - par
        }

    val underPar: Boolean? get() = parDeltaMs?.let { it <= 0 }

    /** Hit factor (points / seconds), as in USPSA/IPSC scoring. */
    fun hitFactor(points: Int): Double? {
        val total = totalMs ?: return null
        if (total <= 0) return null
        return points / (total / 1000.0)
    }

    fun withShotRemoved(index: Int): ShotString =
        copy(shotsMs = shotsMs.filterIndexed { i, _ -> i != index })

    fun withShotAdded(atMs: Long): ShotString =
        copy(shotsMs = (shotsMs + atMs.coerceAtLeast(0)).sorted())

    fun withShotMoved(index: Int, toMs: Long): ShotString =
        copy(shotsMs = shotsMs.mapIndexed { i, t -> if (i == index) toMs.coerceAtLeast(0) else t }.sorted())
}

/** Shot timer display format: seconds with two decimals, rounded half up ("1.98"). */
object TimeFormat {
    fun seconds(ms: Long): String {
        val hundredths = Math.floorDiv(ms + 5, 10)
        val sign = if (hundredths < 0) "-" else ""
        val a = kotlin.math.abs(hundredths)
        return "$sign${a / 100}.${(a % 100).toString().padStart(2, '0')}"
    }

    /** Par delta with an explicit sign ("+0.31", "−0.02" uses a real minus sign). */
    fun signedSeconds(ms: Long): String =
        if (ms > 0) "+" + seconds(ms) else "\u2212" + seconds(-ms)
}
