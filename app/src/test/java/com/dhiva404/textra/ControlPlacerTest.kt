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

class MultiTargetModesTest {
    @Test fun eachTargetKeepsItsOwnMode() {
        val e = MappingElement(
            type = ElementType.MULTI_TARGET, x = 0.2f, y = 0.2f, tapDurationMs = 40, repeatIntervalMs = 120, mainMode = TapMode.REPEAT,
            targets = listOf(Target(NormPoint(0.6f, 0.5f), holdMs = 70).withMode(TapMode.DOUBLE), Target(NormPoint(0.7f, 0.5f), holdMs = 90, intervalMs = 60).withMode(TapMode.REPEAT)),
        )
        val a = e.toAction() as MappingAction.MultiTarget
        val t = a.targets
        assertTrue(t[0].repeat); assertEquals(120L, t[0].intervalMs); assertEquals(40L, t[0].holdMs)
        assertEquals(2, t.count { !it.repeat })                 // the double-tap target became 2 timed taps
        assertTrue(t.last().repeat); assertEquals(60L, t.last().intervalMs); assertEquals(90L, t.last().holdMs)
    }

    @Test fun targetJsonRoundTrip() {
        val l = listOf(Target(NormPoint(0.3f, 0.4f), 10, 55, false, true, 80))
        val back = ProfileJson.targetsFromJson(ProfileJson.targetsToJson(l).toString())
        assertEquals(l, back)
    }
}

class RepeatAndJoyTest {
    @Test fun endlessRepeatStopsOnReleaseButCountedAndToggleDoNot() {
        val endless = MappingElement(type = ElementType.REPEAT_TAP)
        assertTrue(endless.stopsOnRelease())
        assertFalse(endless.copy(repeatCount = 5).stopsOnRelease())
        assertFalse(endless.copy(repeatToggle = true).stopsOnRelease())
        val a = endless.copy(repeatCount = 5).toAction() as MappingAction.RepeatTap
        assertEquals(5, a.maxCount)
        assertNull((endless.toAction() as MappingAction.RepeatTap).maxCount)
    }

    @Test fun joySensRoundTripAndShaping() {
        val j = JoySens(global = false, lx = 0.5f, ly = 0.6f, rx = 2f, ry = 1.5f, accel = true)
        assertEquals(j, JoySens.decode(j.encode()))
        assertEquals("", JoySens().encode())
        val left = JoyShaper.shape(JoySens(global = false, lx = 0.5f, ly = 1f, rx = 2f, ry = 1f), JoystickOutput(-0.6f, 0f), 1f)
        assertEquals(-0.3f, left.x, 0.001f)
        val right = JoyShaper.shape(JoySens(global = false, lx = 0.5f, ly = 1f, rx = 2f, ry = 1f), JoystickOutput(0.6f, 0f), 1f)
        assertEquals(1f, right.x, 0.001f)                       // 1.2 clamped to max displacement 1
        val acc = JoyShaper.shape(JoySens(accel = true), JoystickOutput(0.25f, 0f), 1f)
        assertTrue(acc.x > 0.25f)                               // small push already moves further
    }
}

class ZeroMeansTenthMsTest {
    @Test fun zeroIntervalAndDurationStayZeroInTheAction() {
        val a = MappingElement(type = ElementType.REPEAT_TAP, repeatIntervalMs = 0, tapDurationMs = 0).toAction() as MappingAction.RepeatTap
        assertEquals(0L, a.intervalMs); assertEquals(0L, a.durationMs)   // the backend turns 0 into 0.1 ms
    }
}

class SensitivityMergeTest {
    private val screen = ScreenSize(2400, 1080)

    @Test fun sensitivityOverAJoystickIsMergedAndHasNoControl() {
        val stick = MappingElement(type = ElementType.JOYSTICK, x = 0.2f, y = 0.68f, ctrlX = 0.2f, ctrlY = 0.68f, w = 0.3f, h = 0.3f)
        val joy = JoySens(global = false, lx = 1.4f, ly = 1.4f, rx = 1.4f, ry = 1.4f, accel = true)
        val sens = MappingElement(type = ElementType.SENSITIVITY, x = 0.21f, y = 0.67f, w = 0.3f, h = 0.3f, joy = joy)
        val tap = MappingElement(x = 0.9f, y = 0.2f)
        val placed = ControlPlacer.place(listOf(stick, sens, tap), screen)
        assertEquals(sens, placed[1])                              // never gets a control circle
        val merged = ControlPlacer.merge(placed, screen)
        assertEquals(joy, merged[0].joy)                           // the stick under it uses the settings
        assertTrue(merged[2].joy.global)                           // other buttons untouched
        assertEquals(JoySens(), placed[0].joy)                     // and nothing is saved into the stick itself
    }
}

class ReleaseTapAndPlansTest {
    @Test fun releaseTargetsAreSplitFromThePressAction() {
        val e = MappingElement(type = ElementType.MULTI_TARGET, x = 0.2f, y = 0.2f,
            targets = listOf(Target(NormPoint(0.6f, 0.5f)).withMode(TapMode.RELEASE), Target(NormPoint(0.7f, 0.5f))))
        val press = (e.toAction() as MappingAction.MultiTarget).targets
        assertEquals(2, press.size)                              // Target 1 and Target 3
        val rel = (e.releaseAction() as MappingAction.MultiTarget).targets
        assertEquals(1, rel.size); assertEquals(0.6f, rel[0].p.x, 0f)
        assertEquals(TapMode.RELEASE, e.targets[0].mode)
    }

    @Test fun planLimitsFollowTheTiers() {
        val free = Entitlement(); val starter = Entitlement(Plan.STARTER); val plus = Entitlement(Plan.PLUS); val elite = Entitlement(Plan.ELITE)
        assertEquals(50L, Limits.tapIntervalRange(free).first); assertEquals(5L, Limits.tapDurationRange(free).first)
        assertEquals(2L, Limits.tapIntervalRange(starter).first); assertEquals(1L, Limits.tapDurationRange(starter).first)
        assertEquals(1L, Limits.tapIntervalRange(plus).first); assertEquals(0L, Limits.tapIntervalRange(elite).first)
        assertEquals(1.4f, Limits.sensMax(free), 0f); assertEquals(2f, Limits.sensMax(starter), 0f)
        assertEquals(3.5f, Limits.sensMax(plus), 0f); assertEquals(5f, Limits.sensMax(elite), 0f)
        assertFalse(Limits.macroRecord(starter)); assertTrue(Limits.macroRecord(plus)); assertFalse(Limits.opacityFeature(free))
        assertEquals(Plan.ELITE, EntitlementPolicy.best(listOf(Plan.STARTER, Plan.PLUS, Plan.ELITE)))
        assertEquals(Plan.PLUS, Entitlement(Plan.PRO_MONTHLY).tier)          // old subscribers keep the Plus limits
    }
}

class AccountSpaceTest {
    @Test fun parsesSpacesFromPmListUsers() {
        val out = "Users:\n\tUserInfo{0:Owner:c13} running\n\tUserInfo{999:Dual apps:4010} running\n\tUserInfo{10:Work:30}\n"
        val u = CloneParsers.users(out)
        assertEquals(listOf(0, 999, 10), u.map { it.id })
        assertEquals("Dual apps", u[1].name); assertTrue(u[1].running); assertFalse(u[2].running)
    }

    @Test fun readsLauncherComponentPackagesAndInstallResult() {
        val r = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=false\ncom.whatsapp/.Main\n"
        assertEquals("com.whatsapp/.Main", CloneParsers.launcherComponent(r))
        assertNull(CloneParsers.launcherComponent("No activity found"))
        assertTrue(CloneParsers.installed("package:com.facebook.katana\n", "com.facebook.katana"))
        assertFalse(CloneParsers.installed("package:com.facebook.katana.x\n", "com.facebook.katana"))
        assertTrue(CloneParsers.installOk("Package com.whatsapp installed for user: 999"))
        assertTrue(CloneParsers.launchFailed("Error: Activity class does not exist."))
    }

    @Test fun libraryRoundTripAndPlanLimits() {
        val l = listOf(CloneEntry("a", "com.whatsapp", "WhatsApp", "me@mail.com", 999, 5L), CloneEntry("b", "com.facebook.katana", "Facebook", "Work", 999, 6L))
        assertEquals(l, CloneJson.decode(CloneJson.encode(l)))
        assertTrue(CloneJson.decode("not json").isEmpty())
        assertFalse(Limits.cloneApps(Entitlement())); assertEquals(0, Limits.maxClones(Entitlement()))
        assertEquals(2, Limits.maxClones(Entitlement(Plan.STARTER))); assertEquals(5, Limits.maxClones(Entitlement(Plan.PLUS))); assertEquals(10, Limits.maxClones(Entitlement(Plan.ELITE)))
    }
}

class ButtonColorTest {
    @Test fun paletteStartsWithTheAppMintAndHasNoDuplicates() {
        assertEquals(ButtonColors.MINT, ButtonColors.all.first())
        assertEquals(ButtonColors.all.size, ButtonColors.all.toSet().size)
        assertEquals(ButtonColors.MINT, AppSettings().buttonColor)
        assertFalse(AppSettings().anchorMode)
    }
}
