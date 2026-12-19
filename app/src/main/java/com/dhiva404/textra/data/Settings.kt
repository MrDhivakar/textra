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
    val autoStartOnGame: Boolean = true,
    val gameBarEnabled: Boolean = true,
    val gameBarRight: Boolean = false,
    val themeId: String = "default",
    val crosshair: CrosshairConfig = CrosshairConfig(),
    val crosshairPresets: List<CrosshairPreset> = emptyList(),
    val debugPro: Boolean = false,
    val lastInterstitialAt: Long = 0,
    val cachedPlan: Plan = Plan.FREE,
    val cachedVerifiedAt: Long = 0,
    val credits: Int = Credits.START,
    val playMode: PlayMode = PlayMode.BALANCE,
    val userId: String = "",
    val buttonColor: Int = ButtonColors.MINT,
    /** The user pressed Disconnect in Activation: TEXTRA must not reconnect by itself until they press Start again. */
    val activationOff: Boolean = false,
    /** Inject touches on the real touchscreen device so the player's own fingers keep working. */
    val mergeTouch: Boolean = false,
    val anchorTouch: Boolean = true,
    val anchorPos: Int = 0,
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
        val credits = intPreferencesKey("credits")
        val playMode = stringPreferencesKey("play_mode")
        val userId = stringPreferencesKey("user_id")
        val clones = stringPreferencesKey("clones_json")
        val buttonColor = intPreferencesKey("button_color")
        val activationOff = booleanPreferencesKey("activation_off")
        val mergeTouch = booleanPreferencesKey("merge_touch_v2")
        val anchorTouch = booleanPreferencesKey("anchor_touch")
        val anchorPos = intPreferencesKey("anchor_pos_v2")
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
            autoStartOnGame = p[K.autoStart] ?: true,
            gameBarEnabled = p[K.gameBar] ?: true,
            gameBarRight = p[K.gameBarRight] ?: false,
            themeId = p[K.theme] ?: "default",
            crosshair = CrosshairConfig.parse(p[K.crosshair]),
            crosshairPresets = CrosshairPresets.decode(p[K.crosshairPresets]),
            debugPro = p[K.debugPro] ?: false,
            lastInterstitialAt = p[K.lastInterstitial] ?: 0,
            cachedPlan = runCatching { Plan.valueOf(p[K.cachedPlan] ?: "FREE") }.getOrDefault(Plan.FREE),
            cachedVerifiedAt = p[K.cachedAt] ?: 0,
            credits = (p[K.credits] ?: Credits.START).coerceIn(0, Credits.MAX),
            playMode = PlayMode.parse(p[K.playMode]),
            userId = p[K.userId] ?: "",
            buttonColor = p[K.buttonColor] ?: ButtonColors.MINT,
            activationOff = p[K.activationOff] ?: false,
            mergeTouch = p[K.mergeTouch] ?: false,
            anchorTouch = p[K.anchorTouch] ?: true,
            anchorPos = p[K.anchorPos] ?: 0,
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
    suspend fun setPlayMode(m: PlayMode) = set(K.playMode, m.name)
    suspend fun setButtonColor(c: Int) = set(K.buttonColor, c)
    suspend fun setActivationOff(v: Boolean) = set(K.activationOff, v)
    suspend fun setMergeTouch(v: Boolean) = set(K.mergeTouch, v)
    suspend fun setAnchorTouch(v: Boolean) = set(K.anchorTouch, v)
    suspend fun setAnchorPos(v: Int) = set(K.anchorPos, v)

    /** The account-space library (cloned apps). */
    val clones: Flow<List<CloneEntry>> get() = ctx.store.data.map { CloneJson.decode(it[K.clones]) }
    suspend fun setClones(l: List<CloneEntry>) { ctx.store.edit { it[K.clones] = CloneJson.encode(l) } }

    /** Adds credits (never above the maximum). Returns the new balance. */
    suspend fun addCredits(n: Int): Int {
        var out = 0
        ctx.store.edit { val c = ((it[K.credits] ?: Credits.START) + n).coerceIn(0, Credits.MAX); it[K.credits] = c; out = c }
        return out
    }

    /** Takes [n] credits when the balance covers it. */
    suspend fun spendCredits(n: Int): Boolean {
        var ok = false
        ctx.store.edit { val c = it[K.credits] ?: Credits.START; if (c >= n) { it[K.credits] = c - n; ok = true } }
        return ok
    }

    /** Short stable id shown in the header (random, created once). */
    suspend fun ensureUserId(): String {
        var id = ""
        ctx.store.edit { p ->
            id = p[K.userId] ?: ("dh" + java.util.UUID.randomUUID().toString().replace("-", "").take(6)).also { p[K.userId] = it }
        }
        return id
    }

    suspend fun setEntitlementCache(plan: Plan, at: Long) { ctx.store.edit { it[K.cachedPlan] = plan.name; it[K.cachedAt] = at } }
}
