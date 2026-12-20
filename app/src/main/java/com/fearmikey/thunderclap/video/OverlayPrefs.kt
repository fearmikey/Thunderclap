package com.fearmikey.thunderclap.video

import android.content.Context
import androidx.core.content.edit
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.ExportSize
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor

/** Remembers the last overlay style (own prefs file, so it never collides with the timer settings). */
class OverlayPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("video_overlay", Context.MODE_PRIVATE)

    fun load(): OverlayStyle {
        val d = OverlayStyle()
        return OverlayStyle(
            layout = enumOr(prefs.getString(K_LAYOUT, null), d.layout),
            corner = enumOr(prefs.getString(K_CORNER, null), d.corner),
            sizePercent = prefs.getInt(K_SIZE, d.sizePercent).coerceIn(OverlayStyle.MIN_SIZE, OverlayStyle.MAX_SIZE),
            showParResult = prefs.getBoolean(K_PAR, d.showParResult),
            keepAudio = prefs.getBoolean(K_AUDIO, d.keepAudio),
            showScore = prefs.getBoolean(K_SCORE, d.showScore),
            showBrand = prefs.getBoolean(K_BRAND, d.showBrand),
        )
    }

    fun save(s: OverlayStyle) = prefs.edit {
        putString(K_LAYOUT, s.layout.name)
        putString(K_CORNER, s.corner.name)
        putInt(K_SIZE, s.sizePercent)
        putBoolean(K_PAR, s.showParResult)
        putBoolean(K_AUDIO, s.keepAudio)
        putBoolean(K_SCORE, s.showScore)
        putBoolean(K_BRAND, s.showBrand)
    }

    /** Last power factor picked on the scoring card (most shooters always shoot the same one). */
    fun loadPowerFactor(): PowerFactor = enumOr(prefs.getString(K_PF, null), PowerFactor.MINOR)

    fun savePowerFactor(pf: PowerFactor) = prefs.edit { putString(K_PF, pf.name) }

    /** Last detection preset (a shooter who trains indoors keeps getting Indoor). */
    fun loadPreset(): DetectionPreset = enumOr(prefs.getString(K_PRESET, null), DetectionPreset.OUTDOOR)

    fun savePreset(p: DetectionPreset) = prefs.edit { putString(K_PRESET, p.name) }

    fun loadExportSize(): ExportSize = enumOr(prefs.getString(K_EXPORT_SIZE, null), ExportSize.DEFAULT)

    fun saveExportSize(s: ExportSize) = prefs.edit { putString(K_EXPORT_SIZE, s.name) }

    /** "Trim to the run" on the overlay screen (on by default: Instagram wants the run, not the walk). */
    fun loadTrimToRun(): Boolean = prefs.getBoolean(K_TRIM, true)

    fun saveTrimToRun(on: Boolean) = prefs.edit { putBoolean(K_TRIM, on) }

    /** The intro screen was shown once; later visits open the photo picker right away. */
    var introSeen: Boolean
        get() = prefs.getBoolean(K_INTRO, false)
        set(v) = prefs.edit { putBoolean(K_INTRO, v) }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val K_LAYOUT = "layout"
        const val K_CORNER = "corner"
        const val K_SIZE = "size"
        const val K_PAR = "par_result"
        const val K_AUDIO = "keep_audio"
        const val K_SCORE = "score_result"
        const val K_BRAND = "brand"
        const val K_PF = "power_factor"
        const val K_PRESET = "preset"
        const val K_EXPORT_SIZE = "export_size"
        const val K_TRIM = "trim_to_run"
        const val K_INTRO = "intro_seen"
    }
}
