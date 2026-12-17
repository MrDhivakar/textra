package com.dhiva404.textra.input

import android.view.MotionEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * The user's own fingers that are resting on TEXTRA's overlay controls (joystick, buttons...), with their REAL pointer ids.
 *
 * Why this exists: in "Keep my own fingers working" (merge) mode the injected taps travel on the same touchscreen device as the
 * user's fingers. Android rejects a POINTER_DOWN / POINTER_UP event that lists only ONE pointer, so a lone injected tap (e.g. the
 * repeat-tap button) was sent as a plain ACTION_DOWN / ACTION_UP. That restarts the whole gesture and CANCELS the user's fingers:
 * joystick, other buttons and camera stopped working for as long as the repeat ran. When the real pointers are listed in the same
 * event, the tap is a genuine second/third finger and the real ones keep going.
 */
object RealTouches {
    class P(val id: Int, val x: Float, val y: Float)

    /** Injected fingers use ids >= this (see ShizukuBackend); real fingers are always below it. */
    private const val INJECT_ID_BASE = 20

    private val map = ConcurrentHashMap<Int, P>()

    fun snapshot(): List<P> = if (map.isEmpty()) emptyList() else map.values.sortedBy { it.id }

    fun clear() = map.clear()

    /** Called by every overlay control for every touch event it receives. [owned] = ids this view registered (to clean up on detach). */
    fun track(e: MotionEvent, owned: MutableSet<Int>) {
        if (e.pointerCount == 0) return
        val ox = e.rawX - e.getX(0)
        val oy = e.rawY - e.getY(0)
        val am = e.actionMasked
        when (am) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                for (i in 0 until e.pointerCount) { val id = e.getPointerId(i); map.remove(id); owned.remove(id) }
            }
            else -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (id >= INJECT_ID_BASE) continue
                    map[id] = P(id, e.getX(i) + ox, e.getY(i) + oy); owned.add(id)
                }
                if (am == MotionEvent.ACTION_POINTER_UP) { val id = e.getPointerId(e.actionIndex); map.remove(id); owned.remove(id) }
            }
        }
    }

    fun forget(ids: Collection<Int>) { ids.forEach { map.remove(it) } }
}
