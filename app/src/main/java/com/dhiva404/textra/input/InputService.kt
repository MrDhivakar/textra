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

    private val trace = java.util.ArrayDeque<String>()
    /** Lone DOWN / UP / CANCEL we sent (each starts or ends a whole gesture for the game), with the position; survives the busy tap flood. */
    private val keyTrace = java.util.ArrayDeque<String>()
    private var moveCount = 0
    private fun note(line: String) = synchronized(trace) { if (trace.size >= 60) trace.removeFirst(); trace.addLast(line) }
    private fun actionName(a: Int) = when (a and MotionEvent.ACTION_MASK) {
        0 -> "DOWN"; 1 -> "UP"; 2 -> "MOVE"; 3 -> "CANCEL"; 5 -> "POINTER_DOWN"; 6 -> "POINTER_UP"; else -> "ACTION_$a" }

    /**
     * What TEXTRA injected lately (newest last) + what other apps' windows actually RECEIVED: Xiaomi logs every touch event of every
     * window as "MIUIInput: [MotionEvent] ViewRootImpl windowName '<app>/..', { action=.., id[0]=.., pointerCount=.. }", so the game's own
     * view of our taps and of the joystick finger is in the log. MOVE lines are skipped (flood), TEXTRA's own window is skipped.
     */
    fun inputLog(): String = try {
        val ours = synchronized(trace) { trace.joinToString("\n") }
        val game = java.util.ArrayDeque<String>(); val bad = java.util.ArrayDeque<String>(); val canc = java.util.ArrayDeque<String>()
        var dropN = 0; var dropFirst = ""; var dropLast = ""
        val dropBy = java.util.TreeMap<String, Int>(); val dropSamples = ArrayList<String>(); val dropState = java.util.ArrayDeque<String>()
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-s", "MIUIInput", "InputDispatcher", "InputReader", "InputTransport")
            .redirectErrorStream(true).start()
        p.inputStream.bufferedReader().useLines { lines ->
            for (l in lines) {
                when {
                    l.contains("MIUIInput") -> {
                        // what another app's window actually received (e.g. the game): "'pkg/Activity', { action=ACTION_DOWN, id[0]=.. pointerCount=.. }"
                        if (!l.contains("{ action=") || l.contains("notifyMotion") || l.contains("publisher") || l.contains("com.dhiva404.textra") ||
                            l.contains("ACTION_MOVE") || l.contains("ACTION_HOVER")) continue
                        if (game.size >= 40) game.removeFirst(); game.addLast(l.substringAfter("[MotionEvent] ").take(230))
                    }
                    l.contains("dropping inconsistent event") -> {
                        dropN++; if (dropFirst.isEmpty()) dropFirst = l.take(18); dropLast = l.take(18)
                        val ch = Regex("channel '([^']+)'").find(l)?.groupValues?.get(1) ?: "?"
                        dropBy[ch] = (dropBy[ch] ?: 0) + 1
                        if (dropSamples.size < 3) dropSamples.add(l.substringAfter("InputDispatcher").take(420))
                    }
                    l.contains("Dropping inconsistent motion") -> { if (dropState.size >= 6) dropState.removeFirst(); dropState.addLast(l.substringAfter("InputDispatcher").take(330)) }
                    l.contains("Inconsistent event: MotionEvent") -> { if (bad.size >= 14) bad.removeFirst(); bad.addLast(l.take(460)) }
                    l.contains("InputDispatcher") && !l.contains("inputConfig=") && !l.contains("channelName=") && Regex("(?i)cancel|reject|different device|new gesture").containsMatchIn(l) ->
                        { if (canc.size >= 14) canc.removeFirst(); canc.addLast(l.take(300)) }
                }
            }
        }
        p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        fun sec(title: String, q: java.util.ArrayDeque<String>) = "== $title ==\n" + (if (q.isEmpty()) "(none)" else q.joinToString("\n")) + "\n\n"
        val keys = synchronized(keyTrace) { keyTrace.joinToString("\n") }
        "== TEXTRA gesture starts/ends: lone DOWN / UP / CANCEL with position (anchor = first DOWN) ==\n${keys.ifEmpty { "(none)" }}\n\n" +
            "== Dispatcher: 'dropping inconsistent event': $dropN (first $dropFirst, last $dropLast) ==\n" +
            (if (dropBy.isEmpty()) "(none)\n" else dropBy.entries.joinToString("\n") { "  ${it.value} x ${it.key}" } + "\n" + dropSamples.joinToString("\n") + "\n") + "\n" +
            sec("Dispatcher: Dropping inconsistent motion (per-device state)", dropState) +
            sec("Dispatcher: Inconsistent event (the events the system refused)", bad) +
            sec("Dispatcher: cancel / reject", canc) +
            sec("Touches received by app windows (no MOVE, TEXTRA excluded)", game) +
            "== TEXTRA injected events (newest last; empty = nothing injected since the service started) ==\n${ours.ifEmpty { "(none)" }}\n"
    } catch (t: Throwable) { "log capture failed: ${t.javaClass.simpleName}: ${t.message}" }

    /** One line for the Input status screen: monitor state and how many real fingers it currently sees. */
    fun monitorReport(): String = "$monitorStatus | real fingers seen now: ${realPtrs.size} | frames seen: $monitorEvents | rot=$rot screen=${natW.toInt()}x${natH.toInt()} $displayNote"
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
        if (monitorStatus.startsWith("running") || monitorStatus == "starting") return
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
                if (monitor == null) {
                    // The shell identity of this phone may not hold MONITOR_INPUT. Fallback: read the touchscreen's raw events
                    // (/dev/input/eventN, readable by the shell group, the same source `getevent` uses).
                    val why = errs.toString()
                    try { runRawTouch() }
                    catch (t: Throwable) { monitorStatus = "failed: gesture monitor: $why | raw touch: ${t.javaClass.simpleName} ${t.cause?.message ?: t.message}" }
                    return@Thread
                }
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

    // ---- raw touchscreen reader (fallback real-finger source) ---------------------------------------------------------------
    private class TouchDev(val path: String, val minX: Int, val maxX: Int, val minY: Int, val maxY: Int, val slots: Int)
    private class DevBlock { var path = ""; var direct = false; var minX = 0; var maxX = -1; var minY = 0; var maxY = -1; var slotMax = -1 }
    @Volatile private var natW = 0f
    @Volatile private var natH = 0f
    @Volatile private var rot = 0
    private var displayNote = ""
    private var lastDisplayRefresh = 0L
    private var windowManager: Any? = null

    private fun findTouchDevice(): TouchDev {
        val out = run(5, "getevent", "-lp")
        val blocks = ArrayList<DevBlock>(); var cur: DevBlock? = null
        val rx = Regex("min\\s+(-?\\d+),\\s*max\\s+(-?\\d+)")
        for (line in out.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("add device")) { cur = DevBlock().also { blocks.add(it); it.path = t.substringAfter(": ").trim() }; continue }
            val b = cur ?: continue
            val m = rx.find(t)
            when {
                t.contains("INPUT_PROP_DIRECT") -> b.direct = true
                t.contains("ABS_MT_POSITION_X") && m != null -> { b.minX = m.groupValues[1].toInt(); b.maxX = m.groupValues[2].toInt() }
                t.contains("ABS_MT_POSITION_Y") && m != null -> { b.minY = m.groupValues[1].toInt(); b.maxY = m.groupValues[2].toInt() }
                t.contains("ABS_MT_SLOT") && m != null -> b.slotMax = m.groupValues[2].toInt()
            }
        }
        val ok = blocks.filter { it.maxX > 0 && it.maxY > 0 && it.slotMax >= 0 }
        val best = ok.filter { it.direct }.ifEmpty { ok }.maxByOrNull { it.maxX.toLong() * it.maxY }
            ?: throw IllegalStateException("no multi-touch screen found in `getevent -lp` (${blocks.size} devices)")
        return TouchDev(best.path, best.minX, best.maxX, best.minY, best.maxY, (best.slotMax + 1).coerceIn(1, 32))
    }

    /** Current display rotation and size, read from the window manager (hidden API, fine for the shell-identity process). */
    private fun refreshDisplay(dev: TouchDev) {
        val now = SystemClock.uptimeMillis()
        if (now - lastDisplayRefresh < 250 && natW > 0f) return
        lastDisplayRefresh = now
        try {
            if (windowManager == null) {
                val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "window") as android.os.IBinder
                windowManager = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
            }
            val w = windowManager!!
            rot = (w.javaClass.getMethod("getDefaultDisplayRotation").invoke(w) as Int) and 3
            val pt = android.graphics.Point()
            w.javaClass.getMethod("getBaseDisplaySize", Int::class.javaPrimitiveType, android.graphics.Point::class.java).invoke(w, 0, pt)
            val lo = minOf(pt.x, pt.y).toFloat(); val hi = maxOf(pt.x, pt.y).toFloat()
            // natural (rotation 0) orientation follows the touch panel's own shape
            if (dev.maxX <= dev.maxY) { natW = lo; natH = hi } else { natW = hi; natH = lo }
            displayNote = ""
        } catch (t: Throwable) {
            if (natW <= 0f) {   // fallback: `wm size` (natural orientation), rotation unknown = 0
                val m = Regex("(\\d+)x(\\d+)").find(run(3, "wm", "size"))
                if (m != null) {
                    val a = m.groupValues[1].toFloat(); val b = m.groupValues[2].toFloat()
                    if (dev.maxX <= dev.maxY) { natW = minOf(a, b); natH = maxOf(a, b) } else { natW = maxOf(a, b); natH = minOf(a, b) }
                }
            }
            displayNote = "rotation unknown (${t.javaClass.simpleName})"
        }
    }

    /** Blocks forever: follows every finger on the touchscreen and keeps [realPtrs] (id -> x,y in display pixels) up to date. */
    private fun runRawTouch() {
        val dev = findTouchDevice()
        val sz = if (android.os.Process.is64Bit()) 24 else 16          // struct input_event: timeval + u16 type + u16 code + s32 value
        val off = sz - 8
        val n = dev.slots
        val tid = IntArray(n) { -1 }; val rawX = IntArray(n); val rawY = IntArray(n)
        val idByTid = HashMap<Int, Int>()
        var slot = 0
        java.io.FileInputStream(dev.path).use { ins ->
            monitorStatus = "running (raw touch ${dev.path})"
            val chunk = ByteArray(sz * 64)
            val bb = java.nio.ByteBuffer.wrap(chunk).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            while (true) {
                val len = ins.read(chunk)
                if (len <= 0) break
                var i = 0
                while (i + sz <= len) {
                    val type = bb.getShort(i + off).toInt() and 0xFFFF
                    val code = bb.getShort(i + off + 2).toInt() and 0xFFFF
                    val value = bb.getInt(i + off + 4)
                    i += sz
                    if (type == 3) {                                    // EV_ABS
                        when (code) {
                            0x2f -> slot = value.coerceIn(0, n - 1)     // ABS_MT_SLOT
                            0x39 -> tid[slot] = value                   // ABS_MT_TRACKING_ID (-1 = finger lifted)
                            0x35 -> rawX[slot] = value                  // ABS_MT_POSITION_X
                            0x36 -> rawY[slot] = value                  // ABS_MT_POSITION_Y
                        }
                    } else if (type == 0 && code == 0) {                // EV_SYN / SYN_REPORT: one complete frame
                        refreshDisplay(dev)
                        val present = (0 until n).filter { tid[it] >= 0 }
                        val live = present.map { tid[it] }.toSet()
                        idByTid.keys.retainAll(live)                    // same rule as Android's input reader: lowest free pointer id
                        for (sl in present) if (tid[sl] !in idByTid) {
                            val free = (0 until INJECT_BASE).firstOrNull { it !in idByTid.values } ?: continue
                            idByTid[tid[sl]] = free
                        }
                        val nowPtrs = HashMap<Int, FloatArray>()
                        for (sl in present) {
                            val id = idByTid[tid[sl]] ?: continue
                            val nx = (rawX[sl] - dev.minX) * natW / (dev.maxX - dev.minX + 1f)
                            val ny = (rawY[sl] - dev.minY) * natH / (dev.maxY - dev.minY + 1f)
                            nowPtrs[id] = when (rot) {
                                1 -> floatArrayOf(ny, natW - nx)
                                2 -> floatArrayOf(natW - nx, natH - ny)
                                3 -> floatArrayOf(natH - ny, nx)
                                else -> floatArrayOf(nx, ny)
                            }
                        }
                        for (k in realPtrs.keys.toList()) if (k !in nowPtrs) realPtrs.remove(k)
                        for ((k, v) in nowPtrs) realPtrs[k] = v
                        monitorEvents++
                    }
                }
            }
        }
        monitorStatus = "failed: raw touch stream ended"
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
        if (merge && monitorStatus.startsWith("running")) {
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
            } else if (masked == MotionEvent.ACTION_MOVE) {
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
            if (action != MotionEvent.ACTION_MOVE) {
                val xy = (0 until n).joinToString(" ") { "${xs[it].toInt()},${ys[it].toInt()}" }
                note("${SystemClock.uptimeMillis() % 100000} ${actionName(action)} ids=${ids.joinToString(",")} xy=$xy real=${realPtrs.keys.sorted().joinToString(",")} merge=$merge device=${if (merge) realTouchDeviceId else 0} ok=$ok")
                if ((action and MotionEvent.ACTION_MASK).let { it == 0 || it == 1 || it == 3 })
                    synchronized(keyTrace) { if (keyTrace.size >= 16) keyTrace.removeFirst(); keyTrace.addLast("${SystemClock.uptimeMillis() % 100000} ${actionName(action)} ids=${ids.joinToString(",")} xy=$xy ok=$ok") }
            }
            else if (++moveCount % 50 == 0) note("${SystemClock.uptimeMillis() % 100000} MOVE x50 (ours) ids=${ids.joinToString(",")}")
            error = if (ok) "" else "InputDispatcher rejected the event (action=$action, pointers=$n, ids=${ids.joinToString()})"
            ok
        } catch (t: Throwable) {
            error = "inject failed: ${t.cause?.javaClass?.simpleName ?: t.javaClass.simpleName}: ${t.cause?.message ?: t.message}"
            false
        } finally { ev.recycle() }
    }
}
