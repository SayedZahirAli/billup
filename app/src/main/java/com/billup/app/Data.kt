package com.billup.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Product(
    val id: Long,
    val name: String,
    val purchasePrice: Double,
    val price: Double, // selling price
    val purchasedFrom: String
)

data class Customer(val id: Long, val name: String, val phone: String)

data class BillItem(val name: String, val price: Double, val qty: Int) {
    val amount: Double get() = price * qty
}

data class Bill(
    val id: Long,
    val number: Int,
    val date: Long,
    val customer: String,
    val items: List<BillItem>
) {
    val total: Double get() = items.sumOf { it.amount }
}

class AppState(context: Context) {
    companion object {
        const val DEFAULT_CUSTOMER = "WalkIN"
    }

    private val prefs =
        context.applicationContext.getSharedPreferences("billup_data", Context.MODE_PRIVATE)

    val products = mutableStateListOf<Product>()
    val customers = mutableStateListOf<Customer>()
    val bills = mutableStateListOf<Bill>()
    val cart = mutableStateListOf<BillItem>()
    var cartCustomer by mutableStateOf(DEFAULT_CUSTOMER)
    var editingBillId by mutableStateOf<Long?>(null)

    private var lastId = 0L

    private fun nextId(): Long {
        val now = System.currentTimeMillis()
        lastId = if (now > lastId) now else lastId + 1
        return lastId
    }

    init {
        load()
    }

    // ---- Products ----
    fun addProduct(name: String, purchasePrice: Double, price: Double, purchasedFrom: String) {
        products.add(Product(nextId(), name, purchasePrice, price, purchasedFrom))
        save()
    }

    fun updateProduct(p: Product) {
        val i = products.indexOfFirst { it.id == p.id }
        if (i >= 0) {
            products[i] = p
            save()
        }
    }

    fun removeProduct(p: Product) {
        products.remove(p)
        save()
    }

    // ---- Customers ----
    fun addCustomer(name: String, phone: String) {
        customers.add(Customer(nextId(), name, phone))
        save()
    }

    fun updateCustomer(c: Customer) {
        val i = customers.indexOfFirst { it.id == c.id }
        if (i >= 0) {
            customers[i] = c
            save()
        }
    }

    fun removeCustomer(c: Customer) {
        customers.remove(c)
        save()
    }

    // ---- Cart ----
    fun addToCart(name: String, price: Double, qty: Int = 1) {
        val i = cart.indexOfFirst { it.name == name && it.price == price }
        if (i >= 0) {
            cart[i] = cart[i].copy(qty = cart[i].qty + qty)
        } else {
            cart.add(BillItem(name, price, qty))
        }
    }

    fun changeQty(index: Int, delta: Int) {
        val item = cart.getOrNull(index) ?: return
        val q = item.qty + delta
        if (q <= 0) cart.removeAt(index) else cart[index] = item.copy(qty = q)
    }

    // ---- Bills ----
    fun startEdit(bill: Bill) {
        cart.clear()
        cart.addAll(bill.items)
        cartCustomer = bill.customer
        editingBillId = bill.id
    }

    fun cancelEdit() {
        cart.clear()
        cartCustomer = DEFAULT_CUSTOMER
        editingBillId = null
    }

    private fun newBill(customer: String): Bill {
        val next = (bills.maxOfOrNull { it.number } ?: 0) + 1
        val id = nextId()
        return Bill(id, next, id, customer, cart.toList())
    }

    fun saveBill(): Bill? {
        if (cart.isEmpty()) return null
        val customer = cartCustomer.trim().ifEmpty { DEFAULT_CUSTOMER }
        val editId = editingBillId
        val idx = if (editId != null) bills.indexOfFirst { it.id == editId } else -1
        val saved: Bill
        if (idx >= 0) {
            saved = bills[idx].copy(customer = customer, items = cart.toList())
            bills[idx] = saved
        } else {
            saved = newBill(customer)
            bills.add(0, saved)
        }
        cart.clear()
        cartCustomer = DEFAULT_CUSTOMER
        editingBillId = null
        save()
        return saved
    }

    fun removeBill(b: Bill) {
        bills.remove(b)
        save()
    }

    // ---- Backup / Restore (JSON) ----
    fun exportJson(): String =
        JSONObject()
            .put("app", "BillUp")
            .put("version", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("products", productsJson())
            .put("customers", customersJson())
            .put("bills", billsJson())
            .toString(2)

    /** Replaces all data with the backup. Returns false (and changes nothing) if the file is invalid. */
    fun importJson(text: String): Boolean {
        return try {
            val o = JSONObject(text)
            val p = parseProducts(o.getJSONArray("products"))
            val c = parseCustomers(o.getJSONArray("customers"))
            val b = parseBills(o.getJSONArray("bills"))
            products.clear()
            products.addAll(p)
            customers.clear()
            customers.addAll(c)
            bills.clear()
            bills.addAll(b)
            cart.clear()
            cartCustomer = DEFAULT_CUSTOMER
            editingBillId = null
            save()
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---- Excel import ----
    private fun cell(row: List<String>, i: Int): String = row.getOrElse(i) { "" }.trim()

    fun importProducts(rows: List<List<String>>): String {
        if (rows.isEmpty()) return "File khali hai."
        val hasHeader = rows[0].firstOrNull()?.contains("name", ignoreCase = true) == true
        val h = if (hasHeader) rows[0].map { it.trim().lowercase() } else emptyList()
        val nameI = h.indexOfFirst { it.contains("name") }.takeIf { it >= 0 } ?: 0
        val fromI = h.indexOfFirst { it.contains("from") || it.contains("supplier") }
            .takeIf { it >= 0 } ?: 3
        val sellI = h.indexOfFirst { it.contains("sell") || it.contains("mrp") || it == "price" }
            .takeIf { it >= 0 } ?: 2
        val buyI = h.indexOfFirst {
            (it.contains("purchase") || it.contains("cost")) && !it.contains("from")
        }.takeIf { it >= 0 } ?: 1

        var added = 0
        var updated = 0
        var skipped = 0
        for (row in rows.drop(if (hasHeader) 1 else 0)) {
            if (row.all { it.isBlank() }) continue
            val name = cell(row, nameI)
            val sell = cell(row, sellI).toDoubleOrNull()
            if (name.isEmpty() || sell == null) {
                skipped++
                continue
            }
            val buy = cell(row, buyI).toDoubleOrNull() ?: 0.0
            val from = cell(row, fromI)
            val i = products.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (i >= 0) {
                products[i] = products[i].copy(
                    name = name, purchasePrice = buy, price = sell, purchasedFrom = from
                )
                updated++
            } else {
                products.add(Product(nextId(), name, buy, sell, from))
                added++
            }
        }
        save()
        return "Products import: $added naye, $updated update, $skipped skip."
    }

    private fun cleanPhone(s: String): String {
        val t = s.trim()
        return if (Regex("^[0-9.]+[eE][+-]?[0-9]+$").matches(t)) {
            try {
                java.math.BigDecimal(t).toPlainString()
            } catch (e: Exception) {
                t
            }
        } else if (Regex("^[0-9]+\\.0+$").matches(t)) {
            t.substringBefore('.')
        } else {
            t
        }
    }

    fun importCustomers(rows: List<List<String>>): String {
        if (rows.isEmpty()) return "File khali hai."
        val hasHeader = rows[0].firstOrNull()?.contains("name", ignoreCase = true) == true
        val h = if (hasHeader) rows[0].map { it.trim().lowercase() } else emptyList()
        val nameI = h.indexOfFirst { it.contains("name") }.takeIf { it >= 0 } ?: 0
        val phoneI = h.indexOfFirst {
            it.contains("phone") || it.contains("mobile") || it.contains("contact")
        }.takeIf { it >= 0 } ?: 1

        var added = 0
        var updated = 0
        var skipped = 0
        for (row in rows.drop(if (hasHeader) 1 else 0)) {
            if (row.all { it.isBlank() }) continue
            val name = cell(row, nameI)
            if (name.isEmpty()) {
                skipped++
                continue
            }
            val phone = cleanPhone(cell(row, phoneI))
            val i = customers.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (i >= 0) {
                customers[i] = customers[i].copy(name = name, phone = phone)
                updated++
            } else {
                customers.add(Customer(nextId(), name, phone))
                added++
            }
        }
        save()
        return "Customers import: $added naye, $updated update, $skipped skip."
    }

    // ---- Storage (SharedPreferences + JSON) ----
    private fun productsJson(): JSONArray {
        val a = JSONArray()
        products.forEach {
            a.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("purchase", it.purchasePrice)
                    .put("price", it.price)
                    .put("from", it.purchasedFrom)
            )
        }
        return a
    }

    private fun customersJson(): JSONArray {
        val a = JSONArray()
        customers.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone))
        }
        return a
    }

    private fun billsJson(): JSONArray {
        val a = JSONArray()
        bills.forEach { bill ->
            val items = JSONArray()
            bill.items.forEach { i ->
                items.put(
                    JSONObject().put("name", i.name).put("price", i.price).put("qty", i.qty)
                )
            }
            a.put(
                JSONObject()
                    .put("id", bill.id)
                    .put("number", bill.number)
                    .put("date", bill.date)
                    .put("customer", bill.customer)
                    .put("items", items)
            )
        }
        return a
    }

    private fun parseProducts(a: JSONArray): List<Product> {
        val list = ArrayList<Product>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            list.add(
                Product(
                    o.getLong("id"),
                    o.getString("name"),
                    o.optDouble("purchase", 0.0),
                    o.getDouble("price"),
                    o.optString("from", "")
                )
            )
        }
        return list
    }

    private fun parseCustomers(a: JSONArray): List<Customer> {
        val list = ArrayList<Customer>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            list.add(Customer(o.getLong("id"), o.getString("name"), o.optString("phone", "")))
        }
        return list
    }

    private fun parseBills(a: JSONArray): List<Bill> {
        val list = ArrayList<Bill>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val itemsJson = o.getJSONArray("items")
            val items = ArrayList<BillItem>()
            for (j in 0 until itemsJson.length()) {
                val it = itemsJson.getJSONObject(j)
                items.add(BillItem(it.getString("name"), it.getDouble("price"), it.getInt("qty")))
            }
            list.add(
                Bill(
                    o.getLong("id"),
                    o.getInt("number"),
                    o.getLong("date"),
                    o.getString("customer"),
                    items
                )
            )
        }
        return list
    }

    private fun save() {
        prefs.edit()
            .putString("products", productsJson().toString())
            .putString("customers", customersJson().toString())
            .putString("bills", billsJson().toString())
            .apply()
    }

    private fun load() {
        try {
            products.addAll(parseProducts(JSONArray(prefs.getString("products", "[]"))))
            customers.addAll(parseCustomers(JSONArray(prefs.getString("customers", "[]"))))
            bills.addAll(parseBills(JSONArray(prefs.getString("bills", "[]"))))
        } catch (e: Exception) {
            products.clear()
            customers.clear()
            bills.clear()
        }
    }
}
