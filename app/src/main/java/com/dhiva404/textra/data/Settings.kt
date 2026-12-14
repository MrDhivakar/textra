package com.dhiva404.textra.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.dhiva404.textra.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store: DataStore<Preferences> by preferencesDataStore("textra_settings")

data class AppSettings(
    val onboardingDone: Boolean = false,
    val activeProfileId: Long = 0,
    val useSafeArea: Boolean = false,
    val overlayScale: Float = 1f,
    val overlayOpacity: Float = 0.8f,
    val autoHideOutsideGame: Boolean = true,
    val hudEnabled: Boolean = false,
    val fpsEnabled: Boolean = false,
    val dndInGame: Boolean = false,
    val sessionLog: Boolean = false,
    val autoStartOnGame: Boolean = false,
    val gameBarEnabled: Boolean = true,
    val gameBarRight: Boolean = false,
    val themeId: String = "default",
    val crosshair: CrosshairConfig = CrosshairConfig(),
    val crosshairPresets: List<CrosshairPreset> = emptyList(),
    val debugPro: Boolean = false,
    val lastInterstitialAt: Long = 0,
    val cachedPlan: Plan = Plan.FREE,
    val cachedVerifiedAt: Long = 0,
)

class SettingsRepository(private val ctx: Context) {
    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val active = longPreferencesKey("active_profile")
        val safeArea = booleanPreferencesKey("safe_area")
        val scale = floatPreferencesKey("overlay_scale")
        val opacity = floatPreferencesKey("overlay_opacity")
        val autoHide = booleanPreferencesKey("auto_hide")
        val hud = booleanPreferencesKey("hud_enabled")
        val fps = booleanPreferencesKey("fps_enabled")
        val dnd = booleanPreferencesKey("dnd_in_game")
        val sessionLog = booleanPreferencesKey("session_log")
        val autoStart = booleanPreferencesKey("auto_start_on_game")
        val gameBar = booleanPreferencesKey("game_bar")
        val gameBarRight = booleanPreferencesKey("game_bar_right")
        val theme = stringPreferencesKey("theme")
        val crosshair = stringPreferencesKey("crosshair")
        val crosshairPresets = stringPreferencesKey("crosshair_presets")
        val debugPro = booleanPreferencesKey("debug_pro")
        val lastInterstitial = longPreferencesKey("last_interstitial")
        val cachedPlan = stringPreferencesKey("cached_plan")
        val cachedAt = longPreferencesKey("cached_verified_at")
    }

    val flow: Flow<AppSettings> = ctx.store.data.map { p ->
        AppSettings(
            onboardingDone = p[K.onboarding] ?: false,
            activeProfileId = p[K.active] ?: 0,
            useSafeArea = p[K.safeArea] ?: false,
            overlayScale = (p[K.scale] ?: 1f).coerceIn(0.5f, 2f),
            overlayOpacity = (p[K.opacity] ?: 0.8f).coerceIn(0.1f, 1f),
            autoHideOutsideGame = p[K.autoHide] ?: true,
            hudEnabled = p[K.hud] ?: false,
            fpsEnabled = p[K.fps] ?: false,
            dndInGame = p[K.dnd] ?: false,
            sessionLog = p[K.sessionLog] ?: false,
            autoStartOnGame = p[K.autoStart] ?: false,
            gameBarEnabled = p[K.gameBar] ?: true,
            gameBarRight = p[K.gameBarRight] ?: false,
            themeId = p[K.theme] ?: "default",
            crosshair = CrosshairConfig.parse(p[K.crosshair]),
            crosshairPresets = CrosshairPresets.decode(p[K.crosshairPresets]),
            debugPro = p[K.debugPro] ?: false,
            lastInterstitialAt = p[K.lastInterstitial] ?: 0,
            cachedPlan = runCatching { Plan.valueOf(p[K.cachedPlan] ?: "FREE") }.getOrDefault(Plan.FREE),
            cachedVerifiedAt = p[K.cachedAt] ?: 0,
        )
    }

    suspend fun current(): AppSettings = flow.first()

    private suspend fun <T> set(key: Preferences.Key<T>, v: T) { ctx.store.edit { it[key] = v } }
    suspend fun setOnboardingDone(v: Boolean) = set(K.onboarding, v)
    suspend fun setActiveProfile(id: Long) = set(K.active, id)
    suspend fun setUseSafeArea(v: Boolean) = set(K.safeArea, v)
    suspend fun setOverlayScale(v: Float) = set(K.scale, v)
    suspend fun setOverlayOpacity(v: Float) = set(K.opacity, v)
    suspend fun setAutoHide(v: Boolean) = set(K.autoHide, v)
    suspend fun setHud(v: Boolean) = set(K.hud, v)
    suspend fun setFps(v: Boolean) = set(K.fps, v)
    suspend fun setDndInGame(v: Boolean) = set(K.dnd, v)
    suspend fun setSessionLog(v: Boolean) = set(K.sessionLog, v)
    suspend fun setAutoStartOnGame(v: Boolean) = set(K.autoStart, v)
    suspend fun setGameBar(v: Boolean) = set(K.gameBar, v)
    suspend fun setGameBarRight(v: Boolean) = set(K.gameBarRight, v)
    suspend fun setTheme(v: String) = set(K.theme, v)
    suspend fun setCrosshair(c: CrosshairConfig) = set(K.crosshair, c.toJson().toString())
    suspend fun setCrosshairPresets(l: List<CrosshairPreset>) = set(K.crosshairPresets, CrosshairPresets.encode(l))
    suspend fun setDebugPro(v: Boolean) = set(K.debugPro, v)
    suspend fun setLastInterstitial(t: Long) = set(K.lastInterstitial, t)
    suspend fun setEntitlementCache(plan: Plan, at: Long) { ctx.store.edit { it[K.cachedPlan] = plan.name; it[K.cachedAt] = at } }
}
