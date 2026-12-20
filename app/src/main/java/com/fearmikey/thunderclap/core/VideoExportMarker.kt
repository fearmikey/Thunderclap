package com.fearmikey.thunderclap.core

import java.io.InputStream

/**
 * Tells a Thunderclap export apart from a camera clip. The photo picker hides file names ("34.mp4"),
 * so exports carry a metadata key ([KEY], an MP4 `mdta` entry the export writes) and the picked
 * file's `moov` box is searched for it. Picking an export by mistake would burn a second HUD on top.
 */
object VideoExportMarker {
    const val KEY = "com.fearmikey.thunderclap.export"

    /** True when the MP4 in [input] has a `moov` box containing [KEY]. Never throws on a broken file. */
    fun isExport(input: InputStream): Boolean =
        Mp4AudioEdit.readMoov(input)?.let { contains(it, KEY.toByteArray(Charsets.US_ASCII)) } ?: false

    internal fun contains(hay: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty()) return true
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }
}
