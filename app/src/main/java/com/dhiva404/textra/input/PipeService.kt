package com.dhiva404.textra.input

import android.util.Base64
import java.io.IOException

/*
 * Why this exists: Shizuku's own "user service" mechanism failed to start TEXTRA's service on this phone (Android 15 / HyperOS:
 * the server logged "Service record ... is not started in 30000 ms"), while a plain `app_process` run through Shizuku with shell
 * identity (uid 2000) works. So TEXTRA now starts its input service itself through Shizuku and talks to it over the process's
 * stdin/stdout. The pipe belongs to this one process, so no other app can reach it, and the service ends when TEXTRA closes it.
 *
 * Protocol: one request per line, tab separated (strings are Base64). Reply: "@@OK<TAB><base64>" or "@@ERR<TAB><base64>".
 * Commands: H ping, M monitor report, T touch, E lastError, S surfaceLatency, F foreground, P pid, G setSystemSetting, Q quit.
 */
private fun enc(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
private fun dec(s: String) = String(Base64.decode(s, Base64.NO_WRAP), Charsets.UTF_8)

/** Runs inside the shell-identity process that Shizuku starts (see ShizukuHelper.startPipeService). */
object PipeMain {
    private fun ints(s: String) = if (s.isEmpty()) IntArray(0) else s.split(",").map { it.toInt() }.toIntArray()
    private fun floats(s: String) = if (s.isEmpty()) FloatArray(0) else s.split(",").map { it.toFloat() }.toFloatArray()

    @JvmStatic
    fun main(args: Array<String>) {
        val svc = InputService()
        svc.startMonitor()                         // learn where the user's real fingers are (see InputService.startMonitor)
        val rd = System.`in`.bufferedReader()
        while (true) {
            val line = rd.readLine() ?: break          // stdin closed = TEXTRA is gone: stop
            val p = line.split("\t")
            if (p[0] == "Q") break
            try {
                val out = when (p[0]) {
                    "H" -> "pong"
                    "T" -> if (svc.injectTouch(p[1].toInt(), ints(p[2]), floats(p[3]), floats(p[4]), p[5].toLong(), p[6].toLong())) "1" else "0"
                    "E" -> svc.lastError()
                    "S" -> svc.surfaceLatency(dec(p[1]))
                    "F" -> svc.foregroundPackage()
                    "P" -> svc.servicePid().toString()
                    "G" -> if (svc.setSystemSetting(dec(p[1]), p[2].toInt())) "1" else "0"
                    "M" -> svc.monitorReport()
                    "L" -> svc.inputLog()
                    "C" -> svc.cpuStat()
                    "R" -> svc.cleanRam()
                    "X" -> if (svc.forceStop(dec(p[1]))) "1" else "0"
                    "K" -> svc.cloneOp(p[1], p[2].toInt(), dec(p[3]))
                    else -> throw IllegalArgumentException("unknown command ${p[0]}")
                }
                println("@@OK\t" + enc(out))
            } catch (t: Throwable) {
                println("@@ERR\t" + enc("${t.javaClass.simpleName}: ${t.message}"))
            }
            System.out.flush()
        }
        svc.rawShutdown()
        System.exit(0)
    }
}

/** App side: same interface as the old binder service, backed by the pipe to a [PipeMain] process. */
class PipeInputService(private val proc: Process) : IInputService {
    private val writer = proc.outputStream.bufferedWriter()
    private val reader = proc.inputStream.bufferedReader()
    private val lock = Any()
    @Volatile var dead = false; private set
    @Volatile private var localError = ""

    /** Replies of posted (fire-and-forget) requests that have not been read yet. Only touched under [lock]. */
    private var pending = 0

    private fun readReply(): String {
        var r = reader.readLine()
        while (r != null && !r.startsWith("@@OK\t") && !r.startsWith("@@ERR\t")) r = reader.readLine()   // ignore stray output
        if (r == null) { dead = true; localError = "input service closed"; throw IOException(localError) }
        return r
    }

    private fun write(line: String) {
        try { writer.write(line + "\n"); writer.flush() }
        catch (e: IOException) { dead = true; localError = "input service closed: ${e.message}"; throw e }
    }

    /** Reads the replies of earlier posted requests so the reply stream stays in step with the requests. */
    private fun drainPending() {
        while (pending > 0) {
            pending--
            val r = readReply()
            if (r.startsWith("@@ERR\t")) localError = dec(r.substring(6))
        }
    }

    /** One request / one reply. Throws when the process is gone or answered with an error. */
    fun call(line: String): String {
        synchronized(lock) {
            if (dead) throw IOException("input service stopped")
            drainPending()
            write(line)
            val r = readReply()
            if (r.startsWith("@@ERR\t")) { localError = dec(r.substring(6)); throw IOException(localError) }
            return dec(r.substring(5))
        }
    }

    /**
     * Sends a request without waiting for its reply (finger-move events). Waiting for every move made a held repeat-tap
     * button, the joystick and the camera queue behind each other on this one pipe; now they only wait for the write.
     */
    fun post(line: String) {
        synchronized(lock) {
            if (dead) throw IOException("input service stopped")
            if (pending >= 8) { pending--; val r = readReply(); if (r.startsWith("@@ERR\t")) localError = dec(r.substring(6)) }
            write(line)
            pending++
        }
    }

    fun ping(): Boolean = call("H") == "pong"

    override fun asBinder(): android.os.IBinder? = null

    override fun destroy() {
        try { synchronized(lock) { if (!dead) { writer.write("Q\n"); writer.flush() } } } catch (_: Throwable) {}
        dead = true
        runCatching { proc.destroy() }
    }

    override fun injectTouch(action: Int, ids: IntArray, xs: FloatArray, ys: FloatArray, downTime: Long, eventTime: Long): Boolean {
        val line = "T\t$action\t${ids.joinToString(",")}\t${xs.joinToString(",")}\t${ys.joinToString(",")}\t$downTime\t$eventTime"
        if ((action and 0xFFFF) == 2) { post(line); return true }      // 2 = ACTION_MOVE: do not wait for the reply
        return call(line) == "1"
    }

    override fun lastError(): String = try { call("E").ifBlank { localError } } catch (_: Throwable) { localError }
    override fun surfaceLatency(pkg: String): String = call("S\t${enc(pkg)}")
    override fun foregroundPackage(): String = call("F")
    override fun servicePid(): Int = call("P").toInt()
    override fun setSystemSetting(key: String, value: Int): Boolean = call("G\t${enc(key)}\t$value") == "1"
    fun cpuStat(): String = call("C")
    fun monitorReport(): String = call("M")
    fun inputLog(): String = call("L")
    fun cleanRam(): String = call("R")
    fun forceStop(pkg: String): Boolean = call("X\t${enc(pkg)}") == "1"
    fun cloneOp(op: String, user: Int, arg: String): String = call("K\t$op\t$user\t${enc(arg)}")
}
