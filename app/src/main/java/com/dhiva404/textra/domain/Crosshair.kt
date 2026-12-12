package com.dhiva404.textra.domain

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class CrosshairShape(val label: String, val free: Boolean) {
    DOT("Dot", true), CIRCLE("Circle", true), CROSS("Cross", true), LINES("Custom lines", false), DOT_CROSS("Dot + cross", false)
}

data class CrosshairConfig(
    val shape: CrosshairShape = CrosshairShape.CROSS,
    val sizeDp: Int = 24,
    val thicknessDp: Int = 2,
    val gapDp: Int = 4,
    val colorArgb: Int = 0xFF00E5FF.toInt(),
    val opacity: Float = 0.9f,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val visible: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("shape", shape.name).put("size", sizeDp).put("thick", thicknessDp)
        .put("gap", gapDp).put("color", colorArgb).put("opacity", opacity.toDouble()).put("x", x.toDouble())
        .put("y", y.toDouble()).put("visible", visible)

    companion object {
        fun fromJson(o: JSONObject): CrosshairConfig = CrosshairConfig(
            shape = runCatching { CrosshairShape.valueOf(o.getString("shape")) }.getOrDefault(CrosshairShape.CROSS),
            sizeDp = o.optInt("size", 24).coerceIn(4, 120), thicknessDp = o.optInt("thick", 2).coerceIn(1, 12),
            gapDp = o.optInt("gap", 4).coerceIn(0, 40), colorArgb = o.optInt("color", 0xFF00E5FF.toInt()),
            opacity = o.optDouble("opacity", 0.9).toFloat().coerceIn(0.1f, 1f),
            x = o.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f), y = o.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
            visible = o.optBoolean("visible", false),
        )
        fun parse(s: String?): CrosshairConfig = try { if (s.isNullOrBlank()) CrosshairConfig() else fromJson(JSONObject(s)) } catch (e: JSONException) { CrosshairConfig() }
    }
}

data class CrosshairPreset(val name: String, val config: CrosshairConfig, val builtIn: Boolean = false)

object CrosshairPresets {
    val builtIn = listOf(
        CrosshairPreset("Classic cross", CrosshairConfig(CrosshairShape.CROSS, 24, 2, 4), true),
        CrosshairPreset("Tiny dot", CrosshairConfig(CrosshairShape.DOT, 6, 2, 0, 0xFFFFFFFF.toInt()), true),
        CrosshairPreset("Ring", CrosshairConfig(CrosshairShape.CIRCLE, 28, 2, 0, 0xFF8B5CF6.toInt()), true),
        CrosshairPreset("Tactical lines", CrosshairConfig(CrosshairShape.LINES, 30, 2, 8, 0xFF00FF88.toInt()), true),
        CrosshairPreset("Dot + cross", CrosshairConfig(CrosshairShape.DOT_CROSS, 26, 2, 6, 0xFFF472B6.toInt()), true),
    )
    fun encode(list: List<CrosshairPreset>): String = JSONArray().also { a ->
        list.forEach { a.put(JSONObject().put("name", it.name).put("cfg", it.config.toJson())) }
    }.toString()
    fun decode(s: String?): List<CrosshairPreset> = try {
        if (s.isNullOrBlank()) emptyList() else JSONArray(s).let { a ->
            (0 until a.length()).map { i -> a.getJSONObject(i).let { CrosshairPreset(it.getString("name"), CrosshairConfig.fromJson(it.getJSONObject("cfg"))) } }
        }
    } catch (e: JSONException) { emptyList() }
}
