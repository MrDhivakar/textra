package com.dhiva404.textra.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dhiva404.textra.domain.MappingProfile
import com.dhiva404.textra.domain.ProfileFormatException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mapping tab: pick / create a layout and open the Mapping Studio. */
@Composable
fun MappingScreen(go: (String) -> Unit) {
    val app = appOf()
    val profiles by app.profiles.observe().collectAsState(initial = null)
    val settings by rememberSettings()
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    ScreenScaffold("Mapping Studio", banner = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch {
                val (id, err) = createProfileChecked(app, "New profile", null)
                if (id != null) { app.settings.setActiveProfile(id); go("studio/$id") } else msg = err
            } }) { Text("New layout") }
            OutlinedButton(onClick = { go("profiles") }) { Text("Profile manager") }
        }
        msg?.let { Warn(it); TextButton(onClick = { go("premium") }) { Text("See PRO") } }
        val list = profiles
        when {
            list == null -> LoadingState()
            list.isEmpty() -> EmptyState("No layouts yet", "Create a layout (a starter set of controls is added for you) or create one from a game in the Games tab.")
            else -> list.forEach { p ->
                GlassCard(Modifier.clickable { go("studio/${p.id}") }) {
                    Row { Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.Bold); if (p.id == settings.activeProfileId) Text("ACTIVE", color = MaterialTheme.colorScheme.secondary) }
                    Muted((p.packageName ?: "No game assigned") + " • " + p.orientation.name.lowercase())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { go("studio/${p.id}") }) { Text("Open") }
                        OutlinedButton(onClick = { scope.launch { app.settings.setActiveProfile(p.id) } }) { Text("Use") }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileManagerScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val profiles by app.profiles.observe().collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<MappingProfile?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<MappingProfile?>(null) }
    val gateCtx = androidx.compose.ui.platform.LocalContext.current
    /** Export / import of key mappings is a Premium feature. True = blocked. */
    fun gated(): Boolean {
        if (com.dhiva404.textra.domain.Limits.exportImport(app.billing.entitlement.value)) return false
        android.widget.Toast.makeText(gateCtx, "Key mapping export / import is part of Premium", android.widget.Toast.LENGTH_LONG).show(); return true
    }
    var pasteImport by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var exportId by remember { mutableStateOf<Long?>(null) }

    suspend fun doImport(json: String): String = try {
        val ent = app.billing.entitlement.value
        val incoming = com.dhiva404.textra.domain.ProfileJson.parseAny(json)
        if (app.profiles.count() + incoming.size > com.dhiva404.textra.domain.Limits.maxProfiles(ent)) "Import would exceed the ${com.dhiva404.textra.domain.Limits.maxProfiles(ent)}-profile limit of your plan"
        else { incoming.forEach { app.profiles.importBundle(it) }; "Imported ${incoming.size} profile(s)" }
    } catch (e: ProfileFormatException) { "Import failed: ${e.message}" }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            msg = try {
                val id = exportId
                val json = withContext(Dispatchers.IO) { if (id == null) app.profiles.backupJson() else app.profiles.exportJson(id) }
                    ?: throw IllegalStateException("Profile no longer exists")
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
                if (id == null) app.profiles.putSetting("last_backup_at", System.currentTimeMillis().toString())
                "Saved"
            } catch (e: Exception) { "Save failed: ${e.message}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            msg = try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { s ->
                    val b = s.readBytes(); if (b.size > 2_000_000) throw IllegalStateException("File too large"); String(b) } }
                doImport(text)
            } catch (e: Exception) { "Import failed: ${e.message}" }
        }
    }

    ScreenScaffold("Profile manager", onBack) {
        GlassCard {
            SectionTitle("Backup & restore")
            Muted("Backups are plain JSON files you control. Restoring adds profiles; it never overwrites existing ones.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (!gated()) { exportId = null; exportLauncher.launch("textra-backup.json") } }) { Text("Backup all") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Restore / import file") }
            }
            OutlinedButton(onClick = { if (!gated()) pasteImport = true }) { Text("Import from pasted JSON") }
        }
        msg?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
        val list = profiles
        when {
            list == null -> LoadingState()
            list.isEmpty() -> EmptyState("No profiles", "Create profiles from the Mapping or Games tab, or import a file.")
            else -> list.forEach { p ->
                GlassCard {
                    Text(p.name, fontWeight = FontWeight.Bold); Muted((p.packageName ?: "No game") + " • " + p.orientation.name.lowercase())
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { go("studio/${p.id}") }) { Text("Open") }
                        TextButton(onClick = { renaming = p; renameText = p.name }) { Text("Rename") }
                        TextButton(onClick = { scope.launch {
                            val ent = app.billing.entitlement.value
                            msg = if (app.profiles.count() >= com.dhiva404.textra.domain.Limits.maxProfiles(ent)) "Profile limit reached for your plan"
                            else { app.profiles.duplicate(p.id); "Duplicated" }
                        } }) { Text("Copy") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { if (!gated()) { exportId = p.id; exportLauncher.launch("${p.name.filter { it.isLetterOrDigit() || it == ' ' }.ifBlank { "profile" }}.json") } }) { Text("Export file") }
                        TextButton(onClick = { scope.launch {
                            app.profiles.exportJson(p.id)?.let {
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("TEXTRA profile", it))
                                msg = "JSON copied to clipboard"
                            }
                        } }) { Text("Copy JSON") }
                        TextButton(onClick = { deleting = p }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    renaming?.let { p -> AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename profile") },
        text = { OutlinedTextField(renameText, { renameText = it.take(80) }, singleLine = true) },
        confirmButton = { TextButton(enabled = renameText.isNotBlank(), onClick = { scope.launch { app.profiles.rename(p.id, renameText) }; renaming = null }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }) }
    deleting?.let { p -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete “${p.name}”?") },
        text = { Text("The layout and its bindings will be removed. Export it first if you may want it back.") },
        confirmButton = { TextButton(onClick = { scope.launch { app.profiles.delete(p.id) }; deleting = null }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
    if (pasteImport) AlertDialog(onDismissRequest = { pasteImport = false }, title = { Text("Import JSON") },
        text = { OutlinedTextField(pasteText, { pasteText = it }, modifier = Modifier.fillMaxWidth().height(200.dp)) },
        confirmButton = { TextButton(onClick = { scope.launch { msg = doImport(pasteText); pasteImport = false; pasteText = "" } }) { Text("Import") } },
        dismissButton = { TextButton(onClick = { pasteImport = false }) { Text("Cancel") } })
}

/** Profile tab. */
@Composable
fun ProfileTabScreen(go: (String) -> Unit) {
    val ent by rememberEntitlement()
    val s by rememberSettings()
    val profiles by appOf().profiles.observe().collectAsState(initial = emptyList<MappingProfile>())
    ScreenScaffold("Profile") {
        GlassCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextraLogo(48.dp)
                Column(Modifier.weight(1f)) {
                    Text("Dhiva 404", fontWeight = FontWeight.Bold)
                    Muted(if (ent.isPro) "TEXTRA PRO" else "Free plan")
                }
                if (ent.isPro) ProBadge()
            }
            Muted("Active profile: ${profiles.firstOrNull { it.id == s.activeProfileId }?.name ?: "none"}")
        }
        listOf(
            "Profile manager" to "profiles", "TEXTRA Premium" to "premium", "Settings" to "settings", "Permissions" to "permissions",
            "Privacy policy" to "privacy", "About TEXTRA" to "about",
        ).forEach { (label, route) -> OutlinedButton(onClick = { go(route) }, modifier = Modifier.fillMaxWidth()) { Text(label) } }
    }
}
