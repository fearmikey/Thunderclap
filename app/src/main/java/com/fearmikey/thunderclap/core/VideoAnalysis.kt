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

    /** Markers for the string that starts at [beep]: shots up to the next candidate or the end. */
    fun markersFromBeep(
        audio: VideoAudio,
        beep: BeepCandidate,
        candidates: List<BeepCandidate>,
        detection: DetectionConfig,
        maxBelowLoudestDb: Double = 18.0,
    ): VideoMarkers {
        val sr = audio.sampleRate
        val nextBeep = candidates.firstOrNull { it.startSample > beep.endSample }?.startSample ?: Long.MAX_VALUE
        val onsets = ShotDetector.detectAll(audio.samples, sr, detection, fromSample = beep.endSample)
            .filter { it.sample < nextBeep }
        // Judge loudness on the burst, not on the onset's first millisecond: lossy audio (AAC in
        // phone videos) smears the attack, so a full-power shot can start as quietly as a distant one.
        val loudness = onsets.map { burstPeakDbfs(audio.samples, it.sample, sr) }
        val loudest = loudness.maxOrNull()
        val kept = onsets.filterIndexed { i, _ -> loudest == null || loudness[i] >= loudest - maxBelowLoudestDb }
        return VideoMarkers(audio.msOf(beep.startSample), kept.map { audio.msOf(it.sample) })
    }

    /** Peak level of the first [BURST_MS] after an onset. */
    fun burstPeakDbfs(samples: FloatArray, onset: Long, sampleRate: Int): Double {
        val from = onset.toInt().coerceIn(0, samples.size)
        val to = minOf(samples.size, from + BURST_MS * sampleRate / 1000)
        var peak = 0f
        for (i in from until to) peak = maxOf(peak, kotlin.math.abs(samples[i]))
        return dbfs(peak.toDouble())
    }

    const val BURST_MS = 15

    /** A beep placed by hand at [atMs] (the "Set beep at playhead" fallback). */
    fun manualBeep(audio: VideoAudio, atMs: Long): BeepCandidate {
        val start = audio.sampleAt(atMs)
        val end = minOf(audio.samples.size.toLong(), start + MANUAL_BEEP_HOLD_MS * audio.sampleRate / 1000)
        return BeepCandidate(start, end, 0.0, 0.0, -180.0)
    }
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
