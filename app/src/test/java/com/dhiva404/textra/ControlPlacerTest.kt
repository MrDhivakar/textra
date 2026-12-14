package com.dhiva404.textra

import com.dhiva404.textra.domain.*
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class ControlPlacerTest {
    private val screen = ScreenSize(2400, 1080)

    @Test fun savedControlIsKept() {
        val e = MappingElement(x = 0.3f, y = 0.5f, ctrlX = 0.9f, ctrlY = 0.2f)
        val r = ControlPlacer.place(listOf(e), screen).single()
        assertEquals(0.9f, r.ctrlX, 0f); assertEquals(0.2f, r.ctrlY, 0f)
    }

    @Test fun controlNeverCoversItsTarget() {
        val els = listOf(
            MappingElement(type = ElementType.JOYSTICK, x = 0.2f, y = 0.68f, ctrlX = 0.2f, ctrlY = 0.68f, w = 0.3f, h = 0.3f),
            MappingElement(x = 0.9f, y = 0.14f), MappingElement(x = 0.5f, y = 0.5f),
        )
        val out = ControlPlacer.place(els, screen)
        out.forEach { e ->
            assertTrue(e.hasSeparateControl)
            val d = hypot((e.ctrlX - e.x) * 2400, (e.ctrlY - e.y) * 1080)
            assertTrue("control overlaps its target: $d", d > 60f)
        }
        // targets stay exactly as saved
        assertEquals(els.map { it.x to it.y }, out.map { it.x to it.y })
    }
}
