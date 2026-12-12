package com.dhiva404.textra.input

import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import org.lsposed.hiddenapibypass.HiddenApiBypass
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
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        try {
            val cls = Class.forName("android.hardware.input.InputManager")
            manager = cls.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
            inject = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        } catch (t: Throwable) {
            error = "InputManager unavailable: ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    override fun destroy() { System.exit(0) }

    override fun lastError(): String = error

    override fun injectTouch(action: Int, ids: IntArray, xs: FloatArray, ys: FloatArray, downTime: Long, eventTime: Long): Boolean {
        val m = manager; val fn = inject
        if (m == null || fn == null) return false
        val n = ids.size
        if (n == 0 || xs.size != n || ys.size != n) { error = "Bad pointer arrays"; return false }
        val props = Array(n) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = ys[i]; pressure = 1f; size = 1f } }
        val ev = MotionEvent.obtain(
            downTime, if (eventTime == 0L) SystemClock.uptimeMillis() else eventTime, action, n, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        return try {
            // mode 0 = INJECT_INPUT_EVENT_MODE_ASYNC
            val r = fn.invoke(m, ev, 0)
            error = ""
            (r as? Boolean) ?: true
        } catch (t: Throwable) {
            error = "inject failed: ${t.cause?.javaClass?.simpleName ?: t.javaClass.simpleName}: ${t.cause?.message ?: t.message}"
            false
        } finally { ev.recycle() }
    }
}
