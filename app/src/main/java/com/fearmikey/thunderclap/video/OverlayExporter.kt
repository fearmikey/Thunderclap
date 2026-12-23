@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.container.Mp4TimestampData
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.fearmikey.thunderclap.core.ClipRange
import com.fearmikey.thunderclap.core.HitFactorTimeline
import com.fearmikey.thunderclap.core.HudFrameKey
import com.fearmikey.thunderclap.core.Mp4AudioEdit
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import com.fearmikey.thunderclap.core.VideoExportMarker
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Draws the HUD on every exported frame, timed from the frame's presentation time. The bitmap is
 * redrawn (and uploaded to the GPU again) only when the HUD changes ([HudFrameKey]): before the
 * beep and after the last shot it is static, which saves most of the per-frame work on long clips.
 */
class HudCanvasOverlay(
    labels: HudLabels,
    private val string: ShotString,
    private val beepMs: Long,
    private val style: OverlayStyle,
    private val score: Scorecard? = null,
    /** Media time of the export's first frame: a trimmed export's frames are timed from 0 again. */
    private val clipStartMs: Long = 0,
    /** Non-null draws the hit factor gauge. */
    private val gauge: HitFactorTimeline? = null,
) : BitmapOverlay() {
    private val renderer = HudRenderer(labels)
    private var size: Size? = null
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var lastKey = Long.MIN_VALUE
    private var lastGaugeKey = Long.MIN_VALUE

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        size = videoSize
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val sz = checkNotNull(size)
        var b = bitmap
        if (b == null || b.width != sz.width || b.height != sz.height) {
            b?.recycle()
            b = createBitmap(sz.width, sz.height)
            bitmap = b
            canvas = Canvas(b)
            lastKey = Long.MIN_VALUE
        }
        val tMs = presentationTimeUs / 1000 + clipStartMs - beepMs
        val key = HudFrameKey.of(string, tMs, score?.officialTimeMs)
        // The gauge only adds a redraw while its needle moves (it holds still after the last shot).
        val gaugeKey = gauge?.let { HudFrameKey.gauge(it, tMs) } ?: 0L
        if (key != lastKey || gaugeKey != lastGaugeKey) {
            lastKey = key
            lastGaugeKey = gaugeKey
            val c = checkNotNull(canvas)
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            renderer.draw(c, sz.width, sz.height, string, tMs, style, score = score, gauge = gauge)
        }
        return b
    }

    override fun release() {
        super.release()
        bitmap?.recycle()
        bitmap = null
        canvas = null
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
    /** Source of a trimmed passthrough export whose audio edit [saveToMovies] restores first. */
    private var primingSource: Uri? = null
    private var startedAt = 0L
    private val progressHolder = ProgressHolder()

    val running: Boolean get() = transformer != null

    /** Everything one export needs. [outputShortSide] null = keep the source size. */
    data class Job(
        val source: Uri,
        val string: ShotString,
        val beepMs: Long,
        val style: OverlayStyle,
        val score: Scorecard,
        val hasAudio: Boolean,
        val transcodeAudio: Boolean,
        val outputShortSide: Int?,
        /** Export only this part of the clip ("Trim to the run"); null = the whole clip. */
        val clip: ClipRange? = null,
        /** Burn in the hit factor gauge (null = off). */
        val gauge: HitFactorTimeline? = null,
    )

    /** Starts the export; [onRendered] runs on the main thread when Transformer finishes. */
    fun start(job: Job, onRendered: (file: File?, error: String?) -> Unit) {
        check(transformer == null)
        startedAt = SystemClock.elapsedRealtime()
        run(job, onRendered, retriesLeft = 2)
    }

    private fun run(job: Job, onRendered: (file: File?, error: String?) -> Unit, retriesLeft: Int) {
        val out = File(context.cacheDir, "export-${SystemClock.elapsedRealtime()}.mp4")
        tempFile = out
        val overlay = HudCanvasOverlay(HudLabels.from(context), job.string, job.beepMs, job.style, job.score, job.clip?.startMs ?: 0, job.gauge)
        // Scale first, so the overlay bitmap and every GPU texture after it are output-sized: a
        // 1080p or 4K source exported at 720p needs a fraction of the memory (the 1080p export ran
        // the emulator out of memory with full-size textures).
        val video = buildList<Effect> {
            job.outputShortSide?.let { add(Presentation.createForShortSide(it)) }
            add(OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)))
        }
        val media = MediaItem.Builder().setUri(job.source).apply {
            job.clip?.let { c ->
                setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build(),
                )
            }
        }.build()
        // MP4 audio of a trimmed clip still passes through (re-encoding it was 58 ms late, worse than
        // passthrough); see restorePriming for the one edit it loses.
        val item = EditedMediaItem.Builder(media)
            .setRemoveAudio(!job.style.keepAudio || !job.hasAudio)
            .setEffects(Effects(ImmutableList.of(), ImmutableList.copyOf(video)))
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
                if (job.transcodeAudio) setAudioMimeType(MimeTypes.AUDIO_AAC)
            }
            // The export is a new video made now: the source's capture date would file it weeks back
            // in the gallery, next to the original.
            .setMuxerFactory(InAppMp4Muxer.Factory(::stampNow))
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoders, Clock.DEFAULT, null))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    primingSource = job.source.takeIf { job.clip != null && job.hasAudio && job.style.keepAudio && !job.transcodeAudio }
                    onRendered(out, null)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    out.delete()
                    // A decoder that fails mid-stream: skip it and start over with the next one.
                    val bad = exportException.codecInfo?.takeIf { it.isDecoder }?.name
                    if (bad != null && retriesLeft > 0 && CodecFallback.markFailed(bad)) {
                        run(job, onRendered, retriesLeft - 1)
                    } else {
                        onRendered(null, exportException.errorCodeName)
                    }
                }
            })
            .build()
        transformer = t
        t.start(item, out.absolutePath)
    }

    /**
     * A trimmed export passes the audio through but drops the source's encoder-delay edit (iPhone-style
     * AAC: 2112 samples), which put the sound 41 ms behind the picture; copy it back ([Mp4AudioEdit]).
     * A whole-clip export keeps it, and Pixel clips have none, so this changes nothing there.
     */
    private fun restorePriming(source: Uri, file: File) {
        runCatching {
            val src = context.contentResolver.openInputStream(source)?.buffered()?.use(Mp4AudioEdit::readMoov)
                ?.let(Mp4AudioEdit::find) ?: return
            val (pos, moov) = file.inputStream().buffered().use(Mp4AudioEdit::locateMoov) ?: return
            val field = Mp4AudioEdit.find(moov) ?: return
            val value = Mp4AudioEdit.fixFor(src, field) ?: return
            RandomAccessFile(file, "rw").use { f ->
                f.seek(pos + field.offset)
                if (field.wide) f.writeLong(value) else f.writeInt(value.toInt())
            }
            Log.i("TcVideo", "restored audio edit media time $value (source ${src.value}/${src.timescale})")
        }.onFailure { Log.w("TcVideo", "audio edit not restored: $it") }
    }

    private fun stampNow(entries: MutableSet<Metadata.Entry>) {
        entries.removeAll { it is Mp4TimestampData }
        val now = Mp4TimestampData.unixTimeToMp4TimeSeconds(System.currentTimeMillis())
        entries.add(Mp4TimestampData(now, now))
        // Marks the file as an export, so picking it again can be caught (the picker hides names).
        entries.add(MdtaMetadataEntry(VideoExportMarker.KEY, "1".toByteArray(), MdtaMetadataEntry.TYPE_INDICATOR_STRING))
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
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MimeTypes.VIDEO_MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER)
            put(MediaStore.Video.Media.DATE_TAKEN, now)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        var uri: Uri? = null
        primingSource?.let { restorePriming(it, file) }
        primingSource = null
        try {
            uri = resolver.insert(collection, values) ?: return@withContext Result.Failed("MediaStore insert failed")
            resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os) } }
            resolver.update(
                uri,
                ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                    put(MediaStore.Video.Media.DATE_TAKEN, now)
                },
                null, null,
            )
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
        const val NAME_PREFIX = "Thunderclap_"

        /** Exports are named "Thunderclap_<date>.mp4" (see the ViewModel's export name). */
        fun isExportName(name: String): Boolean = name.startsWith(NAME_PREFIX) && name.endsWith(".mp4", ignoreCase = true)
    }
}
