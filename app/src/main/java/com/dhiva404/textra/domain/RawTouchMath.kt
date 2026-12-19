package com.dhiva404.textra.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure maths for "raw touch" injection: writing Linux input_event records straight into the touchscreen's own
 * /dev/input/eventN node, so the phone's input reader sees our finger as one more finger of the SAME touchscreen
 * (one consistent multi-touch stream, exactly like a real extra finger). Kept free of Android classes so it is unit-testable.
 */
object RawTouchMath {
    const val EV_SYN = 0; const val EV_KEY = 1; const val EV_ABS = 3
    const val SYN_REPORT = 0
    const val BTN_TOUCH = 0x14a
    const val ABS_MT_SLOT = 0x2f
    const val ABS_MT_TOUCH_MAJOR = 0x30
    const val ABS_MT_POSITION_X = 0x35
    const val ABS_MT_POSITION_Y = 0x36
    const val ABS_MT_TRACKING_ID = 0x39
    const val ABS_MT_PRESSURE = 0x3a

    /** Display pixels (current rotation) -> raw panel units. Exact inverse of the mapping used by the real-finger reader. */
    fun displayToRaw(
        x: Float, y: Float, rot: Int, natW: Float, natH: Float,
        minX: Int, maxX: Int, minY: Int, maxY: Int,
    ): IntArray {
        val nx: Float; val ny: Float
        when (rot and 3) {
            1 -> { ny = x; nx = natW - y }
            2 -> { nx = natW - x; ny = natH - y }
            3 -> { ny = natH - x; nx = y }
            else -> { nx = x; ny = y }
        }
        val rx = minX + nx * (maxX - minX + 1f) / natW
        val ry = minY + ny * (maxY - minY + 1f) / natH
        return intArrayOf(rx.toInt().coerceIn(minX, maxX), ry.toInt().coerceIn(minY, maxY))
    }

    /** Raw panel units -> display pixels (same formula as InputService.runRawTouch). Used by the tests. */
    fun rawToDisplay(
        rawX: Int, rawY: Int, rot: Int, natW: Float, natH: Float,
        minX: Int, maxX: Int, minY: Int, maxY: Int,
    ): FloatArray {
        val nx = (rawX - minX) * natW / (maxX - minX + 1f)
        val ny = (rawY - minY) * natH / (maxY - minY + 1f)
        return when (rot and 3) {
            1 -> floatArrayOf(ny, natW - nx)
            2 -> floatArrayOf(natW - nx, natH - ny)
            3 -> floatArrayOf(natH - ny, nx)
            else -> floatArrayOf(nx, ny)
        }
    }

    /** Tracking ids of our fingers live far away from the small ids a touch driver hands out (0, 1, 2 ...). */
    fun trackingId(counter: Int): Int = 20000 + (counter and 0x3fff)

    /** Collects events and serialises them as `struct input_event[]` (timeval is left 0: the kernel stamps injected events itself). */
    class Frame(private val is64: Boolean) {
        private val evs = ArrayList<IntArray>()
        fun add(type: Int, code: Int, value: Int): Frame { evs.add(intArrayOf(type, code, value)); return this }
        fun abs(code: Int, value: Int) = add(EV_ABS, code, value)
        fun sync() = add(EV_SYN, SYN_REPORT, 0)
        val size get() = evs.size
        fun bytes(): ByteArray {
            val sz = if (is64) 24 else 16
            val off = sz - 8
            val bb = ByteBuffer.allocate(sz * evs.size).order(ByteOrder.LITTLE_ENDIAN)
            for ((i, e) in evs.withIndex()) {
                bb.putShort(i * sz + off, e[0].toShort()); bb.putShort(i * sz + off + 2, e[1].toShort()); bb.putInt(i * sz + off + 4, e[2])
            }
            return bb.array()
        }
    }
}
