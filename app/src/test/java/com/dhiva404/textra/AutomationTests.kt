package com.dhiva404.textra

import com.dhiva404.textra.domain.*
import com.dhiva404.textra.input.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

private val SCREEN = ScreenSize(2000, 1000)
private fun steps() = listOf(
    ScriptStep.Tap(NormPoint(.5f, .5f), 50, 100),
    ScriptStep.Swipe(NormPoint(.1f, .1f), NormPoint(.9f, .1f), 300, 100),
    ScriptStep.Pinch(NormPoint(.5f, .5f), .4f, .1f, 400, 100),
)

class TouchRecorderTest {
    @Test fun tapAndSwipeAreClassified() {
        val r = TouchRecorder()
        r.down(NormPoint(.5f, .5f), 1000); r.up(NormPoint(.505f, .5f), 1060)
        r.down(NormPoint(.2f, .2f), 1560); r.move(NormPoint(.5f, .2f)); r.up(NormPoint(.8f, .2f), 1900)
        val s = r.steps
        assertEquals(2, s.size)
        assertEquals(60L, (s[0] as ScriptStep.Tap).holdMs)
        assertEquals(0L, s[0].waitBeforeMs)
        assertTrue(s[1] is ScriptStep.Swipe)
        assertEquals(500L, s[1].waitBeforeMs)
        assertEquals(340L, (s[1] as ScriptStep.Swipe).durationMs)
    }
    @Test fun secondFingerAndStrayEventsAreIgnored() {
        val r = TouchRecorder()
        r.move(NormPoint(.1f, .1f)); r.up(NormPoint(.1f, .1f), 5)
        assertTrue(r.steps.isEmpty())
        r.down(NormPoint(.5f, .5f), 0); r.down(NormPoint(.9f, .9f), 1); r.up(NormPoint(.5f, .5f), 30)
        assertEquals(1, r.steps.size)
    }
    @Test fun abandonedGestureIsNotRecorded() {
        val r = TouchRecorder(); r.down(NormPoint(.5f, .5f), 0); r.abandon(); r.up(NormPoint(.5f, .5f), 10)
        assertTrue(r.steps.isEmpty())
    }
}

class StopRuleAndJitterTest {
    @Test fun stopRules() {
        assertTrue(StopRule.ForCycles(3).reached(3, 0)); assertFalse(StopRule.ForCycles(3).reached(2, 99999))
        assertTrue(StopRule.ForDuration(1000).reached(0, 1000)); assertFalse(StopRule.ForDuration(1000).reached(50, 999))
        assertFalse(StopRule.Infinite.reached(Int.MAX_VALUE, Long.MAX_VALUE))
    }
    @Test fun jitterStaysInBounds() {
        val j = Jitter(0.02f, 20); val rnd = Random(3)
        repeat(500) {
            val p = j.point(NormPoint(.5f, .5f), SCREEN) { rnd.nextFloat() * 2 - 1 }
            assertTrue(Math.abs(p.x - .5f) <= .0101f); assertTrue(Math.abs(p.y - .5f) <= .0201f)
            assertTrue(j.time(100) { rnd.nextFloat() * 2 - 1 } in 80..120)
        }
    }
    @Test fun jitterOffIsIdentity() {
        assertEquals(NormPoint(.3f, .3f), Jitter().point(NormPoint(.3f, .3f), SCREEN) { 1f })
        assertEquals(100L, Jitter().time(100) { 1f })
    }
    @Test fun jitterKeepsPointsOnScreen() {
        val p = Jitter(0.05f, 0).point(NormPoint(0f, 1f), SCREEN) { -1f }
        assertTrue(p.x in 0f..1f && p.y in 0f..1f)
    }
    @Test fun pinchPointsMoveTowardsEachOther() {
        val (a0, b0) = ScriptMath.pinchPoints(NormPoint(.5f, .5f), .4f, .1f, 0f)
        val (a1, b1) = ScriptMath.pinchPoints(NormPoint(.5f, .5f), .4f, .1f, 1f)
        assertEquals(.3f, a0.x, 1e-5f); assertEquals(.7f, b0.x, 1e-5f)
        assertEquals(.45f, a1.x, 1e-5f); assertEquals(.55f, b1.x, 1e-5f)
    }
    @Test fun shortTapUsesBackendTapAndLongTapHolds() {
        assertTrue(ScriptStep.Tap(NormPoint(.5f, .5f), 50).toAction(Jitter(), SCREEN) { 0f } is MappingAction.Tap)
        assertTrue(ScriptStep.Tap(NormPoint(.5f, .5f), 500).toAction(Jitter(), SCREEN) { 0f } is MappingAction.Hold)
        assertTrue(ScriptStep.Pinch(NormPoint(.5f, .5f), .4f, .1f).toAction(Jitter(), SCREEN) { 0f } is MappingAction.Pinch)
    }
}

class ScriptJsonTest {
    @Test fun roundTrip() {
        val s = AutomationScript(name = "A", steps = steps(), stop = StopRule.ForDuration(90_000), jitter = Jitter(0.01f, 15),
            cycleDelayMs = 250, launchPackage = "com.game", gamePackage = "com.game")
        val back = ScriptJson.fromJson(ScriptJson.toJson(listOf(s, s.copy(id = "x", stop = StopRule.Infinite))))
        assertEquals(2, back.size)
        assertEquals(s, back[0])
        assertEquals(StopRule.Infinite, back[1].stop)
    }
    @Test fun garbageGivesEmpty() {
        assertTrue(ScriptJson.fromJson(null).isEmpty()); assertTrue(ScriptJson.fromJson("nope").isEmpty()); assertTrue(ScriptJson.fromJson("{}").isEmpty())
    }
    @Test fun invalidScriptIsSkippedOthersKept() {
        val good = ScriptJson.toJson(listOf(AutomationScript(name = "ok", steps = steps())))
        val arr = org.json.JSONArray(good)
        val bad = org.json.JSONObject(arr.getJSONObject(0).toString())
        bad.put("name", "bad"); bad.getJSONArray("steps").getJSONObject(0).put("p", org.json.JSONArray().put(7).put(0.5))
        arr.put(bad)
        val out = ScriptJson.fromJson(arr.toString())
        assertEquals(listOf("ok"), out.map { it.name })
    }
    @Test fun valuesAreClamped() {
        val arr = org.json.JSONArray(ScriptJson.toJson(listOf(AutomationScript(name = "c", steps = steps()))))
        arr.getJSONObject(0).put("stop", "cycles").put("stopValue", 999_999_999).put("cycleDelayMs", 1).put("posJitter", 5.0).put("timeJitter", 900)
        val s = ScriptJson.fromJson(arr.toString()).single()
        assertEquals(StopRule.ForCycles(1_000_000), s.stop); assertEquals(10L, s.cycleDelayMs)
        assertEquals(0.05f, s.jitter.positionNorm, 1e-6f); assertEquals(50, s.jitter.timingPercent)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScriptRunnerTest {
    private fun TestScope.runner(log: MutableList<MappingAction>, result: InjectionResult = InjectionResult.Success,
                                 ready: Boolean = true, launch: (String) -> Boolean = { true }) =
        ScriptRunner(this, { log += it; result }, { SCREEN }, { ready }, launch, { testScheduler.currentTime }, Random(1), 10)

    @Test fun runsExactCyclesInOrder() = runTest {
        val log = mutableListOf<MappingAction>(); val r = runner(log)
        assertTrue(r.start(AutomationScript(name = "t", steps = steps(), stop = StopRule.ForCycles(3), cycleDelayMs = 10)))
        advanceUntilIdle()
        assertEquals(9, log.size)
        assertTrue(log[0] is MappingAction.Tap && log[1] is MappingAction.Swipe && log[2] is MappingAction.Pinch)
        assertFalse(r.state.value.running); assertEquals(3, r.state.value.cycles)
    }
    @Test fun secondStartIsRefusedWhileRunning() = runTest {
        val r = runner(mutableListOf())
        val s = AutomationScript(name = "t", steps = steps(), stop = StopRule.Infinite)
        assertTrue(r.start(s)); assertFalse(r.start(s)); r.stop(); advanceUntilIdle()
    }
    @Test fun durationRuleStopsOnVirtualClock() = runTest {
        val log = mutableListOf<MappingAction>(); val r = runner(log)
        r.start(AutomationScript(name = "t", steps = steps(), stop = StopRule.ForDuration(1_000), cycleDelayMs = 50))
        advanceUntilIdle()
        assertFalse(r.state.value.running)
        assertTrue(testScheduler.currentTime in 1_000..1_500)
        assertTrue(log.isNotEmpty())
    }
    @Test fun pauseFreezesAndResumeContinues() = runTest {
        val log = mutableListOf<MappingAction>(); val r = runner(log)
        r.start(AutomationScript(name = "t", steps = steps(), stop = StopRule.Infinite, cycleDelayMs = 10))
        advanceTimeBy(500); runCurrent()
        r.pause(); runCurrent(); val n = log.size
        advanceTimeBy(5_000); runCurrent()
        assertEquals(n, log.size)
        r.resume(); advanceTimeBy(500); runCurrent()
        assertTrue(log.size > n)
        r.stop(); advanceUntilIdle()
        assertFalse(r.state.value.running)
    }
    @Test fun backendFailureStopsTheScriptAndSaysWhy() = runTest {
        val r = runner(mutableListOf(), InjectionResult.Unsupported("no multitouch"))
        r.start(AutomationScript(name = "t", steps = steps(), stop = StopRule.Infinite)); advanceUntilIdle()
        assertFalse(r.state.value.running); assertTrue(r.state.value.message.contains("no multitouch"))
    }
    @Test fun refusesWithoutBackendOrSteps() = runTest {
        assertFalse(runner(mutableListOf(), ready = false).start(AutomationScript(name = "t", steps = steps())))
        assertFalse(runner(mutableListOf()).start(AutomationScript(name = "t", steps = emptyList())))
    }
    @Test fun launchFailureStopsBeforeAnyTouch() = runTest {
        val log = mutableListOf<MappingAction>(); val r = runner(log, launch = { false })
        r.start(AutomationScript(name = "t", steps = steps(), launchPackage = "x.y")); advanceUntilIdle()
        assertTrue(log.isEmpty()); assertTrue(r.state.value.message.contains("Could not open"))
    }
    @Test fun launchHappensBeforeFirstStep() = runTest {
        val order = mutableListOf<String>()
        val r = ScriptRunner(this, { order += "act"; InjectionResult.Success }, { SCREEN }, { true }, { order += "launch"; true }, { testScheduler.currentTime }, Random(1), 10)
        r.start(AutomationScript(name = "t", steps = listOf(ScriptStep.Tap(NormPoint(.5f, .5f))), launchPackage = "x.y")); advanceUntilIdle()
        assertEquals(listOf("launch", "act"), order)
    }
}

class ScriptLimitsTest {
    @Test fun freeVsPro() {
        assertEquals(3, Limits.maxScripts(Entitlement())); assertEquals(50, Limits.maxScripts(Entitlement(Plan.PRO_MONTHLY)))
        assertFalse(Limits.liveHud(Entitlement())); assertTrue(Limits.liveHud(Entitlement(Plan.PRO_YEARLY)))
    }
}
