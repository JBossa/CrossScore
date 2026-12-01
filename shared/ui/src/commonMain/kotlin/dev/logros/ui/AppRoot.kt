package dev.logros.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.logros.ui.home.homeHints
import dev.logros.ui.home.HomeScreen
import dev.logros.ui.home.HomeViewModel
import dev.logros.ui.home.mainIdentity
import dev.logros.ui.media.VideoCache
import dev.logros.ui.profile.PROFILE_HINTS
import dev.logros.ui.profile.ProfileScreen
import dev.logros.ui.profile.ProfileViewModel
import dev.logros.ui.profile.eligibleSteamShowcaseGames
import dev.logros.ui.shell.neighbourProfile
import dev.logros.ui.shell.leavingSection
import dev.logros.ui.shell.NEVER_SYNCED_TEXT
import dev.logros.ui.shell.SidebarSync
import dev.logros.ui.shell.rememberNow
import dev.logros.ui.shell.rememberShownNotice
import dev.logros.ui.shell.shellStatus
import dev.logros.ui.shell.sidebarProfiles
import dev.logros.ui.shell.stepSection
import dev.logros.ui.shell.syncDotOf
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.steam.resolveSteamId
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxConnector
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.art.ArtStatus
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.SettingsStore
import dev.logros.data.settings.UserPreferences
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.accounts.AccountsCard
import dev.logros.ui.settings.AppearanceRepository
import dev.logros.ui.settings.SettingsPart
import dev.logros.ui.settings.SettingsScreen
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.raConnectorFactory
import dev.logros.ui.di.steamConnectorFactory
import dev.logros.ui.games.GAME_DETAIL_HINTS
import dev.logros.ui.games.DetailOptions
import dev.logros.ui.games.GameDetailScreen
import dev.logros.ui.games.GameDetailViewModel
import dev.logros.ui.games.GameListScreen
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.games.gameListHints
import dev.logros.ui.games.linkedPlatformChips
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
import dev.logros.ui.nav.isLink
import dev.logros.ui.nav.Navigator
import dev.logros.ui.nav.Section
import dev.logros.ui.nav.sectionOf
import dev.logros.ui.shell.AppShell
import dev.logros.ui.stats.STATS_HINTS
import dev.logros.ui.stats.StatsScreen
import dev.logros.ui.stats.StatsViewModel
import dev.logros.ui.sync.SyncController
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import org.koin.mp.KoinPlatform

private val SETTINGS_HINTS = listOf(Hint(HintAction.SYNC, "Sincronizar"))
private fun linkDest(p: Platform): Dest = when (p) {
    Platform.RETROACHIEVEMENTS -> Dest.LinkRa
    Platform.STEAM -> Dest.LinkSteam
    Platform.PSN -> Dest.LinkPsn
    Platform.XBOX -> Dest.LinkXbox
}

private val LINK_HINTS = listOf(Hint(HintAction.BACK, "Atrás"))

private const val SECTION_SLIDE_MS = 220

private class GamesFocus {
    var key: GameKey? = null
}

private class DetailMemory {
    var options = DetailOptions()
    var hints by mutableStateOf(GAME_DETAIL_HINTS.filter { it.action != HintAction.CONFIRM })
}

/** Lo que muestra cada sección del deslizamiento; no es estado: solo cambia mientras la sección es la actual. */
private class ShownDest {
    var dest: Dest? = null
}

/** Requiere que Koin ya esté iniciado por la app anfitriona. */
@OptIn(ExperimentalCoilApi::class)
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
        settings = remember { koin.get<SettingsStore>() },
        http = http,
        appScope = remember { koin.get<AppScope>() },
        cache = remember { koin.getOrNull<VideoCache>() },
        navigator = navigator,
        artRepo = remember { koin.getOrNull<GameArtRepository>() },
        prefs = remember { koin.getOrNull<UserPreferencesRepository>() },
    )
}

/** Navegación y pantallas de la app; separada de [AppRoot] (cableado de Koin) para poder probarla. */
@Composable
fun AppContent(
    repo: AchievementRepository,
    engine: SyncEngine,
    secrets: SecretStore,
    settings: SettingsStore,
    http: HttpClient,
    appScope: CoroutineScope,
    cache: VideoCache?,
    navigator: Navigator,
    artRepo: GameArtRepository? = null,
    prefs: UserPreferencesRepository? = null,
) {
    val userPrefs = remember(settings, prefs) { prefs ?: UserPreferencesRepository(settings) }
    val userPreferences by userPrefs.preferences.collectAsState(UserPreferences())
    val primaryPlatform = userPreferences.primaryPlatform
    val dest by navigator.current.collectAsState()
    val section by navigator.section.collectAsState()
    // null = aún sin cargar: no se decide nada sobre perfiles hasta tener las cuentas.
    val accountList by remember(repo) { repo.observeAccounts() }.collectAsState(null)
    val accounts = accountList?.map { it.platform }
    val linked = accounts.orEmpty()
    val lastSync by remember(repo) { repo.observeSyncStates().map { it.values.maxOrNull() } }.collectAsState(null)
    val syncErrors by remember(repo) { repo.observeSyncErrors() }.collectAsState(emptyMap())
    val dbStats by remember(repo) { repo.observeDatabaseStats() }.collectAsState(null)
    val eligibleSteamGames by remember(repo) {
        repo.observeGameList().map(::eligibleSteamShowcaseGames)
    }.collectAsState(emptyList())
    val runSnapshot by engine.runSnapshot.collectAsState()
    val now by rememberNow()
    val homeViewModel = remember { HomeViewModel(repo, artRepo, appScope, prefs = userPrefs) }
    val syncController = remember { SyncController(engine, repo, appScope) }
    val syncNotice by syncController.status.collectAsState()
    val syncing by engine.isSyncing.collectAsState()
    val shownNotice = rememberShownNotice(syncNotice, syncing)
    val gameListViewModel = remember { GameListViewModel(repo, artRepo, appScope) }
    val statsViewModel = remember { StatsViewModel(repo, appScope) }
    // Última fila enfocada (o abierta) de la lista de Juegos: al volver a la lista, el foco vuelve a ella. Solo la
    // cambia la propia lista (un juego abierto desde el Inicio o un perfil no la mueve). No es estado: la lista la lee
    // solo al componerse.
    val gamesFocus = remember { GamesFocus() }
    // Inicio y perfiles salen de composición al abrir un juego, al abrir un perfil desde el Inicio o al cambiar de
    // sección. Su último foco y los ViewModels de los perfiles (uno por plataforma) viven aquí: al volver el estado ya
    // está cargado y el foco vuelve a donde estaba. El foco de un perfil es por sección: el abierto desde el Inicio y la
    // raíz de Perfiles recuerdan cada uno el suyo.
    val homeFocus = remember { FocusMemory() }
    val profileFocus = remember { mutableMapOf<Pair<Section, Platform>, FocusMemory>() }
    val detailMemory = remember { mutableMapOf<Pair<Section, GameKey>, DetailMemory>() }
    fun detailOf(s: Section, key: GameKey) = detailMemory.getOrPut(s to key) { DetailMemory() }
    val profileViewModels = remember { mutableMapOf<Platform, ProfileViewModel>() }
    fun profileFocusOf(s: Section, p: Platform) = profileFocus.getOrPut(s to p) { FocusMemory() }
    // switchTo deja la sección de [d] en [d] y olvida el foco recordado de esa sección: la pantalla usa su foco inicial
    // de siempre. Cambiar de sección (barra lateral, L2/R2) no olvida nada, ni volver por su fila de la barra al perfil
    // que ya es la raíz de Perfiles (ver openProfileRow).
    fun switchTo(d: Dest) {
        val target = sectionOf(d)
        if (target == Section.HOME) {
            homeFocus.clear()
            homeViewModel.resetFeatured()
        }
        profileFocus.filterKeys { it.first == target }.values.forEach { it.clear() }
        detailMemory.keys.removeAll { it.first == target }
        navigator.switchTo(d)
    }
    // Apariencia elegida en Ajustes: tema de toda la app. Null mientras no se ha leído la guardada (ver más abajo).
    val appearanceRepository = remember(settings) { AppearanceRepository(settings) }
    val sgdbStatus by remember(settings) { settings.observe(ArtStatus.SETTING_KEY) }.collectAsState(null)
    val appearance by appearanceRepository.appearance.collectAsState(null)
    // Al volver a Ajustes (Cuentas), el foco va al botón de la plataforma cuya pantalla de vincular se abrió.
    var lastLink by remember { mutableStateOf<Platform?>(null) }
    var focusAccounts by remember { mutableStateOf(false) }
    // Una vinculación abandonada (B desde la pantalla de vincular abierta en el Inicio, o cambiar de sección) no deja
    // pendiente ir a Cuentas: solo Ajustes o una pantalla de vincular la conservan.
    LaunchedEffect(dest) {
        if (!dest.isLink && dest != Dest.Settings) {
            focusAccounts = false
            lastLink = null
        }
    }
    // Cada ida a Cuentas rehace Ajustes: estando ya en Ajustes, se vuelve a entrar (por Cuentas) en lugar de quedarse
    // como estaba con la petición pendiente para la próxima entrada.
    var accountsVisits by remember { mutableStateOf(0) }
    fun openLink(p: Platform, d: Dest) {
        lastLink = p
        focusAccounts = true
        navigator.push(d)
    }
    // «Agregar perfil» de la barra y del Inicio (sin cuentas): Ajustes con el foco en Cuentas.
    fun goToAccounts() {
        lastLink = null
        focusAccounts = true
        accountsVisits++
        switchTo(Dest.Settings)
    }

    // Al desvincular una plataforma, sus juegos y su perfil salen de todas las pilas (no se vuelve a una pantalla vacía).
    LaunchedEffect(accounts) {
        val list = accounts ?: return@LaunchedEffect
        detailMemory.keys.removeAll { it.second.platform !in list }
        navigator.prune { d ->
            (d is Dest.GameDetail && d.key.platform !in list) || (d is Dest.Profile && d.platform !in list)
        }
    }

    // Perfiles solo con alguna cuenta vinculada; su raíz es el perfil de la identidad principal.
    val enabled = buildSet {
        add(Section.HOME)
        add(Section.GAMES)
        add(Section.STATS)
        if (linked.isNotEmpty()) add(Section.PROFILES)
        add(Section.SETTINGS)
    }
    fun rootOf(s: Section): Dest? = when (s) {
        Section.HOME -> Dest.Home
        Section.GAMES -> Dest.Games
        Section.STATS -> Dest.Stats
        Section.PROFILES -> mainIdentity(accountList.orEmpty(), primaryPlatform)?.let { Dest.Profile(it.platform) }
        Section.SETTINGS -> Dest.Settings
    }
    // Vuelve a la pila de la sección (o la crea con su raíz). Elegir la sección actual no hace nada.
    fun select(s: Section) {
        if (s !in enabled) return
        if (s == Section.PROFILES) {
            val root = navigator.stackOf(Section.PROFILES).firstOrNull()
            if (root is Dest.Profile && root.platform !in linked) navigator.resetSection(Section.PROFILES)
        }
        navigator.selectSection(s) { rootOf(s) }
    }
    // Fila de un perfil en la barra: lleva a Perfiles con ese perfil. Si ya es la raíz de Perfiles se vuelve a la sección
    // como se dejó (su pila y su foco); si no, Perfiles empieza de nuevo en él. Si ya se está en él en Perfiles, nada
    // (abierto desde el Inicio sí lleva a Perfiles).
    fun openProfileRow(p: Platform) {
        val d = Dest.Profile(p)
        if (navigator.section.value == Section.PROFILES && navigator.current.value == d) return
        if (navigator.stackOf(Section.PROFILES).firstOrNull() == d) select(Section.PROFILES) else switchTo(d)
    }

    val linker = remember {
        // Vincular y desvincular detienen la sincronización en curso (runExclusive). Tras vincular se lanza
        // la primera sincronización en AppScope y se vuelve a Ajustes (Cuentas).
        AccountLinker(
            secrets, repo,
            runExclusive = { block -> engine.runExclusive(block) },
            onLinked = onLinkedHandler(appScope, { engine.syncAll() }) { navigator.switchTo(Dest.Settings) },
            prefs = userPrefs,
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

    // En la raíz de una sección no hay adónde volver: el gesto atrás del sistema conserva su comportamiento.
    PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }

    val back: () -> Unit = { navigator.back() }
    // El perfil abierto en la sección Perfiles (bajo un juego abierto desde él, también): su fila va marcada en la barra.
    val currentProfile = remember(dest, section) {
        (navigator.stackOf(Section.PROFILES).lastOrNull { it is Dest.Profile } as? Dest.Profile)?.platform
    }
    val homeUi by homeViewModel.state.collectAsState()
    val hints = when (dest) {
        Dest.Games -> gameListHints(linkedPlatformChips(linked).size)
        Dest.Stats -> STATS_HINTS
        is Dest.GameDetail -> detailOf(section, (dest as Dest.GameDetail).key).hints
        Dest.Settings -> SETTINGS_HINTS
        Dest.Home -> homeHints(homeUi?.featured?.size ?: 0)
        // En la raíz de Perfiles B no hace nada: sin la pista de volver al Inicio.
        is Dest.Profile -> if (navigator.canGoBack) PROFILE_HINTS else PROFILE_HINTS.filter { it.action != HintAction.BACK }
        else -> LINK_HINTS
    }

    // Hasta leer la apariencia guardada no se dibuja nada: un tema supuesto destellaría al llegar el bueno. Todo lo de
    // arriba (navegador, ViewModels, memorias de foco) ya está creado y no se rehace al llegar.
    val look = appearance
    if (look == null) {
        Box(Modifier.fillMaxSize())
        return
    }

    // Pantalla [d] de la sección [s] (no siempre la actual: durante el deslizamiento se ven dos).
    @Composable
    fun DestScreen(s: Section, d: Dest) {
        val canGoBack = navigator.stackOf(s).size > 1
        when (d) {
            Dest.Games -> GameListScreen(
                vm = gameListViewModel,
                linked = linked,
                focusKey = gamesFocus.key,
                onFocused = { key -> gamesFocus.key = key },
                onOpen = { key ->
                    gamesFocus.key = key
                    navigator.push(Dest.GameDetail(key))
                },
            )
            Dest.Stats -> StatsScreen(
                vm = statsViewModel,
                onOpenGame = { key -> navigator.push(Dest.GameDetail(key)) },
            )
            is Dest.GameDetail -> key(s, d.key) {
                val memory = remember { detailOf(s, d.key) }
                val detailScope = rememberCoroutineScope()
                val vm = remember {
                    GameDetailViewModel(repo, d.key, detailScope, gamepad = isGamepadPlatform, artRepo = artRepo, initial = memory.options)
                }
                DisposableEffect(vm) { onDispose { memory.options = vm.options.value } }
                GameDetailScreen(vm, onBack = back, active = s == section, onHints = { memory.hints = it })
            }
            Dest.Settings -> key(accountsVisits) {
                // El foco de Cuentas es de un solo uso: se toma al entrar y se olvida; las demás entradas a Ajustes
                // (barra lateral, L2/R2) empiezan por el modo elegido.
                val entryPart = remember { if (focusAccounts) SettingsPart.ACCOUNTS else null }
                val entryPlatform = remember { lastLink }
                LaunchedEffect(Unit) {
                    focusAccounts = false
                    lastLink = null
                }
                SettingsScreen(
                    appearance = look,
                    // En AppScope: lo elegido se guarda aunque se salga de Ajustes enseguida.
                    onMode = { m -> appScope.launch { appearanceRepository.setMode(m) } },
                    onAccent = { a -> appScope.launch { appearanceRepository.setAccent(a) } },
                    secrets = secrets,
                    appScope = appScope,
                    lastSyncText = shellStatus(null, lastSync, now) ?: NEVER_SYNCED_TEXT,
                    syncNotice = shownNotice,
                    onSyncNow = { syncController.syncNow() },
                    focusPart = entryPart,
                    sgdbStatus = ArtStatus.entries.firstOrNull { it.name == sgdbStatus },
                    onDownloadArt = { syncController.syncArtNow() },
                    preferences = userPreferences,
                    onSyncInterval = { interval -> appScope.launch { userPrefs.setSyncInterval(interval) } },
                    linkedPlatforms = linked,
                    onPrimaryPlatform = { platform -> appScope.launch { userPrefs.setPrimaryPlatform(platform) } },
                    eligibleSteamGames = eligibleSteamGames,
                    onSteamShowcase = { ids -> appScope.launch { userPrefs.setSteamShowcase(ids) } },
                    runSnapshot = runSnapshot,
                    dbStats = dbStats,
                    onSgdbKeyChanged = {
                        appScope.launch {
                            // Limpia estado anterior y lanza solo la descarga de arte en cuanto no haya otra sincronización
                            // activa (evita re-sincronizar todas las cuentas solo por cambiar la clave de SteamGridDB).
                            settings.put(ArtStatus.SETTING_KEY, null)
                            combine(engine.isSyncing, syncController.busy) { engineBusy, controllerBusy ->
                                engineBusy || controllerBusy
                            }.first { !it }
                            if (!secrets.get(SecretKeys.SGDB_API_KEY).isNullOrBlank()) syncController.syncArtNow()
                        }
                    },
                    accounts = {
                        AccountsCard(
                            repo = repo, engine = engine, secrets = secrets, linker = linker, appScope = appScope,
                            onLinkRa = { openLink(Platform.RETROACHIEVEMENTS, Dest.LinkRa) },
                            onLinkSteam = { openLink(Platform.STEAM, Dest.LinkSteam) },
                            onLinkPsn = { openLink(Platform.PSN, Dest.LinkPsn) },
                            onLinkXbox = { openLink(Platform.XBOX, Dest.LinkXbox) },
                            focusPlatform = entryPlatform,
                        )
                    },
                )
            }
            Dest.LinkRa -> RaLinkScreen(raViewModel, onBack = back)
            Dest.LinkSteam -> SteamLinkScreen(steamViewModel, onBack = back)
            Dest.LinkPsn -> PsnLinkScreen(psnViewModel, onBack = back)
            Dest.LinkXbox -> XboxLinkScreen(xboxViewModel, onBack = back)
            Dest.Home -> HomeScreen(
                vm = homeViewModel,
                cache = cache,
                onOpenProfile = { p -> navigator.push(Dest.Profile(p)) },
                onOpenGame = { key -> navigator.push(Dest.GameDetail(key)) },
                onRelink = { p -> openLink(p, linkDest(p)) },
                onAddProfile = ::goToAccounts,
                focus = homeFocus,
                onOpenStats = { select(Section.STATS) },
            )
            is Dest.Profile -> key(d.platform) {
                // Un ViewModel por plataforma, en el ámbito de la app: al volver de un juego el perfil ya está
                // cargado (no se queda vacío y sin foco mientras carga).
                val vm = profileViewModels.getOrPut(d.platform) {
                    ProfileViewModel(repo, d.platform, appScope, artRepo = artRepo, prefs = userPrefs)
                }
                // Desvinculada la plataforma del perfil abierto, no queda nada que mostrar.
                LaunchedEffect(accounts, d.platform) {
                    val list = accounts
                    if (list != null && d.platform !in list) switchTo(Dest.Home)
                }
                // L1/R1 sustituyen el perfil (no apilan): B vuelve a donde se estaba antes (Inicio, normalmente).
                // El perfil nuevo empieza de cero (foco inicial).
                fun step(by: Int) {
                    neighbourProfile(d.platform, linked, by)?.let {
                        profileFocusOf(s, it).clear()
                        navigator.replaceTop(Dest.Profile(it))
                    }
                }
                ProfileScreen(
                    vm = vm, cache = cache,
                    onOpenGame = { key -> navigator.push(Dest.GameDetail(key)) },
                    onPrevPlatform = { step(-1) },
                    onNextPlatform = { step(1) },
                    // B: vuelve a lo de debajo (abierto desde el Inicio, al Inicio); en la raíz de Perfiles no hace
                    // nada. ProfileScreen lo registra también para el gesto atrás de Android.
                    onBack = { navigator.back() },
                    focus = profileFocusOf(s, d.platform),
                    canGoBack = canGoBack,
                )
            }
        }
    }

    // Contenido de la sección [s]: el tope de su pila mientras es la actual. La que sale sigue mostrando su última
    // pantalla mientras se desliza (aunque al salir se haya descartado una vinculación de su pila) y no atiende teclas
    // salvo las de cambiar de sección.
    // Pila y sección se leen en vivo del navegador; [dest] y [section] son claves solo para recomponer con cada cambio.
    @Composable
    fun SectionScreen(s: Section) {
        val active = s == navigator.section.value
        val shown = remember(s) { ShownDest() }
        val top = remember(s, dest, section) { navigator.stackOf(s).lastOrNull() }
        if (active || shown.dest == null) shown.dest = top
        val d = shown.dest ?: return
        Box(Modifier.fillMaxSize().leavingSection(!active)) {
            DestScreen(s, d)
        }
    }

    // El tema envuelve solo la interfaz: el navegador, los ViewModels y las memorias de foco viven por encima, así que
    // cambiar el modo o el acento recolorea sin rehacer nada (ni la pantalla ni el foco).
    LogrosTheme(mode = look.mode, accent = look.accent) {
        Box(
            Modifier.fillMaxSize().onRootPadAction(
                onSync = { syncController.syncNow() },
                onBack = { navigator.back() },
                // La sección actual se lee del navegador: con pulsaciones seguidas la composición puede ir atrasada.
                onSection = { step -> stepSection(navigator.section.value, enabled, step)?.let(::select) },
            ),
        ) {
            AppShell(
                section = section,
                enabled = enabled,
                onSection = ::select,
                profiles = remember(accountList) { sidebarProfiles(accountList.orEmpty()) },
                currentProfile = currentProfile,
                onProfile = ::openProfileRow,
                onAddProfile = ::goToAccounts,
                sync = SidebarSync(
                    text = shellStatus(shownNotice, lastSync, now) ?: NEVER_SYNCED_TEXT,
                    dot = syncDotOf(syncing, syncErrors.isNotEmpty(), lastSync),
                ),
                onSync = { syncController.syncNow() },
                hints = hints,
                settingsAlert = syncErrors.isNotEmpty(),
            ) {
                // Cambiar de sección desliza el contenido (entra por la derecha si la nueva va después en el orden);
                // dentro de una sección las pantallas cambian sin animación.
                AnimatedContent(
                    targetState = section,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        slideInHorizontally(tween(SECTION_SLIDE_MS)) { w -> dir * w } togetherWith
                            slideOutHorizontally(tween(SECTION_SLIDE_MS)) { w -> -dir * w }
                    },
                    label = "section",
                ) { s -> SectionScreen(s) }
            }
        }
    }
}
