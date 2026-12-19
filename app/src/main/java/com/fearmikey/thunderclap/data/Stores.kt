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
            )
        }.getOrDefault(def)
        fun preset(key: String, def: DetectionPreset) =
            DetectionPreset.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: def
        return AppSettings(
            beep = BeepSettings(
                volume = prefs.getFloat("beep_volume", d.beep.volume).coerceIn(0f, 1f),
                pitchHz = prefs.getInt("beep_pitch", d.beep.pitchHz).coerceIn(800, 4_000),
                durationMs = prefs.getInt("beep_duration", d.beep.durationMs).coerceIn(50, 1_000),
            ),
            btDelayMs = prefs.getInt("bt_delay", d.btDelayMs).coerceIn(0, 1_000),
            fireMode = FireMode.entries.firstOrNull { it.name == prefs.getString("fire_mode", null) } ?: d.fireMode,
            livePreset = preset("live_preset", d.livePreset),
            liveDetection = det("live", d.liveDetection),
            dryPreset = preset("dry_preset", d.dryPreset),
            dryDetection = det("dry", d.dryDetection),
            lastDrillId = prefs.getString("last_drill", null) ?: d.lastDrillId,
            debugFileMic = prefs.getBoolean("debug_file_mic", false),
        )
    }

    private fun save(s: AppSettings) = prefs.edit {
        putFloat("beep_volume", s.beep.volume)
        putInt("beep_pitch", s.beep.pitchHz)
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
        }
        putString("last_drill", s.lastDrillId)
        putBoolean("debug_file_mic", s.debugFileMic)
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
