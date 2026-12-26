package com.billup.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream

/** Product photos are kept as small JPEG files on this phone, named after the product id. */
object ProductPhotos {
    private fun dir(c: Context) = File(c.filesDir, "photos").apply { mkdirs() }
    fun file(c: Context, id: Long) = File(dir(c), "$id.jpg")
    fun has(c: Context, id: Long) = file(c, id).exists()
    fun delete(c: Context, id: Long) {
        file(c, id).delete()
    }

    private fun decode(open: () -> InputStream?, maxSide: Int, fixRotation: Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        val m = Matrix()
        if (fixRotation) {
            val degrees = try {
                open()?.use {
                    when (ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                    )) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                } ?: 0
            } catch (e: Exception) {
                0
            }
            if (degrees != 0) m.postRotate(degrees.toFloat())
        }
        val longest = maxOf(bmp.width, bmp.height)
        if (longest > maxSide) {
            val s = maxSide.toFloat() / longest
            m.postScale(s, s)
        }
        if (!m.isIdentity) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        return bmp
    }

    /** Shrinks the picked or captured picture and stores it for this product. */
    fun saveFrom(c: Context, id: Long, uri: Uri): Boolean {
        return try {
            val bmp = decode({ c.contentResolver.openInputStream(uri) }, 1024, true) ?: return false
            val tmp = File(dir(c), "$id.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val target = file(c, id)
            target.delete()
            tmp.renameTo(target)
        } catch (e: Exception) {
            false
        }
    }

    fun loadFile(c: Context, id: Long, maxSide: Int): ImageBitmap? {
        val f = file(c, id)
        if (!f.exists()) return null
        return try {
            decode({ f.inputStream() }, maxSide, false)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

    fun loadUri(c: Context, uri: Uri, maxSide: Int): ImageBitmap? =
        try {
            decode({ c.contentResolver.openInputStream(uri) }, maxSide, true)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
}

/** Camera / gallery buttons with a preview, used inside the add and edit product dialogs. */
@Composable
fun ProductPhotoPicker(
    existingId: Long?,
    picked: Uri?,
    removed: Boolean,
    onPick: (Uri) -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let(onPick)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPick(uri)
    }
    val preview: ImageBitmap? = remember(picked, existingId, removed) {
        when {
            picked != null -> ProductPhotos.loadUri(context, picked, 480)
            existingId != null && !removed -> ProductPhotos.loadFile(context, existingId, 480)
            else -> null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Photo (optional)")
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = "Product photo",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val dir = File(context.cacheDir, "photo_tmp").apply {
                        mkdirs()
                        listFiles()?.forEach { it.delete() }
                    }
                    val f = File(dir, "cam_${System.currentTimeMillis()}.jpg")
                    val u = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                    cameraUri = u
                    camera.launch(u)
                },
                modifier = Modifier.weight(1f)
            ) { Text("Camera") }
            OutlinedButton(
                onClick = {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f)
            ) { Text("Gallery") }
        }
        if (preview != null) {
            TextButton(onClick = onRemove) { Text("Remove photo") }
        }
    }
}
