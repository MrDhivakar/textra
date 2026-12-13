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
