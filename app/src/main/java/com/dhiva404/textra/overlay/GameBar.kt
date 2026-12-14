package com.dhiva404.textra.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min
import kotlin.math.roundToInt

/** What the game bar can ask the overlay service to do. Every item maps to something TEXTRA really does. */
interface GameBarCallbacks {
    fun onItem(id: String)
    fun isOn(id: String): Boolean
    fun onClose()
}

/**
 * The quick panel that opens when you swipe in from the screen edge while a game is running.
 * Layout: 6 tools (left), live RAM / FPS / CPU (middle), 6 tools (right), brightness + volume sliders below.
 */
class GameBarView(ctx: Context, private val cb: GameBarCallbacks, private val landscape: Boolean) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()

    private val mint = 0xFF21F0A8.toInt()
    private val panelBg = 0xF2101718.toInt()
    private val muted = 0xFF9AA8A9.toInt()

    private class Item(val id: String, val glyph: String, val label: String)

    private val left = listOf(
        Item("keymap", "✋", "Edit keymap"), Item("settings", "⚙", "General settings"), Item("monitor", "📈", "Monitoring Info"),
        Item("crosshair", "⌖", "Crosshair Assistant"), Item("sens", "〰", "Sensitivity Settings"), Item("mapping", "▶", "Mapping ON / OFF"),
    )
    private val right = listOf(
        Item("rotation", "🔒", "Orientation Lock"), Item("coords", "◎", "Show Coordinates"), Item("touches", "☝", "Show Touches"),
        Item("ram", "🧹", "Clean RAM"), Item("return", "↩", "Return to App"), Item("off", "⏻", "Turn off App"),
    )

    private val buttons = HashMap<String, TextView>()
    private lateinit var ramText: TextView
    private lateinit var fpsText: TextView
    private lateinit var cpuText: TextView

    init {
        setBackgroundColor(0xAA000000.toInt())
        setOnClickListener { cb.onClose() }          // tap outside the card closes the bar
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(panelBg); setStroke(dp(2), 0x8821F0A8.toInt()) }
            isClickable = true                         // swallow taps on the card itself
        }
        val grids = LinearLayout(ctx).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        grids.addView(grid(left), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        grids.addView(gauges(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(14), dp(6), dp(14), dp(6)) })
        grids.addView(grid(right), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(grids)
        card.addView(sliders(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        val close = TextView(ctx).apply {
            text = "✕"; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2A3335.toInt()) }
            setOnClickListener { cb.onClose() }
        }
        addView(card, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(close, LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(14), dp(14), 0) })
        refresh()
    }

    private fun grid(items: List<Item>): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        items.chunked(3).forEach { rowItems ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { row.addView(cell(it), LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT)) }
            box.addView(row)
        }
        return box
    }

    private fun cell(it: Item): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(2), dp(6), dp(2), dp(6)) }
        val icon = TextView(context).apply {
            text = it.glyph; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        }
        buttons[it.id] = icon
        col.addView(icon, LinearLayout.LayoutParams(dp(54), dp(54)))
        col.addView(TextView(context).apply { text = it.label; setTextColor(Color.WHITE); textSize = 11f; gravity = Gravity.CENTER; maxLines = 2 },
            LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT))
        col.setOnClickListener { _ -> cb.onItem(it.id); refresh() }
        return col
    }

    private fun gauges(): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun stat(label: String): TextView {
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(10), 0, dp(10), 0) }
            val v = TextView(context).apply { text = "--"; setTextColor(mint); textSize = 22f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER }
            col.addView(v)
            col.addView(TextView(context).apply { text = label; setTextColor(muted); textSize = 11f; gravity = Gravity.CENTER })
            row.addView(col)
            return v
        }
        ramText = stat("RAM"); fpsText = stat("FPS"); cpuText = stat("CPU")
        row.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF161F20.toInt()); setStroke(dp(1), 0x5521F0A8) }
        row.setPadding(dp(10), dp(14), dp(10), dp(14))
        return row
    }

    private fun sliders(): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        fun seek(glyph: String, max: Int, start: Int, onChange: (Int) -> Unit): View {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(context).apply { text = glyph; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(34), dp(34)))
            val sb = SeekBar(context).apply {
                this.max = max; progress = start.coerceIn(0, max)
                progressTintList = android.content.res.ColorStateList.valueOf(mint)
                thumbTintList = android.content.res.ColorStateList.valueOf(mint)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            row.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return row
        }

        val brightness = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        col.addView(seek("☀", 255, brightness) { v -> setBrightness(v.coerceAtLeast(1)) })
        col.addView(seek("🔊", maxVol, audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { v ->
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
        })
        return col
    }

    /** Brightness needs the "Modify system settings" permission (the same one the reference app asks for). */
    private fun setBrightness(v: Int) {
        if (!Settings.System.canWrite(context)) { askWriteSettings(); return }
        runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
        }
    }

    private var askedWrite = 0L
    private fun askWriteSettings() {
        val now = System.currentTimeMillis()
        if (now - askedWrite < 4000) return
        askedWrite = now
        Toast.makeText(context, "Allow \"Modify system settings\" for TEXTRA first", Toast.LENGTH_LONG).show()
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        cb.onClose()
    }

    fun refresh() {
        buttons.forEach { (id, v) ->
            val on = cb.isOn(id)
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) 0xFF167050.toInt() else 0xFF2A3335.toInt())
                setStroke(dp(if (on) 2 else 1), if (on) mint else 0xFF3A4547.toInt())
            }
        }
    }

    fun setStats(ramPct: Int?, fps: Int?, cpuPct: Int?) {
        ramText.text = ramPct?.let { "$it%" } ?: "--"
        fpsText.text = fps?.toString() ?: "--"
        cpuText.text = cpuPct?.let { "$it%" } ?: "--"
    }

    companion object {
        /** Percent CPU use between two /proc/stat "cpu" lines, null when it cannot be computed. */
        fun cpuPercent(prev: LongArray?, line: String): Pair<Int?, LongArray?> {
            val p = line.trim().split(Regex("\\s+"))
            if (p.size < 8 || p[0] != "cpu") return null to prev
            val v = LongArray(8) { p[it + 1].toLongOrNull() ?: 0L }
            val total = v.sum(); val idle = v[3] + v[4]
            val cur = longArrayOf(total, idle)
            if (prev == null) return null to cur
            val dt = total - prev[0]; val di = idle - prev[1]
            val pct = if (dt <= 0) null else (100f * (dt - di) / dt).roundToInt().coerceIn(0, 100)
            return pct to cur
        }

        fun cardWidthFor(screenW: Int, d: Float) = min(screenW - (24 * d).toInt(), (780 * d).toInt())
    }
}
