# Plan 5c — Inicio nuevo (destacado + panel)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rehacer el Inicio según el arte conceptual del dueño (opción C): juego **destacado** arriba con su panorámica y logo de SteamGridDB, y debajo el panel: tarjeta de progreso con la gráfica de actividad, **Jugado recientemente** con portadas verticales, **Actividad reciente**, **Resumen por plataforma** y **Próximo objetivo**. El Inicio deja de usar el panel oscuro heredado.

**Architecture:** La lógica sigue siendo funciones puras en `dev.logros.ui.home` probadas sin UI, un `HomeViewModel` con `StateFlow` y un `HomeScreen` que pinta ese estado. Se añaden dos consultas de solo lectura al repositorio (últimos desbloqueos y desbloqueos por semana); el arte sale de `GameArtRepository.observeArt()` (Plan 5b). Los componentes visuales nuevos van en `dev.logros.ui.home.parts`.

**Tech Stack:** el de los planes 5a/5b (Compose Multiplatform, Coil 3, Compose Media Player para el fondo de Steam).

**Spec:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md` §4.4 (Inicio) y §8 (fallo nativo del video). Definiciones de KPIs del Plan 3b (`docs/superpowers/specs/2026-11-24-plan-3b-inicio-perfiles-design.md`). Arte conceptual: `docs/superpowers/specs/bocetos/concepto-dueno-1-panel.png` (panel) y `concepto-dueno-2-destacado.png` (destacado). El implementador de cada tarea visual los mira.

## Global Constraints

- Todo lo de Global Constraints de los planes 5a y 5b sigue vigente. Lo esencial:
  - colores solo de `Logros.palette`; contraste según las cotas del 5a;
  - todo manejable con el D-pad: foco inicial definido, nada inalcanzable, B nunca cierra la app;
  - commits sin atribución;
  - la UI solo pide a la red imágenes y el video de fondo de Steam.
- **Destacado:** los 5 juegos con actividad más reciente, de cualquier plataforma; L1/R1 pasan de uno a otro y no dan la vuelta.
  - **Fondo, en este orden:** panorámica de SteamGridDB; si no hay, el fondo de perfil de Steam (video si hay mp4, si no la imagen); si no hay, un degradado del acento.
  - **Logo:** el de SteamGridDB; si no hay, el título en `display`.
- **Textos fijos:**
  - **Saludo y estado:** `Hola, <usuario>`, `<N> plataformas · sincronizado hace <t>` (como el estado actual del Inicio).
  - **Destacado:** pastilla `Sigue jugando` y botón `Ver logros`. El avance es `<p> % · <ganados>/<total>`; si no hay total, solo `<ganados> logros`.
  - **Tarjeta de progreso:** `Completado medio`, `Platinos / 100%`, `Completados`, `Logros totales` y `Actividad (12 semanas)`.
  - **Secciones:** `Jugado recientemente`, `Actividad reciente`, `Resumen por plataforma` y `Próximo objetivo`.
  - **Próximo objetivo:** `Te faltan <n> logros para completar <juego>` (con 1: `Te falta 1 logro para completar <juego>`). Sin candidato: `Sin objetivos pendientes`.
  - **Actividad reciente:** `hace <t>` con `syncAgo`. Los puntos son `+<n> G` (Xbox), `+<n> pts` (RA) o el tipo de trofeo (`Platino`, `Oro`, `Plata`, `Bronce`) en PSN; Steam no muestra nada.
- **Actividad reciente:** los 8 últimos desbloqueos con fecha conocida, de todas las plataformas. **Gráfica:** desbloqueos con fecha conocida por semana, en las 12 últimas semanas que terminan hoy en la zona horaria local; la semana empieza el lunes.
- **Próximo objetivo:** de los juegos con `0 < base.earned < base.total`, el que tenga menos logros por ganar. Empate → el de actividad más reciente.
- **Resumen por plataforma:** una tarjeta por cuenta vinculada, en el orden PSN, Steam, RA, Xbox. Muestra la insignia, el usuario, la línea que hoy tiene su tarjeta de perfil (`profileLine`) y una barra del color de la plataforma con su completado medio.

## Review Focus

- Sin cuentas: el Inicio muestra una sola tarjeta grande `Vincula una cuenta para empezar` con el botón `Agregar perfil` (lleva a Ajustes → Cuentas), sin secciones vacías. → Tarea 4 (`noAccountsShowsOnlyLinkCard`).
- Juegos sin arte y sin fondo de Steam: el destacado usa el degradado, el título se lee y nada queda en blanco. → Tarea 3 (`heroWithoutArtShowsTitleOnGradient`).
- Desbloqueos sin fecha (`UNKNOWN_UNLOCK_TIME`): no aparecen en la actividad reciente ni cuentan en la gráfica. → Tarea 1 (`unknownTimesAreExcluded`).
- Volver al Inicio desde un juego deja el foco donde estaba, también en el destacado después de pulsar L1/R1. → Tarea 4 (`backFromGameRestoresFocusAndFeatured`).
- Cerrar la app de escritorio con el video de fondo reproduciéndose no falla. → Tarea 5 (prueba manual y liberación del reproductor).

---

### Task 1: Consultas de actividad

**Files:**
- Modify: `shared/data/src/commonMain/sqldelight/dev/logros/data/db/Logros.sq` (solo consultas nuevas, sin cambiar el esquema)
- Modify: `shared/data/src/commonMain/kotlin/dev/logros/data/repo/AchievementRepository.kt`, `SqlAchievementRepository.kt`
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/repo/ActivityQueriesTest.kt`

**Interfaces:**
- Produces:
  - `data class RecentUnlock(val game: GameKey, val gameTitle: String, val name: String, val iconUrl: String?, val tier: Tier?, val points: Int?, val at: Instant)`.
  - `fun observeRecentUnlocks(limit: Int): Flow<List<RecentUnlock>>`: los desbloqueos más recientes con `unlocked_at` distinto de `UNKNOWN_UNLOCK_TIME`, unidos a su logro y su juego, ordenados por fecha descendente.
  - `fun observeUnlockTimes(since: Instant): Flow<List<Instant>>`: las fechas de desbloqueo con fecha conocida posteriores a `since`. El agrupado por semanas se hace en la UI, con la zona horaria.

- [ ] **Step 1: Pruebas que fallan:**
  - `recentUnlocksAreNewestFirstAcrossPlatforms`: dos plataformas y tres desbloqueos → orden descendente, con el título del juego y el nombre del logro.
  - `unknownTimesAreExcluded`: un desbloqueo con `UNKNOWN_UNLOCK_TIME` no sale en ninguna de las dos consultas.
  - `unlockTimesSinceFilters`: solo las fechas posteriores a `since`.
- [ ] **Step 2:** `./gradlew … :shared:data:desktopTest --tests "dev.logros.data.repo.ActivityQueriesTest"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:shared:data:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(data): últimos desbloqueos y fechas de actividad`

### Task 2: Lógica del Inicio nuevo

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt`, `HomeViewModel.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeLogicTest.kt` (ampliado), `HomeViewModelsTest.kt`

**Interfaces:**
- Consumes: `RecentUnlock`, `observeRecentUnlocks`, `observeUnlockTimes` (Tarea 1); `GameArt`, `GameArtRepository.observeArt()` (Plan 5b).
- Produces (en `HomeUi`, que se amplía conservando lo que ya tiene):
  - `featured: List<FeaturedUi>` con `FeaturedUi(key, title, platform, heroUrl, logoUrl, percent: Double?, progressText: String)`;
  - `weeklyActivity: List<Int>` (12 valores, el último es la semana actual);
  - `recent` (`RecentTileUi`) gana `portraitUrl: String?`;
  - `activity: List<ActivityRowUi>` con `ActivityRowUi(key, name, iconUrl, gameAndPlatform, pointsText: String?, agoText)`;
  - `platforms: List<PlatformSummaryUi>` con `PlatformSummaryUi(platform, username, avatarUrl, line, completion: Float)`;
  - `nextGoal: NextGoalUi?` con `NextGoalUi(key, title, portraitUrl, text, fraction: Float)`;
  - `greeting: String?` (`Hola, <usuario>`; `null` sin cuentas).
- Funciones puras nuevas:
  - `fun weeklyCounts(times: List<Instant>, now: Instant, zone: TimeZone, weeks: Int = 12): List<Int>`;
  - `fun nextGoal(games: List<GameListEntry>, art: Map<GameKey, GameArt>): NextGoalUi?`;
  - `fun pointsText(platform: Platform, tier: Tier?, points: Int?): String?`.
- `HomeViewModel(repo, artRepo: GameArtRepository?, scope, clock, tick, zone: TimeZone = TimeZone.currentSystemDefault())` combina todo. Sin `artRepo`, el arte queda vacío.

- [ ] **Step 1: Pruebas que fallan** (en `HomeLogicTest`):
  - `weeklyCountsGroupsByMondayWeeks`: desbloqueos el domingo y el lunes siguiente caen en semanas distintas, y la lista tiene 12 valores con el último igual a la semana actual.
  - `featuredTakesFiveMostRecentWithArt`: con 7 juegos y arte en 2 → 5 elementos en orden de actividad, con `heroUrl` donde hay arte.
  - `nextGoalPicksFewestRemaining`: los juegos 18/20 y 9/10 → el de 9/10 (falta 1), con `Te falta 1 logro para completar <juego>`.
  - `nextGoalNoneWhenAllCompleteOrUnstarted` → `null`.
  - `pointsTextPerPlatform`: Xbox 50 → `+50 G`; RA 10 → `+10 pts`; PSN GOLD → `Oro`; Steam → `null`.
  - `platformSummaryOrderAndCompletion`: el orden es PSN, Steam, RA, Xbox, y `completion` es el completado medio de los juegos de esa plataforma.
  - En `HomeViewModelsTest`, `stateIncludesArtAndActivity` con un `GameArtRepository` falso.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.home.*"` → FAIL.
- [ ] **Step 3:** Implementar. Construir el `HomeViewModel` en `AppContent` pasando `GameArtRepository` desde Koin (`AppRoot`); las pruebas pasan `null`.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS (el `HomeScreen` actual sigue funcionando con los campos nuevos sin usar).
- [ ] **Step 5: Commit** — `feat(ui): datos del Inicio nuevo (destacado, actividad, objetivo y resumen)`

### Task 3: Piezas visuales del Inicio

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/parts/FeaturedHero.kt`, `ProgressCard.kt`, `ActivityChart.kt`, `PortraitCard.kt`, `ActivityList.kt`, `PlatformSummary.kt`, `NextGoalCard.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/parts/HomePartsTest.kt`

**Interfaces:**
- Consumes: `FeaturedUi`, `RecentTileUi`, `ActivityRowUi`, `PlatformSummaryUi`, `NextGoalUi`, `HomeKpis` (Tarea 2); `glass`, `focusGlow`, `Pill`, `PlatformTag`, `LogrosIcons`, `Logros.palette/type` (5a); `AnimatedBackground` (`media/`).
- Produces (todos son composables sin estado de navegación; reciben `modifier` y callbacks):
  - **`FeaturedHero(item: FeaturedUi, greeting: String?, status: String, fallbackVideoUrl: String?, fallbackImageUrl: String?, cache: VideoCache?, onOpen: () -> Unit, openModifier: Modifier)`.** Ocupa todo el ancho y ~44 % de la altura disponible.
    - **Fondo:** la panorámica con `ContentScale.Crop`, con un velo degradado de `background` a transparente (de izquierda a derecha y de abajo arriba) para que el texto se lea. Si no hay panorámica, `AnimatedBackground` con el fondo de Steam; si tampoco hay, un degradado de `accentFill` a `background`.
    - **Encima:** saludo, estado, la pastilla `Sigue jugando`, el logo (`AsyncImage`, como máximo 320×110 dp, `ContentScale.Fit`) o el título en `display`, el avance y el botón `Ver logros` (`accentFill`, icono de play). El botón lleva `openModifier` para el foco.
  - **`ProgressCard(kpis: HomeKpis, weekly: List<Int>)`.** Una tarjeta `glass` con el anillo (`ProgressRing` con `accentLine`) y `Completado medio`, los otros tres números con icono, y a la derecha `ActivityChart(weekly)`: 12 barras de `accentLine` con altura proporcional, la actual al 100 % de opacidad y las demás al 60 %.
  - **`PortraitCard(tile: RecentTileUi, modifier)`.** Proporción 2:3. Muestra la portada de SteamGridDB, o la carátula de la plataforma recortada si no hay. Debajo, el título en una línea, la barra de `accentLine` y `<plataforma> · <p> %`. El foco usa `focusGlow`.
  - **`ActivityList(rows: List<ActivityRowUi>, rowModifier: (Int) -> Modifier)`.** Una línea vertical de puntos con el icono del logro (40 dp, redondeado), el nombre, `juego · plataforma`, los puntos a la derecha y `hace X` debajo.
  - **`PlatformSummary(items, itemModifier)`.** Una fila de tarjetas `glass` con `PlatformTag`, usuario, línea y una barra del color de la plataforma.
  - **`NextGoalCard(goal: NextGoalUi?, modifier)`.** Una tarjeta `glass` con un icono de trofeo, el texto y la barra; sin objetivo, `Sin objetivos pendientes`.

- [ ] **Step 1: Pruebas que fallan** (`HomePartsTest`, con `LogrosTheme`):
  - `heroShowsLogoOrTitleAndProgress`: sin `logoUrl` → se ve el título; se ven `Sigue jugando`, el avance y `Ver logros`.
  - `heroWithoutArtShowsTitleOnGradient`: sin panorámica ni fondo de Steam → el título `assertIsDisplayed()` y el contraste del título sobre el centro del degradado ≥ 4,5 (capturando píxeles).
  - `progressCardShowsKpis`: se ven los 4 rótulos y los 4 valores.
  - `chartHasTwelveBars`: 12 nodos con `testTag("activity-bar-<i>")`, y la descripción de la gráfica es `Actividad (12 semanas)`.
  - `activityRowShowsPoints`: `+50 G` y `hace 10 min`.
  - `nextGoalEmptyText`: `NextGoalCard(null)` → `Sin objetivos pendientes`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.home.parts.*"` → FAIL.
- [ ] **Step 3:** Implementar siguiendo el arte conceptual.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(ui): piezas del Inicio nuevo`

### Task 4: Pantalla del Inicio

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeScreen.kt` (reescrita) y `AppRoot.kt` (el Inicio deja de ir en el panel heredado; `onOpenGame` y demás como hoy; `onAddProfile` lleva a Ajustes → Cuentas)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeScreenTest.kt` (reescrita), `shell/AppNavigationTest.kt` (adaptada)

**Interfaces:**
- Consumes: Tareas 2–3; `FocusMemory`/`rememberFocusRestorer` (`components/FocusRestorer.kt`); `onPadAction` (`input/Pad.kt`).
- **Orden vertical:** avisos → destacado → `ProgressCard` → `Jugado recientemente` (fila perezosa horizontal) → dos columnas con `Actividad reciente` (izquierda) y `Resumen por plataforma` + `Próximo objetivo` (derecha). Todo va en una columna desplazable que trae a la vista el elemento enfocado.
- **Foco:**
  - inicial en `Ver logros`, o en lo recordado en `FocusMemory`;
  - orden del D-pad: avisos, `Ver logros`, portadas, filas de actividad, tarjetas de plataforma y próximo objetivo;
  - la tarjeta de progreso no es enfocable.
- **Botones del mando:**
  - **L1/R1:** cambian el destacado. El índice vive en el `HomeViewModel` o en `AppContent`, para que se conserve al volver de un juego.
  - **A:**
    - en `Ver logros`, una portada, una fila de actividad o el próximo objetivo → abre el juego;
    - en una tarjeta de plataforma → abre el perfil.
- **Pistas:** `HOME_HINTS` con `Abrir`, `Destacado` (L1/R1) y `Sincronizar`.
- Se conservan las etiquetas que usan otras pruebas (`homeProfileTag(p)` en las tarjetas de plataforma, `homeRecentTag(key)` en las portadas y `homeAlertTag(p)`). Nuevas: `HOME_FEATURED_OPEN_TAG`, `homeActivityTag(i)`, `HOME_NEXT_GOAL_TAG`.

- [ ] **Step 1: Pruebas que fallan** (`HomeScreenTest`):
  - `initialFocusIsFeaturedOpen`.
  - `l1r1CycleFeaturedWithoutWrapping`: con 3 juegos, R1, R1 y R1 → en el tercero; L1 → en el segundo.
  - `openFeaturedOpensGame`: A en `Ver logros` → `onOpenGame(<clave del destacado>)`.
  - `platformCardOpensProfile`, `activityRowOpensGame`, `nextGoalOpensGame`.
  - `noAccountsShowsOnlyLinkCard`: sin cuentas → `Vincula una cuenta para empezar` y `Agregar perfil`, ninguna sección más, y A en el botón → `onAddProfile()`.
  - `alertsComeFirstAndRelink`: con un aviso, el foco inicial está en `Volver a vincular` y A → `onRelink(p)`.
  - En `AppNavigationTest`, `backFromGameRestoresFocusAndFeatured`: R1 (el destacado pasa al 2.º), A, B → sigue el 2.º y el foco está en `Ver logros`. Las demás pruebas de navegación que usaban el Inicio viejo se adaptan sin perder lo que comprobaban.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.home.*" --tests "dev.logros.ui.shell.AppNavigationTest"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): Inicio nuevo con destacado y panel`

### Task 5: Video de fondo seguro al cerrar (escritorio)

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/media/AnimatedBackground.kt`, `desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/media/AnimatedBackgroundTest.kt` (si aplica)

**Interfaces:**
- **Problema:** el 2026-11-25 la app de escritorio cayó con `EXCEPTION_ACCESS_VIOLATION` en `NativeVideoPlayer.dll` (`desktopApp/hs_err_pid32388.log`, no versionado). La hipótesis es que el reproductor nativo se libera después de cerrar la ventana o desde otro hilo.
- **Cambio:**
  - al cerrar la ventana (`onCloseRequest` en `Main.kt`), primero se para y libera el reproductor (por ejemplo, con un estado global «cerrando» que hace que `AnimatedBackground` deje de componer el video), y luego se sale de la aplicación;
  - `AnimatedBackground` libera el reproductor en `onDispose` siempre en el hilo de UI.

- [ ] **Step 1:** Leer el `hs_err` (pila nativa y hilo) y la versión de Compose Media Player; anotar en el informe la causa más probable.
- [ ] **Step 2:** Implementar la liberación ordenada. Si la librería expone `release()` o `dispose()`, usarlo.
- [ ] **Step 3:** Comprobación manual: `./gradlew … :desktopApp:run` con una cuenta de Steam vinculada (el video del destacado o del perfil se reproduce), cerrar la ventana 5 veces seguidas y verificar que no aparece ningún `hs_err_pid*.log` nuevo en `desktopApp/`. Anotar el resultado.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `fix(desktop): el video de fondo se libera antes de cerrar la ventana`

### Task 6: Verificación

- [ ] **Step 1:** Todas las suites y `:androidApp:assembleDebug` → PASS.
- [ ] **Step 2:** Capturas con una prueba desechable (no versionada) de `AppContent` con datos sembrados (4 cuentas, juegos con y sin arte, desbloqueos de las últimas semanas): 1280×720 y 960×540 en oscuro y claro, y 640×360 en oscuro. Se guardan en el `scratchpad` y se comparan con el arte conceptual.
- [ ] **Step 3:** `:desktopApp:run` con los datos reales del dueño y una captura del Inicio.

---

## Resultado de la ejecución (2026-11-30)

- Tareas 1–5 hechas y revisadas. El Inicio nuevo (destacado + panel) sustituye al antiguo y ya no usa el panel heredado.
- El fallo nativo del video en escritorio se reprodujo y se corrigió: la librería, al liberar desde el hilo de AWT, no espera al lector de fotogramas. Ahora se libera en un hilo propio, y al cerrar la ventana se oculta, se apagan los videos y luego se sale.
- La revisión del plan completo lo dio por listo. Además se aplicó una tanda de pulido:
  - el destacado sigue al juego y no a la posición;
  - el video se pausa fuera de vista;
  - foco en «Ver logros» tras la primera sincronización;
  - un solo reloj por minuto;
  - pista «Destacado» solo con más de un juego;
  - panorámicas de 1920×620 y logos oficiales o blancos.
- Suites: ui 346, data 100, core 26, steamgriddb 25; Android y escritorio compilan.
- **Pendiente:** captura con los datos reales del dueño (el equipo estaba bloqueado) y comprobar en la Thor el ancho real en dp (umbral de 820 dp de la tarjeta de progreso).

### Decisiones tomadas durante la ejecución
1. Los fallos puntuales de SteamGridDB se reintentan al día siguiente (no a los 30 días).
2. Tras guardar una clave nueva se espera a que acaben tanto la sincronización del motor como la de `SyncController`.
3. Porcentajes como «37%» en toda la app.
4. «Próximo objetivo» excluye juegos ya terminados (incluidos los RA completados o masterizados).
5. Cada fila de actividad tiene un id único.
6. **Tarjeta de progreso, tarjetas de plataforma y foco:**
   - la tarjeta de progreso recibe el foco solo cuando no cabe junto al destacado;
   - las tarjetas de plataforma pasan a 2×2 si quedarían por debajo de ~120 dp;
   - en el Inicio se quitó el velo de foco de Material.
7. Tanda de pulido opcional tras la revisión final (lista arriba).
8. El destacado se ve siempre oscuro, también en modo claro (logos de SteamGridDB blancos); cambiarlo es una línea.

### Para los planes siguientes
- Un fotograma con el destacado vecino al reordenarse la lista: exponer la clave del destacado en `HomeUi`.
- KDoc fuera de sitio en `FeaturedHero.kt` (`HOME_HERO_VIDEO_TAG` entre la KDoc y `FEATURED_HEIGHT_FRACTION`).
- La prueba del video pausado comprueba el indicador, no que el reproductor salga de composición (usar `BackgroundVideo.liveCount`).
- `PadButton` (Material) aún pinta su velo gris en Ajustes y en las pantallas de vincular.
- Sin índice en `unlock(unlocked_at)` (bien con ~6000 filas).
