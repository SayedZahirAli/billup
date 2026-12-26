package com.billup.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun money(v: Double): String = "\u20B9" + String.format(Locale.US, "%.2f", v)

fun plain(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

fun billLabel(b: Bill): String =
    if (b.number > 0) "Bill #${b.number}" else "Bill (number pending)"

fun formatDate(ms: Long): String =
    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))

fun shareBill(context: Context, bill: Bill) {
    val sb = StringBuilder()
    sb.append("BillUp - ${billLabel(bill)}\n")
    sb.append("Date: ${formatDate(bill.date)}\n\n")
    bill.items.forEach {
        sb.append("${it.name}  ${it.qty} x ${money(it.price)} = ${money(it.amount)}\n")
    }
    sb.append("\nTotal: ${money(bill.total)}")
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, sb.toString())
    }
    context.startActivity(Intent.createChooser(intent, "Share bill"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillUpApp(state: AppState) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf(
        "New Bill" to Icons.Default.Add,
        "Bills" to Icons.Default.Menu,
        "Products" to Icons.Default.ShoppingCart,
        "Settings" to Icons.Default.Settings
    )
    // Look for a new version once when the app opens.
    val appContext = LocalContext.current
    val updateScope = rememberCoroutineScope()
    var offered by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateNote by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val found = try {
            withTimeoutOrNull(8000) { checkForUpdate(appContext) }
        } catch (e: Exception) {
            null
        }
        // If the person tapped Skip meanwhile, a late answer is ignored.
        if (checking) offered = found
        checking = false
    }
    if (checking) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Checking for updates") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Please wait...")
                }
            },
            confirmButton = { TextButton(onClick = { checking = false }) { Text("Skip") } }
        )
    }
    offered?.let { u ->
        AlertDialog(
            onDismissRequest = { offered = null },
            title = { Text("New version available") },
            text = {
                Text(
                    if (updateNote.isNotEmpty()) updateNote
                    else "Build ${u.build} is ready. Your data stays on the phone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    updateScope.launch {
                        updateNote = try {
                            downloadAndInstall(appContext, u) ?: ""
                        } catch (e: Exception) {
                            "Update failed: ${e.message}"
                        }
                        if (updateNote.isEmpty()) offered = null
                    }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { offered = null }) { Text("Later") } }
        )
    }

    // Sync: at start, shortly after every change, and once a minute while the app is open.
    LaunchedEffect(state.syncConfigured, checking) {
        if (state.syncConfigured && !checking) state.syncNow(blocking = true)
    }
    LaunchedEffect(state.changeCounter, state.syncConfigured) {
        if (state.syncConfigured && state.changeCounter > 0) {
            delay(1500)
            state.syncNow()
        }
    }
    LaunchedEffect(state.syncConfigured) {
        while (state.syncConfigured) {
            delay(60_000)
            state.syncNow()
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("BillUp") })
                // A thin bar for quiet background syncs; the big loading box is for syncs you wait for.
                if (state.syncing && !state.blockingSync) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, pair ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(pair.second, contentDescription = pair.first) },
                        label = { Text(pair.first) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    // Slide in the direction of the tab that was tapped.
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(300)) { full -> full * dir / 4 } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) { full -> -full * dir / 4 } + fadeOut(tween(150)))
                },
                label = "tabs"
            ) { current ->
                when (current) {
                    0 -> NewBillScreen(state, onSaved = { tab = 1 }, onGoBackup = { state.settingsPage = "backup"; tab = 3 })
                    1 -> BillsScreen(state, onEdit = { tab = 0 })
                    2 -> ProductsScreen(state)
                    else -> DataScreen(state)
                }
            }
        }
    }
    if (state.blockingSync) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99000000))
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Card {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Syncing your data...")
                    TextButton(onClick = { state.blockingSync = false }) { Text("Continue without waiting") }
                }
            }
        }
    }
    }
}

class FieldSpec(
    val label: String,
    val numeric: Boolean = false,
    val optional: Boolean = false
)

@Composable
fun FormDialog(
    title: String,
    specs: List<FieldSpec>,
    initial: List<String>,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    extra: (@Composable () -> Unit)? = null
) {
    val values = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    val valid = specs.indices.all { i ->
        val v = values[i].trim()
        when {
            i == 0 -> v.isNotEmpty()
            specs[i].numeric -> if (v.isEmpty()) specs[i].optional else v.toDoubleOrNull() != null
            else -> true
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                specs.forEachIndexed { i, spec ->
                    OutlinedTextField(
                        value = values[i],
                        onValueChange = { values[i] = it },
                        label = { Text(spec.label) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (spec.numeric) KeyboardType.Decimal else KeyboardType.Text
                        )
                    )
                }
                extra?.invoke()
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(values.map { it.trim() }) }, enabled = valid) {
                Text(confirmText)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SuggestionRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(12.dp)
    )
}

@Composable
private fun CartRow(
    item: BillItem,
    focusName: String?,
    onFocusHandled: () -> Unit,
    onQty: (Int) -> Unit,
    onRemove: () -> Unit
) {
    val focus = remember { FocusRequester() }
    val initialText = item.qty.toString()
    var tf by remember { mutableStateOf(TextFieldValue(initialText, TextRange(0, initialText.length))) }

    LaunchedEffect(item.qty) {
        if (tf.text.toIntOrNull() != item.qty) tf = TextFieldValue(item.qty.toString())
    }
    LaunchedEffect(focusName) {
        if (focusName != null && focusName == item.name) {
            try {
                focus.requestFocus()
            } catch (e: Exception) {
                // field not ready yet; user can tap it
            }
            onFocusHandled()
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Text("${money(item.price)} x ${item.qty} = ${money(item.amount)}")
            }
            OutlinedTextField(
                value = tf,
                onValueChange = { v ->
                    val digits = v.text.filter { c -> c.isDigit() }.take(5)
                    tf = v.copy(text = digits)
                    val q = digits.toIntOrNull()
                    if (q != null && q > 0) onQty(q)
                },
                label = { Text("Qty") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(88.dp).focusRequester(focus)
            )
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = "Remove")
            }
        }
    }
}

@Composable
fun NewBillScreen(state: AppState, onSaved: () -> Unit, onGoBackup: () -> Unit) {
    var showCustom by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var focusName by remember { mutableStateOf<String?>(null) }
    val total = state.cart.sumOf { it.amount }
    val q = query.trim()
    val suggestions =
        if (q.isEmpty()) emptyList<Product>()
        else state.products.filter { it.name.contains(q, ignoreCase = true) }.take(6)
    val editingBill = state.bills.firstOrNull { it.id == state.editingBillId }
    val isEditing = state.editingBillId != null
    val daysSince = ((System.currentTimeMillis() - state.lastBackupMs) / 86_400_000L).toInt()
    val needsBackup = state.hasData && (state.lastBackupMs == 0L || daysSince >= 3)

    LaunchedEffect(focusName) {
        if (focusName != null) {
            delay(500)
            focusName = null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        if (needsBackup) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (state.lastBackupMs == 0L) "No backup yet. Back up to keep your data safe."
                            else "Last backup was $daysSince days ago.",
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onGoBackup) { Text("Back up") }
                    }
                }
            }
        }
        if (isEditing) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (editingBill != null) "Editing ${billLabel(editingBill)}" else "Editing bill",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = { state.cancelEdit() }) { Text("Cancel edit") }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Add product (type name)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(suggestions) { p ->
            SuggestionRow("${p.name}  -  ${money(p.price)}") {
                state.addToCart(p.name, p.price)
                focusName = p.name
                query = ""
            }
        }
        if (q.isNotEmpty()) {
            item {
                SuggestionRow("+ Add \"$q\" as custom item") {
                    customName = q
                    showCustom = true
                }
            }
        } else {
            item {
                OutlinedButton(onClick = {
                    customName = ""
                    showCustom = true
                }) { Text("+ Custom item") }
            }
        }
        if (state.cart.isEmpty()) {
            item {
                Text("The cart is empty. Type a product name above.")
            }
        }
        itemsIndexed(state.cart, key = { _, it -> "${it.name}|${it.price}" }) { index, item ->
            CartRow(
                item = item,
                focusName = focusName,
                onFocusHandled = { focusName = null },
                onQty = { state.setQty(index, it) },
                onRemove = { state.removeFromCart(index) }
            )
        }
        item {
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Total", style = MaterialTheme.typography.titleLarge)
                Text(
                    money(total),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Button(
                onClick = {
                    if (state.saveBill() != null) {
                        query = ""
                        onSaved()
                    }
                },
                enabled = state.cart.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (isEditing) "Update Bill" else "Save Bill") }
        }
    }

    if (showCustom) {
        FormDialog(
            title = "Custom item",
            specs = listOf(FieldSpec("Item name"), FieldSpec("Price", numeric = true)),
            initial = listOf(customName, ""),
            confirmText = "Add",
            onDismiss = { showCustom = false },
            onConfirm = { v ->
                state.addToCart(v[0], v[1].toDoubleOrNull() ?: 0.0)
                focusName = v[0]
                query = ""
                showCustom = false
            }
        )
    }
}

@Composable
fun BillsScreen(state: AppState, onEdit: () -> Unit) {
    val context = LocalContext.current
    var billToDelete by remember { mutableStateOf<Bill?>(null) }
    billToDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { billToDelete = null },
            title = { Text("Delete bill?") },
            text = { Text("${billLabel(b)} (${money(b.total)}) will be deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    state.removeBill(b)
                    billToDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { billToDelete = null }) { Text("Cancel") } }
        )
    }
    if (state.bills.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No bills yet.")
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        items(state.bills, key = { it.id }) { bill ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(billLabel(bill), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${formatDate(bill.date)} - ${bill.items.size} items",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            money(bill.total),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = {
                            state.startEdit(bill)
                            onEdit()
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = { shareBill(context, bill) }) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = { billToDelete = bill }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
}

private val productSpecs = listOf(
    FieldSpec("Product name"),
    FieldSpec("Purchase price", numeric = true, optional = true),
    FieldSpec("Selling price", numeric = true),
    FieldSpec("Purchased from", optional = true)
)

@Composable
fun ProductsScreen(state: AppState) {
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Product?>(null) }
    var bulkMessage by remember { mutableStateOf("") }
    var productToDelete by remember { mutableStateOf<Product?>(null) }
    var viewing by remember { mutableStateOf<Product?>(null) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var photoRemoved by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Search, sort and filters for the list.
    var query by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var minPrice by remember { mutableStateOf("") }
    var maxPrice by remember { mutableStateOf("") }
    var supplier by remember { mutableStateOf("") }
    val sortNames = listOf(
        "Name A to Z", "Name Z to A", "Selling price: low to high", "Selling price: high to low",
        "Purchase price: low to high", "Purchase price: high to low", "Profit: high to low", "Newest first", "Oldest first"
    )
    val suppliers = remember(state.products.size, state.changeCounter) {
        state.products.map { it.purchasedFrom.trim() }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }
    }
    val shown = remember(state.products.toList(), query, sortBy, minPrice, maxPrice, supplier) {
        val lo = minPrice.toDoubleOrNull()
        val hi = maxPrice.toDoubleOrNull()
        val q = query.trim().lowercase()
        val filtered = state.products.filter { p ->
            (q.isEmpty() || p.name.lowercase().contains(q) || p.purchasedFrom.lowercase().contains(q)) &&
                (lo == null || p.price >= lo) && (hi == null || p.price <= hi) &&
                (supplier.isEmpty() || p.purchasedFrom.trim().equals(supplier, ignoreCase = true))
        }
        when (sortBy) {
            0 -> filtered.sortedBy { it.name.lowercase() }
            1 -> filtered.sortedByDescending { it.name.lowercase() }
            2 -> filtered.sortedBy { it.price }
            3 -> filtered.sortedByDescending { it.price }
            4 -> filtered.sortedBy { it.purchasePrice }
            5 -> filtered.sortedByDescending { it.purchasePrice }
            6 -> filtered.sortedByDescending { it.price - it.purchasePrice }
            7 -> filtered.sortedByDescending { it.id }
            else -> filtered.sortedBy { it.id }
        }
    }
    val filtersOn = minPrice.isNotBlank() || maxPrice.isNotBlank() || supplier.isNotEmpty()
    viewing?.let { p ->
        val big = remember(p.id, state.photoVersion) { ProductPhotos.loadFile(context, p.id, 1024) }
        AlertDialog(
            onDismissRequest = { viewing = null },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (big != null) {
                        Image(
                            bitmap = big,
                            contentDescription = p.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text("No photo for this product yet. Tap Edit to add one.")
                    }
                    Text(p.name, style = MaterialTheme.typography.titleLarge)
                    Text("Selling price: ${money(p.price)}")
                    Text("Purchase price: ${money(p.purchasePrice)}")
                    if (p.purchasedFrom.isNotBlank()) Text("Purchased from: ${p.purchasedFrom}")
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Close") } },
            dismissButton = {
                TextButton(onClick = {
                    photoUri = null
                    photoRemoved = false
                    editing = p
                    viewing = null
                }) { Text("Edit") }
            }
        )
    }
    productToDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { productToDelete = null },
            title = { Text("Delete product?") },
            text = { Text("\"${p.name}\" will be removed from your products. Old bills are not changed.") },
            confirmButton = {
                TextButton(onClick = {
                    state.removeProduct(p)
                    productToDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { productToDelete = null }) { Text("Cancel") } }
        )
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    photoUri = null
                    photoRemoved = false
                    showAdd = true
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("+ Add product") }
            BulkUploadBar(state) { bulkMessage = it }
            if (bulkMessage.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(bulkMessage, modifier = Modifier.padding(12.dp))
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search products") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(onClick = { sortMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Sort: ${sortNames[sortBy]}", maxLines = 1)
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        sortNames.forEachIndexed { i, name ->
                            DropdownMenuItem(text = { Text(name) }, onClick = { sortBy = i; sortMenu = false })
                        }
                    }
                }
                OutlinedButton(onClick = { showFilters = !showFilters }) {
                    Text(if (filtersOn) "Filters (on)" else "Filters")
                }
            }
            if (showFilters) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minPrice,
                        onValueChange = { minPrice = it },
                        label = { Text("Min selling price") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxPrice,
                        onValueChange = { maxPrice = it },
                        label = { Text("Max selling price") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (suppliers.isNotEmpty()) {
                    Text("Purchased from", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suppliers.forEach { name ->
                            FilterChip(
                                selected = supplier.equals(name, ignoreCase = true),
                                onClick = { supplier = if (supplier.equals(name, ignoreCase = true)) "" else name },
                                label = { Text(name) }
                            )
                        }
                    }
                }
                if (filtersOn) {
                    TextButton(onClick = { minPrice = ""; maxPrice = ""; supplier = "" }) { Text("Clear filters") }
                }
            }
            Text(
                "Showing ${shown.size} of ${state.products.size}",
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (state.products.isEmpty()) {
            Text("No products yet.", modifier = Modifier.padding(horizontal = 16.dp))
        } else if (shown.isEmpty()) {
            Text("No product matches.", modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(shown, key = { it.id }) { p ->
                Card(modifier = Modifier.fillMaxWidth().clickable { viewing = p }) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val thumb = remember(p.id, state.photoVersion) {
                            ProductPhotos.loadFile(context, p.id, 160)
                        }
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium)
                            Text("Buy ${money(p.purchasePrice)}  |  Sell ${money(p.price)}")
                            if (p.purchasedFrom.isNotBlank()) {
                                Text(
                                    "From: ${p.purchasedFrom}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        IconButton(onClick = { editing = p }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = { productToDelete = p }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
    if (showAdd) {
        FormDialog(
            title = "New product",
            specs = productSpecs,
            initial = listOf("", "", "", ""),
            confirmText = "Add",
            onDismiss = { showAdd = false },
            onConfirm = { v ->
                val id = state.addProduct(v[0], v[1].toDoubleOrNull() ?: 0.0, v[2].toDoubleOrNull() ?: 0.0, v[3])
                photoUri?.let { if (ProductPhotos.saveFrom(context, id, it)) state.photoChanged() }
                photoUri = null
                showAdd = false
            },
            extra = {
                ProductPhotoPicker(
                    existingId = null,
                    picked = photoUri,
                    removed = false,
                    onPick = { photoUri = it },
                    onRemove = { photoUri = null }
                )
            }
        )
    }
    editing?.let { p ->
        FormDialog(
            title = "Edit product",
            specs = productSpecs,
            initial = listOf(p.name, plain(p.purchasePrice), plain(p.price), p.purchasedFrom),
            confirmText = "Save",
            onDismiss = { editing = null },
            onConfirm = { v ->
                state.updateProduct(
                    p.copy(
                        name = v[0],
                        purchasePrice = v[1].toDoubleOrNull() ?: 0.0,
                        price = v[2].toDoubleOrNull() ?: 0.0,
                        purchasedFrom = v[3]
                    )
                )
                if (photoRemoved) {
                    ProductPhotos.delete(context, p.id)
                    state.photoChanged()
                }
                photoUri?.let { if (ProductPhotos.saveFrom(context, p.id, it)) state.photoChanged() }
                photoUri = null
                photoRemoved = false
                editing = null
            },
            extra = {
                ProductPhotoPicker(
                    existingId = p.id,
                    picked = photoUri,
                    removed = photoRemoved,
                    onPick = {
                        photoUri = it
                        photoRemoved = false
                    },
                    onRemove = {
                        photoUri = null
                        photoRemoved = true
                    }
                )
            }
        )
    }
}
