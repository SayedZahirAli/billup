package com.billup.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupTools {
    private const val AUTHORITY = "com.billup.app.fileprovider"
    private const val AUTO_PREFIX = "BillUp-auto-backup-"
    private const val KEEP_LAST = 7

    /** Writes the backup to a temporary file and opens the share sheet (WhatsApp, Drive, email...). */
    fun share(context: Context, json: String, day: String) {
        val dir = File(context.cacheDir, "backups")
        dir.mkdirs()
        val file = File(dir, "BillUp-backup-$day.json")
        file.writeText(json, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, AUTHORITY, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share backup"))
    }

    /**
     * Once a day, saves a copy of the data to Downloads/BillUp (Android 10 and newer) and keeps
     * the last 7 copies. Never throws: a failure here must not stop the app from opening.
     */
    fun autoBackupIfDue(context: Context, state: AppState) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
            if (!state.hasData) return
            val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
            val now = System.currentTimeMillis()
            val today = fmt.format(Date(now))
            if (state.lastAutoMs > 0 && fmt.format(Date(state.lastAutoMs)) == today) return

            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$AUTO_PREFIX$today.json")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/BillUp")
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri, "wt")?.use {
                it.write(state.exportJson().toByteArray(Charsets.UTF_8))
            }
            state.markAuto(now)

            val found = ArrayList<Long>()
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("$AUTO_PREFIX%", "Download/BillUp%"),
                "${MediaStore.MediaColumns.DISPLAY_NAME} DESC"
            )?.use { c ->
                while (c.moveToNext()) found.add(c.getLong(0))
            }
            found.drop(KEEP_LAST).forEach { id ->
                resolver.delete(
                    ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id),
                    null,
                    null
                )
            }
        } catch (e: Exception) {
            // ignore
        }
    }
}
