package com.fearmikey.thunderclap.data

import android.content.Context
import androidx.core.content.edit
import com.fearmikey.thunderclap.core.DetectionConfig
import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.DrillPresets
import com.fearmikey.thunderclap.core.FireMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Settings in SharedPreferences ("settings"), exposed as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun update(f: (AppSettings) -> AppSettings) {
        val next = f(_state.value)
        if (next == _state.value) return
        _state.value = next
        save(next)
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        fun det(prefix: String, def: DetectionConfig) = runCatching {
            DetectionConfig(
                sensitivity = prefs.getInt("${prefix}_sens", def.sensitivity).coerceIn(1, 10),
                echoMs = prefs.getInt("${prefix}_echo", def.echoMs).coerceIn(0, 1_000),
                riseDb = prefs.getFloat("${prefix}_rise", def.riseDb.toFloat()).toDouble(),
                highPassHz = prefs.getFloat("${prefix}_hp", def.highPassHz.toFloat()).toDouble(),
                voiceFilter = prefs.getBoolean("${prefix}_voice_filter", def.voiceFilter),
            )
        }.getOrDefault(def)
        fun preset(key: String, def: DetectionPreset) =
            DetectionPreset.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: def
        val fireMode = FireMode.entries.firstOrNull { it.name == prefs.getString("fire_mode", null) } ?: d.fireMode
        val lastDrill = prefs.getString("last_drill", null) ?: d.lastDrillId
        return AppSettings(
            beep = BeepSettings(
                volume = prefs.getFloat("beep_volume", d.beep.volume).coerceIn(0f, 1f),
                pitchHz = BeepSettings.pitchFromStored(
                    if (prefs.contains("beep_pitch")) prefs.getInt("beep_pitch", d.beep.pitchHz) else null,
                    prefs.getBoolean("beep_pitch_default_2332", false),
                ),
                durationMs = prefs.getInt("beep_duration", d.beep.durationMs).coerceIn(50, 1_000),
            ),
            btDelayMs = prefs.getInt("bt_delay", d.btDelayMs).coerceIn(0, 1_000),
            fireMode = fireMode,
            livePreset = preset("live_preset", d.livePreset),
            liveDetection = det("live", d.liveDetection).let {
                it.copy(
                    sensitivity = DetectionConfig.liveSensitivityFromStored(
                        preset("live_preset", d.livePreset), it.sensitivity,
                        calibrated = prefs.getBoolean("live_calibrated", false),
                        savedWithNewDefaults = prefs.contains("live_voice_filter"),
                    ),
                )
            },
            dryPreset = preset("dry_preset", d.dryPreset),
            dryDetection = det("dry", d.dryDetection),
            lastDrillId = lastDrill,
            debugFileMic = prefs.getBoolean("debug_file_mic", false),
            // Installs from before per-mode drills: the last drill belongs to the last fire mode.
            lastLiveDrillId = prefs.getString("last_drill_live", null) ?: if (fireMode == FireMode.LIVE) lastDrill else d.lastLiveDrillId,
            lastDryDrillId = prefs.getString("last_drill_dry", null) ?: if (fireMode == FireMode.DRY) lastDrill else d.lastDryDrillId,
            liveSetupDone = prefs.getBoolean("setup_done_live", false),
            drySetupDone = prefs.getBoolean("setup_done_dry", false),
            quickStartMode = FireMode.entries.firstOrNull { it.name == prefs.getString("quick_start_mode", null) },
            liveCalibrated = prefs.getBoolean("live_calibrated", false),
            dryCalibrated = prefs.getBoolean("dry_calibrated", false),
            drySafetyChecklist = prefs.getBoolean("dry_safety_checklist", true),
            dryOver = DryOverConfirm.fromStored(
                prefs.getString("dry_over_mode", null),
                if (prefs.contains("dry_over_reminder")) prefs.getBoolean("dry_over_reminder", true) else null,
            ),
        )
    }

    private fun save(s: AppSettings) = prefs.edit {
        putFloat("beep_volume", s.beep.volume)
        putInt("beep_pitch", s.beep.pitchHz)
        putBoolean("beep_pitch_default_2332", true)
        putInt("beep_duration", s.beep.durationMs)
        putInt("bt_delay", s.btDelayMs)
        putString("fire_mode", s.fireMode.name)
        putString("live_preset", s.livePreset.name)
        putString("dry_preset", s.dryPreset.name)
        for ((p, c) in listOf("live" to s.liveDetection, "dry" to s.dryDetection)) {
            putInt("${p}_sens", c.sensitivity)
            putInt("${p}_echo", c.echoMs)
            putFloat("${p}_rise", c.riseDb.toFloat())
            putFloat("${p}_hp", c.highPassHz.toFloat())
            putBoolean("${p}_voice_filter", c.voiceFilter)
        }
        putString("last_drill", s.lastDrillId)
        putBoolean("debug_file_mic", s.debugFileMic)
        putString("last_drill_live", s.lastLiveDrillId)
        putString("last_drill_dry", s.lastDryDrillId)
        putBoolean("setup_done_live", s.liveSetupDone)
        putBoolean("setup_done_dry", s.drySetupDone)
        putString("quick_start_mode", s.quickStartMode?.name)
        putBoolean("live_calibrated", s.liveCalibrated)
        putBoolean("dry_calibrated", s.dryCalibrated)
        putBoolean("dry_safety_checklist", s.drySafetyChecklist)
        putString("dry_over_mode", s.dryOver.name)
    }
}

/** Writes through a temp file and a rename, so a crash mid-write never leaves half a JSON file. */
internal fun File.writeAtomically(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        writeText(text)
        tmp.delete()
    }
}

/** files/drills.json, seeded with [DrillPresets] on first run. */
class DrillStore(context: Context) {
    private val file = File(context.filesDir, "drills.json")
    private val _drills = MutableStateFlow(load())
    val drills: StateFlow<List<Drill>> = _drills.asStateFlow()

    private fun load(): List<Drill> {
        val stored = runCatching { if (file.exists()) DrillCodec.decodeAll(file.readText()) else null }.getOrNull()
        return if (stored.isNullOrEmpty()) DrillPresets.all else stored
    }

    fun get(id: String): Drill? = _drills.value.firstOrNull { it.id == id }

    /** Replaces the drill with the same id, or appends a new one. */
    fun save(d: Drill) {
        val list = _drills.value.toMutableList()
        val i = list.indexOfFirst { it.id == d.id }
        if (i >= 0) list[i] = d else list += d
        persist(list)
    }

    fun delete(id: String) = persist(_drills.value.filterNot { it.id == id }.ifEmpty { DrillPresets.all })

    private fun persist(list: List<Drill>) {
        _drills.value = list
        file.writeAtomically(DrillCodec.encodeAll(list))
    }
}

/** files/sessions/<id>.json, newest first in [sessions]. */
class SessionStore(context: Context) {
    private val dir = File(context.filesDir, "sessions")
    private val _sessions = MutableStateFlow(load())
    val sessions: StateFlow<List<Session>> = _sessions.asStateFlow()

    private fun load(): List<Session> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { runCatching { SessionCodec.decode(it.readText()) }.getOrNull() }
            .sortedByDescending { it.startedAtEpochMs }

    fun get(id: String): Session? = _sessions.value.firstOrNull { it.id == id }

    fun save(s: Session) {
        File(dir, "${s.id}.json").writeAtomically(SessionCodec.encode(s))
        _sessions.value = (_sessions.value.filterNot { it.id == s.id } + s).sortedByDescending { it.startedAtEpochMs }
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        _sessions.value = _sessions.value.filterNot { it.id == id }
    }
}
