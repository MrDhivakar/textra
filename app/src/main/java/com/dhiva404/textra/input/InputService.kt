package com.dhiva404.textra.input

import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import java.lang.reflect.Method

/**
 * Runs inside the process that Shizuku starts for TEXTRA (a "user service", shell identity).
 * It does exactly one thing: build a MotionEvent containing ALL pointers that are currently down and hand it to
 * InputManager.injectInputEvent. That is what makes simultaneous multi-touch real (one event stream, several pointers),
 * as opposed to firing independent single-finger commands.
 *
 * NOTE: InputManager.injectInputEvent is a hidden API. Whether it works depends on the Android version / OEM and on
 * Shizuku's privileges. Failures are reported back through lastError(); nothing is ever reported as success unless
 * the call returned without throwing. This class has not been verified on a physical device in this repository.
 */
class InputService : IInputService.Stub() {
    private var error: String = ""
    private var manager: Any? = null
    private var inject: Method? = null

    init {
        // A process started by Shizuku (app_process, shell identity) is not subject to the hidden-API blocklist, so no bypass
        // library is touched here (loading it could crash this process before it ever reports back).
        // Android 14+ moved injectInputEvent to InputManagerGlobal; older versions use InputManager.
        val errors = StringBuilder()
        for (name in listOf("android.hardware.input.InputManagerGlobal", "android.hardware.input.InputManager")) {
            try {
                val cls = Class.forName(name)
                val mgr = cls.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
                val fn = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                manager = mgr; inject = fn; error = ""
                break
            } catch (t: Throwable) {
                errors.append("$name: ${t.javaClass.simpleName} ${t.cause?.message ?: t.message}; ")
            }
        }
        if (inject == null) error = "Input injection API unavailable: $errors"
    }

    override fun destroy() { System.exit(0) }

    override fun lastError(): String = error

    /**
     * Runs exactly two fixed, read-only commands as arguments of ProcessBuilder (no shell, so no injection):
     * `dumpsys SurfaceFlinger --list` and `dumpsys SurfaceFlinger --latency <layer>`. The layer name comes from the first
     * command's output and must contain the (validated) package name.
     */
    override fun surfaceLatency(pkg: String): String {
        if (!com.dhiva404.textra.domain.FpsParser.isValidPackage(pkg)) { error = "Invalid package name"; return "" }
        return try {
            val P = com.dhiva404.textra.domain.FpsParser
            val layers = P.candidateLayers(run("dumpsys", "SurfaceFlinger", "--list"), pkg)
            var best = ""
            for (layer in layers) {                                  // the first layer often has no frames: try them all
                val out = run("dumpsys", "SurfaceFlinger", "--latency", layer)
                if (P.usableRows(out) >= 3) { best = out; break }
            }
            if (best.isEmpty()) {                                     // fallback: HWUI frame stats
                val g = P.gfxinfoAsLatency(run("dumpsys", "gfxinfo", pkg, "framestats"))
                if (P.usableRows(g) >= 3) best = g
            }
            if (best.isEmpty()) error = if (layers.isEmpty()) "No SurfaceFlinger layer found for $pkg" else "No frame data from ${layers.size} layer(s) of $pkg"
            best
        } catch (t: Throwable) { error = "surfaceLatency failed: ${t.javaClass.simpleName}: ${t.message}"; "" }
    }

    /** Read-only: one fixed `dumpsys activity activities` call, parsed for the resumed activity's package name. */
    override fun foregroundPackage(): String = try {
        com.dhiva404.textra.domain.ForegroundParser.parse(run("dumpsys", "activity", "activities"))
    } catch (t: Throwable) { error = "foregroundPackage failed: ${t.javaClass.simpleName}: ${t.message}"; "" }

    override fun servicePid(): Int = android.os.Process.myPid()

    /** First line of /proc/stat (aggregate CPU jiffies). Apps cannot read it on Android 8+, the shell can. */
    fun cpuStat(): String = try {
        java.io.File("/proc/stat").bufferedReader().use { it.readLine().orEmpty() }
    } catch (t: Throwable) { error = "cpuStat failed: ${t.javaClass.simpleName}: ${t.message}"; "" }

    /** Frees RAM: kills cached background processes. Fixed command, no user input. */
    fun cleanRam(): String = try { run("am", "kill-all").trim().ifBlank { "ok" } }
    catch (t: Throwable) { error = "cleanRam failed: ${t.javaClass.simpleName}: ${t.message}"; "" }

    /** Closes a game (package name is validated, passed as a separate argv entry). */
    fun forceStop(pkg: String): Boolean {
        if (!com.dhiva404.textra.domain.FpsParser.isValidPackage(pkg)) { error = "Invalid package name"; return false }
        return try { run("am", "force-stop", pkg); true } catch (t: Throwable) { error = "forceStop failed: ${t.message}"; false }
    }

    /** Only the two developer overlays are allowed; the value is forced to 0/1 and passed as separate argv entries. */
    override fun setSystemSetting(key: String, value: Int): Boolean {
        if (key != "show_touches" && key != "pointer_location") { error = "Setting not allowed: $key"; return false }
        return try { run("settings", "put", "system", key, if (value != 0) "1" else "0"); true }
        catch (t: Throwable) { error = "setSystemSetting failed: ${t.javaClass.simpleName}: ${t.message}"; false }
    }

    /**
     * Account space (second space / dual apps / work profile). Only these fixed commands run, as argv entries (no shell),
     * with a validated user id and package name: pm list users, pm list packages, pm install-existing, pm uninstall --user,
     * cmd package resolve-activity, am start-user, am start --user. Nothing is ever installed from outside the phone:
     * install-existing only enables an app that is already installed for the main user.
     */
    fun cloneOp(op: String, user: Int, arg: String): String {
        if (user < 0 || user > 100_000) { error = "Bad user id"; return "ERROR bad user" }
        val u = user.toString()
        fun needPkg(): Boolean = com.dhiva404.textra.domain.FpsParser.isValidPackage(arg)
        return try {
            when (op) {
                "users" -> run(10, "pm", "list", "users")
                "has" -> if (needPkg()) run(10, "pm", "list", "packages", "--user", u, arg) else "ERROR bad package"
                "install" -> if (needPkg()) run(40, "pm", "install-existing", "--user", u, arg) else "ERROR bad package"
                "remove" -> if (needPkg()) run(40, "pm", "uninstall", "--user", u, arg) else "ERROR bad package"
                "launch" -> {
                    if (!needPkg()) return "ERROR bad package"
                    run(15, "am", "start-user", u)                      // the space must be running; harmless when it already is
                    val r = run(15, "cmd", "package", "resolve-activity", "--brief", "--user", u, "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", arg)
                    val comp = com.dhiva404.textra.domain.CloneParsers.launcherComponent(r) ?: return "ERROR no launcher activity found: ${r.trim().take(200)}"
                    run(20, "am", "start", "--user", u, "-n", comp)
                }
                else -> "ERROR unknown operation"
            }
        } catch (t: Throwable) { error = "cloneOp failed: ${t.javaClass.simpleName}: ${t.message}"; "ERROR ${t.message}" }
    }

    private fun run(vararg cmd: String): String = run(3, *cmd)


    private fun run(timeoutSec: Int, vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { r ->
            val sb = StringBuilder(); val buf = CharArray(8192)
            while (sb.length < 512_000) { val n = r.read(buf); if (n < 0) break; sb.append(buf, 0, n) }
            sb.toString()
        }
        if (!p.waitFor(timeoutSec.toLong(), java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly()
        return out
    }

    // ---- real-finger monitor -------------------------------------------------------------------------------------------
    private val INJECT_BASE = 20                      // our fingers use ids >= 20, real fingers are always below
    private val realPtrs = java.util.concurrent.ConcurrentHashMap<Int, FloatArray>()
    @Volatile var monitorStatus: String = "not started"; private set

    /** One line for the Input status screen: monitor state and how many real fingers it currently sees. */
    fun monitorReport(): String = "$monitorStatus | real fingers seen now: ${realPtrs.size} | events seen: $monitorEvents"
    @Volatile private var monitorEvents = 0L

    private fun trackReal(e: MotionEvent) {
        val am = e.actionMasked
        when (am) {
            MotionEvent.ACTION_CANCEL -> for (i in 0 until e.pointerCount) realPtrs.remove(e.getPointerId(i))
            MotionEvent.ACTION_UP -> { val id = e.getPointerId(0); if (id < INJECT_BASE) realPtrs.remove(id) }
            else -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (id < INJECT_BASE) realPtrs[id] = floatArrayOf(e.getX(i), e.getY(i))
                }
                if (am == MotionEvent.ACTION_POINTER_UP) { val id = e.getPointerId(e.actionIndex); if (id < INJECT_BASE) realPtrs.remove(id) }
            }
        }
    }

    /**
     * Listens to every touch on the display (a system "gesture monitor", allowed for the shell identity that Shizuku gives us) so the
     * ids and positions of the user's real fingers are known even when they are on the game and not on a TEXTRA control.
     * Never consumes anything. If it cannot start, [monitorStatus] says why and injection works as before.
     */
    fun startMonitor() {
        if (monitorStatus == "running" || monitorStatus == "starting") return
        monitorStatus = "starting"
        Thread({
            try {
                android.os.Looper.prepare()
                var monitor: Any? = null
                val errs = StringBuilder()
                for (name in listOf("android.hardware.input.InputManagerGlobal", "android.hardware.input.InputManager")) {
                    try {
                        val cls = Class.forName(name)
                        val mgr = cls.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
                        val fn = cls.getMethod("monitorGestureInput", String::class.java, Int::class.javaPrimitiveType)
                        monitor = fn.invoke(mgr, "textra-touch", 0)
                        if (monitor != null) break
                    } catch (t: Throwable) { errs.append("$name: ${t.cause?.message ?: t.message}; ") }
                }
                if (monitor == null) { monitorStatus = "failed: $errs"; return@Thread }
                val channel = monitor.javaClass.getMethod("getInputChannel").invoke(monitor) as android.view.InputChannel
                @Suppress("UNUSED_VARIABLE")
                val receiver = object : android.view.InputEventReceiver(channel, android.os.Looper.myLooper()) {
                    override fun onInputEvent(event: InputEvent) {
                        try { if (event is MotionEvent) { monitorEvents++; trackReal(event) } } catch (_: Throwable) {}
                        finishInputEvent(event, false)
                    }
                }
                monitorStatus = "running"
                android.os.Looper.loop()
            } catch (t: Throwable) { monitorStatus = "failed: ${t.javaClass.simpleName}: ${t.cause?.message ?: t.message}" }
        }, "textra-monitor").apply { isDaemon = true; start() }
    }

    /** Id of the phone's physical touchscreen (0 when it cannot be found). */
    private val realTouchDeviceId: Int by lazy {
        try {
            InputDevice.getDeviceIds().firstOrNull { id ->
                val d = InputDevice.getDevice(id)
                d != null && !d.isVirtual && (d.sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN
            } ?: 0
        } catch (t: Throwable) { 0 }
    }

    override fun injectTouch(rawAction: Int, ids: IntArray, xs: FloatArray, ys: FloatArray, downTime: Long, eventTime: Long): Boolean {
        val competitive = rawAction and 0x10000 != 0         // Competitive mode: never wait for the dispatcher
        val merge = rawAction and 0x20000 != 0               // same device as the real screen, see InjectionPacing.merge
        val action0 = rawAction and 0xFFFF
        val m = manager; val fn = inject
        if (m == null || fn == null) return false
        if (ids.isEmpty() || xs.size != ids.size || ys.size != ids.size) { error = "Bad pointer arrays"; return false }
        var action = action0
        var ids = ids; var xs = xs; var ys = ys
        if (merge && monitorStatus == "running") {
            // The monitor sees EVERY real finger, also the ones on the game itself (its own joystick / camera) that TEXTRA never
            // receives. Android only accepts a lone injected tap as POINTER_DOWN/UP when those fingers are listed in the same event;
            // otherwise the tap looks like a brand-new gesture and the game cancels the real finger (joystick stops while repeating).
            val appReal = ids.count { it < INJECT_BASE }                 // the app lists the fingers it knows first, ours after
            val real = realPtrs.entries.sortedBy { it.key }
            val rc = real.size
            val masked = action and MotionEvent.ACTION_MASK
            val isDown = masked == MotionEvent.ACTION_DOWN || masked == MotionEvent.ACTION_POINTER_DOWN
            val isUp = masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_POINTER_UP
            val oursN = ids.size - appReal
            if (isDown || isUp) {
                val ourIdx = if (masked == MotionEvent.ACTION_POINTER_DOWN || masked == MotionEvent.ACTION_POINTER_UP)
                    ((action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT) - appReal else 0
                val nIds = IntArray(rc + oursN) { if (it < rc) real[it].key else ids[appReal + it - rc] }
                val nxs = FloatArray(rc + oursN) { if (it < rc) real[it].value[0] else xs[appReal + it - rc] }
                val nys = FloatArray(rc + oursN) { if (it < rc) real[it].value[1] else ys[appReal + it - rc] }
                action = if (rc + oursN > 1)
                    (if (isDown) MotionEvent.ACTION_POINTER_DOWN else MotionEvent.ACTION_POINTER_UP) or ((rc + ourIdx.coerceAtLeast(0)) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                else if (isDown) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP
                ids = nIds; xs = nxs; ys = nys
            } else {
                // MOVE: same rule as DOWN / UP. An event that lists only our pointer while the user's fingers are down does not match
                // what the system tracks for this device, so the user's gesture (joystick, camera) could be cancelled. List the real
                // fingers (latest known positions from the monitor) first, ours after them.
                val nIds = IntArray(rc + oursN) { if (it < rc) real[it].key else ids[appReal + it - rc] }
                val nxs = FloatArray(rc + oursN) { if (it < rc) real[it].value[0] else xs[appReal + it - rc] }
                val nys = FloatArray(rc + oursN) { if (it < rc) real[it].value[1] else ys[appReal + it - rc] }
                ids = nIds; xs = nxs; ys = nys
            }
        }
        val n = ids.size
        val props = Array(n) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = ys[i]; pressure = 1f; size = 1f } }
        val ev = MotionEvent.obtain(
            downTime, if (eventTime == 0L) SystemClock.uptimeMillis() else eventTime, action, n, props, coords,
            0, 0, 1f, 1f, if (merge) realTouchDeviceId else 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        return try {
            // Some ROMs (HyperOS/MIUI) drop events that are not bound to a display.
            runCatching { MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(ev, 0) }
            // MOVE = async (never blocks the stick); DOWN / UP wait until the dispatcher took the event (mode 1), so a fast
            // repeat-tap cannot build up a huge backlog that freezes the joystick and the other buttons.
            val r = fn.invoke(m, ev, if (competitive || action == MotionEvent.ACTION_MOVE) 0 else 1)
            val ok = (r as? Boolean) ?: true
            error = if (ok) "" else "InputDispatcher rejected the event (action=$action, pointers=$n, ids=${ids.joinToString()})"
            ok
        } catch (t: Throwable) {
            error = "inject failed: ${t.cause?.javaClass?.simpleName ?: t.javaClass.simpleName}: ${t.cause?.message ?: t.message}"
            false
        } finally { ev.recycle() }
    }
}
