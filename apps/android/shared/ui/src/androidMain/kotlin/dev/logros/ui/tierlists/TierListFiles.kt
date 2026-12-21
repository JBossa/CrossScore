package dev.logros.ui.tierlists

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val JSON = "application/json"

@Composable
internal actual fun rememberTierListFiles(vm: TierListActions): TierListFiles {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var pendingId by rememberSaveable { mutableStateOf<Long?>(null) }

    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val json = vm.documentIO("No se pudo leer el archivo.") {
                checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            }
            if (json != null) vm.import(json)
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument(JSON)) { uri ->
        val id = pendingId
        pendingId = null
        if (uri != null && id != null) scope.launch {
            val json = vm.export(id) ?: return@launch
            vm.documentIO("No se pudo guardar el archivo.") {
                checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(json) }
            }
        }
    }
    return TierListFiles(
        open = {
            try {
                open.launch(arrayOf(JSON, "application/octet-stream", "text/plain"))
            } catch (e: ActivityNotFoundException) {
                vm.reportFailure("No se pudo abrir el selector de archivos.", e)
            }
        },
        save = { id, name ->
            pendingId = id
            try {
                save.launch("$name.tierlist.json")
            } catch (e: ActivityNotFoundException) {
                pendingId = null
                vm.reportFailure("No se pudo abrir el selector de archivos.", e)
            }
        },
    )
}

private suspend fun <T> TierListActions.documentIO(error: String, block: () -> T): T? =
    try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: Exception) {
        reportFailure(error, e)
        null
    }
