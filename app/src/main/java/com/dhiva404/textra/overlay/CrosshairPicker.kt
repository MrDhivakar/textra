package com.dhiva404.textra.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.dhiva404.textra.domain.ButtonColors
import com.dhiva404.textra.domain.CrosshairConfig
import com.dhiva404.textra.domain.CrosshairShape
import kotlin.math.roundToInt

/**
 * In-game aim design picker (hold "Crosshair" in the game bar): shape, colour, size and thickness with a live preview.
 * Every change is applied to the real crosshair at once; "Done" closes it.
 */
class CrosshairPickerView(
    ctx: Context,
    private var cfg: CrosshairConfig,
    private val canAllShapes: Boolean,
    private val onChange: (CrosshairConfig) -> Unit,
    private val onClose: () -> Unit,
    private val toast: (String) -> Unit,
) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()
    private val mint = 0xFF21F0A8.toInt()
    private val preview = CrosshairView(ctx, cfg)
    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val palette = listOf(0xFF00E5FF.toInt()) + ButtonColors.all

    init {
        setBackgroundColor(0xB3000000.toInt())
        setOnClickListener { onClose() }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xF2182022.toInt()); setStroke(dp(1), 0x6621F0A8) }
        }
        val w = (resources.displayMetrics.widthPixels * 0.55f).toInt().coerceIn(dp(320), dp(560))
        card.addView(body)
        addView(card, LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        render()
    }

    private fun apply(n: CrosshairConfig, redraw: Boolean) {
        cfg = n.copy(visible = true)
        preview.cfg = cfg; preview.invalidate()
        onChange(cfg)
        if (redraw) render()
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(6), 0, dp(4))
    }

    private fun chip(text: String, on: Boolean, a: () -> Unit) = TextView(context).apply {
        this.text = text; textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(14), dp(9), dp(14), dp(9))
        setTextColor(if (on) Color.BLACK else Color.WHITE); typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(if (on) mint else 0xFF111718.toInt()) }
        setOnClickListener { a() }
    }

    private fun render() {
        body.removeAllViews()
        body.addView(label("Crosshair design", 20f, Color.WHITE, bold = true))
        (preview.parent as? ViewGroup)?.removeView(preview)
        body.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)).apply { topMargin = dp(6) })

        body.addView(label("Shape", 13f, 0xFF9AA8A9.toInt()))
        val shapes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        CrosshairShape.entries.forEach { sh ->
            val locked = !sh.free && !canAllShapes
            shapes.addView(chip(sh.label + if (locked) " (Premium)" else "", cfg.shape == sh) {
                if (locked) toast("More aim designs are part of Premium") else apply(cfg.copy(shape = sh), true)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        body.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(shapes) })

        body.addView(label("Colour", 13f, 0xFF9AA8A9.toInt()))
        val colors = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        palette.forEach { c ->
            val on = cfg.colorArgb == c
            colors.addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(if (on) dp(3) else dp(1), if (on) Color.WHITE else 0x44FFFFFF) }
                setOnClickListener { apply(cfg.copy(colorArgb = c), true) }
            }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(10) })
        }
        body.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(colors) })

        body.addView(slider("Size", cfg.sizeDp, 6, 80) { apply(cfg.copy(sizeDp = it), false) })
        body.addView(slider("Thickness", cfg.thicknessDp, 1, 8) { apply(cfg.copy(thicknessDp = it), false) })

        body.addView(chip("DONE", true) { onClose() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
    }

    private fun slider(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val head = label("$title: $value", 13f, 0xFFCBD5D6.toInt())
        col.addView(head)
        col.addView(SeekBar(context).apply {
            this.max = max - min; progress = (value - min).coerceIn(0, max - min)
            progressTintList = android.content.res.ColorStateList.valueOf(mint); thumbTintList = android.content.res.ColorStateList.valueOf(mint)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { head.text = "$title: ${p + min}"; onChange(p + min) } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        return col
    }
}
