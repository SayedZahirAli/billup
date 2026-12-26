package com.billup.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Product(
    val id: Long,
    val name: String,
    val purchasePrice: Double,
    val price: Double, // selling price
    val purchasedFrom: String,
    val updatedAt: Long = 0L
)

data class BillItem(val name: String, val price: Double, val qty: Int) {
    val amount: Double get() = price * qty
}

/** number == 0 means "waiting for a number from the server" (sync is on, not yet synced). */
data class Bill(
    val id: Long,
    val number: Int,
    val date: Long,
    val items: List<BillItem>,
    val updatedAt: Long = 0L
) {
    val total: Double get() = items.sumOf { it.amount }
}

/** A deleted record, remembered so the delete can be sent to the other phones. */
class Tomb(val id: Long, val updatedAt: Long)

class AppState(context: Context) {
    private val appContext = context.applicationContext

    /** Goes up whenever a product photo is added, changed or removed, so lists reload the pictures. */
    var photoVersion by mutableStateOf(0)

    fun photoChanged() {
        photoVersion++
    }

    private val prefs =
        context.applicationContext.getSharedPreferences("billup_data", Context.MODE_PRIVATE)

    val products = mutableStateListOf<Product>()
    val bills = mutableStateListOf<Bill>()
    val cart = mutableStateListOf<BillItem>()
    var editingBillId by mutableStateOf<Long?>(null)
    /** Which Settings page is open ("" = the Settings menu). */
    var settingsPage by mutableStateOf("")
    var lastBackupMs by mutableStateOf(prefs.getLong("last_backup", 0L))
    var lastAutoMs by mutableStateOf(prefs.getLong("last_auto", 0L))

    private val tombProducts = ArrayList<Tomb>()
    private val tombBills = ArrayList<Tomb>()

    // ---- Sync settings and state ----
    var syncUrl by mutableStateOf(prefs.getString("sync_url", "") ?: "")
    var syncKey by mutableStateOf(prefs.getString("sync_key", "") ?: "")
    var syncing by mutableStateOf(false)
    /** True while a sync that the person is waiting for runs (shows a loading box that blocks taps). */
    var blockingSync by mutableStateOf(false)
    var syncStatus by mutableStateOf("")
    var lastSyncMs by mutableStateOf(prefs.getLong("sync_last_ok", 0L))
    var changeCounter by mutableStateOf(0)
    private var syncCursor = prefs.getLong("sync_cursor", 0L)
    private var lastPush = prefs.getLong("sync_last_push", 0L)

    val syncConfigured: Boolean get() = syncUrl.isNotBlank() && syncKey.isNotBlank()
    val hasData: Boolean get() = products.isNotEmpty() || bills.isNotEmpty()

    private fun touch() {
        changeCounter++
    }

    fun markBackup() {
        lastBackupMs = System.currentTimeMillis()
        prefs.edit().putLong("last_backup", lastBackupMs).apply()
    }

    fun markAuto(ms: Long) {
        lastAutoMs = ms
        prefs.edit().putLong("last_auto", ms).apply()
    }

    private var lastId = 0L

    /** Unique, always increasing number based on the clock. Used for ids and "updated at" stamps. */
    private fun nextId(): Long {
        val now = System.currentTimeMillis()
        lastId = if (now > lastId) now else lastId + 1
        return lastId
    }

    init {
        load()
    }

    // ---- Products ----
    /** Adds a product and returns its id (needed to attach a photo). */
    fun addProduct(name: String, purchasePrice: Double, price: Double, purchasedFrom: String): Long {
        val id = nextId()
        products.add(Product(id, name, purchasePrice, price, purchasedFrom, nextId()))
        save()
        touch()
        return id
    }

    fun updateProduct(p: Product) {
        val i = products.indexOfFirst { it.id == p.id }
        if (i >= 0) {
            products[i] = p.copy(updatedAt = nextId())
            save()
            touch()
        }
    }

    fun removeProduct(p: Product) {
        products.remove(p)
        ProductPhotos.delete(appContext, p.id)
        photoVersion++
        setTomb(tombProducts, p.id, nextId())
        save()
        touch()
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
        // With sync on, the server hands out the number so both phones share one series.
        val number = if (syncConfigured) 0 else (bills.maxOfOrNull { it.number } ?: 0) + 1
        val id = nextId()
        return Bill(id, number, id, cart.toList(), id)
    }

    fun saveBill(): Bill? {
        if (cart.isEmpty()) return null
        val editId = editingBillId
        val idx = if (editId != null) bills.indexOfFirst { it.id == editId } else -1
        val saved: Bill
        if (idx >= 0) {
            saved = bills[idx].copy(items = cart.toList(), updatedAt = nextId())
            bills[idx] = saved
        } else {
            saved = newBill()
            bills.add(0, saved)
        }
        cart.clear()
        editingBillId = null
        save()
        touch()
        return saved
    }

    fun removeBill(b: Bill) {
        bills.remove(b)
        setTomb(tombBills, b.id, nextId())
        save()
        touch()
    }

    // ---- Backup / Restore (JSON) ----
    fun exportJson(): String =
        JSONObject()
            .put("app", "BillUp")
            .put("version", 3)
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
            // Records that are not in the backup count as deleted (so other phones follow).
            val keepP = p.map { it.id }.toSet()
            val keepB = b.map { it.id }.toSet()
            products.filter { it.id !in keepP }.forEach { setTomb(tombProducts, it.id, nextId()) }
            bills.filter { it.id !in keepB }.forEach { setTomb(tombBills, it.id, nextId()) }
            tombProducts.removeAll { it.id in keepP }
            tombBills.removeAll { it.id in keepB }
            products.clear()
            products.addAll(p.map { it.copy(updatedAt = nextId()) })
            bills.clear()
            bills.addAll(b.map { it.copy(updatedAt = nextId()) })
            cart.clear()
            editingBillId = null
            save()
            touch()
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
                products.add(p.copy(id = nextId(), updatedAt = nextId()))
                pAdded++
            }
        }

        var bAdded = 0
        var bDup = 0
        var renumbered = 0
        val ids = bills.map { it.id }.toMutableSet()
        val numbers = bills.map { it.number }.filter { it > 0 }.toMutableSet()
        val added = ArrayList<Bill>()
        for (b in inBills.sortedBy { it.date }) {
            if (b.id in ids) {
                bDup++
                continue
            }
            var no = b.number
            if (no > 0 && no in numbers) {
                no = (numbers.maxOrNull() ?: 0) + 1
                renumbered++
            }
            if (no > 0) numbers.add(no)
            ids.add(b.id)
            added.add(b.copy(number = no, updatedAt = nextId()))
            bAdded++
        }
        bills.addAll(added)
        val sorted = bills.sortedByDescending { it.date }
        bills.clear()
        bills.addAll(sorted)
        save()
        touch()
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
                    name = name, purchasePrice = buy, price = sell, purchasedFrom = from,
                    updatedAt = nextId()
                )
                updated++
            } else {
                products.add(Product(nextId(), name, buy, sell, from, nextId()))
                added++
            }
        }
        save()
        touch()
        var msg = "Import done: $added added, $updated updated, ${skippedInfo.size} skipped."
        if (skippedInfo.isNotEmpty()) {
            msg += " Skipped: " + skippedInfo.take(5).joinToString("; ") +
                (if (skippedInfo.size > 5) "; ..." else "") + "."
        }
        return msg
    }

    // ---- Sync ----
    fun saveSyncSettings(url: String, key: String) {
        syncUrl = url.trim()
        syncKey = key.trim()
        prefs.edit().putString("sync_url", syncUrl).putString("sync_key", syncKey).apply()
        if (!syncConfigured) syncStatus = ""
    }

    private fun setTomb(list: MutableList<Tomb>, id: Long, ts: Long) {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) {
            list.add(Tomb(id, ts))
        } else if (ts > list[i].updatedAt) {
            list[i] = Tomb(id, ts)
        }
    }

    private var pushedCount = 0

    private fun buildSyncRequest(): JSONObject {
        val full = lastPush == 0L
        fun dirty(t: Long) = full || t > lastPush
        val p = JSONArray()
        val b = JSONArray()
        products.filter { dirty(it.updatedAt) }.forEach {
            p.put(
                JSONObject().put("id", it.id.toString()).put("name", it.name)
                    .put("purchase", it.purchasePrice).put("price", it.price)
                    .put("from", it.purchasedFrom).put("updatedAt", it.updatedAt)
                    .put("deleted", false)
            )
        }
        tombProducts.filter { dirty(it.updatedAt) }.forEach {
            p.put(
                JSONObject().put("id", it.id.toString()).put("updatedAt", it.updatedAt)
                    .put("deleted", true)
            )
        }
        bills.filter { dirty(it.updatedAt) }.forEach { bill ->
            val items = JSONArray()
            bill.items.forEach { i ->
                items.put(JSONObject().put("name", i.name).put("price", i.price).put("qty", i.qty))
            }
            b.put(
                JSONObject().put("id", bill.id.toString()).put("number", bill.number)
                    .put("date", bill.date).put("items", items)
                    .put("updatedAt", bill.updatedAt).put("deleted", false)
            )
        }
        tombBills.filter { dirty(it.updatedAt) }.forEach {
            b.put(
                JSONObject().put("id", it.id.toString()).put("updatedAt", it.updatedAt)
                    .put("deleted", true)
            )
        }
        pushedCount = p.length() + b.length()
        // Ask for a little more than the saved position, so a change that was still being
        // written when we last asked is not missed. Receiving a record twice is harmless.
        return JSONObject()
            .put("since", maxOf(0L, syncCursor - 100))
            .put("products", p)
            .put("bills", b)
    }

    /** Sends local changes to the server and receives changes from the other phones. */
    suspend fun syncNow(blocking: Boolean = false): String {
        if (!syncConfigured) return "Sync is not set up."
        if (syncing) return "A sync is already running."
        syncing = true
        blockingSync = blocking
        syncStatus = "Syncing..."
        val startMs = nextId()
        return try {
            val request = buildSyncRequest().toString()
            val url = normalizeServerUrl(syncUrl) + "/api/sync"
            val key = syncKey
            val response = withContext(Dispatchers.IO) { httpPostJson(url, key, request) }
            val msg = applySyncResponse(JSONObject(response), startMs)
            syncStatus = msg
            msg
        } catch (e: CancellationException) {
            syncStatus = ""
            throw e
        } catch (e: Exception) {
            val msg = "Sync failed: ${e.message}"
            syncStatus = msg
            msg
        } finally {
            syncing = false
            blockingSync = false
        }
    }

    private fun applySyncResponse(o: JSONObject, startMs: Long): String {
        var received = 0
        var numbered = 0
        val receivedProducts = HashSet<Long>()

        val pa = o.optJSONArray("products") ?: JSONArray()
        for (i in 0 until pa.length()) {
            val r = pa.getJSONObject(i)
            val id = r.get("id").toString().toLong()
            val ts = r.optLong("updatedAt", 0L)
            val idx = products.indexOfFirst { it.id == id }
            val local = products.getOrNull(idx)
            val tomb = tombProducts.firstOrNull { it.id == id }
            if (r.optBoolean("deleted", false)) {
                if (local == null || ts >= local.updatedAt) {
                    if (local != null) {
                        products.removeAt(idx)
                        received++
                    }
                    setTomb(tombProducts, id, ts)
                }
            } else {
                if (tomb != null && tomb.updatedAt >= ts) continue
                if (local == null || ts > local.updatedAt) {
                    val np = Product(
                        id, r.optString("name", ""), r.optDouble("purchase", 0.0),
                        r.optDouble("price", 0.0), r.optString("from", ""), ts
                    )
                    if (idx >= 0) products[idx] = np else products.add(np)
                    tombProducts.removeAll { it.id == id }
                    receivedProducts.add(id)
                    received++
                }
            }
        }

        val ba = o.optJSONArray("bills") ?: JSONArray()
        for (i in 0 until ba.length()) {
            val r = ba.getJSONObject(i)
            val id = r.get("id").toString().toLong()
            val ts = r.optLong("updatedAt", 0L)
            val idx = bills.indexOfFirst { it.id == id }
            val local = bills.getOrNull(idx)
            val tomb = tombBills.firstOrNull { it.id == id }
            if (r.optBoolean("deleted", false)) {
                if (local == null || ts >= local.updatedAt) {
                    if (local != null) {
                        bills.removeAt(idx)
                        received++
                    }
                    setTomb(tombBills, id, ts)
                }
            } else {
                if (tomb != null && tomb.updatedAt >= ts) continue
                if (local == null || ts >= local.updatedAt) {
                    val itemsJson = r.optJSONArray("items") ?: JSONArray()
                    val items = ArrayList<BillItem>()
                    for (j in 0 until itemsJson.length()) {
                        val it = itemsJson.getJSONObject(j)
                        items.add(
                            BillItem(it.optString("name", ""), it.optDouble("price", 0.0), it.optInt("qty", 1))
                        )
                    }
                    val nb = Bill(id, r.optInt("number", 0), r.optLong("date", id), items, ts)
                    if (local == null) {
                        bills.add(nb)
                        received++
                    } else if (local != nb) {
                        if (local.number == 0 && nb.number > 0) numbered++ else received++
                        bills[idx] = nb
                    }
                    tombBills.removeAll { it.id == id }
                }
            }
        }

        val sorted = bills.sortedByDescending { it.date }
        bills.clear()
        bills.addAll(sorted)
        removeDuplicateProducts(receivedProducts)

        syncCursor = o.optLong("cursor", syncCursor)
        lastPush = startMs
        lastSyncMs = System.currentTimeMillis()
        save()
        prefs.edit()
            .putLong("sync_cursor", syncCursor)
            .putLong("sync_last_push", lastPush)
            .putLong("sync_last_ok", lastSyncMs)
            .apply()

        var msg = "Synced. Sent $pushedCount, received $received change(s)."
        if (numbered > 0) msg += " $numbered bill number(s) assigned."
        return msg
    }

    /**
     * If two phones both added a product with the same name, keep the newest one.
     * Only names that arrived in this sync are checked, so products you made on purpose are safe.
     */
    private fun removeDuplicateProducts(receivedIds: Set<Long>) {
        if (receivedIds.isEmpty()) return
        var changed = false
        val groups = products.groupBy { it.name.trim().lowercase() }
        for (group in groups.values) {
            if (group.size < 2 || group.none { it.id in receivedIds }) continue
            val keep = group.maxWithOrNull(compareBy<Product>({ it.updatedAt }, { it.id })) ?: continue
            for (p in group) {
                if (p.id != keep.id) {
                    products.remove(p)
                    setTomb(tombProducts, p.id, nextId())
                    changed = true
                }
            }
        }
        if (changed) touch()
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
                    .put("updatedAt", it.updatedAt)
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
                    .put("updatedAt", bill.updatedAt)
            )
        }
        return a
    }

    private fun tombsJson(list: List<Tomb>): JSONArray {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("updatedAt", it.updatedAt)) }
        return a
    }

    private fun parseTombs(a: JSONArray, into: MutableList<Tomb>) {
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            into.add(Tomb(o.getLong("id"), o.getLong("updatedAt")))
        }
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
                    o.optString("from", ""),
                    o.optLong("updatedAt", 0L)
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
            list.add(
                Bill(o.getLong("id"), o.getInt("number"), o.getLong("date"), items, o.optLong("updatedAt", 0L))
            )
        }
        return list
    }

    private fun save() {
        prefs.edit()
            .putString("products", productsJson().toString())
            .putString("bills", billsJson().toString())
            .putString("tomb_products", tombsJson(tombProducts).toString())
            .putString("tomb_bills", tombsJson(tombBills).toString())
            .apply()
    }

    private fun load() {
        try {
            products.addAll(parseProducts(JSONArray(prefs.getString("products", "[]"))))
            bills.addAll(parseBills(JSONArray(prefs.getString("bills", "[]"))))
            parseTombs(JSONArray(prefs.getString("tomb_products", "[]")), tombProducts)
            parseTombs(JSONArray(prefs.getString("tomb_bills", "[]")), tombBills)
        } catch (e: Exception) {
            products.clear()
            bills.clear()
            tombProducts.clear()
            tombBills.clear()
        }
    }
}
