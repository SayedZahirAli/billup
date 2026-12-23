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

data class BillItem(val name: String, val price: Double, val qty: Int) {
    val amount: Double get() = price * qty
}

data class Bill(
    val id: Long,
    val number: Int,
    val date: Long,
    val items: List<BillItem>
) {
    val total: Double get() = items.sumOf { it.amount }
}

class AppState(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("billup_data", Context.MODE_PRIVATE)

    val products = mutableStateListOf<Product>()
    val bills = mutableStateListOf<Bill>()
    val cart = mutableStateListOf<BillItem>()
    var editingBillId by mutableStateOf<Long?>(null)
    var lastBackupMs by mutableStateOf(prefs.getLong("last_backup", 0L))
    var lastAutoMs by mutableStateOf(prefs.getLong("last_auto", 0L))

    val hasData: Boolean get() = products.isNotEmpty() || bills.isNotEmpty()

    fun markBackup() {
        lastBackupMs = System.currentTimeMillis()
        prefs.edit().putLong("last_backup", lastBackupMs).apply()
    }

    fun markAuto(ms: Long) {
        lastAutoMs = ms
        prefs.edit().putLong("last_auto", ms).apply()
    }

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

    // ---- Cart ----
    fun addToCart(name: String, price: Double, qty: Int = 1) {
        val i = cart.indexOfFirst { it.name == name && it.price == price }
        if (i >= 0) {
            cart[i] = cart[i].copy(qty = cart[i].qty + qty)
        } else {
            cart.add(BillItem(name, price, qty))
        }
    }

    fun setQty(index: Int, qty: Int) {
        val item = cart.getOrNull(index) ?: return
        if (qty > 0) cart[index] = item.copy(qty = qty)
    }

    fun removeFromCart(index: Int) {
        if (index in cart.indices) cart.removeAt(index)
    }

    // ---- Bills ----
    fun startEdit(bill: Bill) {
        cart.clear()
        cart.addAll(bill.items)
        editingBillId = bill.id
    }

    fun cancelEdit() {
        cart.clear()
        editingBillId = null
    }

    private fun newBill(): Bill {
        val next = (bills.maxOfOrNull { it.number } ?: 0) + 1
        val id = nextId()
        return Bill(id, next, id, cart.toList())
    }

    fun saveBill(): Bill? {
        if (cart.isEmpty()) return null
        val editId = editingBillId
        val idx = if (editId != null) bills.indexOfFirst { it.id == editId } else -1
        val saved: Bill
        if (idx >= 0) {
            saved = bills[idx].copy(items = cart.toList())
            bills[idx] = saved
        } else {
            saved = newBill()
            bills.add(0, saved)
        }
        cart.clear()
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
            .put("version", 2)
            .put("exportedAt", System.currentTimeMillis())
            .put("products", productsJson())
            .put("bills", billsJson())
            .toString(2)

    /** Replaces all data with the backup. Returns false (and changes nothing) if the file is invalid. */
    fun importJson(text: String): Boolean {
        return try {
            val o = JSONObject(text)
            val p = parseProducts(o.getJSONArray("products"))
            val b = parseBills(o.getJSONArray("bills"))
            products.clear()
            products.addAll(p)
            bills.clear()
            bills.addAll(b)
            cart.clear()
            editingBillId = null
            save()
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Adds products and bills from a backup to the current data without deleting anything.
     * Products are matched by name (existing ones are kept as they are). Bills already present
     * (same id) are skipped; bills whose number clashes get the next free number.
     */
    fun mergeJson(text: String): String {
        val inProducts: List<Product>
        val inBills: List<Bill>
        try {
            val o = JSONObject(text)
            inProducts = parseProducts(o.getJSONArray("products"))
            inBills = parseBills(o.getJSONArray("bills"))
        } catch (e: Exception) {
            return "This is not a valid BillUp backup file. Nothing was changed."
        }

        var pAdded = 0
        var pKept = 0
        for (p in inProducts) {
            if (products.any { it.name.equals(p.name, ignoreCase = true) }) {
                pKept++
            } else {
                products.add(p.copy(id = nextId()))
                pAdded++
            }
        }

        var bAdded = 0
        var bDup = 0
        var renumbered = 0
        val ids = bills.map { it.id }.toMutableSet()
        val numbers = bills.map { it.number }.toMutableSet()
        val added = ArrayList<Bill>()
        for (b in inBills.sortedBy { it.date }) {
            if (b.id in ids) {
                bDup++
                continue
            }
            var no = b.number
            if (no in numbers) {
                no = (numbers.maxOrNull() ?: 0) + 1
                renumbered++
            }
            numbers.add(no)
            ids.add(b.id)
            added.add(b.copy(number = no))
            bAdded++
        }
        bills.addAll(added)
        val sorted = bills.sortedByDescending { it.date }
        bills.clear()
        bills.addAll(sorted)
        save()
        return "Merged: $pAdded products added ($pKept already existed and were kept as they are). " +
            "$bAdded bills added ($renumbered renumbered), $bDup already present."
    }

    // ---- Excel import ----
    private fun cell(row: List<String>, i: Int): String = row.getOrElse(i) { "" }.trim()

    fun importProducts(rows: List<List<String>>): String {
        if (rows.isEmpty()) return "The file is empty."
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
        val skippedInfo = ArrayList<String>()
        for (idx in (if (hasHeader) 1 else 0) until rows.size) {
            val row = rows[idx]
            if (row.all { it.isBlank() }) continue
            val name = cell(row, nameI)
            val sell = cell(row, sellI).toDoubleOrNull()
            if (name.isEmpty()) {
                skippedInfo.add("row ${idx + 1} (no name)")
                continue
            }
            if (sell == null) {
                skippedInfo.add("row ${idx + 1} (selling price is missing or not a number)")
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
        var msg = "Import done: $added added, $updated updated, ${skippedInfo.size} skipped."
        if (skippedInfo.isNotEmpty()) {
            msg += " Skipped: " + skippedInfo.take(5).joinToString("; ") +
                (if (skippedInfo.size > 5) "; ..." else "") + "."
        }
        return msg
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

    // Old data may contain a "customer" field; it is simply ignored.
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
            list.add(Bill(o.getLong("id"), o.getInt("number"), o.getLong("date"), items))
        }
        return list
    }

    private fun save() {
        prefs.edit()
            .putString("products", productsJson().toString())
            .putString("bills", billsJson().toString())
            .apply()
    }

    private fun load() {
        try {
            products.addAll(parseProducts(JSONArray(prefs.getString("products", "[]"))))
            bills.addAll(parseBills(JSONArray(prefs.getString("bills", "[]"))))
        } catch (e: Exception) {
            products.clear()
            bills.clear()
        }
    }
}
