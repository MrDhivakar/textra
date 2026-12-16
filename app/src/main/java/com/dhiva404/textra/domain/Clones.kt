package com.dhiva404.textra.domain

import org.json.JSONArray
import org.json.JSONObject

/** An Android "space" other than the main one: Xiaomi Dual apps / Second space, a work profile, a second user. */
data class SpaceUser(val id: Int, val name: String, val running: Boolean)

/**
 * One cloned app in TEXTRA's library: the app [pkg] installed in space [userId], with the account it is used for
 * (name or email, typed by the user, only so several clones of one app can be told apart).
 */
data class CloneEntry(val id: String, val pkg: String, val label: String, val account: String, val userId: Int, val createdAt: Long)

object CloneParsers {
    private val USER = Regex("""UserInfo\{(\d+):([^:}]*):([0-9a-fA-F]+)\}(\s+running)?""")
    private val COMPONENT = Regex("""^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$""")

    /** `pm list users` -> every user / space. */
    fun users(out: String): List<SpaceUser> = USER.findAll(out).map {
        SpaceUser(it.groupValues[1].toInt(), it.groupValues[2].trim().ifBlank { "User" }, it.groupValues[4].isNotEmpty())
    }.toList()

    /** `cmd package resolve-activity --brief` -> "pkg/.Activity" (the last line that looks like a component). */
    fun launcherComponent(out: String): String? = out.lineSequence().map { it.trim() }.lastOrNull { COMPONENT.matches(it) }

    /** `pm list packages --user N pkg` -> is [pkg] installed in that space. */
    fun installed(out: String, pkg: String) = out.lineSequence().any { it.trim() == "package:$pkg" }

    /** `pm install-existing` -> "Package x installed for user: N". */
    fun installOk(out: String) = out.contains("installed for user", ignoreCase = true)

    /** `am start` prints "Error ..." / "Exception ..." when it could not open the app. */
    fun launchFailed(out: String) = out.startsWith("ERROR") || out.contains("Error:", true) || out.contains("Exception", true)
}

object CloneJson {
    fun encode(l: List<CloneEntry>): String = JSONArray().also { a ->
        l.forEach { a.put(JSONObject().put("id", it.id).put("pkg", it.pkg).put("label", it.label).put("account", it.account).put("user", it.userId).put("at", it.createdAt)) }
    }.toString()

    fun decode(s: String?): List<CloneEntry> {
        if (s.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val pkg = o.optString("pkg"); if (!FpsParser.isValidPackage(pkg)) return@mapNotNull null
                CloneEntry(o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, pkg, o.optString("label", pkg), o.optString("account"), o.optInt("user", -1), o.optLong("at"))
            }.filter { it.userId >= 0 }
        } catch (e: Exception) { emptyList() }
    }
}
