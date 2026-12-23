package com.fearmikey.thunderclap.core

/** Pure decisions for the fullscreen video player (orientation, scrub bar, auto-hiding controls). */
object VideoFullscreen {
    /** Controls hide this long after the last touch while the video plays. */
    const val HIDE_CONTROLS_MS = 3_000L

    /**
     * A clearly landscape clip (as displayed, rotation applied) asks for a landscape screen; portrait
     * and square clips keep whatever orientation the phone is in. Unknown sizes (0) never force it.
     */
    fun wantsLandscape(width: Int, height: Int): Boolean = width > 0 && height > 0 && width * 100 > height * 105

    /** Whether the small player's controls go under the video: a clip wider than tall leaves no free room beside it. */
    fun controlsBelow(aspect: Float): Boolean = aspect > 1f

    /** Position for a scrub bar fraction, clamped to the clip. */
    fun scrubMs(fraction: Float, durationMs: Long): Long =
        if (durationMs <= 0) 0 else (fraction.coerceIn(0f, 1f).toDouble() * durationMs).toLong()

    /** Scrub bar fraction for a position (0 when the duration is unknown). */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0) 0f else (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)

    /** Tick marks on the scrub bar: the beep first (if set), then every shot, as fractions of the clip. */
    fun ticks(markers: VideoMarkers, durationMs: Long): List<Float> {
        if (durationMs <= 0) return emptyList()
        val beep = markers.beepMs ?: return emptyList()
        return (listOf(beep) + markers.shotsMs).map { fraction(it, durationMs) }
    }

    /** Whether the controls should hide now: playing, not scrubbing, and untouched for [HIDE_CONTROLS_MS]. */
    fun shouldHide(playing: Boolean, scrubbing: Boolean, sinceTouchMs: Long): Boolean =
        playing && !scrubbing && sinceTouchMs >= HIDE_CONTROLS_MS
}
