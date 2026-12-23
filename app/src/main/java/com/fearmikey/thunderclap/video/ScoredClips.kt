package com.fearmikey.thunderclap.video

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.core.net.toUri
import com.fearmikey.thunderclap.core.VideoSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the scored videos list knows about a clip's file: still readable, and a frame of it. */
data class ClipPreview(val available: Boolean, val thumbnail: Bitmap? = null)

/**
 * The files behind the saved sessions. A clip can go away at any time (deleted in the gallery, access
 * taken back, a cloud video while offline), so every use checks first. Thumbnails live in memory only.
 */
class ScoredClips(private val context: Context) {
    private val thumbs = LruCache<String, Bitmap>(40)
    private val io = Dispatchers.IO.limitedParallelism(2)

    suspend fun canOpen(uri: String): Boolean = withContext(io) { readable(uri.toUri()) }

    suspend fun preview(uri: String): ClipPreview = withContext(io) {
        val u = uri.toUri()
        if (!readable(u)) ClipPreview(false)
        else ClipPreview(true, thumbs[uri] ?: frame(u)?.also { thumbs.put(uri, it) })
    }

    private fun readable(uri: Uri): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: Exception) {
        false
    }

    private fun frame(uri: Uri): Bitmap? = try {
        context.contentResolver.loadThumbnail(uri, Size(THUMB_PX, THUMB_PX), null)
    } catch (_: Exception) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            mmr.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB_PX, THUMB_PX)
        } catch (_: Exception) {
            null
        } finally {
            mmr.release()
        }
    }

    /** Gives back read access to clips that are neither in [sessions] nor [open]: Android keeps a limited number. */
    fun releaseUnused(sessions: List<VideoSession>, open: Uri?) {
        val keep = sessions.mapTo(HashSet()) { it.uri }
        val resolver = context.contentResolver
        resolver.persistedUriPermissions.filter { it.uri != open && it.uri.toString() !in keep }.forEach {
            runCatching { resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    private companion object {
        const val THUMB_PX = 320
    }
}
