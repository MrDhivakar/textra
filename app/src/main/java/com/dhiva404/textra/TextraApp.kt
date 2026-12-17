package com.dhiva404.textra

import android.app.Application
import com.dhiva404.textra.ads.AdsManager
import com.dhiva404.textra.billing.BillingManager
import com.dhiva404.textra.data.AutomationRepository
import com.dhiva404.textra.data.GameRepository
import com.dhiva404.textra.data.ProfileRepository
import com.dhiva404.textra.data.SettingsRepository
import com.dhiva404.textra.data.TextraDb
import com.dhiva404.textra.domain.Insets
import com.dhiva404.textra.input.*
import kotlinx.coroutines.flow.map
import com.dhiva404.textra.ui.DeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/** Lightweight manual dependency container (no DI framework needed for this app size). */
class TextraApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { TextraDb.build(this) }
    val profiles by lazy { ProfileRepository(db.dao()) }
    val games by lazy { GameRepository(db.dao()) }
    val settings by lazy { SettingsRepository(this) }
    val engine by lazy { InputEngine(this) }

    @Volatile private var safeArea = false

    val executor by lazy {
        ActionExecutor(appScope, { engine.active() }, { DeviceInfo.screenSize(this) },
            { if (safeArea) DeviceInfo.safeInsets(this) else Insets.ZERO })
    }
    val runtime by lazy { MappingRuntime(executor, { engine.active() }, appScope) }
    val automation by lazy { AutomationRepository(profiles).also { r -> appScope.launch { r.load() } } }
    val scriptRunner by lazy {
        ScriptRunner(appScope, { executor.execute(it) }, { DeviceInfo.screenSize(this) }, { engine.anyAvailable() }, ::launchPackage)
    }
    /** Opens an installed app (the user explicitly chose it in the script). Needs the overlay permission to start from the background. */
    fun launchPackage(pkg: String): Boolean {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching { startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
    val fps by lazy {
        FpsMonitor(appScope, { engine.shizuku }, ForegroundMonitor.foreground,
            settings.flow.map { it.fpsEnabled }, packageName).also { it.start() }
    }
    val tracker by lazy { GameTracker(this) }
    val billing by lazy { BillingManager(this, appScope, settings) }
    val ads by lazy { AdsManager(this, appScope, settings, billing.entitlement) }

    override fun onCreate() {
        super.onCreate()
        automation // start loading saved scripts
        tracker.start() // game mode / Do Not Disturb / session log (each opt-in)
        fps // FPS monitor idles unless the user switches it on
        ForegroundMonitor.start(appScope) { engine.shizuku } // which app is in front (via the Shizuku service, no accessibility)
        runCatching {
            // Auto-connect the Shizuku input service once Shizuku is reachable and TEXTRA is authorized.
            Shizuku.addBinderReceivedListenerSticky { appScope.launch { if (ShizukuHelper.hasPermission() && !settings.current().activationOff) engine.shizuku.connect() } }
            Shizuku.addRequestPermissionResultListener { _, result ->
                if (result == android.content.pm.PackageManager.PERMISSION_GRANTED) appScope.launch { settings.setActivationOff(false); engine.shizuku.connect() }
            }
            Shizuku.addBinderDeadListener { runtime.stop() }
        }
    }
}
