package com.dhiva404.textra.input

import com.dhiva404.textra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlin.random.Random

data class RunState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val scriptName: String = "",
    val cycles: Int = 0,
    val message: String = "",
)

/**
 * Plays an AutomationScript: optional app launch, then cycles of steps until the stop rule is reached,
 * the user stops it, or the backend reports a failure (never reported as success).
 * Everything goes through [exec] (the shared ActionExecutor), so cancelling releases any held pointer.
 */
class ScriptRunner(
    private val scope: CoroutineScope,
    private val exec: suspend (MappingAction) -> InjectionResult,
    private val screen: () -> ScreenSize,
    private val backendReady: () -> Boolean,
    private val launchApp: (String) -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val launchWaitMs: Long = 2000,
) {
    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state
    private val paused = MutableStateFlow(false)
    private var job: Job? = null

    fun start(script: AutomationScript): Boolean {
        if (job?.isActive == true) return false
        if (script.steps.isEmpty() && script.launchPackage == null) { _state.value = RunState(message = "Script has no steps"); return false }
        if (!backendReady()) { _state.value = RunState(message = "No input backend connected (enable Accessibility or connect Shizuku)"); return false }
        paused.value = false
        _state.value = RunState(true, false, script.name, 0, "Running")
        job = scope.launch { play(script) }
        return true
    }

    fun pause() { if (_state.value.running) { paused.value = true; _state.value = _state.value.copy(paused = true, message = "Paused") } }
    fun resume() { if (_state.value.running) { paused.value = false; _state.value = _state.value.copy(paused = false, message = "Running") } }
    fun stop() { job?.cancel() }

    private suspend fun play(s: AutomationScript) {
        val rnd = { random.nextFloat() * 2f - 1f }
        var cycles = 0
        var end = "Finished"
        try {
            val started = clock()
            if (s.launchPackage != null) {
                if (!launchApp(s.launchPackage)) { end = "Could not open ${s.launchPackage}"; return }
                delay(launchWaitMs)
            }
            if (s.steps.isEmpty()) return
            while (true) {
                if (s.stop.reached(cycles, clock() - started)) return
                for (step in s.steps) {
                    paused.first { !it }
                    if (s.stop is StopRule.ForDuration && s.stop.reached(cycles, clock() - started)) return
                    val wait = maxOf(s.jitter.time(step.waitBeforeMs, rnd), AutomationScript.MIN_STEP_GAP_MS)
                    delay(wait)
                    paused.first { !it }
                    val r = exec(step.toAction(s.jitter, screen(), rnd))
                    when (r) {
                        is InjectionResult.Success -> {}
                        is InjectionResult.Unsupported -> { end = "Stopped: ${r.reason}"; return }
                        is InjectionResult.Failed -> { end = "Stopped: ${r.reason}"; return }
                    }
                }
                cycles++
                _state.value = _state.value.copy(cycles = cycles)
                delay(s.cycleDelayMs.coerceAtLeast(AutomationScript.MIN_STEP_GAP_MS))
            }
        } catch (e: CancellationException) {
            end = "Stopped"; throw e
        } finally {
            _state.value = RunState(false, false, s.name, cycles, "$end after $cycles cycle(s)")
        }
    }
}
