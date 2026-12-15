package com.dhiva404.textra.domain

/**
 * Real frame-rate measurement from SurfaceFlinger's latency history (read through Shizuku, shell identity).
 * Pure parsing only; nothing here estimates or invents a number: no data in, no FPS out.
 */
object FpsParser {
    private const val PENDING = Long.MAX_VALUE
    private val PKG = Regex("[A-Za-z0-9_.]{1,200}")

    fun isValidPackage(pkg: String) = PKG.matches(pkg)

    /** Picks the layer of [pkg] from `dumpsys SurfaceFlinger --list` output (game surfaces first). */
    fun pickLayer(list: String, pkg: String): String? {
        if (!isValidPackage(pkg)) return null
        val lines = list.lineSequence().map { it.trim() }
            .filter { it.contains(pkg) && !it.startsWith("Background for") && !it.startsWith("Bounds for") && !it.startsWith("ActivityRecord") }
            .toList()
        return lines.firstOrNull { it.contains("SurfaceView") && it.contains("BLAST") }
            ?: lines.firstOrNull { it.contains("SurfaceView") }
            ?: lines.firstOrNull { it.contains("BLAST") }
            ?: lines.firstOrNull()
    }

    /** All plausible layers of [pkg], best first (the first one is not always the one that has frame data). */
    fun candidateLayers(list: String, pkg: String): List<String> {
        if (!isValidPackage(pkg)) return emptyList()
        val lines = list.lineSequence().map { it.trim() }
            .filter { it.contains(pkg) && !it.startsWith("Background for") && !it.startsWith("Bounds for") && !it.startsWith("ActivityRecord") }
            .toList()
        return (lines.filter { it.contains("SurfaceView") && it.contains("BLAST") } + lines.filter { it.contains("SurfaceView") } +
            lines.filter { it.contains("BLAST") } + lines).distinct().take(5)
    }

    /** Number of real frame rows in a latency table. */
    fun usableRows(latencyOutput: String): Int = latencyOutput.lineSequence().drop(1).count { l ->
        val p = l.trim().split(Regex("\\s+")); p.size >= 3 && (p[1].toLongOrNull() ?: 0L).let { it > 0 && it != PENDING }
    }

    /**
     * `dumpsys gfxinfo <pkg> framestats` -> a latency-table-shaped text (one "t t t" row per finished frame) so [fps] can read it.
     * Works for apps that draw with the normal view system; engines drawing to their own surface use the SurfaceFlinger path.
     */
    fun gfxinfoAsLatency(dump: String): String {
        val lines = dump.lineSequence().toList()
        val start = lines.indexOfFirst { it.trim() == "---PROFILEDATA---" }
        if (start < 0) return ""
        val header = lines.getOrNull(start + 1)?.split(",")?.map { it.trim() } ?: return ""
        val col = header.indexOf("FrameCompleted").takeIf { it >= 0 } ?: return ""
        val sb = StringBuilder("16666666\n")
        for (l in lines.drop(start + 2)) {
            if (l.trim() == "---PROFILEDATA---") break
            val v = l.split(",").getOrNull(col)?.trim()?.toLongOrNull() ?: continue
            if (v > 0) sb.append(v).append(' ').append(v).append(' ').append(v).append('\n')
        }
        return sb.toString()
    }

    /**
     * `dumpsys SurfaceFlinger --latency <layer>`: line 1 = refresh period (ns), then rows of
     * "desiredPresent actualPresent frameReady" in ns on the monotonic clock. Returns frames per second over the last
     * second before [nowNs], or null when the output has no usable frames. 0 when the layer is idle.
     */
    fun fps(latencyOutput: String, nowNs: Long): Double? {
        val rows = latencyOutput.lineSequence().drop(1).mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+"))
            if (p.size < 3) null else p[1].toLongOrNull()
        }.filter { it > 0 && it != PENDING }.toList()
        if (rows.isEmpty()) return null
        val newest = rows.max()
        if (nowNs - newest > 3_000_000_000L) return 0.0               // nothing presented for 3 s: idle, not a guess
        val windowStart = newest - 1_000_000_000L
        val inWindow = rows.filter { it > windowStart }
        if (inWindow.size < 2) return null
        val span = (inWindow.max() - inWindow.min()) / 1e9
        return if (span <= 0.0) null else (inWindow.size - 1) / span
    }
}

sealed interface FpsReading {
    data object Off : FpsReading
    data class Unavailable(val reason: String) : FpsReading
    data class Value(val fps: Double, val pkg: String) : FpsReading
}
