package com.fearmikey.thunderclap.data

import com.fearmikey.thunderclap.core.DetectionPreset
import com.fearmikey.thunderclap.core.Drill
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.StartMode
import com.fearmikey.thunderclap.core.TimeFormat
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun JSONArray.longs(): List<Long> = List(length()) { getLong(it) }
private fun List<Long>.json(): JSONArray = JSONArray().also { a -> forEach { a.put(it) } }

private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: fallback

/** drills.json: `{"version":1,"drills":[...]}`. Unknown fields are ignored, missing ones default. */
object DrillCodec {
    fun toJson(d: Drill): JSONObject = JSONObject()
        .put("id", d.id).put("name", d.name)
        .put("fireMode", d.fireMode.name).put("startMode", d.startMode.name)
        .put("fixedDelayMs", d.fixedDelayMs).put("randomMinMs", d.randomMinMs).put("randomMaxMs", d.randomMaxMs)
        .put("parTimesMs", d.parTimesMs.json()).put("expectedShots", d.expectedShots)
        .put("autoRepeat", d.autoRepeat).put("restMs", d.restMs)
        .put("hitFactor", d.hitFactor).put("clickDetection", d.clickDetection)

    fun fromJson(o: JSONObject): Drill {
        val def = Drill(o.getString("id"), o.optString("name"))
        val min = o.optLong("randomMinMs", def.randomMinMs).coerceAtLeast(0)
        val max = o.optLong("randomMaxMs", def.randomMaxMs).coerceAtLeast(min)
        val pars = (o.optJSONArray("parTimesMs")?.longs() ?: emptyList()).filter { it > 0 }.distinct().sorted()
        return def.copy(
            fireMode = enumOr(o.optString("fireMode"), def.fireMode),
            startMode = enumOr(o.optString("startMode"), def.startMode),
            fixedDelayMs = o.optLong("fixedDelayMs", def.fixedDelayMs),
            randomMinMs = min, randomMaxMs = max,
            parTimesMs = pars,
            expectedShots = o.optInt("expectedShots", 0).coerceAtLeast(0),
            autoRepeat = o.optBoolean("autoRepeat", false),
            restMs = o.optLong("restMs", def.restMs),
            hitFactor = o.optBoolean("hitFactor", false),
            clickDetection = o.optBoolean("clickDetection", true),
        )
    }

    fun encodeAll(drills: List<Drill>): String =
        JSONObject().put("version", 1).put("drills", JSONArray().also { a -> drills.forEach { a.put(toJson(it)) } })
            .toString(2)

    fun decodeAll(text: String): List<Drill> {
        val arr = JSONObject(text).optJSONArray("drills") ?: return emptyList()
        return List(arr.length()) { fromJson(arr.getJSONObject(it)) }
    }
}

/** sessions/<id>.json, one file per session. */
object SessionCodec {
    fun encode(s: Session): String = JSONObject()
        .put("version", 1)
        .put("id", s.id).put("drillId", s.drillId).put("drillName", s.drillName)
        .put("startedAt", s.startedAtEpochMs).put("fireMode", s.fireMode.name).put("preset", s.preset.name)
        .put("strings", JSONArray().also { a ->
            s.strings.forEach { r ->
                a.put(
                    JSONObject().put("at", r.atEpochMs).put("shotsMs", r.shotsMs.json())
                        .put("parTimesMs", r.parTimesMs.json()).put("delayMs", r.delayMs).put("beep", r.beepSource)
                )
            }
        })
        .toString(2)

    fun decode(text: String): Session {
        val o = JSONObject(text)
        val arr = o.optJSONArray("strings") ?: JSONArray()
        val strings = List(arr.length()) {
            val r = arr.getJSONObject(it)
            StringRecord(
                atEpochMs = r.optLong("at"),
                shotsMs = (r.optJSONArray("shotsMs")?.longs() ?: emptyList()).filter { t -> t >= 0 }.sorted(),
                parTimesMs = (r.optJSONArray("parTimesMs")?.longs() ?: emptyList()).filter { t -> t > 0 }.distinct().sorted(),
                delayMs = r.optLong("delayMs"),
                beepSource = r.optString("beep"),
            )
        }
        return Session(
            id = o.getString("id"),
            drillId = o.optString("drillId"),
            drillName = o.optString("drillName"),
            startedAtEpochMs = o.optLong("startedAt"),
            fireMode = enumOr(o.optString("fireMode"), FireMode.LIVE),
            preset = enumOr(o.optString("preset"), DetectionPreset.CUSTOM),
            strings = strings,
        )
    }
}

/**
 * CSV export (one row per shot, strings without shots get one row with empty shot columns).
 * Times are seconds with two decimals, like the timer shows them.
 */
object SessionCsv {
    const val HEADER = "drill,session_start,mode,string,string_time,shot,time_s,split_s,par_s,par_delta_s"

    fun format(sessions: List<Session>, zone: ZoneId): String {
        val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        val sb = StringBuilder(HEADER).append('\n')
        for (s in sessions) {
            val start = dt.format(Instant.ofEpochMilli(s.startedAtEpochMs))
            val mode = s.fireMode.name.lowercase()
            s.strings.forEachIndexed { i, r ->
                val str = r.string
                val par = str.parTimesMs.lastOrNull()?.let(TimeFormat::seconds).orEmpty()
                val delta = str.parDeltaMs?.let(TimeFormat::seconds).orEmpty()
                val time = dt.format(Instant.ofEpochMilli(r.atEpochMs))
                val prefix = listOf(s.drillName, start, mode, (i + 1).toString(), time)
                if (str.shotsMs.isEmpty()) {
                    sb.append(row(prefix + listOf("", "", "", par, delta))).append('\n')
                } else {
                    str.shotsMs.forEachIndexed { k, t ->
                        sb.append(
                            row(prefix + listOf((k + 1).toString(), TimeFormat.seconds(t), TimeFormat.seconds(str.splitsMs[k]), par, delta))
                        ).append('\n')
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun row(fields: List<String>) = fields.joinToString(",") { escape(it) }

    /** "thunderclap-draw-to-first-shot-2026-12-20-0931.csv": drill slug and the session's local start time. */
    fun fileName(s: Session, zone: ZoneId): String {
        val slug = s.drillName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "session" }
        val at = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").withZone(zone).format(Instant.ofEpochMilli(s.startedAtEpochMs))
        return "thunderclap-$slug-$at.csv"
    }

    fun escape(f: String): String =
        if (f.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + f.replace("\"", "\"\"") + "\"" else f
}
