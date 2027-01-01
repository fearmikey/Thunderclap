package com.fearmikey.thunderclap.core

/** Preview speeds of the video player. Positions stay media time, so markers and the HUD are unaffected. */
enum class PlaybackSpeed(val factor: Float) {
    NORMAL(1f),
    HALF(0.5f),
    QUARTER(0.25f);

    /**
     * The sound slows down like a tape (lower pitch). Keeping the pitch would stretch the audio by
     * repeating short pieces of it, which can make one shot sound like several.
     */
    val pitch: Float get() = factor

    /** What a tap on the speed button switches to: 1x, 0.5x, 0.25x, then back to 1x. */
    fun next(): PlaybackSpeed = entries[(ordinal + 1) % entries.size]
}
