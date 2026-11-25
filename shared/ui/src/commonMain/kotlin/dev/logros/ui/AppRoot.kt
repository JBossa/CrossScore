package dev.logros.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import dev.logros.ui.home.HOME_HINTS
import dev.logros.ui.home.HomeScreen
import dev.logros.ui.home.HomeViewModel
import dev.logros.ui.media.VideoCache
import dev.logros.ui.profile.PROFILE_HINTS
import dev.logros.ui.profile.ProfileScreen
import dev.logros.ui.profile.ProfileViewModel
import dev.logros.ui.shell.neighbourProfile
import dev.logros.ui.shell.railItems
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.steam.resolveSteamId
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxConnector
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.accounts.AccountsScreen
import dev.logros.ui.components.FocusMemory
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
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.input.onRootPadAction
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
private fun linkDest(p: Platform): Dest = when (p) {
    Platform.RETROACHIEVEMENTS -> Dest.LinkRa
    Platform.STEAM -> Dest.LinkSteam
    Platform.PSN -> Dest.LinkPsn
    Platform.XBOX -> Dest.LinkXbox
}

private val LINK_HINTS = listOf(Hint(HintAction.BACK, "Atrás"))

/** Requiere que Koin ya esté iniciado por la app anfitriona. */
@Composable
fun AppRoot() {
    val koin = remember { KoinPlatform.getKoin() }
    val http = remember { koin.get<HttpClient>() }

    // Carátulas: Coil descarga con el mismo HttpClient de Koin.
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory(http)) }.build()
    }

    val navigator = remember { Navigator(Dest.Home) }
    AppContent(
        repo = remember { koin.get<AchievementRepository>() },
        engine = remember { koin.get<SyncEngine>() },
        secrets = remember { koin.get<SecretStore>() },
        http = http,
        appScope = remember { koin.get<AppScope>() },
        cache = remember { koin.getOrNull<VideoCache>() },
        navigator = navigator,
    )
}

/** Navegación y pantallas de la app; separada de [AppRoot] (cableado de Koin) para poder probarla. */
@Composable
fun AppContent(
    repo: AchievementRepository,
    engine: SyncEngine,
    secrets: SecretStore,
    http: HttpClient,
    appScope: CoroutineScope,
    cache: VideoCache?,
    navigator: Navigator,
) {
    val dest by navigator.current.collectAsState()
    // null = aún sin cargar: no se decide nada sobre perfiles hasta tener las cuentas.
    val accounts by remember(repo) { repo.observeAccounts().map { list -> list.map { it.platform } } }.collectAsState(null)
    val linked = accounts.orEmpty()
    val homeViewModel = remember { HomeViewModel(repo, appScope) }
    val syncController = remember { SyncController(engine, repo, appScope) }
    val syncStatusText by syncController.status.collectAsState()
    val gameListViewModel = remember { GameListViewModel(repo, appScope) }
    var lastOpened by remember { mutableStateOf<GameKey?>(null) }
    // Inicio y perfiles salen de composición al abrir un juego (o un perfil desde el Inicio). Su último foco y los
    // ViewModels de los perfiles (uno por plataforma) viven aquí: al volver con B el estado ya está cargado y el foco
    // vuelve a donde estaba.
    val homeFocus = remember { FocusMemory() }
    val profileFocus = remember { mutableMapOf<Platform, FocusMemory>() }
    val profileViewModels = remember { mutableMapOf<Platform, ProfileViewModel>() }
    fun profileFocusOf(p: Platform) = profileFocus.getOrPut(p) { FocusMemory() }
    // Entrar por el riel (o volver a la raíz) no restaura: cada pantalla usa su foco inicial de siempre.
    fun switchTo(d: Dest) {
        homeFocus.clear()
        profileFocus.values.forEach { it.clear() }
        navigator.switchTo(d)
    }
    // Al volver a Cuentas, el foco va al botón de la plataforma cuya pantalla de vincular se abrió.
    var lastLink by remember { mutableStateOf<Platform?>(null) }
    fun openLink(p: Platform, d: Dest) {
        lastLink = p
        navigator.push(d)
    }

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
    val selected = when (val current = dest) {
        Dest.Games, is Dest.GameDetail -> RailItem.Games
        Dest.Home -> RailItem.Home
        is Dest.Profile -> RailItem.Profile(current.platform)
        else -> RailItem.Accounts
    }
    val hints = when (dest) {
        Dest.Games -> GAME_LIST_HINTS
        is Dest.GameDetail -> GAME_DETAIL_HINTS
        Dest.Accounts -> ACCOUNTS_HINTS
        Dest.Home -> HOME_HINTS
        is Dest.Profile -> PROFILE_HINTS
        else -> LINK_HINTS
    }

    LogrosTheme {
        Box(Modifier.fillMaxSize().onRootPadAction(onSync = { syncController.syncNow() }, onBack = { navigator.back() }, onSection = {})) {
            AppShell(
                selected = selected,
                items = railItems(linked),
                onRail = { item ->
                    lastLink = null
                    switchTo(
                        when (item) {
                            RailItem.Home -> Dest.Home
                            RailItem.Games -> Dest.Games
                            RailItem.Accounts -> Dest.Accounts
                            is RailItem.Profile -> Dest.Profile(item.platform)
                        },
                    )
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
                        onLinkRa = { openLink(Platform.RETROACHIEVEMENTS, Dest.LinkRa) },
                        onLinkSteam = { openLink(Platform.STEAM, Dest.LinkSteam) },
                        onLinkPsn = { openLink(Platform.PSN, Dest.LinkPsn) },
                        onLinkXbox = { openLink(Platform.XBOX, Dest.LinkXbox) },
                        focusPlatform = lastLink,
                    )
                    Dest.LinkRa -> RaLinkScreen(raViewModel, onBack = back)
                    Dest.LinkSteam -> SteamLinkScreen(steamViewModel, onBack = back)
                    Dest.LinkPsn -> PsnLinkScreen(psnViewModel, onBack = back)
                    Dest.LinkXbox -> XboxLinkScreen(xboxViewModel, onBack = back)
                    Dest.Home -> HomeScreen(
                        vm = homeViewModel,
                        cache = cache,
                        onOpenProfile = { p -> navigator.push(Dest.Profile(p)) },
                        onOpenGame = { key ->
                            lastOpened = key
                            navigator.push(Dest.GameDetail(key))
                        },
                        onRelink = { p -> openLink(p, linkDest(p)) },
                        onGoToAccounts = {
                            lastLink = null
                            switchTo(Dest.Accounts)
                        },
                        focus = homeFocus,
                    )
                    is Dest.Profile -> key(d.platform) {
                        // Un ViewModel por plataforma, en el ámbito de la app: al volver de un juego el perfil ya está
                        // cargado (no se queda vacío y sin foco mientras carga).
                        val vm = profileViewModels.getOrPut(d.platform) { ProfileViewModel(repo, d.platform, appScope) }
                        // Desvinculada la plataforma del perfil abierto, no queda nada que mostrar.
                        LaunchedEffect(accounts, d.platform) {
                            val list = accounts
                            if (list != null && d.platform !in list) switchTo(Dest.Home)
                        }
                        // L1/R1 sustituyen el perfil (no apilan): B vuelve a donde se estaba antes (Inicio, normalmente).
                        // El perfil nuevo empieza de cero (foco inicial).
                        fun step(by: Int) {
                            neighbourProfile(d.platform, linked, by)?.let {
                                profileFocusOf(it).clear()
                                navigator.replaceTop(Dest.Profile(it))
                            }
                        }
                        ProfileScreen(
                            vm = vm, cache = cache,
                            onOpenGame = { key ->
                                lastOpened = key
                                navigator.push(Dest.GameDetail(key))
                            },
                            onPrevPlatform = { step(-1) },
                            onNextPlatform = { step(1) },
                            // B ("Inicio"): vuelve a lo de debajo; en la raíz de la pila (abierto desde el riel), al
                            // Inicio. ProfileScreen lo registra también para el gesto atrás de Android.
                            onBack = { if (!navigator.back()) switchTo(Dest.Home) },
                            focus = profileFocusOf(d.platform),
                        )
                    }
                }
            }
        }
    }
}
