package com.billup.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun money(v: Double): String = "\u20B9" + String.format(Locale.US, "%.2f", v)

fun plain(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

fun formatDate(ms: Long): String =
    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))

fun shareBill(context: Context, bill: Bill) {
    val sb = StringBuilder()
    sb.append("BillUp - Bill #${bill.number}\n")
    sb.append("Date: ${formatDate(bill.date)}\n")
    sb.append("Customer: ${bill.customer}\n\n")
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
        "Customers" to Icons.Default.Person,
        "Backup" to Icons.Default.Settings
    )
    Scaffold(
        topBar = { TopAppBar(title = { Text("BillUp") }) },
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
            when (tab) {
                0 -> NewBillScreen(state, onSaved = { tab = 1 })
                1 -> BillsScreen(state, onEdit = { tab = 0 })
                2 -> ProductsScreen(state)
                3 -> CustomersScreen(state)
                else -> DataScreen(state)
            }
        }
    }
}

class FieldSpec(
    val label: String,
    val numeric: Boolean = false,
    val optional: Boolean = false,
    val phone: Boolean = false
)

@Composable
fun FormDialog(
    title: String,
    specs: List<FieldSpec>,
    initial: List<String>,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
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
                            keyboardType = when {
                                spec.numeric -> KeyboardType.Decimal
                                spec.phone -> KeyboardType.Phone
                                else -> KeyboardType.Text
                            }
                        )
                    )
                }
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
fun NewBillScreen(state: AppState, onSaved: () -> Unit) {
    var showCustom by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var custMenu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val total = state.cart.sumOf { it.amount }
    val q = query.trim()
    val suggestions =
        if (q.isEmpty()) emptyList<Product>()
        else state.products.filter { it.name.contains(q, ignoreCase = true) }.take(6)
    val editingNumber = state.bills.firstOrNull { it.id == state.editingBillId }?.number
    val isEditing = state.editingBillId != null

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        if (isEditing) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (editingNumber != null) "Editing Bill #$editingNumber" else "Editing bill",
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
                value = state.cartCustomer,
                onValueChange = { state.cartCustomer = it },
                label = { Text("Customer name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(
                        onClick = { custMenu = true },
                        enabled = state.customers.isNotEmpty()
                    ) { Text("Pick customer") }
                    DropdownMenu(expanded = custMenu, onDismissRequest = { custMenu = false }) {
                        state.customers.forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.name) },
                                onClick = {
                                    state.cartCustomer = c.name
                                    custMenu = false
                                }
                            )
                        }
                    }
                }
                OutlinedButton(onClick = {
                    customName = ""
                    showCustom = true
                }) { Text("+ Custom item") }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Add product (naam likho)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(suggestions) { p ->
            SuggestionRow("${p.name}  -  ${money(p.price)}") {
                state.addToCart(p.name, p.price)
                query = ""
            }
        }
        if (q.isNotEmpty()) {
            item {
                SuggestionRow("+ \"$q\" ko custom item banao") {
                    customName = q
                    showCustom = true
                }
            }
        }
        if (state.cart.isEmpty()) {
            item {
                Text("Cart khali hai. Upar product ka naam likho.")
            }
        }
        itemsIndexed(state.cart) { index, item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleMedium)
                        Text("${money(item.price)} x ${item.qty} = ${money(item.amount)}")
                    }
                    IconButton(onClick = { state.changeQty(index, -1) }) {
                        Text("-", style = MaterialTheme.typography.titleLarge)
                    }
                    Text("${item.qty}", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { state.changeQty(index, 1) }) {
                        Text("+", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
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
                query = ""
                showCustom = false
            }
        )
    }
}

@Composable
fun BillsScreen(state: AppState, onEdit: () -> Unit) {
    val context = LocalContext.current
    if (state.bills.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Abhi koi bill nahi hai.")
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
                            Text("Bill #${bill.number}", style = MaterialTheme.typography.titleMedium)
                            Text(bill.customer)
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
                        IconButton(onClick = { state.removeBill(bill) }) {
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
    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = { showAdd = true },
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) { Text("+ Add product") }
        if (state.products.isEmpty()) {
            Text("Abhi koi product nahi hai.", modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.products, key = { it.id }) { p ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                        IconButton(onClick = { state.removeProduct(p) }) {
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
                state.addProduct(v[0], v[1].toDoubleOrNull() ?: 0.0, v[2].toDoubleOrNull() ?: 0.0, v[3])
                showAdd = false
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
                editing = null
            }
        )
    }
}

private val customerSpecs = listOf(
    FieldSpec("Customer name"),
    FieldSpec("Phone (optional)", optional = true, phone = true)
)

@Composable
fun CustomersScreen(state: AppState) {
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Customer?>(null) }
    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = { showAdd = true },
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) { Text("+ Add customer") }
        if (state.customers.isEmpty()) {
            Text("Abhi koi customer nahi hai.", modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.customers, key = { it.id }) { c ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium)
                            if (c.phone.isNotBlank()) Text(c.phone)
                        }
                        IconButton(onClick = { editing = c }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = { state.removeCustomer(c) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
    if (showAdd) {
        FormDialog(
            title = "New customer",
            specs = customerSpecs,
            initial = listOf("", ""),
            confirmText = "Add",
            onDismiss = { showAdd = false },
            onConfirm = { v ->
                state.addCustomer(v[0], v[1])
                showAdd = false
            }
        )
    }
    editing?.let { c ->
        FormDialog(
            title = "Edit customer",
            specs = customerSpecs,
            initial = listOf(c.name, c.phone),
            confirmText = "Save",
            onDismiss = { editing = null },
            onConfirm = { v ->
                state.updateCustomer(c.copy(name = v[0], phone = v[1]))
                editing = null
            }
        )
    }
}
