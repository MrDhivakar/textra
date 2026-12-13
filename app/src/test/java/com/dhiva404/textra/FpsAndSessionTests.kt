package com.dhiva404.textra

import android.view.KeyEvent
import com.dhiva404.textra.domain.*
import org.junit.Assert.*
import org.junit.Test

private const val PENDING = "9223372036854775807"

/** 60 frames at 16.67 ms ending at [endNs]. */
private fun latency(endNs: Long, frames: Int = 60, stepNs: Long = 16_666_667L): String = buildString {
    appendLine("16666666")
    for (i in 0 until frames) { val t = endNs - (frames - 1 - i) * stepNs; appendLine("$t\t$t\t$t") }
}

class FpsParserTest {
    @Test fun sixtyFpsIsMeasuredAsSixty() {
        val now = 100_000_000_000L
        val f = FpsParser.fps(latency(now - 5_000_000), now)!!
        assertEquals(60.0, f, 1.5)
    }
    @Test fun idleLayerIsZeroNotAGuess() {
        val now = 100_000_000_000L
        assertEquals(0.0, FpsParser.fps(latency(now - 10_000_000_000L), now)!!, 0.0)
    }
    @Test fun noRowsOrPendingRowsGiveNull() {
        assertNull(FpsParser.fps("", 1)); assertNull(FpsParser.fps("16666666\n", 1))
        assertNull(FpsParser.fps("16666666\n$PENDING\t$PENDING\t$PENDING\n", 1))
        assertNull(FpsParser.fps("16666666\n0\t0\t0\n", 1))
    }
    @Test fun pendingRowsAreIgnored() {
        val now = 50_000_000_000L
        val out = latency(now) + "$PENDING\t$PENDING\t$PENDING\n"
        assertEquals(60.0, FpsParser.fps(out, now)!!, 1.5)
    }
    @Test fun singleFrameInWindowIsNotEnough() {
        val now = 50_000_000_000L
        assertNull(FpsParser.fps("16666666\n$now\t$now\t$now\n", now))
    }
    @Test fun garbageLinesAreSkipped() {
        val now = 50_000_000_000L
        assertEquals(60.0, FpsParser.fps("header\nnot a row\n" + latency(now).lines().drop(1).joinToString("\n"), now)!!, 1.5)
    }
    @Test fun packageValidation() {
        assertTrue(FpsParser.isValidPackage("com.game.pubg_x1"))
        assertFalse(FpsParser.isValidPackage("com.game; reboot")); assertFalse(FpsParser.isValidPackage("")); assertFalse(FpsParser.isValidPackage("a b"))
    }
    @Test fun layerPickingPrefersGameSurface() {
        val list = """
            Background for SurfaceView[com.game/com.game.Main]#12
            com.game/com.game.Main#0
            SurfaceView[com.game/com.game.Main](BLAST)#12
            com.other/com.other.A#3
        """.trimIndent()
        assertEquals("SurfaceView[com.game/com.game.Main](BLAST)#12", FpsParser.pickLayer(list, "com.game"))
        assertEquals("com.other/com.other.A#3", FpsParser.pickLayer(list, "com.other"))
        assertNull(FpsParser.pickLayer(list, "com.missing")); assertNull(FpsParser.pickLayer(list, "bad pkg"))
    }
}

class SessionTest {
    private fun s(vararg t: Triple<Float?, Int?, Long>) = GameSession("com.g", 0, 600_000, t.mapIndexed { i, x -> SessionSample(i * 10_000L, x.first, x.second, x.third) })

    @Test fun summaries() {
        val g = s(Triple(30f, 80, 2000L), Triple(38.5f, 77, 1500L), Triple(36f, 74, 1800L))
        assertEquals(38.5f, g.maxTempC!!, 0f); assertEquals(6, g.batteryDropPct); assertEquals(1500L, g.minRamMb); assertEquals(600_000L, g.durationMs)
        assertNull(g.avgFps)
    }
    @Test fun chargingOrUnknownBatteryGivesNoDrop() {
        assertNull(s(Triple(30f, 50, 1L), Triple(30f, 60, 1L)).batteryDropPct)
        assertNull(s(Triple(30f, null, 1L)).batteryDropPct)
    }
    @Test fun roundTripKeepsNulls() {
        val g = GameSession("com.g", 10, 20, listOf(SessionSample(1, null, null, 5, null), SessionSample(2, 31.5f, 90, 7, 58f)))
        val back = SessionJson.fromJson(SessionJson.toJson(listOf(g))).single()
        assertEquals(g, back)
    }
    @Test fun garbageAndLimits() {
        assertTrue(SessionJson.fromJson(null).isEmpty()); assertTrue(SessionJson.fromJson("x").isEmpty())
        val many = (1..40).map { GameSession("p$it", it.toLong(), it + 1L, emptyList()) }
        assertEquals(SessionJson.MAX_SESSIONS, SessionJson.fromJson(SessionJson.toJson(many)).size)
    }
}

class GamepadLayoutTest {
    private val stick = MappingElement(type = ElementType.JOYSTICK, label = "Move")
    private val jump = MappingElement(type = ElementType.TAP, label = "Jump")
    private val fire = MappingElement(type = ElementType.HOLD, label = "Fire")

    @Test fun dpadAndButtonsAreMapped() {
        val b = DefaultGamepadLayout.apply(listOf(stick, jump, fire))
        assertEquals(Direction.UP, b.first { it.keyCode == KeyEvent.KEYCODE_DPAD_UP }.direction)
        assertEquals(jump.uid, b.first { it.keyCode == KeyEvent.KEYCODE_BUTTON_A }.elementUid)
        assertEquals(2, b.count { it.elementUid == fire.uid })            // R1 and R2
        assertTrue(b.none { it.elementUid == "Crouch" })
    }
    @Test fun mergeKeepsKeyboardBindingsAndReplacesOldGamepadOnes() {
        val kb = KeyBinding(keyCode = KeyEvent.KEYCODE_W, elementUid = stick.uid, direction = Direction.UP)
        val oldPad = KeyBinding(keyCode = KeyEvent.KEYCODE_BUTTON_A, elementUid = "gone")
        val out = DefaultGamepadLayout.merge(listOf(kb, oldPad), listOf(stick, jump))
        assertTrue(kb in out); assertTrue(oldPad !in out)
        assertEquals(1, out.count { it.keyCode == KeyEvent.KEYCODE_BUTTON_A })
    }
}
