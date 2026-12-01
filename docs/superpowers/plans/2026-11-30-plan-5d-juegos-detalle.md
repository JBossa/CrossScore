# Plan 5d — Juegos y detalle de juego

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rehacer la Biblioteca (Juegos) y el detalle de juego con el estilo del arte conceptual del dueño, de modo que dejen de usar el panel oscuro heredado.

- **Juegos:** una cuadrícula de portadas verticales con filtros en pastillas.
- **Detalle:**
  - arriba, la panorámica y el logo con pastillas de datos;
  - debajo, pestañas Base/DLC;
  - la cuadrícula de logros con un panel lateral para el logro enfocado;
  - una hoja «Detalles» con la gráfica y las fechas.

El detalle recuerda pestaña, orden y logro enfocado al volver de otra sección (pendiente desde el Plan 4a).

**Architecture:** La lógica sigue siendo funciones puras en `dev.logros.ui.games` (`GameListLogic`, `GameDetailLogic`) con ViewModels de `StateFlow`; se les añade el arte de `GameArtRepository.observeArt()`. Las piezas visuales nuevas van en `dev.logros.ui.games.parts`. La portada vertical del Inicio (`home/parts/PortraitCard`) se generaliza a `design/CoverCard` para usarla en las dos pantallas. Una hoja inferior genérica va en `design/BottomSheet`.

**Tech Stack:** el de los planes 5a–5c.

**Spec:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md` §4.5. Para el comportamiento del detalle, que sigue vigente salvo lo visual: `docs/superpowers/specs/2026-11-25-rediseno-ui-iisu-design.md` §7.3–7.4 y `docs/superpowers/specs/2026-11-22-plan-3a-ui-design.md`. Arte conceptual: `docs/superpowers/specs/bocetos/concepto-dueno-1-panel.png` y `concepto-dueno-2-destacado.png`.

## Global Constraints

- Todo lo de Global Constraints de los planes 5a–5c sigue vigente. Lo esencial:
  - colores solo de `Logros.palette`, con las cotas de contraste;
  - D-pad: foco inicial definido, nada inalcanzable, B nunca cierra la app, foco recordado al volver;
  - los textos en español; los commits sin atribución;
  - la UI solo pide a la red imágenes;
  - las portadas en cuadrícula usan `portraitThumbUrl` (o, si no hay, `portraitUrl`, y si no, la carátula de la plataforma).
- **Se conservan las reglas de datos del 3a:**
  - sin fecha → `Fecha desconocida`;
  - sin rareza → `—`;
  - «Platino en X»;
  - los ocultos se muestran como `Logro oculto` hasta revelarlos;
  - los no ganados, atenuados.
- **Juegos:**
  - **Filtros:**
    - plataforma: `Todas`, `PS`, `Steam`, `RA`, `Xbox`, solo las vinculadas; se cambia con L1/R1 como hoy;
    - estado: `Todos`, `En progreso`, `Completados`, `Sin empezar`;
    - orden con X: `Reciente`, `% completado`, `Alfabético`.
  - **Cabecera:** `Juegos` y `<n> juegos`.
  - **Tarjetas:** como las del Inicio (portada, título, barra y `<plataforma> · <p>%`), con el rango S–F en una esquina.
- **Detalle:**
  - **Pestañas (L1/R1):** `Juego base` y los DLC.
  - **X:** orden (`Fecha`, `Rareza`, `Tipo`) y ocultar ganados, como hoy.
  - **Select, Start o F3:** abren la hoja `Detalles`; B la cierra.
  - **A sobre un oculto:** lo revela.
- **Bordes de logro ganado:**
  - PSN: platino, oro, plata o bronce;
  - RA: dorado si es hardcore, plateado si es softcore;
  - Steam y Xbox: `earnedRim`.

  El foco usa `focusGlow`, que nunca es igual a un borde de ganado. El logro más raro ganado lleva un brillo propio.
- **Textos fijos del panel lateral:**
  - `Logro oculto`, `Revelar` y `Fecha desconocida`;
  - la rareza como `<p> % · <categoría>` o `—`, con las categorías de `rarityLabel`/`rarityName`;
  - hoja `Detalles` con `Primer logro`, `Platino` y `Avance en el tiempo`.
- **Memoria del detalle:**
  - por (sección, juego) se recuerdan pestaña, orden, ocultar ganados, revelados y logro enfocado;
  - se pierde solo si la sección se reinicia con `switchTo`.

## Review Focus

- Un juego sin detalle sincronizado (solo resumen): el detalle muestra la cabecera y `Aún no hay logros sincronizados para este juego.` sin cuadrícula vacía rota. → Tarea 4 (`noDetailShowsMessage`).
- Un juego con cientos de logros (RA o Steam grandes): la cuadrícula es perezosa, el panel se actualiza al mover el foco sin tirones y el foco no se pierde al cambiar de pestaña. → Tarea 4 (`largeGameKeepsFocusAcrossTabs`).
- Filtro sin resultados (`Completados` en una plataforma sin completados): mensaje `Ningún juego coincide con este filtro.` y el foco sigue en las pastillas. → Tarea 2 (`emptyFilterKeepsFocusOnPills`).
- Volver al detalle desde otra sección: misma pestaña, mismo orden y el foco en el mismo logro. → Tarea 4 (`detailRemembersTabSortAndFocusAcrossSections`).
- Logros ocultos no ganados nunca muestran su nombre ni su descripción hasta revelarlos, tampoco en el panel lateral. → Tarea 3 (`maskedAchievementHidesNameInPanel`).

---

### Task 1: Datos de Juegos y detalle con arte

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListLogic.kt`, `GameListViewModel.kt`, `GameDetailLogic.kt`, `GameDetailViewModel.kt`; `AppRoot.kt` (pasar `GameArtRepository` a los ViewModels)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameListLogicTest.kt`, `GameDetailLogicTest.kt`, `GameViewModelsTest.kt`

**Interfaces:**
- Consumes: `GameArt`, `GameArtRepository.observeArt()`.
- Produces:
  - `GameRowUi` gana `coverArtUrl: String?` (`portraitThumbUrl ?: portraitUrl`) y `platformCaption: String` (`<plataforma> · <p>%`, o `<plataforma>` sin total).
  - `DetailHeader` gana `heroUrl: String?`, `logoUrl: String?` y `percent: Double?`.
  - `GameListViewModel(repo, artRepo: GameArtRepository?, scope)` y `GameDetailViewModel(repo, key, scope, gamepad, artRepo: GameArtRepository? = null, initial: DetailOptions = DetailOptions())`, que expone `options: StateFlow<DetailOptions>` para poder guardarlas fuera.
  - `DetailOptions` gana `focused: AchievementKey? = null`.
  - `fun linkedPlatformChips(linked: List<Platform>): List<Platform?>`: `null` (Todas) más las vinculadas, en el orden PSN, Steam, RA, Xbox.

- [ ] **Step 1: Pruebas que fallan:**
  - `GameListLogicTest.rowUsesThumbThenPortrait`: con `portraitThumbUrl` y `portraitUrl` → el miniatura; solo `portraitUrl` → ese; sin arte → `null`.
  - `GameListLogicTest.platformCaption`: Steam al 37 % → `Steam · 37%`; sin total → `Steam`.
  - `GameListLogicTest.chipsOnlyLinked`: vinculadas Steam y PSN → `[null, PSN, STEAM]`.
  - `GameDetailLogicTest.headerCarriesArt`.
  - `GameViewModelsTest.detailStartsFromInitialOptions`: `initial = DetailOptions(tab = 1, sort = RARITY)` → `ui.selectedTab == 1` y `ui.sort == RARITY`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.games.*"` → FAIL.
- [ ] **Step 3:** Implementar. Las pantallas actuales siguen compilando con los campos nuevos sin usar.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): arte y opciones recordables para Juegos y el detalle`

### Task 2: Pantalla Juegos

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/CoverCard.kt` (generaliza `home/parts/PortraitCard.kt`, que pasa a usarla)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListScreen.kt` (reescrita) y `AppRoot.kt` (Juegos fuera del panel heredado)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameListScreenTest.kt` (reescrita), `home/parts/HomePartsTest.kt` (sigue en verde)

**Interfaces:**
- Consumes: `GameRowUi` (Tarea 1); `focusGlow`, `glass`, `Pill`, `PlatformTag`, `bringIntoViewWithHalo` (5a–5c); `GamesFocus` y `onFocused` de `AppContent` (5a).
- Produces:
  - `@Composable fun CoverCard(title: String, imageUrl: String?, fallbackCoverUrl: String?, caption: String, percent: Double?, badge: (@Composable () -> Unit)?, onClick: () -> Unit, modifier: Modifier)`, con proporción 2:3 y el mismo aspecto y fallback que la portada del Inicio.
  - `GameListScreen` con:
    - **cabecera:** `Juegos` en `display` y `<n> juegos` en `textMuted`;
    - **pastillas:** plataformas a la izquierda, estado al centro y a la derecha `Orden: <criterio>`, la elegida en `ACCENT`;
    - **cuadrícula:** `LazyVerticalGrid` de `CoverCard` con `GridCells.Adaptive(150.dp)`, clave `"${platform}:${externalId}"`;
    - **insignia:** el rango S–F, en un círculo pequeño en la esquina superior derecha de la portada.
  - **Foco:** inicial en la primera tarjeta, o la recordada (`focusKey`); si no hay tarjetas, en la pastilla de plataforma elegida. El orden es pastillas → cuadrícula.
  - Se conservan `gameRowTag(key)` (ahora en las tarjetas), `EMPTY_LIBRARY_TEXT` (`Aún no hay juegos. Vincula una cuenta en Ajustes.`) y `NO_MATCH_TEXT`. Nuevos: `GAMES_COUNT_TAG` y `gamesChipTag(p: Platform?)`.

- [ ] **Step 1: Pruebas que fallan** (`GameListScreenTest`):
  - `showsHeaderCountAndGrid`: 3 juegos → `3 juegos` y 3 nodos `gameRowTag`.
  - `l1r1ChangePlatformChip` (como hoy).
  - `xCyclesSort`: X → `Orden: % completado`.
  - `emptyFilterKeepsFocusOnPills`: un filtro sin resultados → `NO_MATCH_TEXT` y el foco en una pastilla.
  - `rankBadgeShown`.
  - `focusRestoredByKey`: `focusKey` = el 3.º → enfocado.
  - Las demás pruebas actuales de la lista se adaptan sin perder lo que comprueban.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.games.GameListScreenTest" --tests "dev.logros.ui.home.parts.*"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS (`AppNavigationTest` incluido).
- [ ] **Step 5: Commit** — `feat(ui): Juegos en cuadrícula de portadas`

### Task 3: Piezas del detalle

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/BottomSheet.kt`
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/games/parts/DetailHero.kt`, `DetailTabs.kt`, `AchievementGrid.kt`, `AchievementPanel.kt`, `DetailsSheet.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/parts/DetailPartsTest.kt`

**Interfaces:**
- Consumes: `DetailUi`, `DetailHeader`, `DetailTab`, `AchievementRowUi`, `ChartPoint` (Tarea 1 y existentes); `ProgressChart` (`games/ProgressChart.kt`); `Logros.palette` (`platinum`, `gold`, `silver`, `bronze`, `earnedRim`, `accentLine`, `focusHalo`).
- Produces:
  - `@Composable fun BottomSheet(visible: Boolean, onDismiss: () -> Unit, title: String, content: @Composable ColumnScope.() -> Unit)`. Se anima desde abajo y ocupa como mucho el 70 % de la altura, con fondo `surfaceRaised`, esquinas superiores de 20 dp y un velo `background` α 0,6 detrás. Al abrirse toma el foco; B o Esc llaman a `onDismiss`, y entonces el foco vuelve a donde estaba.
  - `DetailHero(header: DetailHeader, modifier)`. Es una franja de ~32 % de la altura con la panorámica y un velo oscuro como el destacado del Inicio (siempre en paleta oscura), el logo o título y las pastillas `<p>%`, contadores por tipo (`TierCounts` con colores de paleta), rango y `completionText`.
  - `DetailTabs(tabs, selected, modifier)`: pastillas con `<título> <ganados>/<total>`.
  - `AchievementGrid(rows: List<AchievementRowUi>, rarest: AchievementKey?, cellModifier: (Int, AchievementRowUi) -> Modifier)`. Es un `LazyVerticalGrid` de insignias de 64 dp en `GridCells.Adaptive(72.dp)`.
    - Las ganadas llevan el icono a color con un borde de 3 dp según las reglas de Global Constraints.
    - Las no ganadas, en escala de grises y con α 0,45.
    - Las ocultas sin revelar, un candado sobre `track`.
    - La más rara ganada, además, un halo suave de `gold`.
  - `AchievementPanel(row: AchievementRowUi?, modifier)`: tarjeta `glass` de ~300 dp de ancho. Muestra el icono de 96 dp, el nombre en `title`, la descripción, la pastilla de tipo o puntos (más `Hardcore` si aplica), la fecha y hora, y la barra de rareza con su texto. Si está oculto: `Logro oculto` y la pista `A Revelar`.
  - `DetailsSheet(header, chart, onDismiss, visible)`, construida sobre `BottomSheet`: `Avance en el tiempo` (la gráfica con `accentLine`), `Primer logro` y `Platino` (o la fecha de completado de RA).

- [ ] **Step 1: Pruebas que fallan** (`DetailPartsTest`):
  - `heroShowsLogoOrTitleAndPills`.
  - `earnedBordersFollowTier`: muestrea el píxel del borde de una insignia de oro ganada → cerca de `palette.gold`; una de Steam ganada → cerca de `earnedRim`; una no ganada → sin borde.
  - `maskedAchievementHidesNameInPanel`: `masked = true` → el panel muestra `Logro oculto` y no el nombre real.
  - `panelShowsDateAndRarity`: `17/8/2026 · 12:38 p. m.` y `2 % · Ultra raro` (según `rarityName`).
  - `sheetOpensAndDismissesWithBack`: visible → `Avance en el tiempo` se ve; Esc → `onDismiss`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.games.parts.*"` → FAIL.
- [ ] **Step 3:** Implementar mirando el arte conceptual. Se guardan capturas en el `scratchpad` (no versionadas) en oscuro y claro y se comparan con él.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(ui): piezas del detalle de juego`

### Task 4: Pantalla de detalle

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailScreen.kt` (reescrita) y `AppRoot.kt`, con dos cambios:
  - el detalle sale del panel heredado;
  - un mapa `(Section, GameKey) → DetailOptions` guarda y restaura las opciones, y se limpia en el `switchTo` de su sección.
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameDetailScreenTest.kt` (reescrita), `shell/AppNavigationTest.kt`

**Interfaces:**
- Consumes: Tareas 1 y 3.
- **Disposición:** `DetailHero` arriba y `DetailTabs` debajo; en el resto, `AchievementGrid` a la izquierda y `AchievementPanel` fijo a la derecha. En pantallas estrechas (< 760 dp de contenido) el panel pasa a una franja inferior de altura fija.
- **Foco:**
  - inicial en el logro recordado o en el primero;
  - mover el foco actualiza el panel y guarda `focused`;
  - L1/R1 cambian de pestaña y el foco va al primer logro de la nueva;
  - X cambia orden u ocultar ganados como hoy;
  - A sobre un oculto lo revela;
  - Select, Start o F3 abren `Detalles`; B la cierra, y fuera de la hoja vuelve atrás.
- **Pistas:** `Base / DLC` (L1/R1), `Ordenar` (X), `Detalles` (Select), `Revelar` (A, solo si el enfocado está oculto) y `Atrás` (B).
- Se conserva `achievementRowTag(key)`, ahora en la celda. Nuevos: `DETAIL_PANEL_TAG` y `DETAIL_SHEET_TAG`.

- [ ] **Step 1: Pruebas que fallan** (`GameDetailScreenTest`):
  - `initialFocusFirstAchievementAndPanelFollows`: enfocar el 2.º → el panel muestra su nombre.
  - `l1r1SwitchTabsAndFocusFirst`.
  - `xCyclesSortAndHideEarned` (como hoy).
  - `aRevealsMasked`.
  - `detailsSheetOpensWithSelectAndClosesWithB`: B con la hoja abierta la cierra sin salir del detalle.
  - `noDetailShowsMessage`.
  - `largeGameKeepsFocusAcrossTabs`: 300 logros, el foco en el 250.º, R1 y L1 → foco en el primero de la pestaña base, enfocado y visible.
  - En `AppNavigationTest`, `detailRemembersTabSortAndFocusAcrossSections`: en Juegos se abre un juego, R1 (DLC), X, se enfoca el 3.º, Ctrl+AvPág → Perfiles, Ctrl+RePág → Juegos → misma pestaña, mismo orden y el 3.º enfocado.
  - Las pruebas actuales del detalle se adaptan sin perder lo que comprueban.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.games.*" --tests "dev.logros.ui.shell.AppNavigationTest"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `:shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): detalle de juego con cuadrícula de logros y panel`

### Task 5: Verificación

- [x] **Step 1:** Todas las suites y `:androidApp:assembleDebug` → PASS.
- [ ] **Step 2:** Capturas desechables (prueba no versionada con datos sembrados) de Juegos y del detalle a 1280×720 y 960×540 en oscuro y claro, y a 640×360 en oscuro, más la hoja `Detalles` abierta. Se comparan con el arte conceptual.
- [ ] **Step 3:** Si el equipo del dueño está desbloqueado, `:desktopApp:run` con sus datos reales y capturas del Inicio, Juegos y un detalle.

---

## Resultado

- Implementado en los commits `322785e`..`5ddebaf`.
- Verificación en verde (2026-12-01): `:shared:ui:desktopTest`, `:shared:data:desktopTest`, `:shared:core:desktopTest`, `:shared:connectors:steamgriddb:desktopTest` y `:androidApp:assembleDebug`.
- Pendiente de validación manual con datos reales del dueño (`:desktopApp:run` y AYN Thor).
