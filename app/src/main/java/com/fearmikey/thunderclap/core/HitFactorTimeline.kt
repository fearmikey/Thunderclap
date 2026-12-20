package com.fearmikey.thunderclap.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The running hit factor through a stage, for the overlay's hit factor gauge: points earned so far
 * divided by the time since the beep.
 *
 * Only the stage totals are known, not which shot scored what, so every shot earns the same share of
 * the stage points (`points / shots`). Penalties (misses, no-shoots, procedurals, other) are spread the
 * same way, because the share comes from the net stage points; the gauge therefore lands exactly on the
 * stage hit factor at the last shot. Between shots the value decays as time passes (long transitions,
 * reloads and movement drag it down), before the first shot it is 0 and after the last shot it holds the
 * final hit factor.
 *
 * Official time: when the stage time ([Scorecard.timeMs], an official time or the video time rounded to
 * 0.01 s) differs from the last shot's video time, the clock under the whole curve is scaled by
 * `stageTime / lastShotTime`, so the value at the last shot is exactly the official hit factor. A uniform
 * scale keeps the decay between shots monotonic and never divides by zero or a negative time, whatever
 * the official time is; settling only in the last segment would bend the last split (and turn negative
 * when the official time is shorter than that split). For the usual difference (a few hundredths, or
 * the RO's timer catching the last shot a little later) every reading moves by the same 1-2 %.
 *
 * @property shotsMs shot times relative to the beep, ascending.
 */
class HitFactorTimeline private constructor(
    val shotsMs: List<Long>,
    /** Stage points (never below 0). */
    val points: Int,
    /** The stage hit factor the curve ends at. */
    val finalHf: Double,
    /** Stage time / last shot time (1 = the video time is the stage time). */
    val timeScale: Double,
) {
    private val perShot = points.toDouble() / shotsMs.size
    private val lastMs = shotsMs.last()

    /** Exact running hit factor at [tMs] since the beep (jumps at each shot). */
    fun at(tMs: Long): Double {
        if (tMs < shotsMs.first()) return 0.0
        if (tMs >= lastMs) return finalHf
        return fired(tMs) * perShot / seconds(tMs)
    }

    /** Value just before shot [i] (what the gauge showed when the shot broke). */
    fun before(i: Int): Double = if (i <= 0) 0.0 else i * perShot / seconds(shotsMs[i])

    /** Value right after shot [i] (its peak until the next shot). */
    fun after(i: Int): Double = if (i >= shotsMs.size - 1) finalHf else (i + 1) * perShot / seconds(shotsMs[i])

    /** Highest value the curve reaches (it peaks right after a shot). */
    val peak: Double = shotsMs.indices.maxOf { after(it) }

    /**
     * What the gauge shows at [tMs]: [at] with each jump eased over [EASE_MS] (smoothstep) instead of
     * snapping, so the needle swings instead of teleporting. A pure function of time, so the preview,
     * a seek and the export frames all show the same needle; it reaches [finalHf] [EASE_MS] after the
     * last shot and holds it.
     */
    fun displayAt(tMs: Long): Double {
        val k = lastShotAtOrBefore(tMs)
        if (k < 0) return 0.0
        val since = tMs - shotsMs[k]
        if (since >= EASE_MS) return at(tMs)
        val from = displayJustBefore(k)
        val f = smooth(since.toDouble() / EASE_MS)
        return from + (at(tMs) - from) * f
    }

    /** [displayAt] an instant before shot [k] broke (eases chain when shots come faster than [EASE_MS]). */
    private fun displayJustBefore(k: Int): Double {
        if (k <= 0) return 0.0
        val t = shotsMs[k]
        val prev = shotsMs[k - 1]
        val since = t - prev
        if (since >= EASE_MS) return before(k)
        val from = displayJustBefore(k - 1)
        return from + (before(k) - from) * smooth(since.toDouble() / EASE_MS)
    }

    /** Gauge full scale: a nice number at least 1.25x the higher of the peak and the final value. */
    val scaleMax: Double = niceCeil(max(peak, finalHf) * 1.25)

    private fun fired(tMs: Long): Int {
        var n = 0
        for (s in shotsMs) if (s <= tMs) n++ else break
        return n
    }

    private fun lastShotAtOrBefore(tMs: Long): Int = fired(tMs) - 1

    private fun seconds(tMs: Long): Double = tMs * timeScale / 1000.0

    companion object {
        const val EASE_MS = 180L

        /** Below this share of the final value the gauge turns red; between it and the final value amber. */
        const val AMBER_FROM = 0.85

        /**
         * The timeline for [string] scored with [score], or null when there is nothing to show: no hits
         * entered, no shots or no positive time.
         */
        fun of(string: ShotString, score: Scorecard): HitFactorTimeline? {
            if (score.hits.isEmpty) return null
            val shots = string.shotsMs.filter { it > 0 }.sorted()
            if (shots.isEmpty()) return null
            val stage = score.timeMs(string) ?: return null
            if (stage <= 0) return null
            val points = score.points
            val final = HitFactor.of(points, stage) ?: return null
            return HitFactorTimeline(shots, points, final, stage.toDouble() / shots.last())
        }

        /** Smallest of 1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8 x 10^n that is >= [v] (at least 1). */
        fun niceCeil(v: Double): Double {
            if (v <= 1.0) return 1.0
            val mag = 10.0.pow(kotlin.math.floor(kotlin.math.log10(v)))
            val steps = doubleArrayOf(1.0, 1.2, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
            for (s in steps) if (s * mag >= v - 1e-9) return s * mag
            return 10 * mag
        }

        /** Major tick step for a scale of [max]: about four to six labelled ticks. */
        fun tickStep(max: Double): Double {
            val target = max / 5
            val mag = 10.0.pow(kotlin.math.floor(kotlin.math.log10(target)))
            for (s in doubleArrayOf(1.0, 2.0, 2.5, 5.0, 10.0)) if (s * mag >= target - 1e-9) return s * mag
            return 10 * mag
        }

        private fun smooth(x: Double): Double {
            val c = min(1.0, max(0.0, x))
            return c * c * (3 - 2 * c)
        }

        /** Zone of [value] relative to the final hit factor. */
        fun zone(value: Double, finalHf: Double): GaugeZone = when {
            finalHf <= 0 -> GaugeZone.AMBER
            value >= finalHf - 1e-9 -> GaugeZone.GREEN
            value >= finalHf * AMBER_FROM -> GaugeZone.AMBER
            else -> GaugeZone.RED
        }
    }
}

/** Color zone of the gauge: above the final hit factor, within 15 % under it, or well below. */
enum class GaugeZone { GREEN, AMBER, RED }
