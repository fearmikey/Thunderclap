package com.fearmikey.thunderclap.core

import kotlin.math.max

/** USPSA / IPSC power factor: decides what C and D hits are worth. */
enum class PowerFactor { MAJOR, MINOR }

/**
 * Hits on one stage. Steel that falls / is hit counts as an A (5 points); a steel miss is a [miss].
 * [noShoot] = hits on no-shoot targets, [procedural] = procedural penalties, [otherPenalty] = extra
 * penalty points (e.g. a failure to do right), entered as a positive number.
 */
data class Hits(
    val a: Int = 0,
    val c: Int = 0,
    val d: Int = 0,
    val miss: Int = 0,
    val noShoot: Int = 0,
    val procedural: Int = 0,
    val otherPenalty: Int = 0,
) {
    init {
        require(listOf(a, c, d, miss, noShoot, procedural, otherPenalty).all { it >= 0 }) { "counts must be >= 0" }
    }

    /** Scoring hits (A + C + D), i.e. rounds that scored on paper or steel. */
    val scoringHits: Int get() = a + c + d

    /** Hits plus misses: rounds the stage asked for (no-shoots are extra). */
    val rounds: Int get() = a + c + d + miss

    val isEmpty: Boolean get() = this == Hits()

    fun plus(zone: HitZone, delta: Int): Hits {
        fun f(v: Int) = max(0, v + delta)
        return when (zone) {
            HitZone.A -> copy(a = f(a))
            HitZone.C -> copy(c = f(c))
            HitZone.D -> copy(d = f(d))
            HitZone.MISS -> copy(miss = f(miss))
            HitZone.NO_SHOOT -> copy(noShoot = f(noShoot))
            HitZone.PROCEDURAL -> copy(procedural = f(procedural))
        }
    }

    fun count(zone: HitZone): Int = when (zone) {
        HitZone.A -> a
        HitZone.C -> c
        HitZone.D -> d
        HitZone.MISS -> miss
        HitZone.NO_SHOOT -> noShoot
        HitZone.PROCEDURAL -> procedural
    }
}

enum class HitZone { A, C, D, MISS, NO_SHOOT, PROCEDURAL }

/** Hit factor scoring (USPSA / IPSC Comstock): points / time, points never below zero. */
object HitFactor {
    const val PENALTY = 10

    fun value(zone: HitZone, pf: PowerFactor): Int = when (zone) {
        HitZone.A -> 5
        HitZone.C -> if (pf == PowerFactor.MAJOR) 4 else 3
        HitZone.D -> if (pf == PowerFactor.MAJOR) 2 else 1
        HitZone.MISS, HitZone.NO_SHOOT, HitZone.PROCEDURAL -> -PENALTY
    }

    fun rawPoints(h: Hits, pf: PowerFactor): Int =
        HitZone.entries.sumOf { h.count(it) * value(it, pf) } - h.otherPenalty

    /** Stage points as scored: penalties can't take a stage below zero. */
    fun points(h: Hits, pf: PowerFactor): Int = max(0, rawPoints(h, pf))

    /** Hit factor, or null without a positive time. */
    fun of(points: Int, timeMs: Long?): Double? =
        if (timeMs == null || timeMs <= 0) null else points / (timeMs / 1000.0)

    /** Four decimals, as on USPSA / PractiScore results ("6.1234"). */
    fun format(hf: Double): String = String.format(java.util.Locale.US, "%.4f", hf)
}

/**
 * A scored run on video. Time comes from the video markers (beep to last shot) unless the shooter
 * typed the official time from the RO's timer ([officialTimeMs]), which then wins.
 */
data class Scorecard(
    val hits: Hits = Hits(),
    val powerFactor: PowerFactor = PowerFactor.MINOR,
    val officialTimeMs: Long? = null,
) {
    val points: Int get() = HitFactor.points(hits, powerFactor)

    /**
     * Stage time: the official time, else the video time rounded to the 0.01 s shown everywhere
     * (a timer reads 7.54, so the hit factor is points / 7.54, not / 7.535).
     */
    fun timeMs(string: ShotString): Long? = officialTimeMs ?: string.totalMs?.let { Math.floorDiv(it + 5, 10) * 10 }

    fun hitFactor(string: ShotString): Double? = HitFactor.of(points, timeMs(string))

    /** Detected shots vs scored rounds: a mismatch hints at a missed or extra shot marker. */
    fun roundsMismatch(string: ShotString): Int? =
        if (hits.rounds == 0) null else string.shotCount - hits.rounds
}

/** Helpers for matching the markers to an official time. */
object OfficialTime {
    /** Index of the shot closest to [officialMs] (beep-relative) within [toleranceMs], or -1. */
    fun nearestShot(shotsMs: List<Long>, officialMs: Long, toleranceMs: Long = 150): Int {
        var best = -1
        var bestD = Long.MAX_VALUE
        shotsMs.forEachIndexed { i, t ->
            val d = kotlin.math.abs(t - officialMs)
            if (d <= toleranceMs && d < bestD) { best = i; bestD = d }
        }
        return best
    }

    /** Parses "12.34", "12,34" or "12" into ms; null when not a positive time under 10 minutes. */
    fun parse(text: String): Long? {
        val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (v <= 0.0 || v >= 600.0) return null
        return Math.round(v * 1000)
    }
}
