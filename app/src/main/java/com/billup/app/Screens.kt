package com.billup.app

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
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
        "Customers" to Icons.Default.Person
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
                1 -> BillsScreen(state)
                2 -> ProductsScreen(state)
                else -> CustomersScreen(state)
            }
        }
    }
}

@Composable
fun TwoFieldDialog(
    title: String,
    firstLabel: String,
    secondLabel: String,
    secondNumeric: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val valid = first.isNotBlank() && (!secondNumeric || second.toDoubleOrNull() != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(firstLabel) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = second,
                    onValueChange = { second = it },
                    label = { Text(secondLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (secondNumeric) KeyboardType.Decimal else KeyboardType.Phone
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(first.trim(), second.trim()) }, enabled = valid) {
                Text("Add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun NewBillScreen(state: AppState, onSaved: () -> Unit) {
    var showCustom by remember { mutableStateOf(false) }
    var prodMenu by remember { mutableStateOf(false) }
    var custMenu by remember { mutableStateOf(false) }
    val total = state.cart.sumOf { it.amount }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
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
                Box {
                    OutlinedButton(
                        onClick = { prodMenu = true },
                        enabled = state.products.isNotEmpty()
                    ) { Text("Add product") }
                    DropdownMenu(expanded = prodMenu, onDismissRequest = { prodMenu = false }) {
                        state.products.forEach { p ->
                            DropdownMenuItem(
                                text = { Text("${p.name} - ${money(p.price)}") },
                                onClick = {
                                    state.addToCart(p.name, p.price)
                                    prodMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = { showCustom = true }) { Text("+ Custom item") }
        }
        if (state.cart.isEmpty()) {
            item {
                Text("Cart khali hai. Product ya custom item jodo.")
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
                onClick = { if (state.saveBill() != null) onSaved() },
                enabled = state.cart.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Bill") }
        }
    }

    if (showCustom) {
        TwoFieldDialog(
            title = "Custom item",
            firstLabel = "Item name",
            secondLabel = "Price",
            secondNumeric = true,
            onDismiss = { showCustom = false },
            onConfirm = { name, price ->
                state.addToCart(name, price.toDoubleOrNull() ?: 0.0)
                showCustom = false
            }
        )
    }
}

@Composable
fun BillsScreen(state: AppState) {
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

@Composable
fun ProductsScreen(state: AppState) {
    var show by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = { show = true },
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
                            Text(money(p.price))
                        }
                        IconButton(onClick = { state.removeProduct(p) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
    if (show) {
        TwoFieldDialog(
            title = "New product",
            firstLabel = "Product name",
            secondLabel = "Price",
            secondNumeric = true,
            onDismiss = { show = false },
            onConfirm = { name, price ->
                state.addProduct(name, price.toDoubleOrNull() ?: 0.0)
                show = false
            }
        )
    }
}

@Composable
fun CustomersScreen(state: AppState) {
    var show by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = { show = true },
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
                        IconButton(onClick = { state.removeCustomer(c) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
    if (show) {
        TwoFieldDialog(
            title = "New customer",
            firstLabel = "Customer name",
            secondLabel = "Phone (optional)",
            secondNumeric = false,
            onDismiss = { show = false },
            onConfirm = { name, phone ->
                state.addCustomer(name, phone)
                show = false
            }
        )
    }
}
