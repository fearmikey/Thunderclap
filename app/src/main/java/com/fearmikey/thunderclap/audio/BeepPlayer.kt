package com.fearmikey.thunderclap.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import com.fearmikey.thunderclap.core.ToneSynth
import com.fearmikey.thunderclap.data.BeepSettings

/**
 * Low-latency beep output. One streaming AudioTrack stays in the playing state for a whole timer
 * run and the pre-rendered beep is written into it on demand, so the frame index where each beep
 * starts is known and [beepStartNanos] can turn the track's timestamps into the time the beep
 * actually left the speaker (fallback when the mic can't hear it).
 */
class BeepPlayer(beep: BeepSettings) {
    val sampleRate = 48_000
    val durationMs = beep.durationMs
    private val pcm: ShortArray = ToneSynth.toPcm16(
        ToneSynth.beep(sampleRate, beep.pitchHz.toDouble(), beep.durationMs, beep.volume.toDouble())
    )
    private var track: AudioTrack? = null
    private var framesWritten = 0L
    private val ts = AudioTimestamp()

    fun open(): Boolean {
        if (track != null) return true
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(maxOf(min, (pcm.size * 2 + sampleRate / 10) * 2))
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack failed", e)
            return false
        }
        if (t.state != AudioTrack.STATE_INITIALIZED) { t.release(); return false }
        // A streaming track stays silent after play() until its start threshold is buffered, by default the
        // whole buffer. That is more than two beeps, so the start beep was queued but never heard.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) t.setStartThresholdInFrames(1)
        else t.setBufferSizeInFrames(pcm.size) // one beep fills it, which starts it
        t.play()
        track = t
        framesWritten = 0
        return true
    }

    /** Queues one beep; returns the output frame index it starts at, or -1. */
    fun play(): Long {
        val t = track ?: return -1
        val startFrame = framesWritten
        val n = t.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
        if (n > 0) framesWritten += n
        return if (n > 0) startFrame else -1
    }

    /**
     * Monotonic time the frame [startFrame] was (or will be) presented, once the track reports a
     * timestamp past it; null until then (or on devices without timestamps).
     */
    fun beepStartNanos(startFrame: Long): Long? {
        val t = track ?: return null
        if (!t.getTimestamp(ts)) return null
        if (ts.framePosition <= startFrame) return null
        return ts.nanoTime - (ts.framePosition - startFrame) * 1_000_000_000L / sampleRate
    }

    fun close() {
        track?.let { runCatching { it.pause(); it.flush() }; it.release() }
        track = null
    }

    companion object { const val TAG = "ThunderclapBeep" }
}
