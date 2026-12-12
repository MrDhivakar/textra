package com.dhiva404.textra

import android.view.KeyEvent
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import com.dhiva404.textra.input.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class ResolutionAndRotationTest {
    @Test fun sameNormalizedPointOnDifferentResolutions() {
        val p = NormPoint(0.8f, 0.5f)
        val a = CoordinateMapper.toPixels(p, ScreenSize(2400, 1080)); val b = CoordinateMapper.toPixels(p, ScreenSize(1280, 720))
        assertEquals(1920f, a.first, 0.01f); assertEquals(1024f, b.first, 0.01f)
        assertEquals(540f, a.second, 0.01f); assertEquals(360f, b.second, 0.01f)
    }
    @Test fun portraitToLandscapeKeepsRelativePosition() {
        val p = NormPoint(0.25f, 0.75f)
        val (px, py) = CoordinateMapper.toPixels(p, ScreenSize(1080, 2400))
        val n = CoordinateMapper.toNormalized(px, py, ScreenSize(1080, 2400))
        assertEquals(p.x, n.x, 1e-4f); assertEquals(p.y, n.y, 1e-4f)
    }
    @Test fun safeAreaRoundTrip() {
        val ins = Insets(left = 90, top = 0, right = 0, bottom = 40); val s = ScreenSize(2400, 1080)
        val (px, py) = CoordinateMapper.toPixels(NormPoint(0.3f, 0.6f), s, ins)
        val n = CoordinateMapper.toNormalized(px, py, s, ins)
        assertEquals(0.3f, n.x, 1e-4f); assertEquals(0.6f, n.y, 1e-4f)
    }
    @Test fun rotationTwiceIsPointReflection() {
        val r = CoordinateMapper.rotate(NormPoint(0.2f, 0.3f), 2)
        assertEquals(0.8f, r.x, 1e-5f); assertEquals(0.7f, r.y, 1e-5f)
    }
}

class SensitivityExtraTest {
    @Test fun swipeIsScaledAroundStart() {
        val e = SensitivityCalculator.scaleSwipe(NormPoint(0.5f, 0.5f), NormPoint(0.7f, 0.5f), 2f)
        assertEquals(0.9f, e.x, 1e-5f)
    }
    @Test fun swipeClampedToScreen() = assertEquals(1f, SensitivityCalculator.scaleSwipe(NormPoint(0.5f, 0.5f), NormPoint(0.9f, 0.5f), 5f).x, 1e-5f)
    @Test fun mouseLookClampedToUnitCircle() {
        val (x, y) = SensitivityCalculator.mouseToStick(SensitivityProfile(mouse = 3f), 500f, 500f)
        assertEquals(1f, kotlin.math.hypot(x, y), 1e-4f)
    }
    @Test fun smoothingMovesPartWay() {
        val o = JoystickEngine.smooth(JoystickOutput(0f, 0f), JoystickOutput(1f, 0f), 0.5f)
        assertEquals(0.5f, o.x, 1e-5f)
        assertEquals(1f, JoystickEngine.smooth(JoystickOutput(0f, 0f), JoystickOutput(1f, 0f), 0f).x, 1e-5f)
    }
}

class BindingsTest {
    @Test fun specificModifierBindingWins() {
        val a = KeyBinding(keyCode = KeyEvent.KEYCODE_W, elementUid = "plain")
        val b = KeyBinding(keyCode = KeyEvent.KEYCODE_W, modifiers = Mod.CTRL, elementUid = "ctrl")
        assertEquals("ctrl", Bindings.find(listOf(a, b), KeyEvent.KEYCODE_W, Mod.CTRL)?.elementUid)
        assertEquals("plain", Bindings.find(listOf(a, b), KeyEvent.KEYCODE_W, 0)?.elementUid)
        assertEquals("plain", Bindings.find(listOf(a, b), KeyEvent.KEYCODE_W, Mod.SHIFT)?.elementUid)
    }
    @Test fun unboundKeyIsNotMatched() = assertNull(Bindings.find(emptyList(), KeyEvent.KEYCODE_A, 0))
    @Test fun duplicatesDetected() {
        val l = listOf(KeyBinding(keyCode = 1, elementUid = "a"), KeyBinding(keyCode = 1, elementUid = "b"), KeyBinding(keyCode = 2, elementUid = "c"))
        assertEquals(2, Bindings.conflicts(l).size)
    }
    @Test fun defaultLayoutMatchesSpec() {
        val keys = DefaultKeyLayout.apply(StarterLayout.elements())
        val codes = keys.map { it.keyCode }.toSet()
        listOf(KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_R,
            KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_ESCAPE).forEach { assertTrue(it in codes) }
        assertEquals(Direction.UP, keys.first { it.keyCode == KeyEvent.KEYCODE_W }.direction)
    }
    @Test fun mouseBindingsFilteredByButton() {
        val l = listOf(MouseBinding(button = MouseButton.LEFT, elementUid = "fire"), MouseBinding(button = MouseButton.RIGHT, elementUid = "aim"))
        assertEquals("fire", Bindings.findMouse(l, MouseButton.LEFT).single().elementUid)
    }
}

class EntitlementTest {
    private val day = 24L * 60 * 60 * 1000
    @Test fun verifiedPurchaseUnlocks() =
        assertTrue(EntitlementPolicy.resolve(PlayState.Verified(Plan.PRO_MONTHLY, 5), null, 6, false, false).isPro)
    @Test fun noSubscriptionIsFree() =
        assertFalse(EntitlementPolicy.resolve(PlayState.NoSubscription, CachedEntitlement(Plan.PRO_YEARLY, 0), 10, false, false).isPro)
    @Test fun offlineGraceThenExpiry() {
        val c = CachedEntitlement(Plan.PRO_YEARLY, 0)
        assertTrue(EntitlementPolicy.resolve(PlayState.Unavailable, c, day, false, false).isPro)
        assertFalse(EntitlementPolicy.resolve(PlayState.Unavailable, c, 10 * day, false, false).isPro)
    }
    @Test fun debugEntitlementOnlyWhenAllowed() {
        assertFalse(EntitlementPolicy.resolve(PlayState.NoSubscription, null, 1, debugGranted = true, debugAllowed = false).isPro)
        assertTrue(EntitlementPolicy.resolve(PlayState.NoSubscription, null, 1, debugGranted = true, debugAllowed = true).isPro)
    }
    @Test fun yearlyOutranksMonthly() = assertEquals(Plan.PRO_YEARLY, EntitlementPolicy.best(listOf(Plan.PRO_MONTHLY, Plan.PRO_YEARLY)))
    @Test fun freeLimitsAreSmaller() {
        assertTrue(Limits.maxProfiles(Entitlement()) < Limits.maxProfiles(Entitlement(Plan.PRO_MONTHLY)))
        assertTrue(Limits.showAds(Entitlement())); assertFalse(Limits.showAds(Entitlement(Plan.PRO_YEARLY)))
    }
}

class ActionConversionTest {
    @Test fun doubleTapTargetExpandsToTwoTimedTaps() {
        val a = MappingElement(type = ElementType.MULTI_TARGET, targets = listOf(Target(NormPoint(.1f, .1f), doubleTap = true))).toAction() as MappingAction.MultiTarget
        assertEquals(3, a.targets.size)
    }
    @Test fun tapDelayWrapsInSequence() = assertTrue(MappingElement(type = ElementType.TAP, tapDelayMs = 100).toAction() is MappingAction.Sequence)
    @Test fun holdZeroMeansUntilRelease() = assertNull((MappingElement(type = ElementType.HOLD, holdMs = 0).toAction() as MappingAction.Hold).durationMs)
    @Test fun sequenceHasOneStepPerTarget() {
        val a = MappingElement(type = ElementType.SEQUENCE, targets = listOf(Target(NormPoint(.2f, .2f)), Target(NormPoint(.3f, .3f)))).toAction() as MappingAction.Sequence
        assertEquals(3, a.steps.size)
    }
    @Test fun keyAndMouseBindingElementsHoldUntilReleased() {
        assertNull((MappingElement(type = ElementType.KEYBOARD_BINDING).toAction() as MappingAction.Hold).durationMs)
        assertNull((MappingElement(type = ElementType.MOUSE_BINDING).toAction() as MappingAction.Hold).durationMs)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RuntimeTest {
    private val screen = ScreenSize(2000, 1000)
    private fun setup(scope: kotlinx.coroutines.CoroutineScope): Triple<FakeBackend, MappingRuntime, List<MappingElement>> {
        val b = FakeBackend()
        val ex = ActionExecutor(scope, { b }, { screen })
        val rt = MappingRuntime(ex, { b }, scope)
        val els = StarterLayout.elements()
        rt.load(MappingRuntime.Loaded(MappingProfile(1, "t"), els, DefaultKeyLayout.apply(els)))
        return Triple(b, rt, els)
    }

    @Test fun keysAreIgnoredUntilMappingStarts() = runTest {
        val (_, rt, _) = setup(this)
        assertFalse(rt.onKey(KeyInput(KeyEvent.KEYCODE_SPACE, true)))
        rt.stop(); advanceUntilIdle()
    }

    @Test fun spaceTapsJumpTarget() = runTest {
        val (b, rt, els) = setup(this); rt.start()
        assertTrue(rt.onKey(KeyInput(KeyEvent.KEYCODE_SPACE, true))); advanceUntilIdle()
        assertTrue(b.log.contains("tap"))
        rt.onKey(KeyInput(KeyEvent.KEYCODE_SPACE, false)); rt.stop(); advanceUntilIdle()
    }

    @Test fun wasdDrivesOneContinuousPointer() = runTest {
        val (b, rt, _) = setup(this); rt.start()
        rt.onKey(KeyInput(KeyEvent.KEYCODE_W, true)); advanceTimeBy(100)
        assertEquals(1, b.log.count { it.startsWith("down") }); assertTrue(b.log.any { it.startsWith("move") })
        rt.onKey(KeyInput(KeyEvent.KEYCODE_W, false)); advanceTimeBy(500)
        assertEquals(1, b.log.count { it.startsWith("up") })
        assertEquals(0, b.log.count { it == "tap" }) // never emulated with taps
        rt.stop(); advanceUntilIdle()
    }

    @Test fun stoppingReleasesHeldKeys() = runTest {
        val (b, rt, _) = setup(this); rt.start()
        rt.onKey(KeyInput(KeyEvent.KEYCODE_SHIFT_LEFT, true)); advanceTimeBy(300)
        assertEquals(1, b.log.count { it.startsWith("down") })
        rt.stop(); advanceUntilIdle()
        assertEquals(1, b.log.count { it.startsWith("up") })
        assertFalse(rt.onKey(KeyInput(KeyEvent.KEYCODE_SHIFT_LEFT, true)))
    }

    @Test fun keyRepeatDoesNotRetrigger() = runTest {
        val (b, rt, _) = setup(this); rt.start()
        rt.onKey(KeyInput(KeyEvent.KEYCODE_SHIFT_LEFT, true)); advanceTimeBy(50)
        assertTrue(rt.onKey(KeyInput(KeyEvent.KEYCODE_SHIFT_LEFT, true, repeat = true))); advanceTimeBy(50)
        assertEquals(1, b.log.count { it.startsWith("down") })
        rt.stop(); advanceUntilIdle()
    }

    @Test fun mouseButtonUsesSameEngine() = runTest {
        val b = FakeBackend(); val ex = ActionExecutor(this, { b }, { screen }); val rt = MappingRuntime(ex, { b }, this)
        val fire = MappingElement(type = ElementType.TAP, label = "Fire")
        rt.load(MappingRuntime.Loaded(MappingProfile(1, "t"), listOf(fire), mouse = listOf(MouseBinding(button = MouseButton.LEFT, elementUid = fire.uid))))
        rt.start(); assertTrue(rt.onMouseButton(MouseButton.LEFT, true)); advanceUntilIdle()
        assertTrue(b.log.contains("tap")); rt.onMouseButton(MouseButton.LEFT, false); rt.stop(); advanceUntilIdle()
    }
}

class JsonBundleTest {
    @Test fun bundleRoundTripKeepsBindingsAndSettings() {
        val els = StarterLayout.elements()
        val b = ProfileBundle(MappingProfile(name = "Test", packageName = "com.x"), els, DefaultKeyLayout.apply(els),
            listOf(MouseBinding(button = MouseButton.LEFT, elementUid = els[1].uid)), JoystickConfig(deadZone = 0.3f, smoothing = 0.4f),
            SensitivityProfile(x = 1.5f))
        val back = ProfileJson.parseBundle(ProfileJson.exportBundle(b))
        assertEquals(els.size, back.elements.size); assertEquals(b.keys.size, back.keys.size); assertEquals(1, back.mouse.size)
        assertEquals(0.3f, back.joystick.deadZone, 1e-5f); assertEquals(1.5f, back.sensitivity.x, 1e-5f)
        assertEquals(els[0].uid, back.elements[0].uid)
    }
    @Test fun backupContainsAllProfiles() {
        val b = ProfileBundle(MappingProfile(name = "A"), listOf(MappingElement())); val c = ProfileBundle(MappingProfile(name = "B"))
        assertEquals(listOf("A", "B"), ProfileJson.parseAny(ProfileJson.exportBackup(listOf(b, c))).map { it.profile.name })
    }
    @Test fun singleProfileAlsoParsesAsAny() = assertEquals(1, ProfileJson.parseAny(ProfileJson.exportBundle(ProfileBundle(MappingProfile(name = "A")))).size)
    @Test(expected = ProfileFormatException::class) fun rejectsDuplicateElementIds() {
        val e = MappingElement()
        ProfileJson.parseBundle(ProfileJson.exportBundle(ProfileBundle(MappingProfile(name = "A"), listOf(e, e.copy()))))
    }
    @Test fun danglingBindingsAreDropped() {
        val e = MappingElement()
        val b = ProfileBundle(MappingProfile(name = "A"), listOf(e), listOf(KeyBinding(keyCode = 30, elementUid = "ghost")))
        assertEquals(0, ProfileJson.parseBundle(ProfileJson.exportBundle(b)).keys.size)
    }
    @Test fun multiTargetsPersist() {
        val e = MappingElement(type = ElementType.MULTI_TARGET, targets = listOf(Target(NormPoint(.2f, .3f), 10, 90, true)))
        val t = ProfileJson.parseBundle(ProfileJson.exportBundle(ProfileBundle(MappingProfile(name = "A"), listOf(e)))).elements[0].targets.single()
        assertEquals(0.2f, t.p.x, 1e-5f); assertEquals(90L, t.holdMs); assertTrue(t.doubleTap)
    }
    // org.json key order is unspecified, so edit the JSON structurally instead of with string replace.
    private fun breakTargets(n: Any?) {
        when (n) {
            is org.json.JSONObject -> {
                if (n.has("delay") && n.has("hold") && n.has("x")) n.put("x", 7)
                n.keys().forEach { breakTargets(n.get(it)) }
            }
            is org.json.JSONArray -> for (i in 0 until n.length()) breakTargets(n.get(i))
        }
    }
    @Test fun rejectsTargetOutOfRange() {
        val root = org.json.JSONObject(ProfileJson.exportBundle(ProfileBundle(MappingProfile(name = "A"), listOf(MappingElement(targets = listOf(Target(NormPoint(.5f, .5f))))))))
        breakTargets(root)
        try { ProfileJson.parseBundle(root.toString()); fail("expected ProfileFormatException") } catch (_: ProfileFormatException) { }
    }
}

class CrosshairJsonTest {
    @Test fun roundTrip() {
        val c = CrosshairConfig(CrosshairShape.LINES, 30, 3, 6, 0xFF112233.toInt(), 0.5f, 0.4f, 0.6f, true)
        assertEquals(c, CrosshairConfig.parse(c.toJson().toString()))
    }
    @Test fun garbageFallsBackToDefault() = assertEquals(CrosshairConfig(), CrosshairConfig.parse("nope"))
    @Test fun presetsRoundTrip() = assertEquals(2, CrosshairPresets.decode(CrosshairPresets.encode(CrosshairPresets.builtIn.take(2))).size)
}
