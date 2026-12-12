package com.dhiva404.textra.domain

object CoordinateMapper {
    fun clamp(p: NormPoint) = NormPoint(p.x.coerceIn(0f, 1f), p.y.coerceIn(0f, 1f))

    /** Normalized point -> pixels inside the safe area (screen minus insets/cutouts). */
    fun toPixels(p: NormPoint, s: ScreenSize, insets: Insets = Insets.ZERO): Pair<Float, Float> {
        val c = clamp(p)
        val usableW = (s.widthPx - insets.left - insets.right).coerceAtLeast(1)
        val usableH = (s.heightPx - insets.top - insets.bottom).coerceAtLeast(1)
        return Pair(insets.left + c.x * usableW, insets.top + c.y * usableH)
    }

    fun toNormalized(px: Float, py: Float, s: ScreenSize, insets: Insets = Insets.ZERO): NormPoint {
        val usableW = (s.widthPx - insets.left - insets.right).coerceAtLeast(1)
        val usableH = (s.heightPx - insets.top - insets.bottom).coerceAtLeast(1)
        return clamp(NormPoint((px - insets.left) / usableW, (py - insets.top) / usableH))
    }

    /** Rotates a point inside the unit square by [quarterTurns] x 90 degrees clockwise. */
    fun rotate(p: NormPoint, quarterTurns: Int): NormPoint {
        var r = p
        repeat(((quarterTurns % 4) + 4) % 4) { r = NormPoint(1f - r.y, r.x) }
        return r
    }
}
