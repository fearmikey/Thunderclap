package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.ShotString
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * End-of-dry-session confirmation: [SAY] reminds you to say "dry fire is over" out loud, [TAP] makes
 * you confirm it with a deliberate button press instead, [OFF] shows nothing.
 */
enum class DryOverConfirm {
    SAY, TAP, OFF;

    companion object {
        /** Stored name, or the pre-1 boolean "dry_over_reminder" setting (false = OFF). */
        fun fromStored(name: String?, legacyReminder: Boolean?): DryOverConfirm =
            entries.firstOrNull { it.name == name } ?: if (legacyReminder == false) OFF else SAY
    }
}

/** Start/par beep sound. */
data class BeepSettings(
    val volume: Float = 0.85f,
    val pitchHz: Int = DEFAULT_PITCH_HZ,
    val durationMs: Int = 300,
) {
    companion object {
        const val DEFAULT_PITCH_HZ = 2_332
        private const val OLD_DEFAULT_PITCH_HZ = 2_800

        /**
         * Stored pitch. Every save writes the pitch, so a stored 2,800 Hz from before the default
         * changed ([savedWithNewDefault] = false) is the old default, not a choice: it moves along.
         */
        fun pitchFromStored(stored: Int?, savedWithNewDefault: Boolean): Int = when {
            stored == null || (stored == OLD_DEFAULT_PITCH_HZ && !savedWithNewDefault) -> DEFAULT_PITCH_HZ
            else -> stored.coerceIn(800, 4_000)
        }

        /** Slider value: 50 Hz steps, plus a stop at the default so it can be picked again. */
        fun snapPitch(hz: Double): Int =
            if (abs(hz - DEFAULT_PITCH_HZ) <= 25) DEFAULT_PITCH_HZ else (hz / 50).roundToInt() * 50
    }
}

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
    /** Last drill per fire mode, so picking Live or Dry on the home screen brings its own drill back. */
    val lastLiveDrillId: String = DrillPresets.billDrill.id,
    val lastDryDrillId: String = DrillPresets.drawFirstShot.id,
    /** The guided setup was completed once for this mode: the mode card and Quick start go straight to GO. */
    val liveSetupDone: Boolean = false,
    val drySetupDone: Boolean = false,
    /** Mode of the last string started from GO (the home screen's Quick start card). */
    val quickStartMode: FireMode? = null,
    /** Sensitivity came from the 3-shot calibration (live) or the test click (dry). */
    val liveCalibrated: Boolean = false,
    val dryCalibrated: Boolean = false,
    /** Ask the three safety checks at the start of every dry-fire session. */
    val drySafetyChecklist: Boolean = true,
    /** How the end of a dry session is confirmed (say it out loud, tap to confirm, or nothing). */
    val dryOver: DryOverConfirm = DryOverConfirm.SAY,
) {
    fun preset(mode: FireMode = fireMode) = if (mode == FireMode.LIVE) livePreset else dryPreset
    fun detection(mode: FireMode = fireMode) = if (mode == FireMode.LIVE) liveDetection else dryDetection

    fun withDetection(preset: DetectionPreset, config: DetectionConfig, mode: FireMode = fireMode, calibrated: Boolean = false) =
        if (mode == FireMode.LIVE) copy(livePreset = preset, liveDetection = config, liveCalibrated = calibrated)
        else copy(dryPreset = preset, dryDetection = config, dryCalibrated = calibrated)

    fun calibrated(mode: FireMode = fireMode) = if (mode == FireMode.LIVE) liveCalibrated else dryCalibrated
    fun setupDone(mode: FireMode) = if (mode == FireMode.LIVE) liveSetupDone else drySetupDone
    fun lastDrillFor(mode: FireMode) = if (mode == FireMode.LIVE) lastLiveDrillId else lastDryDrillId

    /** Selects [id] as the current drill and remembers it for the current fire mode. */
    fun withLastDrill(id: String) =
        if (fireMode == FireMode.LIVE) copy(lastDrillId = id, lastLiveDrillId = id) else copy(lastDrillId = id, lastDryDrillId = id)

    /** Switches to [mode] with that mode's last drill. */
    fun enterMode(mode: FireMode) = copy(fireMode = mode, lastDrillId = lastDrillFor(mode))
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

/** A run of strings of one drill, from the first Start until Reset/End, a drill change or a long break ([SessionRules]). */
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
