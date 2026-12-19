package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.ShotString

/** Start/par beep sound. */
data class BeepSettings(
    val volume: Float = 0.85f,
    val pitchHz: Int = 2_800,
    val durationMs: Int = 300,
)

/**
 * Everything kept in SharedPreferences. Detection has one preset + config per fire mode, so the
 * LIVE/DRY switch on the timer swaps between "Outdoor" and "Dry fire" without losing either.
 */
data class AppSettings(
    val beep: BeepSettings = BeepSettings(),
    /** Added to the start-beep time when the mic can't hear the beep (Bluetooth speaker latency). */
    val btDelayMs: Int = 0,
    val fireMode: FireMode = FireMode.LIVE,
    val livePreset: DetectionPreset = DetectionPreset.OUTDOOR,
    val liveDetection: DetectionConfig = DetectionConfig.preset(DetectionPreset.OUTDOOR),
    val dryPreset: DetectionPreset = DetectionPreset.DRY_FIRE,
    val dryDetection: DetectionConfig = DetectionConfig.preset(DetectionPreset.DRY_FIRE),
    val lastDrillId: String = DrillPresets.billDrill.id,
    /** Debug builds only: stream files/mic.pcm instead of the microphone. */
    val debugFileMic: Boolean = false,
) {
    fun preset(mode: FireMode = fireMode) = if (mode == FireMode.LIVE) livePreset else dryPreset
    fun detection(mode: FireMode = fireMode) = if (mode == FireMode.LIVE) liveDetection else dryDetection

    fun withDetection(preset: DetectionPreset, config: DetectionConfig, mode: FireMode = fireMode) =
        if (mode == FireMode.LIVE) copy(livePreset = preset, liveDetection = config)
        else copy(dryPreset = preset, dryDetection = config)
}

/** One timed string as stored in history. Shot times are ms after the start beep. */
data class StringRecord(
    val atEpochMs: Long,
    val shotsMs: List<Long>,
    val parTimesMs: List<Long> = emptyList(),
    /** Random/fixed delay before the start beep. */
    val delayMs: Long = 0,
    /** How the beep was placed: "mic" (heard in the stream), "timestamp" (fallback), "" (unknown). */
    val beepSource: String = "",
) {
    val string: ShotString get() = ShotString(shotsMs.sorted(), parTimesMs)
}

/** A run of strings of one drill, from the first Start until Reset/End or a drill change. */
data class Session(
    val id: String,
    val drillId: String,
    val drillName: String,
    val startedAtEpochMs: Long,
    val fireMode: FireMode,
    val preset: DetectionPreset,
    val strings: List<StringRecord> = emptyList(),
) {
    /** Totals of strings that have at least one shot. */
    private val totals: List<Long> get() = strings.mapNotNull { it.string.totalMs }
    val bestTotalMs: Long? get() = totals.minOrNull()
    val avgTotalMs: Long? get() = totals.takeIf { it.isNotEmpty() }?.let { Math.round(it.average()) }
}
