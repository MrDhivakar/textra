package com.dhiva404.textra

import android.app.NotificationManager
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.input.TextraAccessibilityService
import com.dhiva404.textra.overlay.OverlayController
import com.dhiva404.textra.ui.DeviceInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Reacts to "a game with a TEXTRA profile came to the front" (package name from the Accessibility service, nothing else).
 * Each behaviour is an opt-in setting and does nothing while it is off:
 *  - game mode: start that profile's floating controls,
 *  - Do Not Disturb while playing (needs the user-granted Notification Policy access; the previous mode is restored),
 *  - session log: a local reading every 10 s (battery, temperature, free RAM, measured FPS if enabled).
 */
class GameTracker(private val app: TextraApp) {
    private var currentGame: String? = null
    private var dndSaved: Int? = null
    private var sampler: Job? = null
    private var sessionStart = 0L
    private val samples = mutableListOf<SessionSample>()

    private val _sessions = MutableStateFlow<List<GameSession>>(emptyList())
    val sessions: StateFlow<List<GameSession>> = _sessions

    fun start() {
        app.appScope.launch { _sessions.value = SessionJson.fromJson(app.profiles.setting(KEY)) }
        app.appScope.launch { TextraAccessibilityService.foreground.collect { runCatching { onForeground(it) } } }
        app.appScope.launch { app.settings.flow.map { it.dndInGame }.distinctUntilChanged().collect { if (!it) restoreDnd() } }
        app.appScope.launch { app.settings.flow.map { it.sessionLog }.distinctUntilChanged().collect { if (!it) endSession() } }
    }

    private suspend fun onForeground(pkg: String) {
        if (pkg.isEmpty() || pkg == app.packageName) return
        val s = app.settings.current()
        val profile = app.profiles.observe().first().filter { it.packageName == pkg }.maxByOrNull { it.lastUsedAt }
        val isGame = profile != null
        if (s.dndInGame) setDnd(isGame)
        if (s.sessionLog) {
            if (isGame && currentGame != pkg) { endSession(); beginSession(pkg) } else if (!isGame) endSession()
        }
        if (isGame && s.autoStartOnGame && !OverlayController.state.value.running && OverlayController.canDraw(app))
            runCatching { OverlayController.start(app, profile!!.id) }
    }

    // ---- Do Not Disturb
    fun dndAllowed(): Boolean = app.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    private fun setDnd(on: Boolean) {
        val nm = app.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        if (on && dndSaved == null) {
            dndSaved = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } else if (!on) restoreDnd()
    }

    private fun restoreDnd() {
        val saved = dndSaved ?: return
        dndSaved = null
        val nm = app.getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(saved)
    }

    // ---- session log
    private fun beginSession(pkg: String) {
        currentGame = pkg; sessionStart = System.currentTimeMillis(); samples.clear()
        sampler = app.appScope.launch {
            while (isActive) {
                runCatching {
                    val d = withContext(Dispatchers.IO) { DeviceInfo.read(app) }
                    val fps = (app.fps.reading.value as? FpsReading.Value)?.takeIf { it.pkg == pkg }?.fps?.toFloat()
                    synchronized(samples) {
                        if (samples.size < SessionJson.MAX_SAMPLES) samples += SessionSample(System.currentTimeMillis(), d.batteryTempC, d.batteryPct, d.ramAvailMb, fps)
                    }
                }
                delay(SAMPLE_MS)
            }
        }
    }

    private fun endSession() {
        val pkg = currentGame ?: return
        currentGame = null
        sampler?.cancel(); sampler = null
        val taken = synchronized(samples) { samples.toList().also { samples.clear() } }
        if (taken.isEmpty()) return
        val list = (_sessions.value + GameSession(pkg, sessionStart, System.currentTimeMillis(), taken)).takeLast(SessionJson.MAX_SESSIONS)
        _sessions.value = list
        app.appScope.launch { app.profiles.putSetting(KEY, SessionJson.toJson(list)) }
    }

    fun clearSessions() { _sessions.value = emptyList(); app.appScope.launch { app.profiles.putSetting(KEY, "[]") } }

    private companion object { const val KEY = "game_sessions_v1"; const val SAMPLE_MS = 10_000L }
}
