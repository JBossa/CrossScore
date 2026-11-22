package dev.logros.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.steam.resolveSteamId
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxConnector
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.accounts.AccountsScreen
import dev.logros.ui.debug.DebugGamesScreen
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.raConnectorFactory
import dev.logros.ui.di.steamConnectorFactory
import dev.logros.ui.link.AccountLinker
import dev.logros.ui.link.PsnLinkScreen
import dev.logros.ui.link.PsnLinkViewModel
import dev.logros.ui.link.RaLinkScreen
import dev.logros.ui.link.RaLinkViewModel
import dev.logros.ui.link.SteamLinkScreen
import dev.logros.ui.link.SteamLinkViewModel
import dev.logros.ui.link.XboxLinkScreen
import dev.logros.ui.link.XboxLinkViewModel
import dev.logros.ui.link.onLinkedHandler
import io.ktor.client.HttpClient
import org.koin.mp.KoinPlatform

private enum class Screen { ACCOUNTS, LINK_RA, LINK_STEAM, LINK_PSN, LINK_XBOX, GAMES }

/** Requiere que Koin ya esté iniciado por la app anfitriona. Navegación simple por estado. */
@Composable
fun AppRoot() {
    val koin = remember { KoinPlatform.getKoin() }
    val secrets = remember { koin.get<SecretStore>() }
    val engine = remember { koin.get<SyncEngine>() }
    val repo = remember { koin.get<AchievementRepository>() }
    var screen by remember { mutableStateOf(Screen.ACCOUNTS) }

    val appScope = remember { koin.get<AppScope>() }
    val linker = remember {
        // Vincular y desvincular detienen la sincronización en curso (runExclusive). Tras vincular se lanza
        // la primera sincronización en AppScope y se vuelve a cuentas.
        AccountLinker(
            secrets, repo,
            runExclusive = { block -> engine.runExclusive(block) },
            onLinked = onLinkedHandler(appScope, { engine.syncAll() }) { screen = Screen.ACCOUNTS },
        )
    }
    val raViewModel = remember { RaLinkViewModel(raConnectorFactory(koin.get<HttpClient>()), linker) }
    val steamViewModel = remember {
        val http = koin.get<HttpClient>()
        SteamLinkViewModel(
            resolve = { key, input -> resolveSteamId(http, key, input) },
            connectorFactory = steamConnectorFactory(http),
            linker = linker,
        )
    }

    val psnViewModel = remember {
        val http = koin.get<HttpClient>()
        PsnLinkViewModel(
            auth = PsnAuth(http),
            connectorFactory = { store -> PsnConnector(http, store) },
            linker = linker,
        )
    }

    // Una sola XboxAuth por ViewModel: guarda la cookie del código de dispositivo entre start y finish.
    val xboxViewModel = remember {
        val http = koin.get<HttpClient>()
        XboxLinkViewModel(
            auth = XboxAuth(http),
            connectorFactory = { store -> XboxConnector(http, store) },
            linker = linker,
        )
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface {
            when (screen) {
                Screen.ACCOUNTS -> AccountsScreen(
                    repo = repo, engine = engine, secrets = secrets, linker = linker, appScope = appScope,
                    onLinkRa = { screen = Screen.LINK_RA },
                    onLinkSteam = { screen = Screen.LINK_STEAM },
                    onLinkPsn = { screen = Screen.LINK_PSN },
                    onLinkXbox = { screen = Screen.LINK_XBOX },
                    onShowGames = { screen = Screen.GAMES },
                )
                Screen.LINK_RA -> RaLinkScreen(raViewModel, onBack = { screen = Screen.ACCOUNTS })
                Screen.LINK_STEAM -> SteamLinkScreen(steamViewModel, onBack = { screen = Screen.ACCOUNTS })
                Screen.LINK_PSN -> PsnLinkScreen(psnViewModel, onBack = { screen = Screen.ACCOUNTS })
                Screen.LINK_XBOX -> XboxLinkScreen(xboxViewModel, onBack = { screen = Screen.ACCOUNTS })
                Screen.GAMES -> DebugGamesScreen(repo, engine, appScope, onBack = { screen = Screen.ACCOUNTS })
            }
        }
    }
}
