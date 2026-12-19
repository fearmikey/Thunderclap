package com.fearmikey.thunderclap.video

import android.content.Context
import androidx.core.content.edit
import com.fearmikey.thunderclap.core.OverlayStyle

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
        )
    }

    fun save(s: OverlayStyle) = prefs.edit {
        putString(K_LAYOUT, s.layout.name)
        putString(K_CORNER, s.corner.name)
        putInt(K_SIZE, s.sizePercent)
        putBoolean(K_PAR, s.showParResult)
        putBoolean(K_AUDIO, s.keepAudio)
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val K_LAYOUT = "layout"
        const val K_CORNER = "corner"
        const val K_SIZE = "size"
        const val K_PAR = "par_result"
        const val K_AUDIO = "keep_audio"
    }
}
