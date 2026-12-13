package com.dhiva404.textra.domain

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One reading taken while a game was in front. Only values Android really reports; FPS only when measured. */
data class SessionSample(val tMs: Long, val tempC: Float?, val batteryPct: Int?, val ramAvailMb: Long, val fps: Float? = null)

data class GameSession(val pkg: String, val startMs: Long, val endMs: Long, val samples: List<SessionSample>) {
    val durationMs get() = (endMs - startMs).coerceAtLeast(0)
    val maxTempC: Float? get() = samples.mapNotNull { it.tempC }.maxOrNull()
    val minRamMb: Long? get() = samples.minOfOrNull { it.ramAvailMb }
    val avgFps: Float? get() = samples.mapNotNull { it.fps }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    /** Battery percentage points used during the session (null when unknown or the device was charging). */
    val batteryDropPct: Int? get() {
        val b = samples.mapNotNull { it.batteryPct }
        return if (b.size < 2 || b.last() > b.first()) null else b.first() - b.last()
    }
}

object SessionJson {
    const val MAX_SESSIONS = 15
    const val MAX_SAMPLES = 360

    fun toJson(list: List<GameSession>): String = JSONArray().also { a ->
        list.takeLast(MAX_SESSIONS).forEach { s ->
            a.put(JSONObject().put("pkg", s.pkg).put("s", s.startMs).put("e", s.endMs).put("d", JSONArray().also { d ->
                s.samples.takeLast(MAX_SAMPLES).forEach { x ->
                    d.put(JSONArray().put(x.tMs).put(x.tempC?.toDouble() ?: JSONObject.NULL).put(x.batteryPct ?: JSONObject.NULL)
                        .put(x.ramAvailMb).put(x.fps?.toDouble() ?: JSONObject.NULL))
                }
            }))
        }
    }.toString()

    fun fromJson(json: String?): List<GameSession> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                runCatching {
                    val o = a.getJSONObject(i); val d = o.getJSONArray("d")
                    GameSession(o.getString("pkg"), o.getLong("s"), o.getLong("e"), (0 until minOf(d.length(), MAX_SAMPLES)).map { j ->
                        val r = d.getJSONArray(j)
                        SessionSample(r.getLong(0), if (r.isNull(1)) null else r.getDouble(1).toFloat(), if (r.isNull(2)) null else r.getInt(2),
                            r.getLong(3), if (r.isNull(4)) null else r.getDouble(4).toFloat())
                    })
                }.getOrNull()
            }.takeLast(MAX_SESSIONS)
        } catch (e: JSONException) { emptyList() }
    }
}
