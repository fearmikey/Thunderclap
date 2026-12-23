package com.fearmikey.thunderclap.audio

import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug builds only: a [MicSource] that streams `files/mic.pcm` in real time, for emulators
 * (they have no microphone audio). Format: raw 48 kHz mono float32 little-endian, no header.
 * Playback restarts from the beginning on every [start] (= every timer run); after the end of the
 * file it delivers silence. Enable it with
 * `adb shell am start -n com.fearmikey.thunderclap/.MainActivity --ez debug_file_mic true`
 * (`false` switches back to the microphone). Generator: `scripts/make-test-pcm.py`.
 * An optional `files/mic.fail` with a time in ms makes the input fail there, like a microphone that dies.
 */
class FileMicSource(context: Context) : MicSource {
    override val sampleRate = 48_000
    private val file = File(context.filesDir, "mic.pcm")
    private var raf: RandomAccessFile? = null
    private var pos = 0L
    private var startNanos = 0L
    private var bytes = ByteArray(0)
    private var failAtMs: Long? = null

    override fun start(): Boolean {
        if (!file.exists()) {
            Log.w(TAG, "no ${file.path}")
            return false
        }
        raf = RandomAccessFile(file, "r")
        pos = 0
        failAtMs = runCatching { File(file.parentFile, "mic.fail").readText().trim().toLong() }.getOrNull()
        startNanos = System.nanoTime()
        Log.i(TAG, "streaming ${file.path} (${file.length() / 4} samples)")
        return true
    }

    override fun read(buf: FloatArray): Int {
        val r = raf ?: return -1
        failAtMs?.let { if (pos * 1_000 / sampleRate >= it) return -1 }
        // Pace like a real input: block until this chunk "has been captured".
        val due = startNanos + (pos + buf.size) * 1_000_000_000L / sampleRate
        val wait = due - System.nanoTime()
        if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
        if (bytes.size != buf.size * 4) bytes = ByteArray(buf.size * 4)
        val n = r.read(bytes).coerceAtLeast(0) / 4
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in buf.indices) buf[i] = if (i < n) bb.getFloat(i * 4) else 0f
        pos += buf.size
        return buf.size
    }

    override fun silenced() = false

    override fun timestamp(): FrameTime = FrameTime(pos, startNanos + pos * 1_000_000_000L / sampleRate)

    override fun stop() {
        runCatching { raf?.close() }
        raf = null
    }

    companion object { const val TAG = "ThunderclapFileMic" }
}
