package com.fearmikey.thunderclap.video

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.fearmikey.thunderclap.core.ExportSizing
import com.fearmikey.thunderclap.core.VideoExportMarker
import com.fearmikey.thunderclap.core.VideoSession
import kotlin.math.roundToInt

/** What the screens show about the picked clip. Width/height are as displayed (rotation applied). */
data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val hasAudio: Boolean,
    /** WebM/Matroska container (EBML header), e.g. VP9 + Opus from a browser or screen recorder. */
    val matroska: Boolean = false,
    /** File size in bytes (0 = unknown); part of the clip's fingerprint for resuming work. */
    val sizeBytes: Long = 0,
    /** A Thunderclap export (it already has a HUD): its metadata key or its file name says so. */
    val thunderclapExport: Boolean = false,
) {
    val aspect: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f

    /** "1080p60" style label (short side + frame rate); odd sizes as "484×640". */
    val qualityLabel: String
        get() {
            val size = ExportSizing.label(width, height)
            return if (size.endsWith("p") && frameRate > 0) "$size$frameRate" else size
        }

    val fingerprint: String get() = VideoSession.fingerprint(durationMs, width, height, sizeBytes)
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
        return VideoInfo(
            duration, w, h, frameRate(context, uri), hasAudio, isMatroska(context, uri), sizeOf(context, uri),
            thunderclapExport = displayName(context, uri)?.let(OverlayExporter::isExportName) == true || hasExportKey(context, uri),
        )
    }

    /** The export's metadata key in the `moov` box ([VideoExportMarker]). */
    private fun hasExportKey(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.openInputStream(uri)?.buffered()?.use(VideoExportMarker::isExport) ?: false
    } catch (_: Exception) {
        false
    }

    /** The file name the picker reports (photo picker URIs answer DISPLAY_NAME), or null. */
    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun sizeOf(context: Context, uri: Uri): Long = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0) } ?: 0
    } catch (_: Exception) {
        0
    }

    /** The file starts with the EBML magic 1A 45 DF A3 (WebM, MKV). */
    private fun isMatroska(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(4)
            s.read(b) == 4 && b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte()
        } ?: false
    } catch (_: Exception) {
        false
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
