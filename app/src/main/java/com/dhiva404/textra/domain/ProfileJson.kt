package com.dhiva404.textra.domain

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class ProfileFormatException(message: String) : Exception(message)

/** Everything that belongs to one profile. Used for export/import and backups. */
data class ProfileBundle(
    val profile: MappingProfile,
    val elements: List<MappingElement> = emptyList(),
    val keys: List<KeyBinding> = emptyList(),
    val mouse: List<MouseBinding> = emptyList(),
    val joystick: JoystickConfig = JoystickConfig(),
    val sensitivity: SensitivityProfile = SensitivityProfile(),
)

/** Kept for source compatibility with v1 callers. */
data class ParsedProfile(val profile: MappingProfile, val elements: List<MappingElement>)

object ProfileJson {
    const val VERSION = 2
    const val MAX_ELEMENTS = 200
    const val MAX_PROFILES_IN_BACKUP = 500

    // ------------------------------------------------------------ export
    fun export(profile: MappingProfile, elements: List<MappingElement>): String =
        exportBundle(ProfileBundle(profile, elements))

    fun exportBundle(b: ProfileBundle): String = bundleJson(b).toString()

    fun exportBackup(bundles: List<ProfileBundle>): String = JSONObject().apply {
        put("type", "textra-backup"); put("version", VERSION)
        put("profiles", JSONArray().also { a -> bundles.forEach { a.put(bundleJson(it)) } })
    }.toString()

    private fun bundleJson(b: ProfileBundle): JSONObject {
        val arr = JSONArray()
        b.elements.forEach { e ->
            arr.put(JSONObject().apply {
                put("uid", e.uid); put("type", e.type.name); put("x", e.x.toDouble()); put("y", e.y.toDouble())
                put("w", e.w.toDouble()); put("h", e.h.toDouble()); put("opacity", e.opacity.toDouble())
                put("color", e.colorArgb); put("label", e.label); put("enabled", e.enabled)
                put("visible", e.visible); put("repeatIntervalMs", e.repeatIntervalMs)
                put("holdMs", e.holdMs); put("endX", e.endX.toDouble()); put("endY", e.endY.toDouble())
                put("sensitivity", e.sensitivity.toDouble()); put("icon", e.icon)
                put("ctrlX", e.ctrlX.toDouble()); put("ctrlY", e.ctrlY.toDouble())
                put("tapDelayMs", e.tapDelayMs); put("swipeMs", e.swipeMs); put("tapDurationMs", e.tapDurationMs); put("mainMode", e.mainMode.name); put("repeatCount", e.repeatCount); put("repeatToggle", e.repeatToggle); put("joy", e.joy.encode())
                put("targets", targetsToJson(e.targets))
            })
        }
        return JSONObject().apply {
            put("version", VERSION); put("name", b.profile.name)
            put("packageName", b.profile.packageName ?: JSONObject.NULL)
            put("orientation", b.profile.orientation.name); put("elements", arr)
            put("keys", JSONArray().also { a -> b.keys.forEach {
                a.put(JSONObject().put("key", it.keyCode).put("mods", it.modifiers).put("uid", it.elementUid).put("dir", it.direction.name)) } })
            put("mouse", JSONArray().also { a -> b.mouse.forEach {
                a.put(JSONObject().put("button", it.button.name).put("uid", it.elementUid)) } })
            put("joystick", JSONObject().put("deadZone", b.joystick.deadZone.toDouble()).put("sensX", b.joystick.sensX.toDouble())
                .put("sensY", b.joystick.sensY.toDouble()).put("maxDisplacement", b.joystick.maxDisplacement.toDouble())
                .put("smoothing", b.joystick.smoothing.toDouble()).put("returnToCenter", b.joystick.returnToCenter))
            put("sensitivity", sensToJson(b.sensitivity))
        }
    }

    fun sensToJson(s: SensitivityProfile): JSONObject = JSONObject().put("x", s.x.toDouble()).put("y", s.y.toDouble())
        .put("swipe", s.swipe.toDouble()).put("left", s.leftSide.toDouble()).put("right", s.rightSide.toDouble()).put("mouse", s.mouse.toDouble())

    fun sensFromJson(o: JSONObject): SensitivityProfile {
        fun f(k: String) = o.optDouble(k, 1.0).toFloat().let { if (it.isNaN()) 1f else it.coerceIn(0.05f, 5f) }
        return SensitivityProfile(f("x"), f("y"), f("swipe"), f("left"), f("right"), f("mouse"))
    }

    fun targetsToJson(list: List<Target>): JSONArray = JSONArray().also { a ->
        list.forEach { a.put(JSONObject().put("x", it.p.x.toDouble()).put("y", it.p.y.toDouble())
            .put("delay", it.delayMs).put("hold", it.holdMs).put("dbl", it.doubleTap).put("rep", it.repeat).put("int", it.intervalMs).put("cnt", it.maxCount).put("rel", it.onRelease)) }
    }

    fun targetsFromJson(s: String?): List<Target> = try {
        if (s.isNullOrBlank()) emptyList() else targetsFromArray(JSONArray(s))
    } catch (e: JSONException) { emptyList() }

    private fun targetsFromArray(a: JSONArray): List<Target> = (0 until minOf(a.length(), 50)).map { i ->
        val o = a.getJSONObject(i)
        val x = o.getDouble("x").toFloat(); val y = o.getDouble("y").toFloat()
        if (x.isNaN() || y.isNaN() || x < 0f || x > 1f || y < 0f || y > 1f) throw ProfileFormatException("target $i out of range")
        Target(NormPoint(x, y), o.optLong("delay", 0).coerceIn(0, 60_000), o.optLong("hold", 50).coerceIn(0, 60_000), o.optBoolean("dbl", false),
            o.optBoolean("rep", false), o.optLong("int", 100).coerceIn(0, 60_000), o.optInt("cnt", 0).coerceIn(0, 100_000), o.optBoolean("rel", false))
    }

    // ------------------------------------------------------------ import
    /** v1 + v2 single-profile parse (legacy API). */
    fun parse(json: String): ParsedProfile = parseBundle(json).let { ParsedProfile(it.profile, it.elements) }

    fun parseBundle(json: String): ProfileBundle {
        try { return bundleFrom(JSONObject(json)) }
        catch (e: JSONException) { throw ProfileFormatException("Malformed JSON: ${e.message}") }
    }

    /** Accepts a single profile or a full backup. */
    fun parseAny(json: String): List<ProfileBundle> {
        try {
            val o = JSONObject(json)
            if (o.optString("type") == "textra-backup") {
                if (o.optInt("version", -1) !in 1..VERSION) throw ProfileFormatException("Unsupported backup version")
                val a = o.optJSONArray("profiles") ?: throw ProfileFormatException("Missing profiles")
                if (a.length() > MAX_PROFILES_IN_BACKUP) throw ProfileFormatException("Too many profiles")
                return (0 until a.length()).map { bundleFrom(a.getJSONObject(it)) }
            }
            return listOf(bundleFrom(o))
        } catch (e: JSONException) { throw ProfileFormatException("Malformed JSON: ${e.message}") }
    }

    private fun bundleFrom(o: JSONObject): ProfileBundle {
        val ver = o.optInt("version", -1)
        if (ver !in 1..VERSION) throw ProfileFormatException("Unsupported version")
        val name = o.optString("name").trim()
        if (name.isEmpty() || name.length > 80) throw ProfileFormatException("Missing or too long profile name")
        val orientation = runCatching { Orientation.valueOf(o.getString("orientation")) }
            .getOrElse { throw ProfileFormatException("Invalid orientation") }
        val pkg = if (o.isNull("packageName")) null else o.getString("packageName").take(255)
        val arr = o.optJSONArray("elements") ?: throw ProfileFormatException("Missing elements")
        if (arr.length() > MAX_ELEMENTS) throw ProfileFormatException("Too many elements")
        val elements = (0 until arr.length()).map { i ->
            val e = arr.getJSONObject(i)
            fun unit(k: String): Float {
                val v = e.getDouble(k).toFloat()
                if (v.isNaN() || v < 0f || v > 1f) throw ProfileFormatException("$k out of range in element $i")
                return v
            }
            fun ctrl(k: String): Float {
                if (!e.has(k)) return -1f
                val v = e.getDouble(k).toFloat()
                if (v.isNaN() || v > 1f) throw ProfileFormatException("$k out of range in element $i")
                return if (v < 0f) -1f else v
            }
            MappingElement(
                type = runCatching { ElementType.valueOf(e.getString("type")) }
                    .getOrElse { throw ProfileFormatException("Unknown element type in element $i") },
                x = unit("x"), y = unit("y"), w = unit("w"), h = unit("h"),
                opacity = unit("opacity"), colorArgb = e.getInt("color"),
                label = e.optString("label").take(24), enabled = e.optBoolean("enabled", true),
                visible = e.optBoolean("visible", true),
                repeatIntervalMs = e.getLong("repeatIntervalMs").coerceIn(0, 60_000),
                holdMs = e.getLong("holdMs").coerceIn(0, 600_000),
                endX = unit("endX"), endY = unit("endY"),
                sensitivity = e.getDouble("sensitivity").toFloat().coerceIn(0.1f, 5f),
                uid = e.optString("uid").ifBlank { java.util.UUID.randomUUID().toString() }.take(64),
                icon = e.optString("icon").take(8),
                ctrlX = ctrl("ctrlX"), ctrlY = ctrl("ctrlY"),
                tapDelayMs = e.optLong("tapDelayMs", 0).coerceIn(0, 60_000),
                swipeMs = e.optLong("swipeMs", 250).coerceIn(10, 10_000),
                tapDurationMs = e.optLong("tapDurationMs", 50).coerceIn(0, 5_000),
                mainMode = runCatching { TapMode.valueOf(e.optString("mainMode", "TAP")) }.getOrDefault(TapMode.TAP),
                repeatCount = e.optInt("repeatCount", 0).coerceIn(0, 100_000), repeatToggle = e.optBoolean("repeatToggle", false),
                joy = JoySens.decode(e.optString("joy", "")),
                targets = e.optJSONArray("targets")?.let { targetsFromArray(it) } ?: emptyList(),
            )
        }
        val uids = elements.map { it.uid }.toSet()
        if (uids.size != elements.size) throw ProfileFormatException("Duplicate element ids")
        val keys = o.optJSONArray("keys")?.let { a ->
            (0 until minOf(a.length(), 500)).map { i ->
                val k = a.getJSONObject(i)
                KeyBinding(keyCode = k.getInt("key").also { c -> if (c < 0 || c > 400) throw ProfileFormatException("Bad key code") },
                    modifiers = k.optInt("mods", 0) and 15, elementUid = k.getString("uid"),
                    direction = runCatching { Direction.valueOf(k.optString("dir", "NONE")) }.getOrDefault(Direction.NONE))
            }.filter { it.elementUid in uids }
        } ?: emptyList()
        val mouse = o.optJSONArray("mouse")?.let { a ->
            (0 until minOf(a.length(), 100)).mapNotNull { i ->
                val m = a.getJSONObject(i)
                val b = runCatching { MouseButton.valueOf(m.getString("button")) }.getOrNull() ?: return@mapNotNull null
                MouseBinding(button = b, elementUid = m.getString("uid")).takeIf { it.elementUid in uids }
            }
        } ?: emptyList()
        val j = o.optJSONObject("joystick")
        val joystick = if (j == null) JoystickConfig() else JoystickConfig(
            deadZone = j.optDouble("deadZone", 0.1).toFloat().coerceIn(0f, 0.9f),
            sensX = j.optDouble("sensX", 1.0).toFloat().coerceIn(0.1f, 5f), sensY = j.optDouble("sensY", 1.0).toFloat().coerceIn(0.1f, 5f),
            maxDisplacement = j.optDouble("maxDisplacement", 1.0).toFloat().coerceIn(0.1f, 1f),
            smoothing = j.optDouble("smoothing", 0.0).toFloat().coerceIn(0f, 0.95f), returnToCenter = j.optBoolean("returnToCenter", true))
        val sens = o.optJSONObject("sensitivity")?.let { sensFromJson(it) } ?: SensitivityProfile()
        return ProfileBundle(MappingProfile(name = name, packageName = pkg, orientation = orientation), elements, keys, mouse, joystick, sens)
    }
}
