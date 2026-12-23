package com.fearmikey.thunderclap.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoded audio of a video: mono samples plus the media time of sample 0. */
class VideoAudio(val samples: FloatArray, val sampleRate: Int, val startMs: Long = 0) {
    val durationMs: Long get() = samples.size * 1000L / sampleRate

    fun msOf(sample: Long): Long = startMs + sample * 1000 / sampleRate

    fun sampleAt(ms: Long): Long = ((ms - startMs) * sampleRate / 1000).coerceIn(0, samples.size.toLong())
}

/** Video analysis steps on decoded audio (the Android side only decodes and shows the result). */
object VideoAnalysis {
    /** Detection starts this long after a beep set by hand (its real end is unknown). */
    const val MANUAL_BEEP_HOLD_MS = 100L

    fun beepCandidates(audio: VideoAudio): List<BeepCandidate> = BeepDetector.find(audio.samples, audio.sampleRate)

    /**
     * Markers for the string that starts at [beep]: shots found by [VideoShotDetector] up to the next
     * beep candidate or the end of the clip, cut where the string ends
     * ([VideoShotDetector.stringLength]: walking to the targets, talking and taping make noise later),
     * plus quiet second shots inside it ([VideoShotDetector.withQuietSecondShots]).
     */
    fun markersFromBeep(
        audio: VideoAudio,
        beep: BeepCandidate,
        candidates: List<BeepCandidate>,
        detection: DetectionConfig,
        config: VideoDetectionConfig = VideoDetectionConfig.forPreset(presetOf(detection)),
        env: VideoShotDetector.Envelope? = null,
    ): VideoMarkers {
        val sr = audio.sampleRate
        val nextBeep = candidates.firstOrNull { it.startSample > beep.endSample }?.startSample ?: Long.MAX_VALUE
        val from = beep.endSample + config.afterBeepMs.toLong() * sr / 1000
        val e = env ?: VideoShotDetector.envelope(audio.samples, sr)
        val shots = VideoShotDetector.detect(audio.samples, sr, config, fromSample = from, toSample = nextBeep, env = e)
        val string = shots.take(VideoShotDetector.stringLength(shots, sr, config))
        val kept = VideoShotDetector.withQuietSecondShots(string, audio.samples, sr, config, e)
        return VideoMarkers(audio.msOf(beep.startSample), kept.map { audio.msOf(it.sample) })
    }

    /** The detection preset a [DetectionConfig] came from (Indoor has the longer echo hold-off). */
    fun presetOf(detection: DetectionConfig): DetectionPreset =
        if (detection.echoMs >= DetectionConfig.preset(DetectionPreset.INDOOR).echoMs) DetectionPreset.INDOOR
        else DetectionPreset.OUTDOOR

    /** Peak level of the first [BURST_MS] after an onset. */
    fun burstPeakDbfs(samples: FloatArray, onset: Long, sampleRate: Int): Double {
        val from = onset.toInt().coerceIn(0, samples.size)
        val to = minOf(samples.size, from + BURST_MS * sampleRate / 1000)
        var peak = 0f
        for (i in from until to) peak = maxOf(peak, kotlin.math.abs(samples[i]))
        return dbfs(peak.toDouble())
    }

    const val BURST_MS = 15

    /** How far a dragged shot looks for the shot it was meant for (drags are placed by eye, close). */
    const val SNAP_MS = 40L

    /** How far "Add shot" / long-press looks (the playhead or a finger is rarely within 40 ms). */
    const val ADD_SNAP_MS = 100L

    /**
     * Media time of the shot heard within [radiusMs] of [atMs] (see [VideoShotDetector.onsetNear]),
     * or [atMs] itself when nothing there sounds like a shot.
     */
    fun snapToShot(audio: VideoAudio, env: VideoShotDetector.Envelope, atMs: Long, radiusMs: Long = SNAP_MS): Long {
        val sr = audio.sampleRate
        val on = VideoShotDetector.onsetNear(audio.samples, sr, env, audio.sampleAt(atMs), radiusMs * sr / 1000)
            ?: return atMs
        return audio.msOf(on)
    }

    /** A beep placed by hand at [atMs] (the "Set beep at playhead" fallback). */
    fun manualBeep(audio: VideoAudio, atMs: Long): BeepCandidate {
        val start = audio.sampleAt(atMs)
        val end = minOf(audio.samples.size.toLong(), start + MANUAL_BEEP_HOLD_MS * audio.sampleRate / 1000)
        return BeepCandidate(start, end, 0.0, 0.0, -180.0)
    }
}

/** Media time of the first decoded audio sample. */
object AudioStart {
    /**
     * Sample 0 is the first compressed frame's media time ([firstInputUs] from the extractor),
     * clamped to 0. Tracks with encoder priming start before 0 (AAC -1024/-2112 samples, Opus
     * pre-skip -312) and decode with the priming already dropped, so their audio starts at 0. The
     * decoder's output timestamps are not reliable there: Codec2 AAC reported +20 ms on one clip and
     * Codec2 Opus echoes the input's -6.5 ms after trimming, so they are never used.
     */
    fun mediaStartMs(firstInputUs: Long?): Long = (firstInputUs ?: 0).coerceAtLeast(0) / 1000
}

/** Interleaved PCM from MediaCodec to mono float. */
object PcmMix {
    /** Appends the mono mix of [frames] interleaved frames of 16-bit little-endian PCM. */
    fun mono16(src: ByteBuffer, channels: Int, out: FloatArray, outPos: Int): Int {
        val b = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = b.remaining() / (2 * channels)
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) sum += b.short / 32768f
            out[outPos + f] = sum / channels
        }
        return frames
    }

    /** Same for 32-bit float PCM (KEY_PCM_ENCODING = ENCODING_PCM_FLOAT). */
    fun monoFloat(src: ByteBuffer, channels: Int, out: FloatArray, outPos: Int): Int {
        val b = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = b.remaining() / (4 * channels)
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) sum += b.float
            out[outPos + f] = sum / channels
        }
        return frames
    }

    fun framesIn(bytes: Int, channels: Int, bytesPerSample: Int): Int = bytes / (channels * bytesPerSample)
}
