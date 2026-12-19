package com.fearmikey.thunderclap.video

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.roundToInt

/** What the screens show about the picked clip. Width/height are as displayed (rotation applied). */
data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val hasAudio: Boolean,
) {
    val aspect: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f

    /** "1080p60" style label (short side + frame rate). */
    val qualityLabel: String
        get() {
            val p = minOf(width, height)
            return if (p <= 0) "" else if (frameRate > 0) "${p}p$frameRate" else "${p}p"
        }
}

object VideoProbe {
    fun read(context: Context, uri: Uri): VideoInfo {
        var duration = 0L
        var w = 0
        var h = 0
        var hasAudio = false
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        } catch (_: Exception) {
        } finally {
            mmr.release()
        }
        return VideoInfo(duration, w, h, frameRate(context, uri), hasAudio)
    }

    private fun frameRate(context: Context, uri: Uri): Int {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.let { f ->
                    if (!f.containsKey(MediaFormat.KEY_FRAME_RATE)) 0
                    else runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE) }
                        .getOrElse { f.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt() }
                } ?: 0
        } catch (_: Exception) {
            0
        } finally {
            ex.release()
        }
    }
}
