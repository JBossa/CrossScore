package dev.logros.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.debug.DebugGamesScreen
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.raConnectorFactory
import dev.logros.ui.link.AccountLinker
import dev.logros.ui.link.RaLinkScreen
import dev.logros.ui.link.onLinkedHandler
import dev.logros.ui.link.RaLinkViewModel
import io.ktor.client.HttpClient
import org.koin.mp.KoinPlatform

/** Requiere que Koin ya esté iniciado por la app anfitriona. */
@Composable
fun AppRoot() {
    val koin = remember { KoinPlatform.getKoin() }
    val secrets = remember { koin.get<SecretStore>() }
    val engine = remember { koin.get<SyncEngine>() }
    val repo = remember { koin.get<AchievementRepository>() }
    // null = aún cargando
    var linked by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { linked = secrets.get(SecretKeys.RA_API_KEY) != null }

    val viewModel = remember {
        val appScope = koin.get<AppScope>()
        RaLinkViewModel(
            raConnectorFactory(koin.get<HttpClient>()),
            AccountLinker(secrets, repo, onLinkedHandler(appScope, { engine.syncAll() }) { linked = true }),
        )
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface {
            when (linked) {
                null -> Text("")
                false -> RaLinkScreen(viewModel)
                true -> DebugGamesScreen(repo, engine)
            }
        }
    }
}
