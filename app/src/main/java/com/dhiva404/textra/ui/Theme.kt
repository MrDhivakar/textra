package com.dhiva404.textra.ui

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dhiva404.textra.BuildConfig
import com.dhiva404.textra.TextraApp
import com.dhiva404.textra.data.AppSettings
import com.dhiva404.textra.domain.Entitlement
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import kotlin.math.cos
import kotlin.math.sin

val Cyan = Color(0xFF00E5FF)
val Violet = Color(0xFF8B5CF6)
val Panel = Color(0xFF10161D)

data class ThemeDef(val id: String, val name: String, val primary: Color, val secondary: Color, val pro: Boolean)
val Themes = listOf(
    ThemeDef("default", "TEXTRA Neon", Cyan, Violet, false),
    ThemeDef("ember", "Ember", Color(0xFFFF9F43), Color(0xFFFF4D6D), true),
    ThemeDef("aurora", "Aurora", Color(0xFF2EE6A6), Color(0xFF38BDF8), true),
    ThemeDef("crimson", "Crimson", Color(0xFFFF4D8D), Color(0xFF9B5CFF), true),
)

@Composable
fun TextraTheme(themeId: String = "default", content: @Composable () -> Unit) {
    val t = Themes.firstOrNull { it.id == themeId } ?: Themes[0]
    val scheme = darkColorScheme(
        primary = t.primary, secondary = t.secondary, background = Color.Black, surface = Color(0xFF0B0F14),
        onPrimary = Color.Black, onSecondary = Color.White, onBackground = Color.White, onSurface = Color.White,
        surfaceVariant = Panel, error = Color(0xFFFF6B6B),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable fun appOf(): TextraApp = LocalContext.current.applicationContext as TextraApp
fun Context.app() = applicationContext as TextraApp
@Composable fun rememberSettings(): State<AppSettings> = appOf().settings.flow.collectAsState(initial = AppSettings())
@Composable fun rememberEntitlement(): State<Entitlement> = appOf().billing.entitlement.collectAsState()

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = Panel, border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content) }
}

@Composable
fun ScreenScaffold(title: String, onBack: (() -> Unit)? = null, banner: Boolean = false, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            else Spacer(Modifier.width(12.dp))
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        val mod = Modifier.weight(1f).fillMaxWidth().let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
        Column(mod.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        if (banner) BannerAd()
    }
}

@Composable fun SectionTitle(t: String) = Text(t, fontWeight = FontWeight.Bold, fontSize = 16.sp)
@Composable fun Muted(t: String) = Text(t, fontSize = 12.sp, color = Color(0xFF9FB3C8))
@Composable fun Warn(t: String) = Text(t, fontSize = 12.sp, color = Color(0xFFFFC857))

@Composable
fun LoadingState(msg: String = "Loading…") = Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Spacer(Modifier.height(8.dp)); Muted(msg) }
}

@Composable
fun EmptyState(title: String, hint: String, action: String? = null, onAction: () -> Unit = {}) =
    GlassCard { Text(title, fontWeight = FontWeight.Bold); Muted(hint); if (action != null) Button(onClick = onAction) { Text(action) } }

@Composable
fun ErrorState(msg: String, onRetry: (() -> Unit)? = null) =
    GlassCard { Text("Something went wrong", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error); Muted(msg); if (onRetry != null) OutlinedButton(onClick = onRetry) { Text("Retry") } }

@Composable
fun StatusRow(label: String, ok: Boolean?, detail: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val c = when (ok) { true -> Color(0xFF2EE6A6); false -> Color(0xFFFF6B6B); null -> Color(0xFF9FB3C8) }
        Box(Modifier.size(10.dp).background(c, RoundedCornerShape(5.dp)))
        Column { Text(label, fontSize = 14.sp); if (detail.isNotBlank()) Muted(detail) }
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, decimals: Int = 2, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label: ${"%.${decimals}f".format(value)}", Modifier.width(150.dp), fontSize = 12.sp)
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp); Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun ProBadge() = Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondary) {
    Text("PRO", Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun ProLockedNote(text: String, onUpgrade: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    ProBadge(); Muted(text); TextButton(onClick = onUpgrade) { Text("Upgrade") }
}

/** Dropdown to choose the active profile (used by screens that edit per-profile data). */
@Composable
fun ProfilePicker(profiles: List<com.dhiva404.textra.domain.MappingProfile>, activeId: Long, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cur = profiles.firstOrNull { it.id == activeId }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("Profile: ${cur?.name ?: "none selected"}") }
        DropdownMenu(open, { open = false }) {
            if (profiles.isEmpty()) DropdownMenuItem(text = { Text("No profiles yet") }, onClick = { open = false })
            profiles.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { onPick(p.id); open = false }) }
        }
    }
}

@Composable
fun BannerAd() {
    val app = appOf()
    val ready by app.ads.ready.collectAsState()
    val ent by app.billing.entitlement.collectAsState()
    if (!ready || !app.ads.bannerEnabled || ent.isPro) return
    AndroidView(modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), factory = { c ->
        AdView(c).apply { setAdSize(AdSize.BANNER); adUnitId = app.ads.bannerUnitId; loadAd(AdRequest.Builder().build()) }
    })
}

/** Original TEXTRA mark drawn in Compose (hex frame + T + node). */
@Composable
fun TextraLogo(size: Dp = 48.dp) {
    val a = MaterialTheme.colorScheme.primary; val b = MaterialTheme.colorScheme.secondary
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension; val c = Offset(s / 2, s / 2); val r = s * 0.46f
        val hex = Path().apply {
            for (i in 0..5) {
                val ang = Math.toRadians(-90.0 + 60 * i)
                val p = Offset(c.x + r * cos(ang).toFloat(), c.y + r * sin(ang).toFloat())
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        val brush = Brush.linearGradient(listOf(a, b), Offset(0f, 0f), Offset(s, s))
        drawPath(hex, brush, style = Stroke(width = s * 0.06f))
        val t = Path().apply {
            moveTo(s * .30f, s * .32f); lineTo(s * .70f, s * .32f); lineTo(s * .70f, s * .43f)
            lineTo(s * .55f, s * .43f); lineTo(s * .55f, s * .70f); lineTo(s * .45f, s * .70f)
            lineTo(s * .45f, s * .43f); lineTo(s * .30f, s * .43f); close()
        }
        drawPath(t, brush)
        drawCircle(b, s * 0.035f, Offset(s / 2, s * 0.79f))
    }
}

fun Activity.appOf() = application as TextraApp
@Suppress("unused") private val keepBuildConfig = BuildConfig.DEBUG
