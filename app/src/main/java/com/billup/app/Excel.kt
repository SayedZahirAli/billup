package com.billup.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Minimal .xlsx reader/writer with no external libraries. */
object Xlsx {
    private const val XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val DOC_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private fun esc(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch.code >= 32 || ch == '\n' || ch == '\t' || ch == '\r' -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun numText(n: Number): String =
        if (n is Double || n is Float) BigDecimal.valueOf(n.toDouble()).toPlainString() else n.toString()

    fun write(out: OutputStream, sheetName: String, rows: List<List<Any?>>) {
        val zip = ZipOutputStream(out)
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        put(
            "[Content_Types].xml",
            XML_HEADER +
                "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                "</Types>"
        )
        put(
            "_rels/.rels",
            XML_HEADER + "<Relationships xmlns=\"$REL_NS\">" +
                "<Relationship Id=\"rId1\" Type=\"$DOC_REL/officeDocument\" Target=\"xl/workbook.xml\"/>" +
                "</Relationships>"
        )
        put(
            "xl/workbook.xml",
            XML_HEADER + "<workbook xmlns=\"$NS\" xmlns:r=\"$DOC_REL\">" +
                "<sheets><sheet name=\"${esc(sheetName)}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"
        )
        put(
            "xl/_rels/workbook.xml.rels",
            XML_HEADER + "<Relationships xmlns=\"$REL_NS\">" +
                "<Relationship Id=\"rId1\" Type=\"$DOC_REL/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
                "</Relationships>"
        )

        val sb = StringBuilder()
        sb.append(XML_HEADER).append("<worksheet xmlns=\"").append(NS).append("\"><sheetData>")
        rows.forEachIndexed { r, row ->
            sb.append("<row r=\"").append(r + 1).append("\">")
            row.forEachIndexed { c, v ->
                val ref = "" + ('A' + c) + (r + 1)
                when (v) {
                    null -> {}
                    is Number ->
                        sb.append("<c r=\"").append(ref).append("\"><v>").append(numText(v)).append("</v></c>")
                    else ->
                        sb.append("<c r=\"").append(ref)
                            .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                            .append(esc(v.toString())).append("</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        put("xl/worksheets/sheet1.xml", sb.toString())

        zip.finish()
        zip.flush()
    }

    fun read(bytes: ByteArray): List<List<String>> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                if (!e.isDirectory) files[e.name] = zin.readBytes()
                e = zin.nextEntry
            }
        }
        val sheetName = if (files.containsKey("xl/worksheets/sheet1.xml")) {
            "xl/worksheets/sheet1.xml"
        } else {
            files.keys.filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }.minOrNull()
                ?: throw IllegalArgumentException("Ye .xlsx file nahi lag rahi")
        }
        val shared = files["xl/sharedStrings.xml"]?.let { parseShared(it) } ?: emptyList()
        return parseSheet(files.getValue(sheetName), shared)
    }

    private fun parseShared(bytes: ByteArray): List<String> {
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), null)
        val result = ArrayList<String>()
        var sb: StringBuilder? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name.substringAfter(':')) {
                    "si" -> sb = StringBuilder()
                    "t" -> sb?.append(parser.nextText())
                }
            } else if (event == XmlPullParser.END_TAG) {
                if (parser.name.substringAfter(':') == "si") {
                    result.add(sb?.toString() ?: "")
                    sb = null
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun colIndex(ref: String): Int {
        var idx = 0
        var any = false
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                idx = idx * 26 + (ch - 'A' + 1)
                any = true
            } else if (ch in 'a'..'z') {
                idx = idx * 26 + (ch - 'a' + 1)
                any = true
            } else {
                break
            }
        }
        return if (any) idx - 1 else -1
    }

    private fun setCell(row: MutableList<String>, idx: Int, value: String) {
        while (row.size <= idx) row.add("")
        row[idx] = value
    }

    private fun parseSheet(bytes: ByteArray, shared: List<String>): List<List<String>> {
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), null)
        val rows = ArrayList<List<String>>()
        var current: MutableList<String>? = null
        var col = 0
        var type = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name.substringAfter(':')) {
                    "row" -> current = ArrayList()
                    "c" -> {
                        type = parser.getAttributeValue(null, "t") ?: ""
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        val idx = colIndex(ref)
                        col = if (idx >= 0) idx else (current?.size ?: 0)
                        current?.let { setCell(it, col, "") }
                    }
                    "v" -> {
                        val text = parser.nextText()
                        val value = if (type == "s") {
                            shared.getOrElse(text.trim().toIntOrNull() ?: -1) { "" }
                        } else {
                            text
                        }
                        current?.let { setCell(it, col, value) }
                    }
                    "t" -> {
                        if (type == "inlineStr") {
                            val text = parser.nextText()
                            current?.let { setCell(it, col, it.getOrElse(col) { "" } + text) }
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                if (parser.name.substringAfter(':') == "row") {
                    current?.let { rows.add(it) }
                    current = null
                }
            }
            event = parser.next()
        }
        return rows
    }
}

// ---- Row builders for export / sample files ----

val PRODUCT_HEADER = listOf("Name", "Purchase Price", "Selling Price", "Purchased From")
val CUSTOMER_HEADER = listOf("Name", "Phone")

fun exportRows(state: AppState, kind: String): Pair<String, List<List<Any?>>> =
    when (kind) {
        "products" -> "Products" to (listOf<List<Any?>>(PRODUCT_HEADER) +
            state.products.map { listOf<Any?>(it.name, it.purchasePrice, it.price, it.purchasedFrom) })
        "products_sample" -> "Products" to listOf<List<Any?>>(
            PRODUCT_HEADER,
            listOf("Football", 250, 350, "Sports Wholesale"),
            listOf("Notebook", 25, 40, "Stationery Hub"),
            listOf("Plastic Bucket", 120, 180, "Plastic Mart")
        )
        "customers" -> "Customers" to (listOf<List<Any?>>(CUSTOMER_HEADER) +
            state.customers.map { listOf<Any?>(it.name, it.phone) })
        "customers_sample" -> "Customers" to listOf<List<Any?>>(
            CUSTOMER_HEADER,
            listOf("Ramesh Kumar", "9876543210"),
            listOf("Sita Devi", "9123456780")
        )
        else -> {
            val rows = ArrayList<List<Any?>>()
            rows.add(listOf("Bill No", "Date", "Customer", "Item", "Qty", "Rate", "Amount", "Bill Total"))
            state.bills.forEach { b ->
                b.items.forEachIndexed { i, item ->
                    rows.add(
                        listOf(
                            b.number, formatDate(b.date), b.customer, item.name,
                            item.qty, item.price, item.amount, if (i == 0) b.total else null
                        )
                    )
                }
            }
            "Bills" to rows
        }
    }
