package com.fearmikey.thunderclap.video

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.fearmikey.thunderclap.core.PcmMix
import com.fearmikey.thunderclap.core.VideoAudio
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** The picked video has no audio track (or none MediaCodec can decode). */
class NoAudioTrackException : Exception("no audio track")

/**
 * Decodes a video's first audio track to mono float at its native sample rate
 * (MediaExtractor + MediaCodec, synchronous mode). Call off the main thread; cancellable.
 */
object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    suspend fun decode(context: Context, uri: Uri, onProgress: (Float) -> Unit): VideoAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw NoAudioTrackException()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT

            codec = try {
                MediaCodec.createDecoderByType(mime).apply { configure(format, null, null, 0); start() }
            } catch (e: Exception) {
                throw NoAudioTrackException().initCause(e)
            }

            var out = FloatArray(((durationUs / 1_000_000.0 + 1) * sampleRate).toInt().coerceIn(sampleRate, 64 * 1024 * 1024))
            var count = 0
            var firstInputUs = Long.MIN_VALUE
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if (firstInputUs == Long.MIN_VALUE) firstInputUs = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            if (durationUs > 0) onProgress((extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(outIdx)!!
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val isFloat = encoding == AudioFormat.ENCODING_PCM_FLOAT
                            val frames = PcmMix.framesIn(info.size, channels, if (isFloat) 4 else 2)
                            if (count + frames > out.size) out = out.copyOf(maxOf(out.size * 3 / 2, count + frames))
                            count += if (isFloat) PcmMix.monoFloat(buf, channels, out, count)
                            else PcmMix.mono16(buf, channels, out, count)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            onProgress(1f)
            if (count == 0) throw NoAudioTrackException()
            // Sample 0 is the first input frame's media time. AAC tracks whose edit list starts
            // negative (encoder priming, e.g. -2112 samples) decode with the priming already dropped,
            // so they start at 0; the first output buffer's timestamp is not reliable there (Codec2
            // reported +20 ms on such a clip, which shifted every marker by 20 ms against the video).
            val startUs = if (firstInputUs == Long.MIN_VALUE) 0L else firstInputUs.coerceAtLeast(0)
            return VideoAudio(out.copyOf(count), sampleRate, startUs / 1000)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}
