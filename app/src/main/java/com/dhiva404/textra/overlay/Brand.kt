package com.dhiva404.textra.overlay

/**
 * Accent colour of the View-based overlays (game bar, keymap editor, crosshair picker, floating dock). The Compose theme writes the
 * active theme's primary colour here (see TextraRoot), so the overlays follow Settings > Theme instead of being fixed cyan.
 */
object Brand {
    @Volatile var accent: Int = 0xFF22D3EE.toInt()
    /** [accent] with the given alpha (0..255). */
    fun a(alpha: Int): Int = (alpha shl 24) or (accent and 0xFFFFFF)
}
