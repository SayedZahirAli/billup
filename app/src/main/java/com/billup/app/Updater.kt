package com.billup.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASE_API = "https://api.github.com/repos/SayedZahirAli/billup/releases/latest"

class UpdateInfo(val build: Int, val apkUrl: String)

fun installedBuild(context: Context): Long {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return PackageInfoCompat.getLongVersionCode(info)
}

/** Returns the newer release, or null when this app is already the latest. Throws on network errors. */
suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
    val conn = URL(RELEASE_API).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode != 200) throw java.io.IOException("GitHub replied ${conn.responseCode}")
        val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val build = o.getString("tag_name").removePrefix("build-").toIntOrNull()
            ?: throw java.io.IOException("Unknown release name")
        val assets = o.getJSONArray("assets")
        var url: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url")
        }
        if (url != null && build > installedBuild(context)) UpdateInfo(build, url) else null
    } finally {
        conn.disconnect()
    }
}

/** Downloads the APK and opens Android's installer. Returns a message to show, or null on success. */
suspend fun downloadAndInstall(context: Context, info: UpdateInfo): String? {
    if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Please allow \"Install unknown apps\" for BillUp on the screen that opened, then tap Update again."
    }
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "BillUp-${info.build}.apk")
        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            if (conn.responseCode != 200) throw java.io.IOException("Download failed (${conn.responseCode})")
            conn.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } }
        } finally {
            conn.disconnect()
        }
        f
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    context.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    return null
}
