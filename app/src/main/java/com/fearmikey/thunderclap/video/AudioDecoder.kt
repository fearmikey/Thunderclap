package com.fearmikey.thunderclap.video

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.fearmikey.thunderclap.core.AudioStart
import com.fearmikey.thunderclap.core.PcmMix
import com.fearmikey.thunderclap.core.VideoAudio
import com.fearmikey.thunderclap.core.VideoDecodeBudget
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** The picked video has no audio track (or none MediaCodec can decode). */
class NoAudioTrackException : Exception("no audio track")

/** The decoded audio would not fit in this app's memory; [maxMinutes] is about what would. */
class ClipTooLongException(val maxMinutes: Int) : Exception("clip too long to analyze")

/**
 * Decodes a video's first audio track to mono float at its native sample rate
 * (MediaExtractor + MediaCodec, synchronous mode). Call off the main thread; cancellable.
 * The samples may end with up to [VideoDecodeBudget.MAX_TAIL_S] seconds of zeros. A clip whose
 * audio wouldn't fit in memory throws [ClipTooLongException] instead of running out of memory.
 */
object AudioDecoder {
    private const val TIMEOUT_US = 10_000L
    /** MediaFormat.KEY_ENCODER_DELAY (public from API 30; the extractor sets it on 29 too). */
    private const val KEY_ENCODER_DELAY = "encoder-delay"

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

            // Opus in MP4 carries its pre-skip twice (dOps -> csd-1 and the edit list -> encoder-delay),
            // and Codec2 trims both: 312 samples went missing and every marker came out 6.5 ms early.
            // The Opus decoder trims the pre-skip from csd-1 on its own (as for WebM, which has no
            // encoder-delay), so drop the duplicate.
            if (mime == MediaFormat.MIMETYPE_AUDIO_OPUS) format.removeKey(KEY_ENCODER_DELAY)
            codec = try {
                MediaCodec.createDecoderByType(mime).apply { configure(format, null, null, 0); start() }
            } catch (e: Exception) {
                throw NoAudioTrackException().initCause(e)
            }

            val estimate = ((durationUs / 1_000_000.0 + 1) * sampleRate).toLong()
            val rt = Runtime.getRuntime()
            val budget = VideoDecodeBudget.budgetBytes(rt.maxMemory(), rt.totalMemory() - rt.freeMemory())
            if (!VideoDecodeBudget.fits(estimate, budget)) throw ClipTooLongException(VideoDecodeBudget.maxMinutes(sampleRate, budget))
            var out = try {
                FloatArray(estimate.coerceIn(sampleRate.toLong(), Int.MAX_VALUE.toLong() - 8).toInt())
            } catch (_: OutOfMemoryError) {
                throw ClipTooLongException(VideoDecodeBudget.maxMinutes(sampleRate, budget))
            }
            var count = 0
            var firstInputUs = Long.MIN_VALUE
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastPercent = -1
            // Feed every free input buffer and drain every ready output buffer without waiting; block
            // (briefly) only when neither side moved. One input per wait was about 1.5x slower on a
            // 3-minute clip on the emulator.
            while (!outputDone) {
                coroutineContext.ensureActive()
                var progressed = false
                while (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(0)
                    if (inIdx < 0) break
                    progressed = true
                    val buf = codec.getInputBuffer(inIdx)!!
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val t = extractor.sampleTime
                        if (firstInputUs == Long.MIN_VALUE) firstInputUs = t
                        codec.queueInputBuffer(inIdx, 0, size, t, 0)
                        if (durationUs > 0) {
                            val percent = (t * 100 / durationUs).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) { lastPercent = percent; onProgress(percent / 100f) }
                        }
                        extractor.advance()
                    }
                }
                while (!outputDone) {
                    val outIdx = codec.dequeueOutputBuffer(info, if (progressed) 0 else TIMEOUT_US)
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
                                if (count + frames > out.size) out = grow(out, count + frames, sampleRate, budget)
                                count += if (isFloat) PcmMix.monoFloat(buf, channels, out, count)
                                else PcmMix.mono16(buf, channels, out, count)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                        else -> break // nothing ready yet (INFO_TRY_AGAIN_LATER)
                    }
                    progressed = true
                }
            }
            onProgress(1f)
            if (count == 0) throw NoAudioTrackException()
            val startMs = AudioStart.mediaStartMs(firstInputUs.takeIf { it != Long.MIN_VALUE })
            // The buffer was sized from the container's duration plus a second. Keeping that short
            // zero tail (digital silence: no beep, no shot) avoids a second full-size copy, which
            // doubled the peak memory (3 min at 48 kHz: 35 MB more).
            val samples = if (out.size - count <= sampleRate * VideoDecodeBudget.MAX_TAIL_S) out else try {
                out.copyOf(count)
            } catch (_: OutOfMemoryError) {
                throw ClipTooLongException(VideoDecodeBudget.maxMinutes(sampleRate, budget))
            }
            return VideoAudio(samples, sampleRate, startMs)
        } catch (e: OutOfMemoryError) {
            throw ClipTooLongException(0).initCause(e)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** A bigger buffer when the container's duration was short (unknown or wrong); OOM = too long. */
    private fun grow(out: FloatArray, need: Int, sampleRate: Int, budget: Long): FloatArray = try {
        out.copyOf(maxOf(out.size + out.size / 2, need))
    } catch (_: OutOfMemoryError) {
        throw ClipTooLongException(VideoDecodeBudget.maxMinutes(sampleRate, budget))
    }
}
