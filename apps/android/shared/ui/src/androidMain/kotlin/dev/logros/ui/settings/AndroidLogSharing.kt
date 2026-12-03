package dev.logros.ui.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.logros.core.log.AppLog
import java.io.File

/** Implementación Android de [LogSharing] mediante [FileProvider] y selector del sistema. */
class AndroidLogSharing(private val context: Context) : LogSharing {
    override fun shareLatest() {
        runCatching {
            AppLog.flush()
            val dir = AppLog.dir?.let(::File) ?: File(context.filesDir, "logs")
            val latest = dir.listFiles { file ->
                file.isFile && file.name.startsWith("logros.") && file.name.endsWith(".log")
            }?.maxByOrNull { it.name }
            if (latest == null) {
                AppLog.warn("logs", "No hay archivos de registro para compartir")
                return
            }
            val uri = FileProvider.getUriForFile(context, AUTHORITY, latest)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(latest.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Compartir registros").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }.onFailure { error ->
            AppLog.error("logs", "No se pudieron compartir los registros", error)
        }
    }

    private companion object {
        const val AUTHORITY = "dev.logros.android.logs"
    }
}
