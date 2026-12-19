@file:OptIn(UnstableApi::class)

package com.fearmikey.thunderclap.video

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.concurrent.ConcurrentHashMap

/**
 * Decoders that failed at runtime on this device are skipped for the rest of the process, so the
 * player and the export retry with the next decoder (usually the software one). Decoder fallback in
 * Media3 only covers failures while the codec starts; some decoders fail on their first input
 * instead (the Android 17 emulator's goldfish H.264 decoder does).
 */
object CodecFallback {
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Records [name] as broken; returns false if it was already recorded (no point retrying). */
    fun markFailed(name: String): Boolean = failed.add(name)

    val selector = MediaCodecSelector { mimeType, secure, tunneling ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        all.filter { it.name !in failed }.ifEmpty { all }
    }

    /** Name of the decoder that caused [t], if a decoder did. */
    fun failedDecoder(t: Throwable?): String? {
        var c = t
        while (c != null) {
            if (c is MediaCodecDecoderException) return c.codecInfo?.name
            c = c.cause
        }
        return null
    }
}
