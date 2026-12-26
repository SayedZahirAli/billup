package com.billup.app

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

@Composable
private fun Section(title: String, hint: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall)
            content()
        }
    }
}

@Composable
private fun ActionButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(text) }
}

/** Bulk upload / sample / export buttons for products, used on the Products and Backup screens. */
@Composable
fun BulkUploadBar(state: AppState, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var exportKind by remember { mutableStateOf("products") }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onMessage(
                try {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: ByteArray(0)
                    state.importProducts(readTable(bytes))
                } catch (e: Exception) {
                    "Upload failed. Please choose an .xlsx or .csv file. (${e.message})"
                }
            )
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(XLSX_MIME)
    ) { uri: Uri? ->
        if (uri != null) {
            onMessage(
                try {
                    val result = exportRows(state, exportKind)
                    context.contentResolver.openOutputStream(uri, "wt")?.use {
                        Xlsx.write(it, result.first, result.second)
                    }
                    "Excel file saved."
                } catch (e: Exception) {
                    "Export failed: ${e.message}"
                }
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { importLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Bulk upload products (Excel / CSV)") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    exportKind = "products_sample"
                    exportLauncher.launch("BillUp-products-sample.xlsx")
                },
                modifier = Modifier.weight(1f)
            ) { Text("Sample file") }
            OutlinedButton(
                onClick = {
                    exportKind = "products"
                    exportLauncher.launch("BillUp-products.xlsx")
                },
                modifier = Modifier.weight(1f)
            ) { Text("Export products") }
        }
    }
}

@Composable
fun DataScreen(state: AppState) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<String?>(null) }
    var exportKind by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var updateBusy by remember { mutableStateOf(false) }
    var newUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var urlText by remember { mutableStateOf(state.syncUrl) }
    var keyText by remember { mutableStateOf(state.syncKey) }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            message = try {
                context.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(state.exportJson().toByteArray(Charsets.UTF_8))
                }
                state.markBackup()
                "Backup saved. Keep a copy on Drive or WhatsApp too."
            } catch (e: Exception) {
                "Backup failed: ${e.message}"
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.use {
                    String(it.readBytes(), Charsets.UTF_8)
                }
                if (text.isNullOrBlank()) message = "The file is empty." else pendingRestore = text
            } catch (e: Exception) {
                message = "Could not open the file: ${e.message}"
            }
        }
    }

    val mergeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            message = try {
                val text = context.contentResolver.openInputStream(uri)?.use {
                    String(it.readBytes(), Charsets.UTF_8)
                }
                if (text.isNullOrBlank()) "The file is empty." else state.mergeJson(text)
            } catch (e: Exception) {
                "Could not open the file: ${e.message}"
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(XLSX_MIME)
    ) { uri: Uri? ->
        if (uri != null) {
            message = try {
                val result = exportRows(state, exportKind)
                context.contentResolver.openOutputStream(uri, "wt")?.use {
                    Xlsx.write(it, result.first, result.second)
                }
                "Excel file saved."
            } catch (e: Exception) {
                "Export failed: ${e.message}"
            }
        }
    }

    val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    BackHandler(enabled = state.settingsPage.isNotEmpty()) {
        state.settingsPage = ""
        message = ""
    }
    val menu = listOf(
        Triple("sync", "Sync between phones", if (state.syncConfigured) "On" else "Off"),
        Triple("backup", "Backup and restore", "Save your data or bring it back"),
        Triple("merge", "Use data from another phone", "Merge a backup file"),
        Triple("auto", "Automatic daily copy", "Saved in Downloads"),
        Triple("products", "Products (Excel / CSV)", "Bulk upload, sample, export"),
        Triple("bills", "Bills (Excel)", "Export all bills"),
        Triple("updates", "App updates", "Build ${installedBuild(context)}")
    )

    AnimatedContent(
        targetState = state.settingsPage,
        transitionSpec = {
            val forward = targetState.isNotEmpty()
            val dir = if (forward) 1 else -1
            (slideInHorizontally(tween(260)) { full -> full * dir / 4 } + fadeIn(tween(260))) togetherWith
                (slideOutHorizontally(tween(260)) { full -> -full * dir / 4 } + fadeOut(tween(140)))
        },
        label = "settings"
    ) { p ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (p.isNotEmpty()) {
            TextButton(onClick = {
                state.settingsPage = ""
                message = ""
            }) { Text("\u2039 Settings") }
        }
        if (message.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(message, modifier = Modifier.padding(12.dp))
            }
        }

        if (p.isEmpty()) {
            menu.forEach { (key, title, subtitle) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            message = ""
                            state.settingsPage = key
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("\u203A", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }

        if (p == "sync") Section(
            "Sync between phones",
            "Enter the same server address and sync key on every phone. Data is then shared automatically " +
                "and bill numbers form one series. Bills made without internet show \"number pending\" until the next sync."
        ) {
            OutlinedTextField(
                value = urlText, onValueChange = { urlText = it },
                label = { Text("Server address (e.g. my-shop.vercel.app)") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = keyText, onValueChange = { keyText = it },
                label = { Text("Sync key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            ActionButton(if (state.syncing) "Syncing..." else "Save and sync now") {
                state.saveSyncSettings(urlText, keyText)
                scope.launch { message = state.syncNow(true) }
            }
            if (state.syncStatus.isNotEmpty() || state.lastSyncMs != 0L) {
                Text(
                    state.syncStatus +
                        (if (state.lastSyncMs != 0L) "\nLast successful sync: ${formatDate(state.lastSyncMs)}" else ""),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (state.syncConfigured) {
                ActionButton("Turn off sync") {
                    state.saveSyncSettings("", "")
                    urlText = ""
                    keyText = ""
                    message = "Sync is off. Your data stays on this phone."
                }
            }
        }

        if (p == "backup") Section(
            "Backup / Restore",
            "Right now: ${state.products.size} products, ${state.bills.size} bills. " +
                "Last backup: ${if (state.lastBackupMs == 0L) "never" else formatDate(state.lastBackupMs)}. " +
                "Your data is stored only on this phone, so back up regularly."
        ) {
            ActionButton("Create backup (.json)") {
                backupLauncher.launch("BillUp-backup-$day.json")
            }
            ActionButton("Backup and share (WhatsApp, Drive...)") {
                message = try {
                    BackupTools.share(context, state.exportJson(), day)
                    state.markBackup()
                    "Backup file is ready. Choose where to send it."
                } catch (e: Exception) {
                    "Could not share the backup: ${e.message}"
                }
            }
            ActionButton("Restore from backup (replaces all data)") {
                restoreLauncher.launch(arrayOf("*/*"))
            }
        }

        if (p == "merge") Section(
            "Use data from another phone",
            "Create a backup on the other phone, send the file here, then merge it. " +
                "Nothing is deleted: new products and bills are added, and clashing bill numbers are renumbered."
        ) {
            ActionButton("Merge backup (keeps current data)") {
                mergeLauncher.launch(arrayOf("*/*"))
            }
        }

        if (p == "auto") Section(
            "Automatic daily copy",
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                "A copy is saved once a day in the Downloads/BillUp folder when you open the app (last 7 are kept). " +
                    "Last automatic copy: ${if (state.lastAutoMs == 0L) "none yet" else formatDate(state.lastAutoMs)}. " +
                    "It is not a replacement for sending a backup to Drive or WhatsApp."
            } else {
                "Not available on this Android version. Please use Create backup or Backup and share."
            }
        ) {}

        if (p == "products") Section(
            "Products (Excel / CSV)",
            "Columns: Name, Purchase Price, Selling Price, Purchased From. A product with the same name is updated."
        ) {
            BulkUploadBar(state) { message = it }
        }

        if (p == "updates") Section(
            "App updates",
            "Installed version: build ${installedBuild(context)}. When a new version is published on GitHub, " +
                "you can install it here. Your data is kept."
        ) {
            ActionButton(if (updateBusy) "Please wait..." else "Check for updates") {
                scope.launch {
                    updateBusy = true
                    message = try {
                        val found = checkForUpdate(context)
                        newUpdate = found
                        if (found == null) "You have the latest version." else "New version available: build ${found.build}."
                    } catch (e: Exception) {
                        "Could not check for updates: ${e.message}"
                    }
                    updateBusy = false
                }
            }
            newUpdate?.let { u ->
                ActionButton("Download and install build ${u.build}") {
                    scope.launch {
                        updateBusy = true
                        message = try {
                            downloadAndInstall(context, u) ?: "Download finished. Confirm the installation on the screen."
                        } catch (e: Exception) {
                            "Update failed: ${e.message}"
                        }
                        updateBusy = false
                    }
                }
            }
        }

        if (p == "bills") Section("Bills (Excel)", "All bills in one Excel file (export only).") {
            ActionButton("Export bills") {
                exportKind = "bills"
                exportLauncher.launch("BillUp-bills.xlsx")
            }
        }
    }
    }

    pendingRestore?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup?") },
            text = { Text("All current products and bills will be replaced with the data from this backup.") },
            confirmButton = {
                TextButton(onClick = {
                    val ok = state.importJson(text)
                    message = if (ok) {
                        "Restored: ${state.products.size} products, ${state.bills.size} bills."
                    } else {
                        "This is not a valid BillUp backup file. Nothing was changed."
                    }
                    pendingRestore = null
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }
        )
    }
}
