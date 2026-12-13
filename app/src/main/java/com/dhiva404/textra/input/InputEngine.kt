package com.dhiva404.textra.input

/** Single input path: the Shizuku user service (one MotionEvent stream, real multi-touch). No accessibility service. */
class InputEngine(ctx: android.content.Context) {
    val shizuku = ShizukuBackend(ctx.applicationContext)
    val adb: InputBackend = AdbBackend(shizuku)
    val backends: List<InputBackend> = listOf(shizuku, adb)

    fun active(): InputBackend = shizuku
    fun anyAvailable() = shizuku.isAvailable()
}
