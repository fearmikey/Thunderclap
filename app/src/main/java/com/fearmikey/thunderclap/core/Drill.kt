package com.fearmikey.thunderclap.core

import kotlin.random.Random

enum class FireMode { LIVE, DRY }

enum class StartMode { INSTANT, FIXED, RANDOM }

/** A drill: how the start beep is given, which par beeps follow, and when the string ends. */
data class Drill(
    val id: String,
    val name: String,
    val fireMode: FireMode = FireMode.LIVE,
    val startMode: StartMode = StartMode.RANDOM,
    val fixedDelayMs: Long = 3_000,
    val randomMinMs: Long = 1_500,
    val randomMaxMs: Long = 3_000,
    /** Par beeps in ms after the start beep, ascending. Empty = no par. */
    val parTimesMs: List<Long> = emptyList(),
    /** Timer stops after this many shots; 0 = no limit (stops on silence or Stop). */
    val expectedShots: Int = 0,
    val autoRepeat: Boolean = false,
    val restMs: Long = 10_000,
    val hitFactor: Boolean = false,
    /** Dry fire: listen for the trigger click. False = par-only timer (beeps, no detection). */
    val clickDetection: Boolean = true,
) {
    init {
        require(randomMinMs in 0..randomMaxMs) { "random range" }
        require(parTimesMs.zipWithNext().all { (a, b) -> a < b }) { "par times must ascend" }
        require(expectedShots >= 0)
    }

    /** Delay between pressing Start and the start beep. */
    fun pickDelayMs(rng: Random = Random.Default): Long = when (startMode) {
        StartMode.INSTANT -> 0
        StartMode.FIXED -> fixedDelayMs
        StartMode.RANDOM ->
            if (randomMaxMs == randomMinMs) randomMinMs
            else rng.nextLong(randomMinMs, randomMaxMs + 1)
    }

    /** Whether the microphone is used at all for this drill. */
    val listens: Boolean get() = fireMode == FireMode.LIVE || clickDetection

    /**
     * Par-only dry fire without a par: nothing would ever end a rep (no click to hear, no par beep), so the
     * timer asks for a par before it starts.
     */
    val needsPar: Boolean get() = !listens && parTimesMs.isEmpty()
}

/** Common drills, editable copies are made from these. Par times are typical goals, not standards. */
object DrillPresets {
    val billDrill = Drill("preset-bill", "Bill Drill", parTimesMs = listOf(2_000), expectedShots = 6)
    val fast = Drill("preset-fast", "F.A.S.T.", parTimesMs = listOf(5_000), expectedShots = 6)
    val elPresidente = Drill(
        "preset-elpres", "El Presidente", startMode = StartMode.FIXED,
        parTimesMs = listOf(10_000), expectedShots = 12,
    )
    val mozambique = Drill("preset-moz", "Mozambique", parTimesMs = listOf(2_000), expectedShots = 3)
    val drawFirstShot = Drill(
        "preset-draw", "Draw to first shot", fireMode = FireMode.DRY, randomMinMs = 2_000,
        randomMaxMs = 4_000, parTimesMs = listOf(1_200), expectedShots = 1, autoRepeat = true, restMs = 4_000,
    )
    val freeTimer = Drill("preset-free", "Free timer", startMode = StartMode.RANDOM)

    val all = listOf(billDrill, fast, elPresidente, mozambique, drawFirstShot, freeTimer)
}
