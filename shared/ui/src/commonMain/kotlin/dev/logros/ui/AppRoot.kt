package dev.logros.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.steam.resolveSteamId
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxConnector
import dev.logros.core.model.GameKey
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.accounts.AccountsScreen
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.raConnectorFactory
import dev.logros.ui.di.steamConnectorFactory
import dev.logros.ui.games.GAME_DETAIL_HINTS
import dev.logros.ui.games.GAME_LIST_HINTS
import dev.logros.ui.games.GameDetailScreen
import dev.logros.ui.games.GameDetailViewModel
import dev.logros.ui.games.GameListScreen
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.input.padActionOf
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
import dev.logros.ui.nav.Dest
import dev.logros.ui.nav.Navigator
import dev.logros.ui.shell.AppShell
import dev.logros.ui.shell.RailItem
import dev.logros.ui.sync.SyncController
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import org.koin.mp.KoinPlatform

private val ACCOUNTS_HINTS = listOf(Hint(HintAction.SYNC, "Sincronizar"))
private val LINK_HINTS = listOf(Hint(HintAction.BACK, "Atrás"))

/** Requiere que Koin ya esté iniciado por la app anfitriona. */
@Composable
fun AppRoot() {
    val koin = remember { KoinPlatform.getKoin() }
    val secrets = remember { koin.get<SecretStore>() }
    val engine = remember { koin.get<SyncEngine>() }
    val repo = remember { koin.get<AchievementRepository>() }
    val http = remember { koin.get<HttpClient>() }
    val appScope = remember { koin.get<AppScope>() }

    // Carátulas: Coil descarga con el mismo HttpClient de Koin.
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory(http)) }.build()
    }

    val navigator = remember { Navigator(Dest.Games) }
    val dest by navigator.current.collectAsState()
    val syncController = remember { SyncController(engine, repo, appScope) }
    val syncStatusText by syncController.status.collectAsState()
    val gameListViewModel = remember { GameListViewModel(repo, appScope) }
    var lastOpened by remember { mutableStateOf<GameKey?>(null) }

    val linker = remember {
        // Vincular y desvincular detienen la sincronización en curso (runExclusive). Tras vincular se lanza
        // la primera sincronización en AppScope y se vuelve a cuentas.
        AccountLinker(
            secrets, repo,
            runExclusive = { block -> engine.runExclusive(block) },
            onLinked = onLinkedHandler(appScope, { engine.syncAll() }) { navigator.switchTo(Dest.Accounts) },
        )
    }
    val raViewModel = remember { RaLinkViewModel(raConnectorFactory(http), linker) }
    val steamViewModel = remember {
        SteamLinkViewModel(
            resolve = { key, input -> resolveSteamId(http, key, input) },
            connectorFactory = steamConnectorFactory(http),
            linker = linker,
        )
    }
    val psnViewModel = remember {
        PsnLinkViewModel(
            auth = PsnAuth(http),
            connectorFactory = { store -> PsnConnector(http, store) },
            linker = linker,
        )
    }
    // Una sola XboxAuth por ViewModel: guarda la cookie del código de dispositivo entre start y finish.
    val xboxViewModel = remember {
        XboxLinkViewModel(
            auth = XboxAuth(http),
            connectorFactory = { store -> XboxConnector(http, store) },
            linker = linker,
        )
    }

    PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }

    val back: () -> Unit = { navigator.back() }
    val selected = when (dest) {
        Dest.Games, is Dest.GameDetail -> RailItem.GAMES
        else -> RailItem.ACCOUNTS
    }
    val hints = when (dest) {
        Dest.Games -> GAME_LIST_HINTS
        is Dest.GameDetail -> GAME_DETAIL_HINTS
        Dest.Accounts -> ACCOUNTS_HINTS
        else -> LINK_HINTS
    }

    LogrosTheme {
        // onKeyEvent (burbuja) y no onPreviewKeyEvent: las pantallas usan onPadAction (preview, de la raíz hacia
        // abajo) y lo que consumen no llega aquí; esto solo atiende lo que ninguna pantalla consumió.
        Box(
            Modifier.fillMaxSize().onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (padActionOf(e.key)) {
                    PadAction.SYNC -> {
                        syncController.syncNow()
                        true
                    }
                    PadAction.BACK -> navigator.back()
                    else -> false
                }
            },
        ) {
            AppShell(
                selected = selected,
                onRail = { item ->
                    navigator.switchTo(if (item == RailItem.GAMES) Dest.Games else Dest.Accounts)
                },
                hints = hints,
                status = syncStatusText,
            ) {
                when (val d = dest) {
                    Dest.Games -> GameListScreen(
                        vm = gameListViewModel,
                        focusKey = lastOpened,
                        onOpen = { key ->
                            lastOpened = key
                            navigator.push(Dest.GameDetail(key))
                        },
                    )
                    is Dest.GameDetail -> {
                        // El ámbito se cancela al salir del detalle y con él el ViewModel.
                        val detailScope = rememberCoroutineScope()
                        val vm = remember(d.key) {
                            GameDetailViewModel(repo, d.key, detailScope, gamepad = isGamepadPlatform)
                        }
                        GameDetailScreen(vm, onBack = back)
                    }
                    Dest.Accounts -> AccountsScreen(
                        repo = repo, engine = engine, secrets = secrets, linker = linker, appScope = appScope,
                        onLinkRa = { navigator.push(Dest.LinkRa) },
                        onLinkSteam = { navigator.push(Dest.LinkSteam) },
                        onLinkPsn = { navigator.push(Dest.LinkPsn) },
                        onLinkXbox = { navigator.push(Dest.LinkXbox) },
                    )
                    Dest.LinkRa -> RaLinkScreen(raViewModel, onBack = back)
                    Dest.LinkSteam -> SteamLinkScreen(steamViewModel, onBack = back)
                    Dest.LinkPsn -> PsnLinkScreen(psnViewModel, onBack = back)
                    Dest.LinkXbox -> XboxLinkScreen(xboxViewModel, onBack = back)
                }
            }
        }
    }
}
