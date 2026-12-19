package dev.logros.ui.tierlists

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit

private const val Png = "image/png"

@Composable
internal actual fun rememberTierListSharing(): TierListSharing? {
    val context = LocalContext.current
    return remember(context) {
        TierListSharing { view, covers, action ->
            val uri = withContext(Dispatchers.IO) {
                val bitmap = try {
                    renderTierListImage(context, view, covers)
                } catch (e: OutOfMemoryError) {
                    throw IllegalStateException("Sin memoria para dibujar la tier list.", e)
                }
                try {
                    val name = "CrossScore-${System.currentTimeMillis()}.png"
                    when (action) {
                        ImageAction.SHARE -> context.shareFile(bitmap, name)
                        ImageAction.SAVE -> context.saveInGallery(bitmap, name)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            when (action) {
                ImageAction.SHARE -> context.shareImage(uri)
                ImageAction.SAVE -> Toast.makeText(context, "Imagen guardada en la galería.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private fun Bitmap.writePng(stream: OutputStream) {
    stream.use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) { "No se pudo generar el PNG." } }
}

private fun Context.shareFile(bitmap: Bitmap, name: String): Uri {
    val dir = File(cacheDir, "tier_lists").apply { mkdirs() }
    // Dejamos tiempo para que la aplicación receptora abra el archivo.
    val expired = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    dir.listFiles()?.filter { it.lastModified() < expired }?.forEach { it.delete() }
    val file = File(dir, name)
    bitmap.writePng(file.outputStream())
    return FileProvider.getUriForFile(this, "dev.logros.android.logs", file)
}

private fun Context.shareImage(uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = Png
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("CrossScore", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(send, ImageAction.SHARE.title))
}

private fun Context.saveInGallery(bitmap: Bitmap, name: String): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, Png)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CrossScore")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = checkNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
    try {
        bitmap.writePng(checkNotNull(contentResolver.openOutputStream(uri)))
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        check(contentResolver.update(uri, values, null, null) == 1)
        return uri
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}
