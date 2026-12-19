package com.dhiva404.textra

import com.dhiva404.textra.domain.RawTouchMath
import org.junit.Assert.*
import org.junit.Test

class RawTouchMathTest {
    @Test fun displayToRawIsInverseOfRawToDisplayInEveryRotation() {
        for (rot in 0..3) for (x in listOf(0f, 1f, 300.5f, 1079f)) for (y in listOf(0f, 7f, 1200.2f, 2399f)) {
            val w = if (rot == 0 || rot == 2) 1080f else 2400f
            val h = if (rot == 0 || rot == 2) 2400f else 1080f
            if (x >= w || y >= h) continue
            val raw = RawTouchMath.displayToRaw(x, y, rot, 1080f, 2400f, 0, 1079, 0, 2399)
            val back = RawTouchMath.rawToDisplay(raw[0], raw[1], rot, 1080f, 2400f, 0, 1079, 0, 2399)
            assertEquals("rot=$rot x", x, back[0], 1.01f); assertEquals("rot=$rot y", y, back[1], 1.01f)
        }
    }
    @Test fun scalesToPanelUnits() {
        val r = RawTouchMath.displayToRaw(540f, 1200f, 0, 1080f, 2400f, 0, 11999, 0, 26719)
        assertEquals(6000f, r[0].toFloat(), 12f); assertEquals(13360f, r[1].toFloat(), 12f)
    }
    @Test fun landscapeRotation3() {
        val r = RawTouchMath.displayToRaw(2000f, 100f, 3, 1080f, 2400f, 0, 1079, 0, 2399)
        assertArrayEquals(intArrayOf(100, 400), r)
    }
    @Test fun frameLayoutMatchesInputEvent() {
        val b = RawTouchMath.Frame(true).abs(RawTouchMath.ABS_MT_SLOT, 9).sync().bytes()
        assertEquals(48, b.size)
        assertEquals(3, b[16].toInt()); assertEquals(0x2f, b[18].toInt()); assertEquals(9, b[20].toInt())
        assertEquals(16, RawTouchMath.Frame(false).sync().bytes().size)
    }
    @Test fun trackingIdsStayFarFromDriverIds() {
        assertTrue(RawTouchMath.trackingId(0) >= 20000); assertEquals(RawTouchMath.trackingId(0), RawTouchMath.trackingId(0x4000))
    }
}
