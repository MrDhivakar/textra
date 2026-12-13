package com.dhiva404.textra.domain

/** Pure parser for the resumed activity in `dumpsys activity activities` output (Android 8 - 15 formats). */
object ForegroundParser {
    private val resumed = Regex("""(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]\s*ActivityRecord\{[0-9a-fA-F]+ u\d+ ([A-Za-z0-9_.]+)/""")

    fun parse(dump: String): String {
        val m = resumed.find(dump) ?: return ""
        val pkg = m.groupValues[1]
        return if (FpsParser.isValidPackage(pkg)) pkg else ""
    }
}
