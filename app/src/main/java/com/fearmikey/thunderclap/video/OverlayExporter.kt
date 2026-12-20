@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Effect
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.common.util.Clock
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Draws the HUD on every exported frame, timed from the frame's presentation time. */
class HudCanvasOverlay(
    labels: HudLabels,
    private val string: ShotString,
    private val beepMs: Long,
    private val style: OverlayStyle,
    private val score: Scorecard? = null,
) : CanvasOverlay(/* useInputFrameSize = */ true) {
    private val renderer = HudRenderer(labels)

    override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        renderer.draw(canvas, canvas.width, canvas.height, string, presentationTimeUs / 1000 - beepMs, style, score = score)
    }
}

/**
 * Exports the picked video with the HUD burned in (Media3 Transformer + OverlayEffect), then copies
 * it into MediaStore `Movies/Thunderclap` (IS_PENDING 1 -> 0; the row is deleted on failure or
 * cancel). The original is never touched. Must be used from the main thread.
 */
class OverlayExporter(private val context: Context) {
    sealed interface Result {
        data class Saved(val uri: Uri) : Result
        data class Failed(val message: String) : Result
        data object Cancelled : Result
    }

    private var transformer: Transformer? = null
    private var tempFile: File? = null
    private var startedAt = 0L
    private val progressHolder = ProgressHolder()

    val running: Boolean get() = transformer != null

    /** Starts the export; [onRendered] runs on the main thread when Transformer finishes. */
    fun start(
        source: Uri,
        string: ShotString,
        beepMs: Long,
        style: OverlayStyle,
        score: Scorecard,
        hasAudio: Boolean,
        transcodeAudio: Boolean,
        onRendered: (file: File?, error: String?) -> Unit,
    ) {
        check(transformer == null)
        startedAt = SystemClock.elapsedRealtime()
        run(source, string, beepMs, style, score, hasAudio, transcodeAudio, onRendered, retriesLeft = 2)
    }

    private fun run(
        source: Uri,
        string: ShotString,
        beepMs: Long,
        style: OverlayStyle,
        score: Scorecard,
        hasAudio: Boolean,
        transcodeAudio: Boolean,
        onRendered: (file: File?, error: String?) -> Unit,
        retriesLeft: Int,
    ) {
        val out = File(context.cacheDir, "export-${SystemClock.elapsedRealtime()}.mp4")
        tempFile = out
        val overlay = HudCanvasOverlay(HudLabels.from(context), string, beepMs, style, score)
        val item = EditedMediaItem.Builder(MediaItem.fromUri(source))
            .setRemoveAudio(!style.keepAudio || !hasAudio)
            .setEffects(Effects(ImmutableList.of(), ImmutableList.of<Effect>(OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)))))
            .build()
        val decoders = DefaultDecoderFactory.Builder(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(CodecFallback.selector)
            .build()
        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .apply {
                // WebM audio (Opus/Vorbis) is re-encoded to AAC: Opus passthrough from WebM wrote a
                // wrong pre-skip (14337 samples) into the MP4, so the audio played 0.3 s ahead of the
                // picture and the HUD. Everything from MP4 passes through: re-encoding Opus from MP4
                // dropped 0.29 s instead, while its passthrough stays in sync (Media3 1.11.1).
                if (transcodeAudio) setAudioMimeType(MimeTypes.AUDIO_AAC)
            }
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoders, Clock.DEFAULT, null))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    onRendered(out, null)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    out.delete()
                    // A decoder that fails mid-stream: skip it and start over with the next one.
                    val bad = exportException.codecInfo?.takeIf { it.isDecoder }?.name
                    if (bad != null && retriesLeft > 0 && CodecFallback.markFailed(bad)) {
                        run(source, string, beepMs, style, score, hasAudio, transcodeAudio, onRendered, retriesLeft - 1)
                    } else {
                        onRendered(null, exportException.errorCodeName)
                    }
                }
            })
            .build()
        transformer = t
        t.start(item, out.absolutePath)
    }

    /** Percent done (0..100) or null when unknown. */
    fun progress(): Int? {
        val t = transformer ?: return null
        return if (t.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) progressHolder.progress else null
    }

    fun elapsedMs(): Long = SystemClock.elapsedRealtime() - startedAt

    fun cancel() {
        transformer?.cancel()
        transformer = null
        tempFile?.delete()
        tempFile = null
    }

    /** Copies the rendered file into Movies/Thunderclap and deletes the temp file. */
    suspend fun saveToMovies(file: File, displayName: String): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MimeTypes.VIDEO_MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        var uri: Uri? = null
        try {
            uri = resolver.insert(collection, values) ?: return@withContext Result.Failed("MediaStore insert failed")
            resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            Result.Saved(uri)
        } catch (e: Exception) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            Result.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            file.delete()
            tempFile = null
        }
    }

    companion object {
        const val FOLDER = "Thunderclap"
    }
}
