package com.fearmikey.thunderclap.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Export resolution (overlay screen "Export size"). The short side of the output, never above the
 * source: a 720p clip exports at 720p with either choice, a 4K clip at 720p or 1080p.
 */
enum class ExportSize(val shortSide: Int) {
    HD_720(720),
    FULL_HD_1080(1080),
    ;

    companion object {
        /** 720p: fast, small, plenty for Instagram and messengers, and safe on phones with little memory. */
        val DEFAULT = HD_720
    }
}

object ExportSizing {
    /** Short side to scale the output to, or null to keep the source size (already small enough). */
    fun targetShortSide(sourceW: Int, sourceH: Int, size: ExportSize): Int? {
        val short = min(sourceW, sourceH)
        return if (short <= 0 || short <= size.shortSide) null else size.shortSide
    }

    /** Output frame size (even numbers, as encoders want), as displayed. */
    fun outputSize(sourceW: Int, sourceH: Int, size: ExportSize): Pair<Int, Int> {
        val target = targetShortSide(sourceW, sourceH, size) ?: return sourceW to sourceH
        val k = target.toDouble() / min(sourceW, sourceH)
        fun even(v: Double) = max(2, (v / 2).roundToInt() * 2)
        return even(sourceW * k) to even(sourceH * k)
    }

    /** True when the choice matters for this clip (its short side is above 720). */
    fun offersChoice(sourceW: Int, sourceH: Int): Boolean = targetShortSide(sourceW, sourceH, ExportSize.HD_720) != null

    /** "1080p" for standard sizes, "484×640" for odd ones (\"484p\" reads like a typo). */
    fun label(w: Int, h: Int): String {
        val short = min(w, h)
        if (short <= 0) return ""
        return if (short in STANDARD) "${short}p" else "$w×$h"
    }

    private val STANDARD = setOf(144, 240, 360, 480, 540, 720, 1080, 1440, 2160, 4320)
}

/**
 * What the burned-in HUD looks like at one moment, reduced to the parts that change it. Frames
 * with the same key draw the same pixels, so the export redraws (and re-uploads) the overlay only
 * when the key changes: before the beep and after the last shot the HUD is static.
 */
object HudFrameKey {
    fun of(string: ShotString, tMs: Long, officialTimeMs: Long?): Long {
        val f = Hud.at(string, tMs)
        val shown = if (f.finished && officialTimeMs != null) officialTimeMs else f.elapsedMs
        val hundredths = Math.floorDiv(shown + 5, 10)
        // shots fired (< 4096) | finished | hundredths shown
        return (hundredths shl 13) or (f.shotsFired.toLong().coerceAtMost(4095) shl 1) or (if (f.finished) 1L else 0L)
    }
}
