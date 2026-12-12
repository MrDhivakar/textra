package com.dhiva404.textra.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.DisplayMetrics
import android.view.Display
import android.view.InputDevice
import com.dhiva404.textra.domain.Insets
import com.dhiva404.textra.domain.ScreenSize

data class DeviceSnapshot(
    val model: String, val android: String,
    val ramAvailMb: Long, val ramTotalMb: Long,
    val storageFreeGb: Float, val storageTotalGb: Float,
    val batteryPct: Int?, val batteryTempC: Float?,
    val refreshHz: Float?, val resolution: String,
    val inputDevices: List<String>,
)

object DeviceInfo {
    @Suppress("DEPRECATION")
    fun screenSize(ctx: Context): ScreenSize {
        val d = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val m = DisplayMetrics(); d.getRealMetrics(m)
        return ScreenSize(m.widthPixels, m.heightPixels)
    }

    /** Display cutout + system bar insets of the current window metrics (API 30+); zero on older versions. */
    fun safeInsets(ctx: Context): Insets {
        if (Build.VERSION.SDK_INT < 30) return Insets.ZERO
        return try {
            val wm = ctx.getSystemService(android.view.WindowManager::class.java)
            val i = wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.systemBars())
            Insets(i.left, i.top, i.right, i.bottom)
        } catch (e: Exception) { Insets.ZERO }
    }

    fun read(ctx: Context): DeviceSnapshot {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val st = StatFs(Environment.getDataDirectory().path)
        val bat: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val temp = bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val disp = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val s = screenSize(ctx)
        val devices = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .filter { !it.isVirtual }
            .map { dev ->
                val kinds = buildList {
                    if (dev.supportsSource(InputDevice.SOURCE_KEYBOARD) && dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC) add("keyboard")
                    if (dev.supportsSource(InputDevice.SOURCE_MOUSE)) add("mouse")
                    if (dev.supportsSource(InputDevice.SOURCE_GAMEPAD)) add("gamepad")
                    if (dev.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) add("touchscreen")
                }
                "${dev.name}" + if (kinds.isEmpty()) "" else " (${kinds.joinToString()})"
            }
        val gb = 1024f * 1024f * 1024f
        return DeviceSnapshot(
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            ramAvailMb = mi.availMem / (1024 * 1024), ramTotalMb = mi.totalMem / (1024 * 1024),
            storageFreeGb = st.availableBytes / gb, storageTotalGb = st.totalBytes / gb,
            batteryPct = if (level >= 0 && scale > 0) level * 100 / scale else null,
            batteryTempC = temp?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f },
            refreshHz = disp?.refreshRate, resolution = "${s.widthPx} x ${s.heightPx}",
            inputDevices = devices,
        )
    }
}
