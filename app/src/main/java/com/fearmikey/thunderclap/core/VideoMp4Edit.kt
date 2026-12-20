package com.fearmikey.thunderclap.core

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * The audio edit list of an MP4 (`moov/trak[soun]/edts/elst`). Phones that write AAC with an
 * encoder-delay edit (media time 2112 samples on iPhone-style clips) lose it when Media3 1.11.1 passes
 * the audio of a TRIMMED clip through: the export then plays 41 ms behind the picture. A whole-clip
 * export keeps it. The fix copies the source's media time into the export's audio edit ([patch]).
 */
object Mp4AudioEdit {
    private const val MAX_MOOV = 16L shl 20

    /**
     * Where the media time of the audio track's last edit sits inside a `moov` body, its width, its
     * value and the track's timescale (media times are in track units).
     */
    data class Field(val offset: Int, val wide: Boolean, val value: Long, val timescale: Long)

    /** The audio track's (last) edit media time in a `moov` body, or null (no audio, no edit list). */
    fun find(moov: ByteArray): Field? {
        val b = ByteBuffer.wrap(moov)
        for ((type, start, end) in children(b, 0, moov.size)) {
            if (type != "trak") continue
            var sound = false
            var field: Field? = null
            var timescale = 0L
            fun walk(s: Int, e: Int) {
                for ((t, cs, ce) in children(b, s, e)) {
                    when (t) {
                        "mdia", "edts" -> walk(cs, ce)
                        "hdlr" -> if (ce - cs >= 12 && String(moov, cs + 8, 4, Charsets.US_ASCII) == "soun") sound = true
                        "mdhd" -> if (ce - cs >= 24) {
                            val at = cs + if (b.get(cs).toInt() == 1) 20 else 12
                            timescale = b.getInt(at).toLong() and 0xFFFFFFFFL
                        }
                        "elst" -> field = elst(b, cs, ce)
                    }
                }
            }
            walk(start, end)
            if (sound) return field?.copy(timescale = timescale)
        }
        return null
    }

    private fun elst(b: ByteBuffer, s: Int, e: Int): Field? {
        if (e - s < 8) return null
        val wide = b.get(s).toInt() == 1
        val n = b.getInt(s + 4)
        val entry = if (wide) 20 else 12
        if (n <= 0 || s + 8 + n * entry > e) return null
        val last = s + 8 + (n - 1) * entry
        val off = last + if (wide) 8 else 4
        val value = if (wide) b.getLong(off) else b.getInt(off).toLong()
        return Field(off, wide, value, 0)
    }

    private data class Box(val type: String, val start: Int, val end: Int)

    private fun children(b: ByteBuffer, from: Int, to: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = from
        while (p + 8 <= to) {
            var size = b.getInt(p).toLong() and 0xFFFFFFFFL
            val type = String(ByteArray(4) { b.get(p + 4 + it) }, Charsets.US_ASCII)
            var header = 8
            if (size == 1L && p + 16 <= to) { size = b.getLong(p + 8); header = 16 }
            if (size == 0L) size = (to - p).toLong()
            if (size < header || p + size > to) break
            out += Box(type, p + header, (p + size).toInt())
            p += size.toInt()
        }
        return out
    }

    /** Reads the `moov` body of an MP4 stream (skipping `mdat`), or null. */
    fun readMoov(input: InputStream): ByteArray? = locateMoov(input)?.second

    /**
     * Position of the `moov` body in the file and the body itself. Never throws on a broken file.
     */
    fun locateMoov(input: InputStream): Pair<Long, ByteArray>? = try {
        val d = DataInputStream(input)
        var pos = 0L
        var result: Pair<Long, ByteArray>? = null
        while (result == null) {
            val size32 = d.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { d.readFully(it) }.toString(Charsets.US_ASCII)
            var header = 8L
            val size = when (size32) {
                1L -> { header = 16; d.readLong() }
                0L -> Long.MAX_VALUE
                else -> size32
            }
            if (size < header) break
            val body = size - header
            if (type == "moov") {
                if (body > MAX_MOOV) break
                result = (pos + header) to ByteArray(body.toInt()).also { d.readFully(it) }
                break
            }
            if (size == Long.MAX_VALUE) break
            var left = body
            while (left > 0) {
                val s = d.skip(left)
                if (s <= 0) { if (d.read() < 0) throw EOFException(); left-- } else left -= s
            }
            pos += size
        }
        result
    } catch (_: IOException) {
        null
    }

    /**
     * The value to write into a trimmed passthrough export's audio edit, or null when nothing needs
     * fixing: only when the source's audio edit skips encoder priming (media time > 0) and the
     * export's starts at 0.
     */
    fun fixFor(source: Field?, export: Field?): Long? {
        if (source == null || export == null) return null
        if (source.value <= 0 || export.value != 0L || source.timescale <= 0 || export.timescale <= 0) return null
        val v = source.value * export.timescale / source.timescale
        if (v <= 0 || (!export.wide && v > Int.MAX_VALUE)) return null
        return v
    }
}
