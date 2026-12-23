package com.fearmikey.thunderclap.audio

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat

/** A captured frame index and the monotonic time (System.nanoTime base) it was captured. */
data class FrameTime(val frame: Long, val nanos: Long)

/**
 * Mono float PCM input. The live engine counts samples from [start]; frame indices in
 * [timestamp] use the same count. Debug builds can swap in a file (see app/src/debug FileMicSource).
 */
interface MicSource {
    val sampleRate: Int

    /** Opens the input. False when it can't (no permission, mic busy). */
    fun start(): Boolean

    /** Blocks until samples are available; returns the count, or a negative value on error. */
    fun read(buf: FloatArray): Int

    /** True while the system feeds this input silence because something else has the microphone. */
    fun silenced(): Boolean

    /** Latest capture timestamp, or null when the input doesn't provide one. */
    fun timestamp(): FrameTime?

    fun stop()
}

/**
 * The real microphone: 48 kHz mono float. Uses the UNPROCESSED source when the device declares
 * support (no AGC, no noise suppression, which would flatten gunshots), else VOICE_RECOGNITION.
 */
class AudioRecordMicSource(private val context: Context) : MicSource {
    override val sampleRate = 48_000
    private var record: AudioRecord? = null
    private val ts = AudioTimestamp()

    override fun start(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val am = context.getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val source = if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val size = maxOf(min, sampleRate / 5 * 4) // >= 200 ms of float samples
        val r = try {
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()
                )
                .setBufferSizeInBytes(size)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord failed", e)
            return false
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        try { r.startRecording() } catch (e: Exception) { Log.w(TAG, "startRecording failed", e); r.release(); return false }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); return false }
        Log.i(TAG, "mic open, source=${if (unprocessed) "UNPROCESSED" else "VOICE_RECOGNITION"}")
        record = r
        return true
    }

    override fun read(buf: FloatArray): Int =
        record?.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING) ?: -1

    override fun silenced(): Boolean = record?.activeRecordingConfiguration?.isClientSilenced == true

    override fun timestamp(): FrameTime? {
        val r = record ?: return null
        return if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) FrameTime(ts.framePosition, ts.nanoTime)
        else null
    }

    override fun stop() {
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
    }

    companion object { const val TAG = "ThunderclapMic" }
}

object MicSources {
    private const val FILE_SOURCE = "com.fearmikey.thunderclap.audio.FileMicSource"

    fun isDebuggable(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /**
     * The microphone, or in debug builds with [useFile] set, the debug-only FileMicSource
     * (streams files/mic.pcm in real time; the class does not exist in release builds).
     */
    fun create(context: Context, useFile: Boolean): MicSource {
        if (useFile && isDebuggable(context)) {
            val file = runCatching {
                Class.forName(FILE_SOURCE).getConstructor(Context::class.java).newInstance(context) as MicSource
            }.getOrNull()
            if (file != null) return file
        }
        return AudioRecordMicSource(context)
    }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}
