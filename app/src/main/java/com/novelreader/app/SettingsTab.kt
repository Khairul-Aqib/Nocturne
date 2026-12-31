package com.novelreader.app

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.activity.result.IntentSenderRequest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardFill).padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
}

@Composable
private fun Section(text: String) =
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(start = 6.dp, top = 10.dp))

@Composable
fun SettingsTab(library: Library, grid: Boolean, onGrid: (Boolean) -> Unit, onRestored: () -> Unit) {
    val context = LocalContext.current
    var reading by remember { mutableStateOf(Reading.load(context)) }
    var categories by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf(false) }

    if (backup) {
        BackupScreen(library, onRestored) {
            backup = false
            reading = Reading.load(context)
        }
        return
    }

    Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 14.dp))
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Section("ACCOUNT")
        AccountCards()
        Section("READING")
        Card { ReadingOptions(reading) { reading = it; it.save(context) } }
        Section("LIBRARY")
        Card {
            Text("View", fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
            Segments(listOf("Grid", "List"), if (grid) 0 else 1) { onGrid(it == 0) }
        }
        Card(Modifier.clickable { categories = true }) { Text("Categories", fontSize = 14.sp) }
        Section("DATA")
        Card(Modifier.clickable { backup = true }) { Text("Backup and restore", fontSize = 14.sp) }
        Card {
            Row {
                Text("About Nocturne", Modifier.weight(1f), fontSize = 14.sp)
                val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
                Text(version, fontSize = 13.sp, color = Muted)
            }
        }
    }
    if (categories) CategoryDialog(library) { categories = false }
}

/** Returns what a "Sign in with Google" button does, including asking for permission the first time. */
@Composable
fun rememberSignIn(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun failed(e: Throwable) = Toast.makeText(context, "Could not sign in: ${e.message}", Toast.LENGTH_LONG).show()
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            runCatching { Cloud.answer(result.data); Cloud.signedIn() }.onFailure(::failed)
        }
    }
    return {
        scope.launch {
            runCatching {
                val result = Cloud.ask()
                if (result.hasResolution()) {
                    consent.launch(IntentSenderRequest.Builder(result.pendingIntent!!.intentSender).build())
                } else {
                    Cloud.signedIn()
                }
            }.onFailure(::failed)
        }
    }
}

@Composable
private fun AccountCards() {
    var leaving by remember { mutableStateOf(false) }
    val signIn = rememberSignIn()

    val email = Cloud.email
    if (email == null) {
        Card {
            Text("Keep your books and progress on all your devices", fontSize = 14.sp)
            Text("Uses your own Google Drive. Nocturne sees only the files it puts there.", fontSize = 12.sp, color = Muted)
            Text(
                "Sign in with Google", color = Page, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Accent)
                    .clickable(onClick = signIn).padding(12.dp),
            )
        }
        return
    }
    Card {
        Text("Signed in", fontSize = 14.sp)
        Text(email, fontSize = 12.sp, color = Muted)
    }
    Card(Modifier.clickable { Cloud.sync() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.CLOUD, size = 20.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (Cloud.problem == null) "Sync" else "Sync failed", fontSize = 14.sp)
                Text(Cloud.status(), fontSize = 12.sp, color = Muted)
            }
            Text("Sync now", fontSize = 13.sp, color = Accent)
        }
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sync reading progress", Modifier.weight(1f), fontSize = 14.sp)
            Switch(Cloud.syncProgress, { Cloud.syncProgress = it })
        }
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Upload books automatically", Modifier.weight(1f), fontSize = 14.sp)
            Switch(Cloud.automatic, { Cloud.automatic = it })
        }
    }
    Card(Modifier.clickable { leaving = true }) { Text("Sign out", fontSize = 14.sp, color = Color(0xFFFF9A9A)) }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Sign out?") },
            text = { Text("Your books stay on this device and in your Drive. Syncing stops until you sign in again.") },
            confirmButton = { TextButton(onClick = { Cloud.signOut(); leaving = false }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CategoryDialog(library: Library, onDismiss: () -> Unit) {
    var names by remember { mutableStateOf(library.categories()) }
    var new by remember { mutableStateOf("") }
    fun keep(list: List<String>) {
        names = list.distinct()
        library.saveCategories(names)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categories") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                names.forEach { name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        IconTap(Glyph.CLOSE, "Remove $name") {
                            keep(names - name)
                            library.setCategory(library.books().filter { it.category == name }.map { it.id }.toSet(), null)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(new, { new = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("New category") })
                    TextButton(enabled = new.isNotBlank(), onClick = { keep(names + new.trim()); new = "" }) { Text("Add") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun BackupScreen(library: Library, onRestored: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf(library.prefs.getString("lastBackup", null)) }

    fun run(doing: String, work: () -> String) {
        busy = doing
        scope.launch {
            val message = runCatching { withContext(Dispatchers.IO) { work() } }.getOrElse { "That didn't work: ${it.message}" }
            busy = null
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        run("Backing up…") {
            val out = app.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot write there")
            out.use { writeBackup(app, library, it, files) }
            val today = LocalDate.now().toString()
            library.prefs.edit().putString("lastBackup", today).apply()
            last = today
            "Backup saved"
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        run("Restoring…") {
            val input = app.contentResolver.openInputStream(uri) ?: error("Cannot read that file")
            input.use { restoreBackup(app, library, it) }.also { onRestored() }
        }
    }

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.BACK, "Back", onClick = onClose)
            Text("Backup and restore", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Card(Modifier.clickable(enabled = busy == null) { save.launch("nocturne-${LocalDate.now()}.zip") }) {
            Text("Back up now", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("Library, places, categories, history and hidden text", fontSize = 12.sp, color = Muted)
        }
        Card(Modifier.clickable(enabled = busy == null) { load.launch(arrayOf("application/zip", "application/octet-stream")) }) {
            Text("Restore from a file", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("Adds what is in the backup. Nothing is deleted.", fontSize = 12.sp, color = Muted)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Include book files", Modifier.weight(1f), fontSize = 14.sp)
            Switch(files, { files = it })
        }
        Text(busy ?: "Last backup: ${last ?: "never"}", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 8.dp))
    }
}
