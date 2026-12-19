package com.dhiva404.textra.ui

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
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

// TEXTRA brand palette: ink-navy surfaces, electric-cyan accent, indigo secondary (professional dark theme).
val Accent = Color(0xFF22D3EE)
val AccentSoft = Color(0xFF7DD3FC)
val AccentDeep = Color(0xFF12324B)      // selected chips / tiles
val Indigo = Color(0xFF818CF8)
val Bg = Color(0xFF080C14)
val Panel = Color(0xFF111927)
val PanelDark = Color(0xFF0C121D)
val PanelBorder = Color(0xFF1E2A3F)
val TextMuted = Color(0xFF8A97AD)
val TextSoft = Color(0xFFB4C0D4)        // secondary body text on cards
val AccentHi = Color(0xFF1B4466)        // pressed / hover tint of AccentDeep
val Disabled = Color(0xFF2A3850)        // disabled fills and dividers
val Success = Color(0xFF34D399)
val SuccessBg = Color(0xFF0F3D33)
val Danger = Color(0xFFFB7185)
val DangerBg = Color(0xFF3A2430)
// Legacy names kept so every existing screen keeps compiling; they now point at the new palette.
val Mint = Accent
val MintSoft = AccentSoft
val DeepGreen = AccentDeep
val Cyan = Accent
val Violet = Indigo

data class ThemeDef(val id: String, val name: String, val primary: Color, val secondary: Color, val pro: Boolean)
val Themes = listOf(
    ThemeDef("default", "TEXTRA Cyan", Accent, Indigo, false),
    ThemeDef("ember", "Ember", Color(0xFFFF9F43), Color(0xFFFF4D6D), true),
    ThemeDef("aurora", "Aurora", Color(0xFF2EE6A6), Color(0xFF38BDF8), true),
    ThemeDef("crimson", "Crimson", Color(0xFFFF4D8D), Color(0xFF9B5CFF), true),
)

@Composable
fun TextraTheme(themeId: String = "default", content: @Composable () -> Unit) {
    val t = Themes.firstOrNull { it.id == themeId } ?: Themes[0]
    val scheme = darkColorScheme(
        primary = t.primary, secondary = t.secondary, background = Bg, surface = Panel,
        onPrimary = Color.Black, onSecondary = Color.Black, onBackground = Color.White, onSurface = Color.White,
        surfaceVariant = Panel, surfaceContainer = Panel, surfaceContainerHigh = Panel, outline = PanelBorder, error = Danger,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable fun appOf(): TextraApp = LocalContext.current.applicationContext as TextraApp
fun Context.app() = applicationContext as TextraApp
@Composable fun rememberSettings(): State<AppSettings> = appOf().settings.flow.collectAsState(initial = AppSettings())
@Composable fun rememberEntitlement(): State<Entitlement> = appOf().billing.entitlement.collectAsState()

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.fillMaxWidth().clip(shape).background(Panel).border(1.dp, PanelBorder, shape)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun ScreenScaffold(title: String, onBack: (() -> Unit)? = null, banner: Boolean = false, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        if (onBack == null) BrandHeader()
        else Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        val mod = Modifier.weight(1f).fillMaxWidth().let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
        Column(mod.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        if (banner) BannerAd()
    }
}

/** Logo + TEXTRA wordmark + "by Dhiva 404" + live connection chip. */
@Composable
fun BrandHeader() {
    val app = appOf()
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { on = app.engine.anyAvailable(); kotlinx.coroutines.delay(1000) } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextraLogo(44.dp)
        Column(Modifier.weight(1f)) {
            Text("TEXTRA", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
            Text("by Dhiva 404", color = TextMuted, fontSize = 12.sp)
        }
        val chip = if (on) SuccessBg else DangerBg
        val dot = if (on) Success else Danger
        Surface(shape = RoundedCornerShape(50), color = chip) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(dot, RoundedCornerShape(4.dp)))
                Text(if (on) "ACTIVE" else "NOT ACTIVE", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = if (on) Color(0xFFA7F3D0) else Color(0xFFFECDD3))
            }
        }
    }
}

@Composable fun SectionTitle(t: String) = Text(t, fontWeight = FontWeight.Bold, fontSize = 16.sp)

/** Primary call-to-action: pill filled with the theme's primary to secondary gradient, dark label (contrast 7:1 or better). */
@Composable
fun GradientButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val fill = if (enabled) Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary))
               else Brush.horizontalGradient(listOf(Disabled, Disabled))
    Box(
        modifier.clip(shape).background(fill).border(1.dp, if (enabled) Color.Transparent else PanelBorder, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Color.Black else Color(0xFF7585A0), fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

/** Square quick-action tile with an icon (Home dashboard). */
@Composable
fun ActionTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val p = MaterialTheme.colorScheme.primary
    Column(
        modifier.clip(shape).background(Panel).border(1.dp, PanelBorder, shape).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { Icon(icon, label, tint = p); Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

/** Big number with a caption (real device values only). */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.clip(shape).background(AccentDeep).padding(12.dp)) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 11.sp, color = TextMuted)
    }
}
@Composable fun Muted(t: String) = Text(t, fontSize = 12.sp, color = TextMuted)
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
        val c = when (ok) { true -> Success; false -> Danger; null -> TextMuted }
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

/** TEXTRA mark (same geometry as the launcher icon): rounded hexagon, bold "T" and a touch-point with ripple. */
@Composable
fun TextraLogo(size: Dp = 48.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension; val u = s / 108f
        val c = Offset(54f * u, 54f * u); val r = 28f * u
        val hex = Path().apply {
            for (i in 0..5) {
                val ang = Math.toRadians(-90.0 + 60 * i)
                val p = Offset(c.x + r * cos(ang).toFloat(), c.y + r * sin(ang).toFloat())
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        // Drawn in the 108-unit launcher space, then fitted: the hexagon fills ~52% of it, so scale up to fill the canvas.
        val k = 1.7f
        withTransform({ scale(k, k, c) }) {
            drawPath(hex, Brush.verticalGradient(listOf(Color(0xFF0F1B2E), Color(0xFF16233B)), 26f * u, 82f * u))
            drawPath(hex, Brush.linearGradient(listOf(Accent, Indigo), Offset(30f * u, 26f * u), Offset(78f * u, 82f * u)),
                style = Stroke(width = 3.2f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            val t = Path().apply {
                moveTo(40f * u, 38f * u); lineTo(68f * u, 38f * u); lineTo(68f * u, 45f * u); lineTo(57.5f * u, 45f * u)
                lineTo(57.5f * u, 60f * u); lineTo(50.5f * u, 60f * u); lineTo(50.5f * u, 45f * u); lineTo(40f * u, 45f * u); close()
            }
            drawPath(t, Brush.linearGradient(listOf(Color.White, Color(0xFFBAE6FD)), Offset(40f * u, 38f * u), Offset(68f * u, 60f * u)))
            drawCircle(Accent, 3.2f * u, Offset(54f * u, 67f * u))
            drawCircle(Accent.copy(alpha = 0.55f), 6.2f * u, Offset(54f * u, 67f * u), style = Stroke(1.4f * u))
        }
    }
}

fun Activity.appOf() = application as TextraApp
@Suppress("unused") private val keepBuildConfig = BuildConfig.DEBUG
