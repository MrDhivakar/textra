package com.dhiva404.textra.domain

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Local storage / export format of automation scripts. Parsing validates and clamps every value. */
object ScriptJson {
    private fun pt(o: JSONObject, k: String): NormPoint {
        val a = o.getJSONArray(k)
        val x = a.getDouble(0).toFloat(); val y = a.getDouble(1).toFloat()
        if (x.isNaN() || y.isNaN() || x !in 0f..1f || y !in 0f..1f) throw JSONException("point $k out of range")
        return NormPoint(x, y)
    }
    private fun put(o: JSONObject, k: String, p: NormPoint) = o.put(k, JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))

    fun toJson(list: List<AutomationScript>): String = JSONArray().also { arr ->
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name)
                put("cycleDelayMs", s.cycleDelayMs)
                put("posJitter", s.jitter.positionNorm.toDouble()); put("timeJitter", s.jitter.timingPercent)
                s.launchPackage?.let { put("launch", it) }; s.gamePackage?.let { put("game", it) }
                when (val r = s.stop) {
                    StopRule.Infinite -> put("stop", "infinite")
                    is StopRule.ForDuration -> { put("stop", "duration"); put("stopValue", r.ms) }
                    is StopRule.ForCycles -> { put("stop", "cycles"); put("stopValue", r.cycles) }
                }
                put("steps", JSONArray().also { sa ->
                    s.steps.forEach { st ->
                        sa.put(JSONObject().apply {
                            put("wait", st.waitBeforeMs)
                            when (st) {
                                is ScriptStep.Tap -> { put("t", "tap"); put(this, "p", st.p); put("hold", st.holdMs) }
                                is ScriptStep.Swipe -> { put("t", "swipe"); put(this, "from", st.from); put(this, "to", st.to); put("dur", st.durationMs) }
                                is ScriptStep.Pinch -> { put("t", "pinch"); put(this, "c", st.center); put("s0", st.startSpan.toDouble()); put("s1", st.endSpan.toDouble()); put("dur", st.durationMs) }
                            }
                        })
                    }
                })
            })
        }
    }.toString()

    /** Returns an empty list for blank/garbage input; invalid scripts are skipped, never partially loaded. */
    fun fromJson(json: String?): List<AutomationScript> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i -> runCatching { parseOne(arr.getJSONObject(i)) }.getOrNull() }
        } catch (e: JSONException) { emptyList() }
    }

    private fun parseOne(o: JSONObject): AutomationScript {
        val stop = when (o.optString("stop", "cycles")) {
            "infinite" -> StopRule.Infinite
            "duration" -> StopRule.ForDuration(o.getLong("stopValue").coerceIn(1_000, 24L * 3600_000))
            else -> StopRule.ForCycles(o.optInt("stopValue", 1).coerceIn(1, 1_000_000))
        }
        val sa = o.getJSONArray("steps")
        if (sa.length() > AutomationScript.MAX_STEPS) throw JSONException("too many steps")
        val steps = (0 until sa.length()).map { i ->
            val s = sa.getJSONObject(i)
            val wait = s.optLong("wait", 0).coerceIn(0, 600_000)
            when (s.getString("t")) {
                "tap" -> ScriptStep.Tap(pt(s, "p"), s.optLong("hold", 50).coerceIn(1, 5_000), wait)
                "swipe" -> ScriptStep.Swipe(pt(s, "from"), pt(s, "to"), s.optLong("dur", 300).coerceIn(10, 10_000), wait)
                "pinch" -> ScriptStep.Pinch(pt(s, "c"), s.getDouble("s0").toFloat().coerceIn(0.02f, 1f), s.getDouble("s1").toFloat().coerceIn(0.02f, 1f), s.optLong("dur", 400).coerceIn(50, 10_000), wait)
                else -> throw JSONException("unknown step type")
            }
        }
        return AutomationScript(
            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            name = o.optString("name", "Script").take(40).ifBlank { "Script" },
            steps = steps, stop = stop,
            jitter = Jitter(o.optDouble("posJitter", 0.0).toFloat().coerceIn(0f, 0.05f), o.optInt("timeJitter", 0).coerceIn(0, 50)),
            cycleDelayMs = o.optLong("cycleDelayMs", 200).coerceIn(10, 600_000),
            launchPackage = o.optString("launch").takeIf { it.isNotBlank() },
            gamePackage = o.optString("game").takeIf { it.isNotBlank() },
        )
    }
}
