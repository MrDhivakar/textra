package com.dhiva404.textra.input

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import com.dhiva404.textra.domain.InjectionPacing
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

object ShizukuHelper {
    const val PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE = 4041

    fun isInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PACKAGE, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    fun isRunning(): Boolean = try { Shizuku.pingBinder() } catch (e: Throwable) { false }

    fun hasPermission(): Boolean = try {
        isRunning() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    fun state(ctx: Context): ShizukuState = when {
        isRunning() -> if (hasPermission()) ShizukuState.READY else ShizukuState.NO_PERMISSION
        isInstalled(ctx) -> ShizukuState.NOT_RUNNING
        else -> ShizukuState.NOT_INSTALLED
    }

    /** Starts a process with shell identity through Shizuku (Shizuku.newProcess is private in API 13, so it is called by reflection). */
    private fun newShellProcess(cmd: Array<String>): Process {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        return m.invoke(null, cmd, null, null) as Process
    }

    /** Starts TEXTRA's input service (PipeMain) as a shell-identity process and returns the pipe to it. */
    fun startPipeService(pkg: String): PipeInputService = PipeInputService(newShellProcess(arrayOf(
        "sh", "-c", "CLASSPATH=\$(pm path $pkg | head -1 | cut -d: -f2) exec app_process /system/bin $pkg.input.PipeMain 2>/data/local/tmp/textra_input.err",
    )))

    /** Diagnostics only: runs one command with shell rights through Shizuku and returns its output ("" on failure). */
    private fun shell(vararg cmd: String): String = try {
        val p = newShellProcess(arrayOf(*cmd))
        val text = p.inputStream.bufferedReader().use { it.readText() }
        runCatching { p.destroy() }
        text
    } catch (t: Throwable) { "shell failed: ${t.javaClass.simpleName}: ${t.cause?.message ?: t.message}" }

    /** Diagnostics only: builds InputService the way the Shizuku starter does (prints the real exception), then lists the process and Shizuku log lines. */
    fun recentServiceLog(pkg: String): String {
        val selfTest = shell("sh", "-c", "CLASSPATH=\$(pm path $pkg | head -1 | cut -d: -f2) app_process /system/bin $pkg.input.DiagMain 2>&1")
            .lines().filter { it.isNotBlank() }.take(14).joinToString("\n") { it.take(200) }
        val pipeTest = shell("sh", "-c", "echo H | CLASSPATH=\$(pm path $pkg | head -1 | cut -d: -f2) app_process /system/bin $pkg.input.PipeMain 2>&1")
            .lines().filter { it.isNotBlank() }.take(10).joinToString("\n") { it.take(200) }
        val stderr = shell("cat", "/data/local/tmp/textra_input.err").lines().filter { it.isNotBlank() }.takeLast(10).joinToString("\n") { it.take(200) }
        val procs = shell("ps", "-A").lines().filter { it.contains("textra") }.joinToString("\n") { it.trim().take(100) }
        val keys = listOf("UserService", "ServiceStarter", "AndroidRuntime", "FATAL EXCEPTION", "InputService", "ShizukuServer", "$pkg:input")
        val log = shell("logcat", "-d", "-t", "5000").lines().filter { l -> keys.any { l.contains(it) } }
            .takeLast(8).joinToString("\n") { it.take(200) }
        return ("Self-test:\n" + selfTest.ifBlank { "(no output)" } + "\nPipe test:\n" + pipeTest.ifBlank { "(no output)" } +
            "\nService stderr:\n" + stderr.ifBlank { "(empty)" } + "\nProcesses:\n" + procs.ifBlank { "(none)" } + "\nLog:\n" + log.ifBlank { "(none)" }).take(3000)
    }

    /** Shizuku server API version (Settings > Service monitoring), -1 when unknown. */
    fun serverVersion(): Int = try { if (isRunning()) Shizuku.getVersion() else -1 } catch (e: Throwable) { -1 }

    fun requestPermission() { try { Shizuku.requestPermission(REQUEST_CODE) } catch (_: Throwable) {} }

    /** uid of the Shizuku server: 2000 = started via ADB (shell), 0 = root, -1 = unknown. */
    fun serverUid(): Int = try { if (isRunning()) Shizuku.getUid() else -1 } catch (e: Throwable) { -1 }
}

/**
 * Real multi-touch backend. Keeps the set of pointers that are down and sends every change as one MotionEvent
 * (ACTION_DOWN, ACTION_POINTER_DOWN, ACTION_MOVE, ACTION_POINTER_UP, ACTION_UP, ACTION_CANCEL) through
 * [InputService], which runs with Shizuku's authorized privileges. No root, no exploits.
 */
class ShizukuBackend(private val ctx: Context) : InputBackend {
    override val name = "Shizuku"

    private data class Ptr(var x: Float, var y: Float)
    private val mutex = Mutex()
    private val ptrs = LinkedHashMap<Int, Ptr>()
    private var downTime = 0L
    private val ANCHOR = -7777
    private fun screenPx(): Pair<Float, Float> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val p = android.graphics.Point()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(p)
        return p.x.toFloat() to p.y.toFloat()
    }
    /** Parks the anchor finger (see InjectionPacing.anchor). Cheap no-op when it is already down. */
    suspend fun ensureAnchor() {
        withContext(NonCancellable) {
            mutex.withLock {
                if (!InjectionPacing.anchor || !isAvailable()) return@withLock
                val (w, h) = screenPx()
                // position or screen rotation changed: lift the old anchor, park a new one
                if (ANCHOR in ptrs && anchorKey != "${InjectionPacing.anchorPos}:${w.toInt()}x${h.toInt()}") up(ANCHOR)
                if (ANCHOR !in ptrs) parkAnchor()
            }
        }
    }
    private var anchorKey = ""
    /**
     * The anchor must sit INSIDE the game window: at the very bottom edge it landed on the system navigation bar, which does not
     * split touches, so none of the later taps were delivered to the game (log: 100+ injected taps, none received by the game).
     */
    private fun anchorXY(w: Float, h: Float): Pair<Float, Float> {
        val top = (h * 0.045f).coerceAtLeast(40f)
        return when (InjectionPacing.anchorPos) {
            1 -> (w * 0.30f) to top
            2 -> (w * 0.70f) to top
            3 -> (w - 3f) to (h - 3f)
            else -> (w * 0.50f) to top
        }
    }
    private suspend fun parkAnchor() {
        val (w, h) = screenPx(); val (x, y) = anchorXY(w, h)
        if (down(ANCHOR, x, y) is InjectionResult.Success) anchorKey = "${InjectionPacing.anchorPos}:${w.toInt()}x${h.toInt()}"
    }
    suspend fun releaseAnchor() { withContext(NonCancellable) { mutex.withLock { if (ANCHOR in ptrs) up(ANCHOR) } } }
    private val autoId = AtomicInteger(1000)
    /** Caller pointer id -> real Android pointer id. InputDispatcher rejects ids outside 0..31 ("malformed motion event"). */
    private val slots = HashMap<Int, Int>()
    @Volatile private var service: PipeInputService? = null
    /** Second process for slow read-only queries (dumpsys), so they can never delay touch events. */
    @Volatile private var aux: PipeInputService? = null
    @Volatile var lastError: String = ""; private set
    /** SystemClock.elapsedRealtime() when the input service connected, 0 when not connected (Settings > Service monitoring). */
    @Volatile var connectedAt: Long = 0L; private set

    override fun isAvailable(): Boolean { val s = service; return s != null && !s.dead && ShizukuHelper.hasPermission() }

    private fun slow(): PipeInputService? = aux?.takeIf { !it.dead } ?: service

    /** Raw SurfaceFlinger latency table of [pkg] (see InputService.surfaceLatency). Returns output to error text. */
    suspend fun surfaceLatency(pkg: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext "" to "Shizuku input service is not connected"
        try { s.surfaceLatency(pkg) to s.lastError() } catch (t: Throwable) { "" to "Shizuku service error: ${t.message}" }
    }

    /** Package name of the app in front, read by the Shizuku service. Empty when unknown / not connected. */
    suspend fun foregroundPackage(): String = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext ""
        try { s.foregroundPackage() } catch (_: Throwable) { "" }
    }

    suspend fun servicePid(): Int = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext -1
        try { s.servicePid() } catch (_: Throwable) { -1 }
    }

    /** "Show touches" / "Pointer location" developer overlays (only these two keys are accepted by the service). */
    suspend fun setTouchOverlay(key: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext false
        try { s.setSystemSetting(key, if (on) 1 else 0) } catch (_: Throwable) { false }
    }

    /** Account space operations (see InputService.cloneOp). Returns output to error text. */
    suspend fun cloneOp(op: String, user: Int, arg: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext "" to "Shizuku is not connected. Open Activation first."
        try { s.cloneOp(op, user, arg) to "" } catch (t: Throwable) { "" to "Shizuku service error: ${t.message}" }
    }

    /** State of the real-finger monitor inside the service (needed so a repeat tap does not cancel the game's own joystick). */
    suspend fun monitorReport(): String = withContext(Dispatchers.IO) {
        val s = service?.takeIf { !it.dead } ?: return@withContext "service not connected"
        try { s.monitorReport() } catch (t: Throwable) { "unknown (${t.message})" }
    }

    /** Debug capture: recent injected events + Android's input dispatcher lines (see InputService.inputLog). */
    suspend fun inputLog(): String = withContext(Dispatchers.IO) {
        val s = service?.takeIf { !it.dead } ?: return@withContext "service not connected"   // the injecting process holds the trace, not the aux one
        try { s.inputLog() } catch (t: Throwable) { "capture failed: ${t.message}" }
    }

    /** Aggregate CPU jiffies line of /proc/stat, "" when unknown. */
    suspend fun cpuStat(): String = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext ""
        try { s.cpuStat() } catch (_: Throwable) { "" }
    }

    suspend fun cleanRam(): Boolean = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext false
        try { s.cleanRam(); true } catch (_: Throwable) { false }
    }

    suspend fun forceStop(pkg: String): Boolean = withContext(Dispatchers.IO) {
        val s = slow() ?: return@withContext false
        try { s.forceStop(pkg) } catch (_: Throwable) { false }
    }

    private val connectMutex = Mutex()

    override suspend fun connect(): Boolean = connectMutex.withLock {
        if (isAvailable()) return@withLock true
        if (!ShizukuHelper.hasPermission()) { lastError = "Shizuku is not running or TEXTRA is not authorized"; return@withLock false }
        service?.destroy(); aux?.destroy(); service = null; aux = null; connectedAt = 0L
        try {
            val svc = withContext(Dispatchers.IO) { ShizukuHelper.startPipeService(ctx.packageName) }
            val ok = coroutineScope {
                val ping = async(Dispatchers.IO) { runCatching { svc.ping() }.getOrDefault(false) }
                val r = withTimeoutOrNull(15000) { ping.await() } ?: false
                if (!r) svc.destroy()   // also unblocks the pending read
                r
            }
            if (!ok) {
                val log = withContext(Dispatchers.IO) { ShizukuHelper.recentServiceLog(ctx.packageName) }
                lastError = "Timed out starting TEXTRA input service [pipe v7] (15 s)." + if (log.isBlank()) "" else "\n$log"
                return@withLock false
            }
            service = svc; connectedAt = SystemClock.elapsedRealtime()
            // Slow queries get their own process; started in the background, optional.
            Thread {
                try { val a = ShizukuHelper.startPipeService(ctx.packageName); if (a.ping()) aux = a else a.destroy() } catch (_: Throwable) {}
            }.apply { isDaemon = true }.start()
            true
        } catch (t: Throwable) { lastError = "Could not start the input service: ${t.javaClass.simpleName}: ${t.message}"; false }
    }

    override suspend fun disconnect() {
        cancelAll()
        service?.destroy(); aux?.destroy()
        service = null; aux = null; connectedAt = 0L
    }

    override fun getCapabilities(): BackendCapabilities {
        val ok = isAvailable()
        return BackendCapabilities(
            canTap = ok, canSwipe = ok, canContinuousTouch = ok, canMultiTouch = ok, maxSimultaneousPointers = if (ok) 10 else 0,
            notes = if (ok) "Pointer events go through InputManager.injectInputEvent via Shizuku. Not verified on every device/OEM; if a game ignores injected touches it cannot be forced."
            else lastError.ifBlank { "Start Shizuku, authorize TEXTRA and press Connect (see Shizuku setup)." },
        )
    }

    // ---- low level: must be called with mutex held
    /** [sync] = wait for the dispatcher's answer even in Competitive mode (needed when the answer decides the next step). */
    private suspend fun send(action: Int, sync: Boolean = false, real: List<RealTouches.P> = emptyList()): InjectionResult = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext InjectionResult.Failed("Shizuku input service is not connected")
        // ptrs is keyed by the CALLER's pointer id (e.g. 1000), while the system needs the real slot id (0..31).
        // Read both from the same entry so the two can never get out of step (this was the NullPointerException).
        val entries = ptrs.entries.toList()
        if (entries.isEmpty()) return@withContext InjectionResult.Failed("No pointer is down")
        // Merge mode: the user's own fingers come first in the event (same ids they really have), ours after them. The pointer index
        // inside POINTER_DOWN / POINTER_UP was computed among OUR pointers, so it moves up by the number of real ones.
        val r = real.size
        val masked = action and MotionEvent.ACTION_MASK
        val act = if (r > 0 && (masked == MotionEvent.ACTION_POINTER_DOWN || masked == MotionEvent.ACTION_POINTER_UP))
            masked or ((((action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT) + r) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        else action
        val ids = IntArray(r + entries.size) { if (it < r) real[it].id else slots[entries[it - r].key] ?: (INJECT_ID_BASE + it) }
        val xs = FloatArray(r + entries.size) { if (it < r) real[it].x else entries[it - r].value.x }
        val ys = FloatArray(r + entries.size) { if (it < r) real[it].y else entries[it - r].value.y }
        try {
            val flags = (if (InjectionPacing.competitive && !sync) InjectionPacing.ASYNC_FLAG else 0) or (if (InjectionPacing.merge) InjectionPacing.MERGE_FLAG else 0)
            if (s.injectTouch(act or flags, ids, xs, ys, downTime, SystemClock.uptimeMillis())) InjectionResult.Success
            else InjectionResult.Failed(s.lastError().ifBlank { "Injection rejected by the system (check Developer options > \"USB debugging (Security settings)\" on Xiaomi/HyperOS)" }.also { lastError = it })
        } catch (t: Throwable) {
            lastError = "Shizuku service error: ${t.javaClass.simpleName}: ${t.message}"
            InjectionResult.Failed(lastError)
        }
    }

    /** The user's fingers that are on TEXTRA's controls right now (merge mode only). */
    private fun realFingers(): List<RealTouches.P> = if (InjectionPacing.merge) RealTouches.snapshot() else emptyList()

    private fun indexOf(id: Int) = ptrs.keys.indexOf(id)

    private suspend fun down(id: Int, x: Float, y: Float): InjectionResult {
        if (id in ptrs) return InjectionResult.Failed("Pointer $id already down")
        if (ptrs.size >= MAX_POINTERS) return InjectionResult.Unsupported("At most $MAX_POINTERS simultaneous pointers")
        // Pointer ids 20..31 only: a real finger uses ids 0..9, and the game must never see the same id from two sources
        // (that made it treat our tap and your own finger as one finger: the other finger stopped working until the tap ended).
        if (id != ANCHOR && InjectionPacing.anchor && ANCHOR !in ptrs) parkAnchor()   // never let a tap be the lone DOWN
        val slot = (INJECT_ID_BASE until MAX_SLOT).firstOrNull { it !in slots.values } ?: return InjectionResult.Unsupported("No free pointer slot")
        slots[id] = slot
        if (ptrs.isEmpty()) downTime = SystemClock.uptimeMillis()   // start of OUR gesture; was never set (events carried downTime=0)
        ptrs[id] = Ptr(x, y)
        val pointerDown = MotionEvent.ACTION_POINTER_DOWN or (indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val real = realFingers()
        val r = try {
            // POINTER_DOWN needs at least 2 pointers in the event (the system rejects it otherwise). With the user's fingers listed
            // next to ours it is valid and does NOT restart the gesture, so the joystick / buttons / camera keep working.
            if (ptrs.size + real.size > 1) send(pointerDown, sync = InjectionPacing.merge, real = real)
            else send(MotionEvent.ACTION_DOWN, sync = InjectionPacing.merge)
        } catch (t: Throwable) { ptrs.remove(id); slots.remove(id); throw t }
        if (r !is InjectionResult.Success) { ptrs.remove(id); slots.remove(id) }
        return r
    }

    /** Latest wanted position per pointer. Many queued moves collapse into ONE event that carries the newest positions. */
    private val pendingMoves = java.util.concurrent.ConcurrentHashMap<Int, Pair<Float, Float>>()

    private suspend fun flushMoves(id: Int): InjectionResult {
        if (id !in ptrs) { pendingMoves.remove(id); return InjectionResult.Failed("Pointer $id is not down") }
        var any = false
        for (k in pendingMoves.keys.toList()) {
            val v = pendingMoves.remove(k) ?: continue
            ptrs[k]?.let { it.x = v.first; it.y = v.second; any = true }
        }
        return if (any) send(MotionEvent.ACTION_MOVE) else InjectionResult.Success   // nothing left: an earlier move already carried it
    }

    private suspend fun up(id: Int): InjectionResult {
        if (id !in ptrs) return InjectionResult.Failed("Pointer $id is not down")
        val pointerUp = MotionEvent.ACTION_POINTER_UP or (indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val real = realFingers()
        try {
            return if (ptrs.size + real.size > 1) send(pointerUp, sync = InjectionPacing.merge, real = real)
            else send(MotionEvent.ACTION_UP, sync = InjectionPacing.merge)
        } finally { ptrs.remove(id); slots.remove(id) }
    }

    override suspend fun touchDown(pointerId: Int, x: Float, y: Float) = withContext(NonCancellable) { mutex.withLock { down(pointerId, x, y) } }
    override suspend fun touchMove(pointerId: Int, x: Float, y: Float): InjectionResult {
        pendingMoves[pointerId] = x to y
        return mutex.withLock { flushMoves(pointerId) }
    }
    override suspend fun touchUp(pointerId: Int) = withContext(NonCancellable) { mutex.withLock { up(pointerId) } }

    override suspend fun tap(x: Float, y: Float, durationMs: Long): InjectionResult {
        val id = autoId.getAndIncrement()
        // the whole life of the finger is inside try/finally: whatever cancels us, the finger is lifted
        try {
            val d = touchDown(id, x, y)
            if (d !is InjectionResult.Success) return d
            waitMs(durationMs)
            return InjectionResult.Success
        } finally { touchUp(id) }
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): InjectionResult {
        val id = autoId.getAndIncrement()
        var result: InjectionResult = InjectionResult.Success
        try {
            val d = touchDown(id, x1, y1)
            if (d !is InjectionResult.Success) return d
            val steps = (durationMs / FRAME_MS).toInt().coerceIn(1, 120)
            for (i in 1..steps) {
                delay(durationMs / steps)
                val f = i / steps.toFloat()
                result = touchMove(id, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f)
                if (result !is InjectionResult.Success) break
            }
        } finally { touchUp(id) }
        return result
    }

    /** Taps that overlap in time share one pointer stream, so they are genuinely simultaneous. */
    override suspend fun injectMultiTouch(taps: List<PointerTap>): InjectionResult {
        if (taps.isEmpty()) return InjectionResult.Failed("No targets")
        if (taps.size > MAX_POINTERS) return InjectionResult.Unsupported("At most $MAX_POINTERS simultaneous pointers")
        return coroutineScope {
            taps.map { t -> async {
                if (t.delayMs > 0) delay(t.delayMs)
                if (!t.repeat) tap(t.x, t.y, t.holdMs)
                else {
                    var last: InjectionResult = InjectionResult.Success
                    var n = 0
                    while (isActive && (t.maxCount <= 0 || n < t.maxCount)) {
                        last = tap(t.x, t.y, t.holdMs)
                        if (last !is InjectionResult.Success) break
                        n++
                        waitMs(t.intervalMs)
                    }
                    last
                }
            } }
                .awaitAll().firstOrNull { it !is InjectionResult.Success } ?: InjectionResult.Success
        }
    }

    override fun activePointers(): Int = ptrs.size - (if (ANCHOR in ptrs) 1 else 0)

    override suspend fun cancelAll() {
        mutex.withLock {
            if (InjectionPacing.merge || ANCHOR in ptrs) {   // lift one by one: CANCEL would also end the anchor / the user's fingers
                for (id in ptrs.keys.toList()) if (id != ANCHOR) runCatching { up(id) }
                if (ANCHOR in ptrs && !InjectionPacing.anchor) runCatching { up(ANCHOR) }
            } else if (ptrs.isNotEmpty()) send(MotionEvent.ACTION_CANCEL)
            if (ANCHOR !in ptrs) { ptrs.clear(); slots.clear() }
            pendingMoves.clear()
        }
    }

    private companion object { const val MAX_POINTERS = 10; const val FRAME_MS = 16L; const val MAX_SLOT = 32 }
}

/** Status-only wrapper: ADB-authorized activation means Shizuku was started through ADB (server uid 2000). */
class AdbBackend(private val shizuku: ShizukuBackend) : InputBackend by shizuku {
    override val name = "ADB (via Shizuku)"
    override fun isAvailable() = shizuku.isAvailable() && ShizukuHelper.serverUid() == 2000
    override fun getCapabilities(): BackendCapabilities {
        val base = shizuku.getCapabilities()
        return if (ShizukuHelper.serverUid() == 2000) base.copy(notes = "Shizuku is running with ADB (shell) authorization. " + base.notes)
        else base.copy(canTap = false, canSwipe = false, canContinuousTouch = false, canMultiTouch = false, maxSimultaneousPointers = 0,
            notes = "Activate TEXTRA first (Settings > Activation): Shizuku must be running via ADB.")
    }
}

private const val INJECT_ID_BASE = 20
