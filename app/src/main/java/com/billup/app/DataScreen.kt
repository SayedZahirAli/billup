package com.billup.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

@Composable
fun DataScreen(state: AppState) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<String?>(null) }
    var exportKind by remember { mutableStateOf("") }
    var importKind by remember { mutableStateOf("") }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            message = try {
                context.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(state.exportJson().toByteArray(Charsets.UTF_8))
                }
                "Backup save ho gaya. File ko Drive/WhatsApp me bhi rakh lo."
            } catch (e: Exception) {
                "Backup nahi ho paya: ${e.message}"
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
                if (text.isNullOrBlank()) message = "File khali hai." else pendingRestore = text
            } catch (e: Exception) {
                message = "File nahi khul payi: ${e.message}"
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
                "Excel file save ho gayi."
            } catch (e: Exception) {
                "Export nahi ho paya: ${e.message}"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            message = try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: ByteArray(0)
                val rows = Xlsx.read(bytes)
                if (importKind == "products") state.importProducts(rows) else state.importCustomers(rows)
            } catch (e: Exception) {
                "Import nahi ho paya. Sahi .xlsx file chuno. (${e.message})"
            }
        }
    }

    val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (message.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(message, modifier = Modifier.padding(12.dp))
            }
        }

        Section(
            "Backup / Restore",
            "Abhi: ${state.products.size} products, ${state.customers.size} customers, ${state.bills.size} bills. " +
                "Data sirf is phone me hai, isliye backup regular lo."
        ) {
            ActionButton("Backup banao (.json)") {
                backupLauncher.launch("BillUp-backup-$day.json")
            }
            ActionButton("Backup se restore karo") {
                restoreLauncher.launch(arrayOf("*/*"))
            }
        }

        Section(
            "Products (Excel)",
            "Columns: Name, Purchase Price, Selling Price, Purchased From. Same naam wala product update hota hai."
        ) {
            ActionButton("Export products") {
                exportKind = "products"
                exportLauncher.launch("BillUp-products.xlsx")
            }
            ActionButton("Import products") {
                importKind = "products"
                importLauncher.launch(arrayOf("*/*"))
            }
            ActionButton("Sample Excel download") {
                exportKind = "products_sample"
                exportLauncher.launch("BillUp-products-sample.xlsx")
            }
        }

        Section(
            "Customers (Excel)",
            "Columns: Name, Phone. Same naam wala customer update hota hai."
        ) {
            ActionButton("Export customers") {
                exportKind = "customers"
                exportLauncher.launch("BillUp-customers.xlsx")
            }
            ActionButton("Import customers") {
                importKind = "customers"
                importLauncher.launch(arrayOf("*/*"))
            }
            ActionButton("Sample Excel download") {
                exportKind = "customers_sample"
                exportLauncher.launch("BillUp-customers-sample.xlsx")
            }
        }

        Section("Bills (Excel)", "Saare bills ek Excel file me (sirf export).") {
            ActionButton("Export bills") {
                exportKind = "bills"
                exportLauncher.launch("BillUp-bills.xlsx")
            }
        }
    }

    pendingRestore?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore karein?") },
            text = { Text("Abhi ka saara data (products, customers, bills) is backup se replace ho jayega.") },
            confirmButton = {
                TextButton(onClick = {
                    val ok = state.importJson(text)
                    message = if (ok) {
                        "Restore ho gaya: ${state.products.size} products, " +
                            "${state.customers.size} customers, ${state.bills.size} bills."
                    } else {
                        "Ye sahi BillUp backup file nahi hai. Data change nahi hua."
                    }
                    pendingRestore = null
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }
        )
    }
}
