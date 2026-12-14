package com.dhiva404.textra.input

/**
 * Diagnostics only. Started by TEXTRA through Shizuku (`app_process ... DiagMain`) after a failed connect, to show the REAL
 * reason the input service cannot start: it builds InputService exactly like the Shizuku starter would and prints the result.
 */
object DiagMain {
    @JvmStatic
    fun main(args: Array<String>) {
        Thread { try { Thread.sleep(8000) } catch (_: Throwable) {}; println("DIAG timeout after 8 s"); System.exit(2) }
            .apply { isDaemon = true }.start()
        try {
            println("DIAG uid=${android.os.Process.myUid()} sdk=${android.os.Build.VERSION.SDK_INT}")
            val s = InputService()
            println("DIAG service created, lastError='${s.lastError()}'")
            println("DIAG foreground='${s.foregroundPackage()}' lastError='${s.lastError()}'")
        } catch (t: Throwable) {
            println("DIAG FAILED: $t")
            t.printStackTrace(System.out)
        }
        System.exit(0)
    }
}
