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

    /** Every scored clip, newest work first (the scored videos list). */
    fun all(): List<VideoSession> =
        prefs.all.filterKeys { it.startsWith(PREFIX) }.values
            .mapNotNull { (it as? String)?.let(VideoSession::decode) }
            .sortedByDescending { it.savedAtMs }

    fun count(): Int = all().size

    /** The session for [uri], else one with the same [fingerprint] (the same clip picked again). */
    fun find(uri: Uri, fingerprint: String?): VideoSession? {
        prefs.getString(PREFIX + uri, null)?.let(VideoSession::decode)?.let { return it }
        if (fingerprint.isNullOrEmpty()) return null
        return all().firstOrNull { it.fingerprint == fingerprint }
    }

    /** Saves [s]. Opening a clip and leaving it unchanged keeps its date (and its place in the list). */
    fun save(s: VideoSession) {
        if (prefs.getString(PREFIX + s.uri, null)?.let(VideoSession::decode)?.sameWork(s) == true) return
        prefs.edit {
            // The same clip under an older uri is replaced, not kept twice.
            val older = all().filter { it.uri != s.uri && it.fingerprint.isNotEmpty() && it.fingerprint == s.fingerprint }
            older.forEach { remove(PREFIX + it.uri) }
            val same = older.firstOrNull { it.copy(uri = s.uri).sameWork(s) }
            putString(PREFIX + s.uri, s.copy(savedAtMs = same?.savedAtMs ?: s.savedAtMs).encode())
            VideoSession.toDrop(all().filter { it.uri != s.uri } + s, MAX).forEach { remove(PREFIX + it) }
        }
    }

    fun remove(uri: String) = prefs.edit { remove(PREFIX + uri) }

    private companion object {
        const val PREFIX = "s:"

        /** Well under the 512 persisted uri grants Android keeps per app (it drops the oldest beyond that). */
        const val MAX = 200
    }
}
