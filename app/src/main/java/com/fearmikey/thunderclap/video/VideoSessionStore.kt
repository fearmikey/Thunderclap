package com.fearmikey.thunderclap.video

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import com.fearmikey.thunderclap.core.VideoSession

/**
 * The scoring work per clip ([VideoSession]), so Back or a restart never throws it away. Own prefs
 * file; keeps the [MAX] most recent clips. Only times and counts are stored, never the video.
 */
class VideoSessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("video_sessions", Context.MODE_PRIVATE)

    private fun all(): List<VideoSession> =
        prefs.all.filterKeys { it.startsWith(PREFIX) }.values.mapNotNull { (it as? String)?.let(VideoSession::decode) }

    /** The session for [uri], else one with the same [fingerprint] (the same clip picked again). */
    fun find(uri: Uri, fingerprint: String?): VideoSession? {
        prefs.getString(PREFIX + uri, null)?.let(VideoSession::decode)?.let { return it }
        if (fingerprint.isNullOrEmpty()) return null
        return all().filter { it.fingerprint == fingerprint }.maxByOrNull { it.savedAtMs }
    }

    /** The most recently saved session (the intro screen offers to continue it). */
    fun latest(): VideoSession? = all().maxByOrNull { it.savedAtMs }

    fun save(s: VideoSession) = prefs.edit {
        // The same clip under an older uri is replaced, not kept twice.
        all().filter { it.uri != s.uri && it.fingerprint.isNotEmpty() && it.fingerprint == s.fingerprint }
            .forEach { remove(PREFIX + it.uri) }
        putString(PREFIX + s.uri, s.encode())
        VideoSession.toDrop(all().filter { it.uri != s.uri } + s, MAX).forEach { remove(PREFIX + it) }
    }

    fun remove(uri: String) = prefs.edit { remove(PREFIX + uri) }

    private companion object {
        const val PREFIX = "s:"
        const val MAX = 20
    }
}
