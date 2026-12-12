package com.dhiva404.textra.input

class InputEngine(ctx: android.content.Context) {
    val accessibility = AccessibilityBackend()
    val shizuku = ShizukuBackend(ctx.applicationContext)
    val adb: InputBackend = AdbBackend(shizuku)
    val backends: List<InputBackend> = listOf(shizuku, adb, accessibility)

    /** Shizuku is preferred (real multi-pointer stream); otherwise the accessibility gesture backend. */
    fun active(): InputBackend = when {
        shizuku.isAvailable() -> shizuku
        accessibility.isAvailable() -> accessibility
        else -> accessibility
    }
    fun anyAvailable() = shizuku.isAvailable() || accessibility.isAvailable()
}
