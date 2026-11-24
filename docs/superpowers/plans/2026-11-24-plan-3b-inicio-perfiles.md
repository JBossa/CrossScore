# Plan 3b — Inicio y perfiles por plataforma

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Agregar la pantalla de Inicio (banner con el fondo animado de Steam, KPIs globales, tus perfiles, jugado recientemente y avisos de sincronización) y el perfil propio de cada plataforma (Steam, PSN, RA y Xbox), manejables con el mando como el resto de la app.

**Architecture:** La de los planes anteriores: la UI lee la base local; lógica de pantalla en funciones puras probadas (`dev.logros.ui.home`, `dev.logros.ui.profile`), ViewModels con `StateFlow`, pantallas Compose que pintan ese estado. Casi todos los datos ya existen (`Account.nativeStats`, `observeGameList`). Se agregan: horas de las últimas 2 semanas de Steam (en `nativeStats`), dos columnas calculadas en `GameListEntry`, y la lectura reactiva de `sync_state`. El fondo animado usa la librería **Compose Media Player** (ExoPlayer en Android, Media Foundation en Windows) con el mp4 de Steam guardado una vez en la caché de la app.

**Tech Stack:** el del Plan 3a, más `io.github.kdroidfilter:composemediaplayer` `0.11.4` (MIT).

**Spec:** `docs/superpowers/specs/2026-11-22-tracker-logros-design.md` (6.5, 6.6, 6.7 puntos 1 y 2, 6.10) y el diseño corto `docs/superpowers/specs/2026-11-24-plan-3b-inicio-perfiles-design.md`. Bocetos: `docs/superpowers/specs/bocetos/horizontal-v2.html`, pantallas ① y ②.

## Global Constraints

- Todo lo de Global Constraints de los planes 2, 2b, 2c y 3a sigue vigente:
  - paquete `dev.logros`, Gradle con `-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr`;
  - archivos en UTF-8 y textos en español; colores `LogrosColors`; formatos de fecha y número del Plan 3a (`Format.kt`);
  - **los commits no llevan líneas `Co-Authored-By` ni ninguna otra atribución, y nunca se borran ramas;**
  - todo manejable con el mando (foco inicial definido, foco visible con `focusHalo`, nada inalcanzable, el foco nunca se pierde); claves de `LazyColumn`/`LazyRow` como `String`;
  - nunca letras ni números como atajos en Windows.
- **Red desde la UI:** solo imágenes (Coil) y el **video de fondo de Steam**, ambos con el `HttpClient` de la app. Los datos salen de la base local.
- **Sin cambios de esquema SQLDelight** (sin migración nueva).
- **Video:** se usa `nativeStats["backgroundMp4"]` (nunca el webm), silenciado (`volume = 0`), en bucle. Se descarga una vez a la caché (`<caché de la app>/backgrounds/<sha-256 de la URL>.mp4`; al guardar uno nuevo se borran los demás) y se reproduce desde el archivo local. Mientras carga, o si falla, se ve `nativeStats["backgroundImage"]` con Coil; sin ninguno de los dos, un degradado `#B3122E → #4A0A16 → #14151A` como el boceto ①. Se pausa al salir de la composición y cuando la app pasa a segundo plano.
- **Identidad del Inicio:** avatar y nombre de la cuenta de PSN; si no hay, la primera cuenta en el orden PSN, Steam, RA, Xbox.
- **Orden de plataformas** en tarjetas, riel y L1/R1: PSN, Steam, RA, Xbox (solo las vinculadas).
- **KPIs globales** (sobre todos los juegos de `observeGameList`):
  - `Completado medio` = `meanCompletion` de los `base` → `"54%"` (sin decimales) o `"—"`;
  - `Platinos / 100%` = juegos con `platinumAt != null` o con `isCompleted(base, false, raAward?.kind)` (base al 100 %; en RA, completado o masterizado);
  - `Completados` = juegos con `base` y `dlc` completos (`earned == total`, `total > 0` en base);
  - `Logros totales` = suma de `base.earned + dlc.earned`, con `formatThousands`.
- **Textos fijos:**
  - Inicio: `Tus perfiles`, `Jugado recientemente`, `Volver a vincular`, `Completado medio`, `Platinos / 100%`, `Completados`, `Logros totales`.
  - Estado: `"<N> plataformas · sincronizado hace <t>"` (1 plataforma: `"1 plataforma · …"`), con `<t>` = `un momento` (< 1 min), `<n> min`, `<n> h`, `<n> días` (1 → `1 día`); sin ninguna sincronización: `"<N> plataformas · sin sincronizar"`. Usa la sincronización correcta más reciente de `sync_state`.
  - Tarjetas de perfil: PSN `"Nivel 393 · ◆ 90"`; Steam `"Nivel 18 · 11 al 100%"`; RA `"2.140 pts · 4 masterizados"`; Xbox `"18.611 G · 9 completos"`. Si falta el dato nativo, solo la parte calculada (ej. `"11 al 100%"`).
  - Steam: `Insignias · <n>`, `Juegos`, `Al 100%`, `Media de obtención`, `Últimas 2 semanas` (horas con un decimal: `"31,9 h"`), `Expositor de completista`, `Actividad reciente`, `"<n> XP para el <nivel+1>"`, filas `"49/49 logros"`, `"<n> raros"`, `"17,2 h · última sesión 19/11/2026"`.
  - PSN: `"Nivel <n>"`, `"<p>% para el <n+1>"`, `Trofeos`.
  - RA: `Puntos (hardcore)`, `Puntos (softcore)`, `Masterizados`, `Completados`, `"Terminados (beaten): <n>"`.
  - Xbox: `Gamerscore`, `Juegos completados`.
  - Sin cuentas: `Vincula una cuenta en Cuentas para empezar.`
- **Raro** = logro ganado con `globalRarityPercent < 10`.
- **Controles nuevos:** en un perfil, `PREV_TAB`/`NEXT_TAB` (L1/R1, RePág/AvPág) cambian de plataforma vinculada sin dar la vuelta; `BACK` vuelve. El resto igual que el Plan 3a.

## Review Focus

1. **El video no está disponible** (sin mp4, URL caída, sin red, formato que Media Foundation no abre): se ve la imagen estática o el degradado, sin errores ni pantallas negras, y no se reintenta la descarga en bucle. *(Pruebas en las Tareas 1 y 7.)*
2. **Cuenta sin datos nativos o recién vinculada** (sin juegos todavía, `nativeStats` vacío): Inicio y perfil muestran lo calculado o `—`, nunca `null` ni 0 falsos. *(Pruebas en las Tareas 3 y 4.)*
3. **Una plataforma falla al sincronizar:** el aviso aparece en Inicio con `Volver a vincular`, alcanzable con el mando, y lleva a la pantalla de vincular de esa plataforma. *(Pruebas en las Tareas 3, 7 y 9.)*
4. **Desvincular una plataforma mientras se ve su perfil:** el perfil no queda vacío ni sin foco; se vuelve al Inicio. *(Prueba en la Tarea 9.)*
5. **El foco nunca se pierde** en Inicio (tarjetas, carrusel y avisos) y al cambiar de perfil con L1/R1. *(Pruebas en las Tareas 7 y 8.)*

---

### Task 1: Prueba del reproductor y fondo animado

**Files:**
- Modify: `gradle/libs.versions.toml` (`composemediaplayer = "0.11.4"`), `shared/ui/build.gradle.kts` (en `commonMain`)
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/media/VideoCache.kt` (`expect`) con `actual` en `androidMain` y `desktopMain`
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/media/AnimatedBackground.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/media/VideoCacheTest.kt`, `AnimatedBackgroundTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  /** Guarda el video en <dir>/backgrounds/<sha256(url)>.mp4 una sola vez; borra los demás al guardar uno nuevo. */
  class VideoCache(http: HttpClient, dir: String) {
      suspend fun localPath(url: String): String?   // null si la descarga falla (sin reintentar en la misma sesión)
  }
  expect fun defaultCacheDir(): String              // android: context.cacheDir (vía Koin/Context); desktop: %APPDATA%/logros/cache
  @Composable fun AnimatedBackground(videoUrl: String?, imageUrl: String?, modifier: Modifier = Modifier)
  ```
  `AnimatedBackground` muestra la imagen (o el degradado de Global Constraints) y, cuando `VideoCache` devuelve un archivo, lo reproduce con Compose Media Player encima: silenciado, en bucle, `ContentScale.Crop`; pausa al salir de la composición y en `ON_PAUSE`/`ON_STOP` del ciclo de vida.

- [ ] **Step 1: Pruebas que fallan:**
  - `VideoCacheTest` (MockEngine, carpeta temporal): primera llamada descarga y devuelve una ruta que existe con el contenido; segunda llamada con la misma URL no hace otra petición; una URL nueva borra el archivo anterior; respuesta 404 → `null` y una segunda llamada en la misma instancia no vuelve a pedir.
  - `AnimatedBackgroundTest` (`runComposeUiTest`): con `videoUrl = null` e `imageUrl = null` compone sin errores y muestra el degradado (nodo con `testTag("background-gradient")`).
- [ ] **Step 2:** Run `./gradlew "-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr" :shared:ui:desktopTest --tests "dev.logros.ui.media.*"`. Expected: FAIL.
- [ ] **Step 3:** Implementar. Agregar la dependencia y comprobar `:androidApp:assembleDebug`. **Si Compose Media Player no compila con compileSdk 36 o rompe el build de escritorio**, aplicar el respaldo del diseño: `AnimatedBackground` reproduce con Media3 ExoPlayer (`androidx.media3:media3-exoplayer` y `media3-ui`, la última versión estable que compile con compileSdk 36) solo en Android vía `expect/actual`, y en escritorio muestra solo la imagen. Anotarlo en el informe.
- [ ] **Step 4:** Run las pruebas de la tarea, `desktopTest` completo y `:androidApp:assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): fondo animado con caché de video`.

### Task 2: Datos nuevos: horas recientes de Steam, rareza por juego y estado de sincronización

**Files:**
- Modify: `shared/connectors/steam/src/commonMain/kotlin/dev/logros/connectors/steam/SteamApi.kt`, `SteamConnector.kt`, `SteamMapper.kt`
- Modify: `shared/data/src/commonMain/sqldelight/dev/logros/data/db/Logros.sq`, `.../repo/AchievementRepository.kt`, `SqlAchievementRepository.kt`
- Test: `shared/connectors/steam/src/desktopTest/...` (fixture nueva `recently_played.json`, sintética con nombres de campo reales), `SqlAchievementRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `SteamApi.recentlyPlayed(steamId): List<SteamRecentGameDto>` sobre `IPlayerService/GetRecentlyPlayedGames/v1/` (clave en `x-webapi-key`, como el resto). `fetchProfile` suma `playtime_2weeks` (minutos) en `nativeStats["playtime2WeeksMinutes"]`; si la llamada falla, la clave no aparece y el perfil se guarda igual (como `badges`).
  - En `GameListEntry`: `rareEarned: Int` (ganados con `global_rarity_percent < 10`, todos los grupos) y `meanRarity: Double?` (promedio de `global_rarity_percent` de todos los logros del juego que lo tengan; null si ninguno).
  - En `AchievementRepository`: `fun observeSyncStates(): Flow<Map<Platform, Instant>>`.

- [ ] **Step 1: Pruebas que fallan:**
  - Steam: `profileSumsRecentPlaytime` (dos juegos con `playtime_2weeks` 120 y 30 → `"150"`); `profileWithoutRecentGamesHasNoKey` (respuesta sin `games`); `recentPlaytimeFailureStillReturnsProfile` (500 → sin la clave, perfil válido).
  - Repo: `gameListCountsRareEarnedAndMeanRarity` (logros con 4,0 %, 9,9 %, 10,0 % y sin %; ganados los de 4,0 y 10,0 → `rareEarned == 1`, `meanRarity` ≈ 7,97); `observeSyncStatesReemitsAfterSet`.
- [ ] **Step 2:** Run `:shared:connectors:steam:desktopTest` y `:shared:data:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar (subconsultas correlacionadas como las existentes).
- [ ] **Step 4:** Run lo anterior y `desktopTest` completo. Expected: PASS.
- [ ] **Step 5: Commit** `feat(steam,data): horas de las últimas 2 semanas, rareza por juego y estado de sincronización`.

### Task 3: Lógica del Inicio

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeLogicTest.kt`

**Interfaces:**
- Consumes: `GameListEntry`, `Account`, `SyncError`, `observeSyncStates` (Tareas previas); `Format.kt`, `toRowUi`, `isCompleted`, `meanCompletion`.
- Produces:
  ```kotlin
  data class HomeKpis(val meanCompletion: String, val platinumOrFull: String, val completed: String, val totalUnlocks: String)
  data class ProfileCardUi(val platform: Platform, val username: String, val avatarUrl: String?, val line: String)
  data class RecentTileUi(val key: GameKey, val title: String, val coverUrl: String?, val platform: Platform, val caption: String, val percent: Double?)
  data class SyncAlertUi(val platform: Platform, val message: String)
  data class HomeUi(
      val name: String?, val avatarUrl: String?, val statusText: String,
      val backgroundVideoUrl: String?, val backgroundImageUrl: String?,
      val kpis: HomeKpis, val profiles: List<ProfileCardUi>, val recent: List<RecentTileUi>, val alerts: List<SyncAlertUi>,
  )
  fun buildHomeUi(accounts: List<Account>, games: List<GameListEntry>, syncStates: Map<Platform, Instant>,
                  errors: Map<Platform, SyncError>, now: Instant): HomeUi
  fun syncAgo(last: Instant?, now: Instant): String     // "un momento" | "5 min" | "2 h" | "1 día" | "3 días" | null→"sin sincronizar"
  ```
  `recent`: los 12 primeros de `games` con `lastActivityAt != null` (ya vienen ordenados); `caption` = `"<subPlatform o plataforma> · <percentLabel>"` (ej. `"PS5 · 14%"`). `alerts`: una por error guardado, con el mensaje de `syncErrorMessage`-equivalente (UNAUTHORIZED usa su mensaje; el resto `"No se pudo sincronizar <plataforma>."`). Fondo: los de la cuenta de Steam. Identidad: Global Constraints.

- [ ] **Step 1: Pruebas que fallan:** `kpisFollowDefinitions` (un juego PSN con platino; un RA masterizado; un Steam al 100 % con DLC incompleto; uno sin empezar → `Platinos / 100%` = 3, `Completados` = 1 si solo uno tiene base y DLC completos, totales sumados, medio con `meanCompletion`); `identityPrefersPsn`; `identityFallsBackInOrder`; `profileLinesPerPlatform` (los cuatro textos de Global Constraints con datos completos y con `nativeStats` vacío); `recentTakesTwelveWithActivity`; `alertsForEachError`; `syncAgoBuckets` (30 s, 5 min, 2 h, 1 día, 3 días, null); `statusTextPluralization`; `noAccounts` (listas vacías, KPIs `"—"`/`"0"`).
- [ ] **Step 2:** Run `:shared:ui:desktopTest --tests "dev.logros.ui.home.*"`. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): lógica del Inicio`.

### Task 4: Lógica de los perfiles

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/profile/ProfileLogicTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class StatUi(val value: String, val label: String)
  data class ShowcaseUi(val key: GameKey, val title: String, val coverUrl: String?, val caption: String) // "50 logros · 23 raros"
  data class ActivityRowUi(val key: GameKey, val title: String, val coverUrl: String?, val detail: String, val progress: String, val extra: String?)
  sealed interface ProfileUi {
      val platform: Platform; val username: String; val avatarUrl: String?
      val stats: List<StatUi>; val recent: List<ActivityRowUi>
      data class Steam(..., val level: Int?, val xpText: String?, val badgesText: String?, val videoUrl: String?, val imageUrl: String?, val showcase: List<ShowcaseUi>) : ProfileUi
      data class Psn(..., val level: Int?, val levelProgress: Int?, val progressText: String?, val trophies: Map<Tier, Int>) : ProfileUi
      data class Ra(..., val beatenText: String) : ProfileUi
      data class Xbox(...) : ProfileUi
  }
  fun buildProfileUi(account: Account, games: List<GameListEntry>, zone: TimeZone): ProfileUi
  ```
  Reglas: `games` ya filtrados por la plataforma. `stats` por plataforma en el orden de Global Constraints (Steam: `Juegos`, `Al 100%`, `Media de obtención`, `Últimas 2 semanas`; RA: puntos hardcore, softcore, masterizados, completados; Xbox: Gamerscore, juegos completados; PSN: `Juegos`, `Platinos`). `showcase` (solo Steam): hasta 4 juegos al 100 % del base, ordenados por `meanRarity` ascendente (sin dato al final). `recent`: los 8 con actividad más reciente; Steam `detail` = `"17,2 h · última sesión 19/11/2026"`, `progress` = `"49/49 logros"`, `extra` = `"21 raros"` o null si 0; las otras plataformas: `detail` = subplataforma, `progress` = `progressText` del Plan 3a, `extra` = `completionText`.

- [ ] **Step 1: Pruebas que fallan:** `steamStatsAndXp` (`"500 XP para el 19"`, `"31,9 h"` desde 1914 min, media con `meanCompletion`); `steamShowcaseOrdersByRarity`; `steamWithoutNativeStats` (sin nivel ni fondo: `level == null`, stats con `—` donde corresponda); `psnLevelAndTrophies`; `raPointsAndBeaten` (`"Terminados (beaten): 2"`); `xboxGamerscoreAndCompleted`; `recentActivityRows`.
- [ ] **Step 2:** Run `:shared:ui:desktopTest --tests "dev.logros.ui.profile.*"`. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): lógica de los perfiles por plataforma`.

### Task 5: ViewModels de Inicio y perfil

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeViewModel.kt`, `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileViewModel.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeViewModelsTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class HomeViewModel(repo: AchievementRepository, scope: CoroutineScope, clock: Clock = Clock.System) {
      val state: StateFlow<HomeUi?>   // combina cuentas, lista, sync_state y errores; recalcula "hace X" cada minuto
  }
  class ProfileViewModel(repo: AchievementRepository, platform: Platform, scope: CoroutineScope, zone: TimeZone = TimeZone.currentSystemDefault()) {
      val state: StateFlow<ProfileUi?> // null si la plataforma no tiene cuenta
  }
  ```
- [ ] **Step 1: Pruebas que fallan** (repositorio en memoria, esperas con `first {}` en tiempo real como en el Plan 3a): `homeReactsToNewGameAndError`; `homeStatusTicksWithClock` (reloj falso que avanza 5 min → el texto cambia); `profileNullWhenUnlinked`; `profileUpdatesAfterSync`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run 3 veces con `--rerun`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): ViewModels del Inicio y de los perfiles`.

### Task 6: Riel y navegación con Inicio y perfiles

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/nav/Navigator.kt`, `shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt` y sus pruebas (`NavigatorTest`, `AppShellTest`, `ShellFocusTest`)

**Interfaces:**
- Produces:
  ```kotlin
  // Dest: + data object Home, + data class Profile(val platform: Platform)
  sealed interface RailItem {
      data object Home : RailItem; data object Games : RailItem; data object Accounts : RailItem
      data class Profile(val platform: Platform) : RailItem
  }
  @Composable fun AppShell(selected: RailItem, items: List<RailItem>, onRail: (RailItem) -> Unit,
                           hints: List<Hint>, status: String?, content: @Composable () -> Unit)
  fun railItems(linked: List<Platform>): List<RailItem>  // Home, Games, Accounts, luego Profile en orden PSN, Steam, RA, Xbox
  fun neighbourProfile(current: Platform, linked: List<Platform>, step: Int): Platform? // sin dar la vuelta
  ```
  Riel como el boceto ①: arriba `⌂` Inicio, `▦` Juegos, `⚙` Cuentas; abajo, tras un espacio flexible, las insignias de plataforma (`PlatformBadge`) de las vinculadas. El respaldo de foco del riel sigue funcionando con la lista dinámica.
- [ ] **Step 1: Pruebas que fallan:** `railItemsOrder`; `neighbourProfileClamps`; `AppShellTest` actualizado (muestra `Inicio` e insignias de las vinculadas; clic en la de Steam llama a `onRail(Profile(STEAM))`); `ShellFocusTest` sigue pasando.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run `:shared:ui:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): riel con Inicio y accesos a los perfiles`.

### Task 7: Pantalla de Inicio

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeScreen.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeScreenTest.kt`

**Interfaces:**
- Produces: `@Composable fun HomeScreen(vm: HomeViewModel, onOpenProfile: (Platform) -> Unit, onOpenGame: (GameKey) -> Unit, onRelink: (Platform) -> Unit)` y `val HOME_HINTS` (`CONFIRM "Abrir"`, `SYNC "Sincronizar"`).
  Diseño del boceto ①: banner de 150 dp con `AnimatedBackground` (video y foto de Steam), avatar de 78 dp, nombre, `statusText` y las cuatro tarjetas de KPIs con anillo para `Completado medio`; debajo `Tus perfiles` (fila de tarjetas enfocables) y `Jugado recientemente` (`LazyRow` de mosaicos de 150 dp enfocables); los avisos (tarjeta roja con el mensaje y `Volver a vincular`) van entre el banner y `Tus perfiles`. Foco inicial: la primera tarjeta de perfil (o el primer aviso si no hay cuentas). Todo dentro de una columna que se desplaza y lleva el elemento enfocado a la vista.
- [ ] **Step 1: Pruebas que fallan:** `showsKpisAndProfiles`; `clickingProfileOpensIt`; `clickingRecentOpensGame`; `alertRelinkButton` (clic → `onRelink(PSN)`); `initialFocusOnFirstProfile`; `noAccountsShowsHint` (`Vincula una cuenta en Cuentas para empezar.`).
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run 3 veces con `--rerun`, `:shared:ui:desktopTest` y `:androidApp:assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): pantalla de Inicio`.

### Task 8: Pantalla de perfil

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileScreen.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/profile/ProfileScreenTest.kt`

**Interfaces:**
- Produces: `@Composable fun ProfileScreen(vm: ProfileViewModel, onOpenGame: (GameKey) -> Unit, onPrevPlatform: () -> Unit, onNextPlatform: () -> Unit, onBack: () -> Unit)` y `val PROFILE_HINTS` (`TABS "Cambiar plataforma"`, `CONFIRM "Ver juego"`, `BACK "Inicio"`).
  Estilo por plataforma (boceto ②): Steam con `AnimatedBackground` a pantalla completa detrás y tarjetas semitransparentes (`rgba(0,0,0,.4)`), columna izquierda de 280 dp (avatar, nombre, nivel en círculo, `xpText`, `badgesText`, rejilla 2×2 de `stats`) y derecha (expositor y actividad reciente); PSN, RA y Xbox con el fondo normal, la misma estructura de dos columnas y su color de plataforma como acento. Filas de actividad y mosaicos del expositor enfocables (A abre el juego). `PREV_TAB`/`NEXT_TAB` llaman a `onPrevPlatform`/`onNextPlatform`; `BACK` a `onBack`. Foco inicial: la primera fila de actividad o el primer mosaico; sin juegos, un elemento enfocable de la columna izquierda.
- [ ] **Step 1: Pruebas que fallan:** `steamProfileShowsLevelBadgesAndShowcase`; `psnProfileShowsLevelAndTrophies`; `raProfileShowsBeaten`; `pageDownCallsNextPlatform`; `clickingActivityOpensGame`; `initialFocusOnFirstActivity`; `profileWithoutGamesKeepsFocus`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run 3 veces con `--rerun`, `:shared:ui:desktopTest` y `:androidApp:assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): pantalla de perfil por plataforma`.

### Task 9: Montar Inicio y perfiles en la app

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt` (y las DI de plataforma para `VideoCache`/`defaultCacheDir` si hace falta)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/AppNavigationTest.kt`

**Interfaces:**
- Produces: la app arranca en `Dest.Home`. Riel con `railItems(cuentas vinculadas)`. `Profile(p)` se abre desde la tarjeta, el riel o L1/R1 (`neighbourProfile`, con `switchTo` para no apilar perfiles). `onRelink(p)` abre la pantalla de vincular de `p` como hoy hace Cuentas. Si se desvincula la plataforma del perfil abierto (su `ProfileViewModel.state` pasa a `null`), se hace `switchTo(Home)`. Un `HomeViewModel` vive en `AppRoot`.
- [ ] **Step 1: Pruebas que fallan** (`AppNavigationTest`, con repositorio en memoria y un `AppRoot` testeable o un composable de navegación extraído): `startsOnHome`; `profileCardOpensProfileAndBackReturnsHome`; `pageDownMovesToNextLinkedProfile`; `unlinkWhileOnProfileReturnsHome`; `relinkAlertOpensLinkScreen`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run `desktopTest :androidApp:assembleDebug`. Prueba de humo: `:desktopApp:run` con `--no-daemon` arranca en Inicio sin excepciones; se detiene solo ese proceso.
- [ ] **Step 5: Commit** `feat(ui): la app arranca en Inicio con accesos a los perfiles`.

### Task 10: Verificación con el dueño

La ejecuta el controlador con el dueño.

- [ ] **Step 1:** Run `./gradlew "-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr" desktopTest :androidApp:assembleDebug --rerun-tasks`. Expected: PASS.
- [ ] **Step 2:** En Windows (tras `./gradlew --stop`): Inicio con su fondo de Steam **animado**, KPIs que cuadran con lo que conoce de sus cuentas, tarjetas de perfil, carrusel y perfiles de las cuatro plataformas.
- [ ] **Step 3:** En la AYN Thor, solo con el mando: Inicio, perfiles con L1/R1, abrir juegos desde el carrusel y desde la actividad, el video animado y su consumo (se pausa al salir).
- [ ] **Step 4:** Lo que el dueño pida ajustar va como commits `fix(ui): …` en esta rama.
