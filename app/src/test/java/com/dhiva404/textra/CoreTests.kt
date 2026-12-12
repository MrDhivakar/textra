package com.dhiva404.textra

import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import com.dhiva404.textra.input.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class CoordinateMapperTest {
    private val s = ScreenSize(2400, 1080)
    @Test fun roundTrip() {
        val (px, py) = CoordinateMapper.toPixels(NormPoint(0.25f, 0.75f), s)
        val n = CoordinateMapper.toNormalized(px, py, s)
        assertEquals(0.25f, n.x, 1e-4f); assertEquals(0.75f, n.y, 1e-4f)
    }
    @Test fun clampsOutOfRange() {
        val (px, py) = CoordinateMapper.toPixels(NormPoint(2f, -1f), s)
        assertEquals(2400f, px, 0.01f); assertEquals(0f, py, 0.01f)
    }
    @Test fun insetsShrinkUsableArea() {
        val (px, _) = CoordinateMapper.toPixels(NormPoint(0f, 0f), s, Insets(left = 100))
        assertEquals(100f, px, 0.01f)
    }
    @Test fun fourRotationsAreIdentity() {
        val p = NormPoint(0.2f, 0.7f)
        val r = CoordinateMapper.rotate(p, 4)
        assertEquals(p.x, r.x, 1e-5f); assertEquals(p.y, r.y, 1e-5f)
    }
    @Test fun oneRotationMovesTopLeftToTopRight() {
        val r = CoordinateMapper.rotate(NormPoint(0f, 0f), 1)
        assertEquals(1f, r.x, 1e-5f); assertEquals(0f, r.y, 1e-5f)
    }
}

class JoystickTest {
    private val cfg = JoystickConfig(deadZone = 0.2f)
    @Test fun insideDeadZoneIsZero() = assertEquals(0f, JoystickEngine.compute(cfg, 0.1f, 0.05f).magnitude, 0f)
    @Test fun fullDeflectionIsUnit() = assertEquals(1f, JoystickEngine.compute(cfg, 1f, 0f).magnitude, 1e-4f)
    @Test fun overDeflectionClamped() = assertEquals(1f, JoystickEngine.compute(cfg, 5f, 0f).magnitude, 1e-4f)
    @Test fun sensitivityScalesAxes() {
        val o = JoystickEngine.compute(JoystickConfig(deadZone = 0f, sensX = 0.5f, maxDisplacement = 1f), 1f, 0f)
        assertEquals(0.5f, o.x, 1e-4f)
    }
    @Test fun maxDisplacementLimits() {
        val o = JoystickEngine.compute(JoystickConfig(deadZone = 0f, maxDisplacement = 0.5f), 1f, 0f)
        assertEquals(0.5f, o.magnitude, 1e-4f)
    }
    @Test fun upIsNinetyDegrees() = assertEquals(90f, JoystickEngine.compute(JoystickConfig(deadZone = 0f), 0f, -1f).angleDegrees, 0.01f)
    @Test fun diagonalKeysNormalized() {
        val (x, y) = JoystickEngine.fromDirections(up = true, down = false, left = false, right = true)
        assertEquals(1f, kotlin.math.hypot(x, y), 1e-4f)
    }
    @Test fun opposingKeysCancel() = assertEquals(Pair(0f, 0f), JoystickEngine.fromDirections(false, false, true, true))
}

class SensitivityTest {
    @Test fun sideFactorApplied() {
        val p = SensitivityProfile(x = 2f, y = 1f, leftSide = 0.5f, rightSide = 1f)
        assertEquals(Pair(1f, 1f), SensitivityCalculator.apply(p, 1f, 2f, 0.2f))
        assertEquals(Pair(2f, 2f), SensitivityCalculator.apply(p, 1f, 2f, 0.8f))
    }
}

class ProfileJsonTest {
    private val profile = MappingProfile(name = "PUBG", packageName = "com.x", orientation = Orientation.LANDSCAPE)
    @Test fun roundTrip() {
        val els = listOf(MappingElement(type = ElementType.HOLD, x = 0.3f, y = 0.6f, holdMs = 900, label = "Fire"))
        val parsed = ProfileJson.parse(ProfileJson.export(profile, els))
        assertEquals("PUBG", parsed.profile.name)
        assertEquals(ElementType.HOLD, parsed.elements[0].type)
        assertEquals(0.3f, parsed.elements[0].x, 1e-5f)
        assertEquals(900L, parsed.elements[0].holdMs)
    }
    @Test(expected = ProfileFormatException::class) fun rejectsGarbage() { ProfileJson.parse("not json") }
    @Test(expected = ProfileFormatException::class) fun rejectsOutOfRange() {
        val j = ProfileJson.export(profile, listOf(MappingElement())).replace("\"x\":0.5", "\"x\":3")
        ProfileJson.parse(j)
    }
    @Test(expected = ProfileFormatException::class) fun rejectsWrongVersion() {
        ProfileJson.parse(ProfileJson.export(profile, emptyList()).replace("\"version\":2", "\"version\":9"))
    }
}

/** Records calls so cancellation and sequencing can be verified without a device. */
internal class FakeBackend : InputBackend {
    val log = mutableListOf<String>()
    override val name = "fake"
    override suspend fun connect() = true
    override suspend fun disconnect() {}
    override fun isAvailable() = true
    override fun getCapabilities() = BackendCapabilities(true, true, true, true, 10, "")
    override suspend fun tap(x: Float, y: Float, durationMs: Long) = InjectionResult.Success.also { log += "tap" }
    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) = InjectionResult.Success.also { log += "swipe" }
    override suspend fun touchDown(pointerId: Int, x: Float, y: Float) = InjectionResult.Success.also { log += "down$pointerId" }
    override suspend fun touchMove(pointerId: Int, x: Float, y: Float) = InjectionResult.Success.also { log += "move$pointerId" }
    override suspend fun touchUp(pointerId: Int) = InjectionResult.Success.also { log += "up$pointerId" }
    override suspend fun injectMultiTouch(taps: List<PointerTap>) = InjectionResult.Success.also { log += "multi${taps.size}" }
    override suspend fun cancelAll() { log += "cancelAll" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActionExecutorTest {
    private val screen = ScreenSize(1000, 500)

    @Test fun repeatTapStopsOnCancel() = runTest {
        val b = FakeBackend()
        val ex = ActionExecutor(this, { b }, { screen })
        ex.trigger("k", MappingAction.RepeatTap(NormPoint(.5f, .5f), 100))
        advanceTimeBy(350)
        ex.cancel("k")
        advanceUntilIdle()
        val n = b.log.count { it == "tap" }
        assertTrue("expected 3-5 taps, got $n", n in 3..5)
    }

    @Test fun holdReleasesPointerWhenCancelled() = runTest {
        val b = FakeBackend()
        val ex = ActionExecutor(this, { b }, { screen })
        ex.trigger("k", MappingAction.Hold(NormPoint(.5f, .5f), null))
        advanceTimeBy(1000)
        assertEquals(1, b.log.count { it.startsWith("down") })
        ex.cancel("k")
        advanceUntilIdle()
        assertEquals(1, b.log.count { it.startsWith("up") })
    }

    @Test fun sequenceRunsInOrderWithMultiTouch() = runTest {
        val b = FakeBackend()
        val ex = ActionExecutor(this, { b }, { screen })
        ex.trigger("k", MappingAction.Sequence(listOf(
            Step(MappingAction.Tap(NormPoint(0f, 0f)), 50),
            Step(MappingAction.MultiTarget(listOf(Target(NormPoint(.1f, .1f)), Target(NormPoint(.9f, .9f)))))
        )))
        advanceUntilIdle()
        assertEquals(listOf("tap", "multi2"), b.log)
    }

    @Test fun unavailableBackendIsReportedNotFaked() = runTest {
        val ex = ActionExecutor(this, { UnavailableBackend("x", "nope") }, { screen })
        ex.trigger("k", MappingAction.Tap(NormPoint(.5f, .5f))); advanceUntilIdle()
        assertTrue(ex.lastResult.value is InjectionResult.Unsupported)
    }

    @Test fun elementConversionToAction() {
        assertNull(MappingElement(type = ElementType.JOYSTICK).toAction())
        assertTrue(MappingElement(type = ElementType.SWIPE).toAction() is MappingAction.Swipe)
    }
}
