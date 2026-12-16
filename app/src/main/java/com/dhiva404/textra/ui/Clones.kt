package com.dhiva404.textra.ui

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.domain.CloneEntry
import com.dhiva404.textra.domain.CloneParsers
import com.dhiva404.textra.domain.Limits
import com.dhiva404.textra.domain.SpaceUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Account space: run several accounts of one app side by side without logging out.
 * TEXTRA uses the extra "spaces" Android already has (Xiaomi Dual apps / Second space, work profile, a second user) through
 * Shizuku: the app is enabled inside that space (separate data, separate login) and opened there. TEXTRA never copies or
 * modifies the app, and never sees what happens inside it.
 */
@Composable
fun ClonesScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val ent by rememberEntitlement()
    val clones by app.settings.clones.collectAsState(initial = emptyList<CloneEntry>())
    var spaces by remember { mutableStateOf<List<SpaceUser>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CloneEntry?>(null) }
    var removing by remember { mutableStateOf<CloneEntry?>(null) }
    var installed by remember { mutableStateOf<List<GameApp>>(emptyList()) }
    val me = android.os.Process.myUid() / 100000
    val max = Limits.maxClones(ent)

    suspend fun loadSpaces() {
        val (out, err) = app.engine.shizuku.cloneOp("users", 0, "")
        if (out.isBlank()) { spaces = emptyList(); status = err.ifBlank { "Could not read the spaces. Is Shizuku running?" }; return }
        spaces = CloneParsers.users(out).filter { it.id != me }
    }
    LaunchedEffect(ent.isPro) {
        if (ent.isPro) { loadSpaces(); installed = withContext(Dispatchers.IO) { GamesVM.queryGames(ctx.applicationContext as Application, true) } }
    }

    ScreenScaffold("Account space", onBack) {
        if (!Limits.cloneApps(ent)) {
            GlassCard {
                Text("Account space is part of Premium", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Muted("Clone apps (Facebook, WhatsApp, a game...) and use several accounts side by side, without logging out. Starter 2 apps, Plus 5, Elite 10.")
                GradientButton("See plans", Modifier.fillMaxWidth()) { go("premium") }
            }
            return@ScreenScaffold
        }

        GlassCard {
            Text("Spaces on this phone", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            val sp = spaces
            when {
                sp == null -> LoadingState("Looking for spaces…")
                sp.isEmpty() -> {
                    Warn("No second space found.")
                    Muted("Xiaomi / Redmi: Settings > Apps > Dual apps, switch on any app once. That creates the space. Other phones: create a Work profile or a second user (Island, Shelter or the system settings). TEXTRA uses the spaces Android already has.")
                }
                else -> sp.forEach { Text("${it.name}  (space ${it.id})${if (it.running) "  - running" else ""}", fontSize = 15.sp) }
            }
            Muted("Each space holds ONE copy of an app, so the number of accounts of one app = the number of spaces.")
            OutlinedButton(onClick = { scope.launch { spaces = null; status = null; loadSpaces() } }) { Text("Refresh") }
        }

        SectionTitle("Cloned apps (${clones.size} / $max)")
        if (clones.isEmpty()) Muted("Nothing cloned yet. Tap \"Clone an app\", pick the app, the space and type the account name or email it will be used for.")
        clones.forEach { c ->
            val icon = installed.firstOrNull { it.pkg == c.pkg }?.icon
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (icon != null) Image(icon, null, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))) else Spacer(Modifier.size(52.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.label, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(c.account.ifBlank { "(no account name)" }, fontSize = 15.sp)
                        Muted("Space ${c.userId}  |  ${c.pkg}")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GradientButton("Open", Modifier.weight(1f), enabled = !busy) {
                        scope.launch {
                            busy = true; status = null
                            val (out, err) = app.engine.shizuku.cloneOp("launch", c.userId, c.pkg)
                            status = if (out.isBlank() || CloneParsers.launchFailed(out)) "Could not open ${c.label}: ${out.ifBlank { err }.trim().take(240)}" else null
                            busy = false
                        }
                    }
                    OutlinedButton(onClick = { editing = c }) { Text("Account") }
                    OutlinedButton(onClick = { removing = c }) { Text("Remove") }
                }
            }
        }
        status?.let { Warn(it) }
        GradientButton("＋ Clone an app", Modifier.fillMaxWidth(), enabled = !busy && !spaces.isNullOrEmpty() && clones.size < max) { adding = true }
        if (clones.size >= max) Muted("Your plan allows $max cloned apps. Remove one or upgrade.")
        Muted("The first time you open a clone, sign in to that account inside it. After that the login stays, no logout needed. Some apps (banking, some games) do not allow a second copy.")
        Spacer(Modifier.height(24.dp))
    }

    if (adding) NewCloneSheet(spaces.orEmpty(), installed, clones, max, onDismiss = { adding = false }) { adding = false }

    editing?.let { c ->
        var text by remember(c.id) { mutableStateOf(c.account) }
        AlertDialog(
            onDismissRequest = { editing = null }, containerColor = Panel,
            title = { Text("Account for ${c.label}") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Account name or email") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { scope.launch { app.settings.setClones(clones.map { if (it.id == c.id) it.copy(account = text.trim()) else it }); editing = null } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    removing?.let { c ->
        AlertDialog(
            onDismissRequest = { removing = null }, containerColor = Panel,
            title = { Text("Remove ${c.label} (${c.account.ifBlank { "space ${c.userId}" }})?") },
            text = { Text("\"Delete clone\" removes the app from the space together with its login and data (the account itself is not touched). \"Only from list\" keeps it in the space and just hides it here.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        busy = true
                        val (out, err) = app.engine.shizuku.cloneOp("remove", c.userId, c.pkg)
                        if (out.contains("Success", true)) { app.settings.setClones(clones.filter { it.id != c.id }); status = null }
                        else status = "Could not delete the clone: ${out.ifBlank { err }.trim().take(240)}"
                        busy = false; removing = null
                    }
                }) { Text("Delete clone") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { scope.launch { app.settings.setClones(clones.filter { it.id != c.id }); removing = null } }) { Text("Only from list") }
                    TextButton(onClick = { removing = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewCloneSheet(spaces: List<SpaceUser>, apps: List<GameApp>, clones: List<CloneEntry>, max: Int, onDismiss: () -> Unit, onDone: () -> Unit) {
    val app = appOf()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<GameApp?>(null) }
    var space by remember { mutableStateOf(spaces.firstOrNull()) }
    var account by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun create() {
        val a = picked ?: return
        val sp = space ?: return
        if (account.isBlank()) { msg = "Type the account name or email, so you can tell the clones apart."; return }
        if (clones.any { it.pkg == a.pkg && it.userId == sp.id }) { msg = "${a.label} is already cloned in space ${sp.id}. Pick another space or remove that clone."; return }
        if (clones.size >= max) { msg = "Your plan allows $max cloned apps."; return }
        scope.launch {
            busy = true; msg = null
            val shizuku = app.engine.shizuku
            val (has, err0) = shizuku.cloneOp("has", sp.id, a.pkg)
            var ok = CloneParsers.installed(has, a.pkg)
            if (!ok) {
                val (out, err) = shizuku.cloneOp("install", sp.id, a.pkg)
                ok = CloneParsers.installOk(out)
                if (!ok) msg = "Could not clone ${a.label} into space ${sp.id}: ${out.ifBlank { err.ifBlank { err0 } }.trim().take(240)}"
            }
            if (ok) {
                app.settings.setClones(clones + CloneEntry(java.util.UUID.randomUUID().toString(), a.pkg, a.label, account.trim(), sp.id, System.currentTimeMillis()))
                android.widget.Toast.makeText(ctx, "${a.label} cloned. Tap Open and sign in to ${account.trim()}.", android.widget.Toast.LENGTH_LONG).show()
                onDone()
            }
            busy = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PanelDark, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val a = picked
            if (a == null) {
                Text("Choose the app to clone", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
                    leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text("Facebook, WhatsApp, a game…") })
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(apps.filter { it.label.contains(q, true) }.sortedBy { it.label.lowercase() }, key = { it.pkg }) { g ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { picked = g }.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            g.icon?.let { Image(it, null, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))) } ?: Spacer(Modifier.size(48.dp))
                            Text(g.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Panel).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    a.icon?.let { Image(it, null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))) }
                    Column(Modifier.weight(1f)) { Text(a.label, fontSize = 20.sp, fontWeight = FontWeight.Bold); Muted(a.pkg) }
                    TextButton(onClick = { picked = null }) { Text("Change") }
                }
                if (spaces.size > 1) {
                    Text("Space", color = TextMuted, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        spaces.forEach { s ->
                            val taken = clones.any { it.pkg == a.pkg && it.userId == s.id }
                            FilterChip(selected = space?.id == s.id, onClick = { space = s }, enabled = !taken, label = { Text("${s.name} (${s.id})") })
                        }
                    }
                }
                OutlinedTextField(account, { account = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Account name or email") },
                    supportingText = { Text("Only a label for you. TEXTRA never logs in for you.") })
                msg?.let { Warn(it) }
                GradientButton(if (busy) "Cloning…" else "Create clone", Modifier.fillMaxWidth(), enabled = !busy) { create() }
            }
        }
    }
}
