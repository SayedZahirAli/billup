package com.billup.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** "my-app.vercel.app/" -> "https://my-app.vercel.app" (Android blocks plain http). */
fun normalizeServerUrl(input: String): String {
    var u = input.trim().trimEnd('/')
    if (u.startsWith("http://")) u = "https://" + u.removePrefix("http://")
    if (!u.startsWith("https://")) u = "https://$u"
    return u
}

/** Blocking call: run it on a background thread (Dispatchers.IO). */
fun httpPostJson(url: String, key: String, body: String): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 40000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-sync-key", key)
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            val hint = when (code) {
                401 -> "wrong sync key"
                404 -> "server address not found (check the address)"
                else -> text.take(150)
            }
            throw IOException("server replied $code: $hint")
        }
        return text
    } finally {
        conn.disconnect()
    }
}
