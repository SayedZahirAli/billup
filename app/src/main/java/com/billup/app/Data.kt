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

    init {
        load()
    }

    // ---- Products ----
    fun addProduct(name: String, purchasePrice: Double, price: Double, purchasedFrom: String) {
        products.add(Product(System.currentTimeMillis(), name, purchasePrice, price, purchasedFrom))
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
        customers.add(Customer(System.currentTimeMillis(), name, phone))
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
        val now = System.currentTimeMillis()
        return Bill(now, next, now, customer, cart.toList())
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

    // ---- Storage (SharedPreferences + JSON) ----
    private fun save() {
        val p = JSONArray()
        products.forEach {
            p.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("purchase", it.purchasePrice)
                    .put("price", it.price)
                    .put("from", it.purchasedFrom)
            )
        }
        val c = JSONArray()
        customers.forEach {
            c.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone))
        }
        val b = JSONArray()
        bills.forEach { bill ->
            val items = JSONArray()
            bill.items.forEach { i ->
                items.put(
                    JSONObject().put("name", i.name).put("price", i.price).put("qty", i.qty)
                )
            }
            b.put(
                JSONObject()
                    .put("id", bill.id)
                    .put("number", bill.number)
                    .put("date", bill.date)
                    .put("customer", bill.customer)
                    .put("items", items)
            )
        }
        prefs.edit()
            .putString("products", p.toString())
            .putString("customers", c.toString())
            .putString("bills", b.toString())
            .apply()
    }

    private fun load() {
        try {
            val p = JSONArray(prefs.getString("products", "[]"))
            for (i in 0 until p.length()) {
                val o = p.getJSONObject(i)
                products.add(
                    Product(
                        o.getLong("id"),
                        o.getString("name"),
                        o.optDouble("purchase", 0.0),
                        o.getDouble("price"),
                        o.optString("from", "")
                    )
                )
            }
            val c = JSONArray(prefs.getString("customers", "[]"))
            for (i in 0 until c.length()) {
                val o = c.getJSONObject(i)
                customers.add(Customer(o.getLong("id"), o.getString("name"), o.optString("phone", "")))
            }
            val b = JSONArray(prefs.getString("bills", "[]"))
            for (i in 0 until b.length()) {
                val o = b.getJSONObject(i)
                val itemsJson = o.getJSONArray("items")
                val items = ArrayList<BillItem>()
                for (j in 0 until itemsJson.length()) {
                    val it = itemsJson.getJSONObject(j)
                    items.add(BillItem(it.getString("name"), it.getDouble("price"), it.getInt("qty")))
                }
                bills.add(
                    Bill(
                        o.getLong("id"),
                        o.getInt("number"),
                        o.getLong("date"),
                        o.getString("customer"),
                        items
                    )
                )
            }
        } catch (e: Exception) {
            // Corrupt data: start fresh rather than crash
            products.clear()
            customers.clear()
            bills.clear()
        }
    }
}
