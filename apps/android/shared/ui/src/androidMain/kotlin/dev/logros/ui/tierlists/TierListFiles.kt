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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val JSON = "application/json"

@Composable
internal actual fun rememberTierListFiles(vm: TierListsViewModel): TierListFiles {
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
                open.launch(arrayOf(JSON))
            } catch (_: ActivityNotFoundException) {
                vm.showMessage("No se pudo abrir el selector de archivos.")
            }
        },
        save = { list ->
            pendingId = list.id
            try {
                save.launch("${list.name}.tierlist.json")
            } catch (_: ActivityNotFoundException) {
                pendingId = null
                vm.showMessage("No se pudo abrir el selector de archivos.")
            }
        },
    )
}

private suspend fun <T> TierListsViewModel.documentIO(error: String, block: () -> T): T? =
    try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        showMessage(error)
        null
    }
