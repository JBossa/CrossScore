# Plan 5a — Tema por acento y modo, barra lateral y Ajustes

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cambiar la app al lenguaje del arte conceptual del dueño: paletas oscura y clara construidas a partir de un **acento elegible** y un **modo** (Sistema/Claro/Oscuro) guardados en el equipo, una **barra lateral** (riel de iconos en pantallas estrechas) que sustituye a la barra superior y al dock, y una pantalla de **Ajustes** que absorbe a Cuentas.

**Architecture:** Los tokens siguen en `dev.logros.ui.theme` (`Logros.palette`), pero la paleta pasa a ser una función de (oscuro, acento). Las preferencias se guardan en una tabla clave-valor nueva de SQLDelight detrás de `SettingsStore`. El armazón (`dev.logros.ui.shell`) pasa a ser barra lateral + contenido. La sección `ACCOUNTS` pasa a llamarse `SETTINGS` y su raíz `Dest.Settings`. Las pantallas Inicio, Juegos, Detalle y Perfil **no** se rediseñan aquí (planes 5c–5e); siguen en el panel oscuro heredado.

**Tech Stack:** el del Plan 4a, más `org.jetbrains.compose.material:material-icons-extended` (iconos de línea) y la fuente Inter Bold.

**Spec:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md` (secciones 2, 3, 4.1, 4.2 y 4.3). Arte conceptual: `docs/superpowers/specs/bocetos/concepto-dueno-1-panel.png` y `concepto-dueno-2-destacado.png` — el implementador de cada tarea visual los mira.

## Global Constraints

- Todo lo de Global Constraints de los planes anteriores sigue vigente: paquete `dev.logros`; Gradle con `"-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr"`; UTF-8 y textos en español; **los commits no llevan `Co-Authored-By` ni ninguna otra atribución, y nunca se borran ramas**; todo manejable con el mando (foco inicial definido, foco visible, nada inalcanzable, el foco nunca se pierde, B nunca cierra la app); nunca letras ni números como atajos en Windows; claves de listas perezosas como `String`.
- **Colores:** el código nuevo o tocado toma los colores solo de `Logros.palette`. `LogrosColors` queda solo para las pantallas heredadas (Inicio, Juegos, Detalle, Perfil, vincular).
- **Acentos** (relleno / brillante): Morado `#7C3AED`/`#A78BFA` (por defecto), Azul `#2563EB`/`#60A5FA`, Cian `#0E7490`/`#22D3EE`, Verde `#15803D`/`#4ADE80`, Ámbar `#B45309`/`#FBBF24`, Rosa `#BE185D`/`#F472B6`. Nombres visibles: `Morado`, `Azul`, `Cian`, `Verde`, `Ámbar`, `Rosa`.
- **Modos:** `Sistema` (por defecto), `Claro`, `Oscuro`.
- **Contraste** (para cada modo × acento): texto/fondo ≥ 7; texto atenuado/fondo ≥ 4,5 y sobre la superficie ≥ 4,5; `onAccent`/relleno ≥ 4,5; trazo del acento/fondo ≥ 3; texto sobre `accentSoft` ≥ 4,5.
- **Secciones y orden:** Inicio, Juegos, Perfiles, Ajustes. L2/R2 no dan la vuelta y saltan Perfiles sin cuentas.
- **Textos fijos:** barra lateral `Logros`, `Inicio`, `Juegos`, `Perfiles`, `Agregar perfil`, `Ajustes`; Ajustes `Apariencia`, `Modo`, `Acento`, `Cuentas`, `SteamGridDB (opcional)`, `Arte: SteamGridDB`, `Guardar`, `Quitar`, `Sincronización`, `Sincronizar ahora`; estado `Sincronizado hace <syncAgo>` / `Sin sincronizar`.
- **Sin red nueva.** Un solo cambio de esquema: la tabla de ajustes (migración `2.sqm`).

## Review Focus

- Un valor guardado desconocido o corrupto para el modo o el acento (`"MAGENTA"`, vacío) → se usan los valores por defecto, sin fallo. → Tarea 2 (`unknownStoredValuesFallBackToDefaults`).
- Cambiar el acento o el modo en Ajustes no reinicia la navegación ni pierde el foco (el tema se recompone por encima de `AppContent`). → Tarea 6 (`changingAccentKeepsScreenAndFocus`).
- Sin cuentas vinculadas: la barra muestra solo «Agregar perfil» bajo Perfiles y L2/R2 saltan Perfiles. → Tarea 4 (`noProfilesShowsOnlyAddProfile`) y Tarea 6 (`sectionKeysSkipProfilesWithoutAccounts`).
- Usuario larguísimo en una fila de perfil: se corta con «…» y la insignia sigue visible. → Tarea 4 (`longUsernameKeepsBadgeVisible`).
- En el riel (pantalla estrecha, la Thor) todo es alcanzable con el D-pad y tiene descripción. → Tarea 4 (`railItemsHaveDescriptionsAndAreFocusable`).

---

### Task 1: Paletas por acento y modo, e Inter Bold

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Palette.kt`, `Type.kt`, `LogrosTheme.kt`
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Accent.kt`
- Modify: `shared/ui/src/commonMain/composeResources/font/` (añadir `inter_bold.ttf` de la release v4.1 de rsms/inter, `extras/ttf/Inter-Bold.ttf`; quitar `cal_sans_regular.ttf`), `shared/ui/licenses/FONTS.md` (quitar Cal Sans)
- Modify: todos los usos de campos renombrados en `design/*`, `shell/*` y sus pruebas
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/theme/ThemeTest.kt` (reescrito)

**Interfaces:**
- Produces:
  - `enum class ThemeMode { SYSTEM, LIGHT, DARK }` y `fun themeModeLabel(m: ThemeMode): String` (`Sistema`, `Claro`, `Oscuro`).
  - `enum class AccentColor(val label: String, val fill: Color, val bright: Color)` con `MORADO, AZUL, CIAN, VERDE, AMBAR, ROSA` y los valores de Global Constraints.
  - `LogrosPalette(isDark, accent: AccentColor, background, backgroundGlow, surface, surfaceRaised, border, shadow, text, textMuted, accentFill, accentLine, onAccent, accentSoft, focusHalo, track, danger, success, earnedRim, platinum, gold, silver, bronze, psn, steam, ra, xbox)`. Desaparecen `dots`, `glass`, `glassBorder`, `accentStart`, `accentEnd` (equivalencias: `glass`→`surface`, `glassBorder`→`border`, `accentStart`/`accentEnd`→`accentLine`/`accentFill`).
  - `fun paletteFor(dark: Boolean, accent: AccentColor): LogrosPalette`.
    - **Neutros oscuros:** fondo `#0D0B14`, superficie `#171425` α 0,88, superficie elevada `#1F1B31`, texto `#EEECF6`, atenuado `#A39EB8`, pista `#2A2640`, peligro `#FF6369`, éxito `#34D399`.
    - **Neutros claros:** fondo `#F5F4FA`, superficie blanco α 0,92, superficie elevada `#FFFFFF`, texto `#1C1930`, atenuado `#5B5670`, pista `#E4E1EE`, peligro `#D92D20`, éxito `#12B76A`.
    - **Tonos del acento:**
      - `accentLine` = `bright` en oscuro y `fill` en claro;
      - `accentFill` = `fill`;
      - `onAccent` = el de mayor contraste entre blanco y `#101116`;
      - `accentSoft` = `fill` con α 0,22 (oscuro) o 0,12 (claro);
      - `border` = `accentLine` con α 0,22 (oscuro) o 0,18 (claro);
      - `backgroundGlow` = `fill` con α 0,18;
      - `focusHalo` = `accentLine` con α 0,40.
    - **Fijos:** medallas, plataformas y `earnedRim` como hoy.
  - `onFrameOf(p)` se conserva (blanco o `#101116`, el de mayor contraste).
  - `LogrosTheme(mode: ThemeMode = ThemeMode.SYSTEM, accent: AccentColor = AccentColor.MORADO, content)` y `LogrosTheme(dark: Boolean, accent: AccentColor = AccentColor.MORADO, content)` (sin valor por defecto en `dark`, para que `LogrosTheme { }` no sea ambiguo).
  - `LogrosType`: `display` Inter Bold 28 sp, `title` Inter SemiBold 18 sp, `number` Inter Bold 26 sp, `body` Inter 14/20 sp, `label` Inter SemiBold 12 sp.

- [ ] **Step 1: Pruebas que fallan** — `ThemeTest`:
  - `paletteFollowsModeAndAccent`: `LogrosTheme(mode = DARK, accent = VERDE)` → `Logros.palette.isDark` y `accent == VERDE`; `LogrosTheme(mode = LIGHT)` → `!isDark` y `accent == MORADO`.
  - `everyAccentIsReadableInBothModes`: para cada `dark` × `AccentColor` se cumplen todas las cotas de Contraste de Global Constraints (componer las superficies translúcidas sobre el fondo antes de medir).
  - `typeUsesInterBold`: `display.fontWeight == FontWeight.Bold` y la familia de `display` es la de `body`.
- [ ] **Step 2:** `./gradlew "-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr" :shared:ui:desktopTest --tests "dev.logros.ui.theme.ThemeTest"` → FAIL (no compila).
- [ ] **Step 3:** Implementar y actualizar todos los usos de los campos que desaparecen. `LogrosBackground` pinta `background` y dos resplandores radiales suaves de `backgroundGlow` (arriba a la izquierda y arriba a la derecha), sin trama de puntos.
- [ ] **Step 4:** `./gradlew … :shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): paletas por acento y modo, e Inter en toda la app`

### Task 2: Ajustes guardados en el equipo

**Files:**
- Create: `shared/data/src/commonMain/sqldelight/dev/logros/data/db/2.sqm` (tabla `app_setting(key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)`), consultas en `Logros.sq` (`selectSetting`, `upsertSetting`, `deleteSetting`), esquema `databases/3.db` regenerado con `:shared:data:generateCommonMainLogrosDatabaseSchema` (en una invocación aparte de la verificación).
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/settings/SettingsStore.kt`
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/Appearance.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/di/SharedModule.kt`
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/settings/SqlSettingsStoreTest.kt`, `shared/ui/src/desktopTest/kotlin/dev/logros/ui/settings/AppearanceTest.kt`

**Interfaces:**
- Consumes: `ThemeMode`, `AccentColor` (Tarea 1).
- Produces:
  - `interface SettingsStore { fun observe(key: String): Flow<String?>; suspend fun put(key: String, value: String?) }` (`null` borra). `class SqlSettingsStore(db: LogrosDatabase, dispatcher: CoroutineDispatcher)`; `class InMemorySettingsStore : SettingsStore` para pruebas.
  - `data class Appearance(val mode: ThemeMode = ThemeMode.SYSTEM, val accent: AccentColor = AccentColor.MORADO)`.
  - `class AppearanceRepository(store: SettingsStore)` con `val appearance: Flow<Appearance>`, `suspend fun setMode(m: ThemeMode)`, `suspend fun setAccent(a: AccentColor)`. Claves `appearance.mode` y `appearance.accent`; valor = `name` del enum.
  - Koin: `single<SettingsStore> { SqlSettingsStore(…mismo LogrosDatabase que el repositorio…) }`. La base debe ser **una sola instancia** compartida con `SqlAchievementRepository`: extraer `single { LogrosDatabase(get<DriverFactory>().createDriver()) }`.

- [ ] **Step 1: Pruebas que fallan:**
  - `SqlSettingsStoreTest.putObserveAndDelete`: `put("a","1")` → `observe("a")` emite `"1"`; `put("a", null)` → emite `null`.
  - `SqlSettingsStoreTest.migrationFromVersion2KeepsData`: base creada con el esquema 2, migrada → `app_setting` existe y las cuentas siguen ahí (sigue el patrón de la prueba de migración existente si la hay; si no, `LogrosDatabase.Schema.migrate(driver, 2, 3)` sobre un driver en memoria creado con el esquema 2).
  - `AppearanceTest.defaultsWhenEmpty`: `Appearance()` = `SYSTEM` + `MORADO`.
  - `AppearanceTest.unknownStoredValuesFallBackToDefaults`: `appearance.mode = "MAGENTA"`, `appearance.accent = ""` → `Appearance()`.
  - `AppearanceTest.setAccentPersists`: `setAccent(AZUL)` → el almacén guarda `"AZUL"` y `appearance` emite `accent == AZUL`.
- [ ] **Step 2:** `./gradlew … :shared:data:desktopTest --tests "dev.logros.data.settings.*" :shared:ui:desktopTest --tests "dev.logros.ui.settings.AppearanceTest"` → FAIL.
- [ ] **Step 3:** Implementar; regenerar `3.db`; `:shared:data:verifyCommonMainLogrosDatabaseMigration` debe pasar.
- [ ] **Step 4:** la orden del paso 2 → PASS; `./gradlew … :shared:data:desktopTest :shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(data): ajustes guardados y apariencia elegible`

### Task 3: Iconos y componentes con el estilo nuevo

**Files:**
- Modify: `gradle/libs.versions.toml`, `shared/ui/build.gradle.kts` (dependencia `org.jetbrains.compose.material:material-icons-extended`, versión compatible con Compose Multiplatform 1.10.3: la que publique JetBrains para esa línea, p. ej. `1.7.3`)
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/LogrosIcons.kt`, `PlatformTag.kt`
- Modify: `design/FocusGlow.kt`, `Glass.kt`, `Pill.kt`, `FramedIcon.kt`, `Background.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/design/PlatformTagTest.kt`; actualizar `GlassTest`, `FramedIconTest`

**Interfaces:**
- Produces:
  - `object LogrosIcons` con `Home`, `Games`, `Profiles`, `Add`, `Settings`, `Sync`, `Trophy`, `Check`, `Layers`, `Palette`, `Key`, `ChevronRight` (`ImageVector`, variante `Rounded` u `Outlined` de los iconos de Material).
  - `@Composable fun PlatformTag(platform: Platform, modifier: Modifier = Modifier, size: Dp = 22.dp)`: cuadrado redondeado (6 dp) de `frameOf(platform)` con `platformBadge(platform)` en `onFrameOf(platform)`, `label` 10 sp, y `contentDescription = platformLabel(platform)`.
  - `focusGlow(shape, grow = true)`: borde **sólido** de 2 dp en `accentLine` más un halo de 8 dp en `focusHalo` (sin degradado).
  - `glass(shape)`: relleno `surface` y borde de 1 dp en `border`. La sombra solo en modo claro.
  - `Pill` `ACCENT`: relleno `accentFill` y texto `onAccent`.
  - `FramedIcon`: progreso en `accentLine`; sin imagen, `accentSoft` con la inicial en `text`.

- [ ] **Step 1: Prueba que falla** — `PlatformTagTest.showsBadgeAndDescription`: `PlatformTag(STEAM)` → texto `ST` y descripción `Steam`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.design.*"` → FAIL.
- [ ] **Step 3:** Implementar y adaptar los componentes.
- [ ] **Step 4:** la misma orden → PASS; `:shared:ui:desktopTest` completo → PASS.
- [ ] **Step 5: Commit** — `feat(ui): iconos de línea, insignia de plataforma y componentes con el estilo nuevo`

### Task 4: Barra lateral y riel

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sidebar.kt`, `SyncStatus.kt` (aquí van `rememberShownNotice` y `shellStatus`, movidos desde `TopBar.kt`), `HintLine.kt`
- Modify: `shell/AppShell.kt`, `shell/Sections.kt` (`sectionLabel(SETTINGS) = "Ajustes"`, `dockTag` → `sidebarTag`)
- Delete: `shell/TopBar.kt`, `shell/BottomBar.kt`, `shell/ShellTitle.kt`, `formatClock` en `shell/Clock.kt` (se queda `rememberNow`); la llamada a `ShellTitle` en `games/GameDetailScreen.kt`
- Modify: `nav/Navigator.kt` (`Section.ACCOUNTS` → `Section.SETTINGS`, `Dest.Accounts` → `Dest.Settings`) y todos sus usos
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/SidebarTest.kt` (nuevo), `AppShellTest.kt` y `ShellFocusTest.kt` (reescritos), `ShellLogicTest.kt` (ajustado)

**Interfaces:**
- Consumes: `Logros.palette`, `LogrosIcons`, `PlatformTag`, `focusGlow`, `glass` (Tareas 1 y 3); `Section`, `stepSection`.
- Produces:
  - `data class SidebarProfile(val platform: Platform, val username: String, val avatarUrl: String?)`.
  - `enum class SyncDot { OK, SYNCING, ERROR, NEVER }`; `data class SidebarSync(val text: String, val dot: SyncDot)`.
  - `fun sidebarTag(s: Section): String = "sidebar-${s.name}"`, `fun sidebarProfileTag(p: Platform) = "sidebar-profile-${p.name}"`, `const val SIDEBAR_ADD_PROFILE_TAG = "sidebar-add-profile"`, `const val SIDEBAR_SYNC_TAG = "sidebar-sync"`.
  - `const val SIDEBAR_EXPANDED_MIN_WIDTH_DP = 1000`.
  - `@Composable fun AppShell(section: Section, enabled: Set<Section>, onSection: (Section) -> Unit, profiles: List<SidebarProfile>, currentProfile: Platform?, onProfile: (Platform) -> Unit, onAddProfile: () -> Unit, sync: SidebarSync, onSync: () -> Unit, hints: List<Hint>, legacyContent: Boolean = true, content: @Composable () -> Unit)`.
  - **Composición:** `LogrosBackground` de fondo; una fila con `Sidebar` y, a su derecha, el contenido, con `HintLine(hints)` alineada abajo a la derecha.
  - **Modo de la barra:** expandida (232 dp) si el ancho disponible es ≥ `SIDEBAR_EXPANDED_MIN_WIDTH_DP` dp; si no, riel de 76 dp.
  - **Contenido de la barra, de arriba abajo:**
    - logo: icono `Games` en `accentLine` y `Logros` en `title`;
    - `Inicio`, `Juegos`;
    - encabezado `Perfiles` en `label`/`textMuted`;
    - una fila por perfil (avatar circular de 28 dp, usuario con «…», `PlatformTag`);
    - `Agregar perfil`;
    - un espacio flexible;
    - la fila de sincronización (punto: `success` si OK, `accentLine` si sincroniza, `danger` si hay error, `textMuted` si nunca; con el texto de `sync.text`);
    - `Ajustes`.
  - **Estados de los elementos:**
    - seleccionado = fondo `accentSoft` y borde de 1 dp en `accentLine`;
    - foco = `focusGlow`;
    - la fila de un perfil está seleccionada si `section == PROFILES && currentProfile == p`.
  - **En el riel:** solo iconos y avatares, y cada elemento con `contentDescription` (el rótulo o el usuario).
  - **Al entrar con el D-pad** el foco va al elemento seleccionado (redirección `onEnter`, como hacía el dock).
  - **Foco de respaldo:** sin foco durante 1,5 s → `moveFocus(Next)`; si no hay a dónde, el elemento de la barra de `section`.
  - La barra no tiene botón para `PROFILES`: L2/R2 llegan a Perfiles por `onSection`.
  - **`HintLine`:** una fila de `KeyCap` + texto en `label`/`textMuted`, sin fondo.

- [ ] **Step 1: Pruebas que fallan:**
  - `SidebarTest.expandedShowsLabelsProfilesAndSync`: 1280×720 con dos perfiles → se ven `Logros`, `Inicio`, `Juegos`, `Perfiles`, ambos usuarios, `Agregar perfil`, el texto de sync y `Ajustes`. Clic en el perfil de Steam → `onProfile(STEAM)`; clic en `Ajustes` → `onSection(SETTINGS)`; clic en `SIDEBAR_SYNC_TAG` → `onSync()`.
  - `SidebarTest.railItemsHaveDescriptionsAndAreFocusable`: 960×540 → no hay nodo con texto `Inicio`, pero sí con descripción `Inicio`, `Juegos`, `Agregar perfil`, `Ajustes` y la del usuario; cada uno recibe el foco con `requestFocus()`.
  - `SidebarTest.noProfilesShowsOnlyAddProfile`: sin perfiles → existe `SIDEBAR_ADD_PROFILE_TAG` y no hay ningún `sidebarProfileTag`.
  - `SidebarTest.longUsernameKeepsBadgeVisible`: un usuario de 80 caracteres a 1280×720 → la insignia (`ST`) `assertIsDisplayed()`.
  - `SidebarTest.selectedProfileRowIsMarked`: `section = PROFILES`, `currentProfile = STEAM` → el nodo de `sidebarProfileTag(STEAM)` tiene `SemanticsProperties.Selected == true` y el de PSN `false` (los elementos marcan `selected` en semántica).
  - `ShellFocusTest`: las tres pruebas de hoy adaptadas (respaldo al primer elemento del contenido; sin contenido enfocable → `sidebarTag(section)`; la raíz consume todas las acciones del mando y `onSection` recibe `-1, 1, -1, 1`), más `dpadLeftFromContentLandsOnSelectedItem`: `section = GAMES`, foco en un botón del contenido, `moveFocus(FocusDirection.Left)` → enfocado `sidebarTag(GAMES)`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.shell.*"` → FAIL.
- [ ] **Step 3:** Implementar. `AppContent` se adapta lo mínimo para compilar: perfiles en el orden PSN, Steam, RA, Xbox desde `observeAccounts`; `onProfile = { navigator.switchTo(Dest.Profile(it)) }`; `onAddProfile = { select(SETTINGS) }`; `sync` desde `shellStatus` (sin texto → `Sin sincronizar`) con `SyncDot` según `engine.isSyncing`, los errores de sincronización y `lastSync`. `AccountsScreen` sigue mostrándose en `Dest.Settings` hasta la Tarea 5.
- [ ] **Step 4:** `./gradlew … :shared:ui:desktopTest` → **todo** PASS (adaptar `AppNavigationTest` y demás a `SETTINGS`/`sidebarTag` sin cambiar lo que comprueban).
- [ ] **Step 5: Commit** — `feat(ui): barra lateral y riel en lugar de la barra superior y el dock`

### Task 5: Pantalla de Ajustes

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/accounts/AccountsScreen.kt` (su contenido pasa a `@Composable fun AccountsCard(…)` con los mismos parámetros que hoy, sin fondo propio, con el estilo nuevo; se borra `AccountsScreen`)
- Modify: `shared/data/src/commonMain/kotlin/dev/logros/data/secrets/SecretStore.kt` (`SecretKeys.SGDB_API_KEY = "sgdb.apiKey"`)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/settings/SettingsScreenTest.kt`; `AccountsFocusTest` adaptado a `SettingsScreen`

**Interfaces:**
- Consumes: `Appearance`, `ThemeMode`, `AccentColor`, `themeModeLabel` (Tareas 1–2), `glass`, `LogrosIcons` (Tarea 3), `SecretStore`.
- Produces:
  - `enum class SettingsPart { APPEARANCE, ACCOUNTS, STEAMGRIDDB, SYNC }`.
  - `@Composable fun SettingsScreen(appearance: Appearance, onMode: (ThemeMode) -> Unit, onAccent: (AccentColor) -> Unit, secrets: SecretStore, lastSyncText: String, onSyncNow: () -> Unit, accounts: @Composable () -> Unit, focusPart: SettingsPart? = null)`. Una columna desplazable de tarjetas `glass` en el orden `Apariencia`, `Cuentas` (donde se compone `accounts()`), `SteamGridDB (opcional)`, `Sincronización`.
  - **Foco inicial:** el primer elemento de `focusPart`; sin `focusPart`, el modo seleccionado.
  - **Modo:** tres botones segmentados (`Sistema`, `Claro`, `Oscuro`); el elegido lleva `accentFill` y `onAccent`.
  - **Acento:** seis muestras circulares de 36 dp del color `fill`, con `contentDescription = label` y la elegida con una marca `Check` y anillo en `accentLine`.
  - **SteamGridDB:** campo con `PasswordVisualTransformation` y los botones `Guardar` (escribe `SGDB_API_KEY`) y `Quitar` (lo borra). Sin clave guardada, el campo está vacío y `Quitar` desactivado. Debajo, el texto `Arte: SteamGridDB`.
  - **Sincronización:** `lastSyncText` y el botón `Sincronizar ahora`.
  - Tags: `settingsModeTag(m: ThemeMode)`, `settingsAccentTag(a: AccentColor)`, `SETTINGS_SGDB_FIELD_TAG`, `SETTINGS_SGDB_SAVE_TAG`, `SETTINGS_SGDB_REMOVE_TAG`, `SETTINGS_SYNC_NOW_TAG`.

- [ ] **Step 1: Pruebas que fallan** — `SettingsScreenTest`:
  - `modeAndAccentCallbacks`: clic en `settingsModeTag(DARK)` → `onMode(DARK)`; clic en `settingsAccentTag(ROSA)` → `onAccent(ROSA)`; el modo actual tiene `Selected == true`.
  - `sgdbKeySaveAndRemove`: escribir `abc123` y `Guardar` → `secrets.get(SGDB_API_KEY) == "abc123"`; `Quitar` → `null`.
  - `focusPartAccountsFocusesAccounts`: `focusPart = ACCOUNTS` con un `accounts` que tiene un botón `Vincular` → ese botón queda enfocado.
  - `syncNowCallsBack`: clic en `SETTINGS_SYNC_NOW_TAG` → `onSyncNow()`.
  - `AccountsFocusTest`: sus pruebas pasan sobre `SettingsScreen` con `focusPart = ACCOUNTS`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.settings.*" --tests "dev.logros.ui.accounts.*"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(ui): pantalla de Ajustes con apariencia, cuentas, SteamGridDB y sincronización`

### Task 6: Cablear tema, barra lateral y Ajustes en la app

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/AppNavigationTest.kt`

**Interfaces:**
- Consumes: todo lo anterior.
- **Cambios en `AppContent`:**
  - Recibe además `settings: SettingsStore`. `AppRoot` lo saca de Koin y las pruebas usan `InMemorySettingsStore`.
  - Crea `AppearanceRepository(settings)` y envuelve todo en `LogrosTheme(mode, accent)` con lo que emite. Mientras no haya valor, usa `Appearance()`.
  - El `Navigator`, los ViewModels y las memorias de foco se crean **fuera** de lo que cambia con el tema, para que cambiar el acento no reinicie nada.
- **`Dest.Settings`** compone `SettingsScreen`:
  - `onMode` y `onAccent` llaman al repositorio en `appScope`;
  - `accounts` = `AccountsCard(...)`;
  - `focusPart` = `ACCOUNTS` si se llegó por «Agregar perfil» o al volver de una pantalla de vincular; si no, `null`.
- **Atajos:** «Agregar perfil» = `switchTo(Dest.Settings)` con `focusPart = ACCOUNTS`. Las filas de perfil usan `navigator.switchTo(Dest.Profile(p))`, salvo si ya es la pantalla actual, que no hace nada.
- **Pistas de Ajustes:** `Sincronizar` (Y).

- [ ] **Step 1: Pruebas que fallan** (en `AppNavigationTest`, sobre el `withApp` actual con `InMemorySettingsStore`):
  - `sidebarProfileOpensThatProfile`: clic en `sidebarProfileTag(STEAM)` → `Dest.Profile(STEAM)` y `section == PROFILES`.
  - `addProfileOpensSettingsAtAccounts`: clic en `SIDEBAR_ADD_PROFILE_TAG` → `Dest.Settings` y el foco en la tarjeta de Cuentas (un nodo dentro de ella).
  - `changingAccentKeepsScreenAndFocus`: ir a Ajustes y enfocar `settingsAccentTag(AZUL)` y pulsarlo. Entonces:
    - el almacén guarda `appearance.accent = "AZUL"`;
    - sigue en `Dest.Settings`;
    - el foco sigue en `settingsAccentTag(AZUL)`.
  - `darkModeChoiceAppliesDarkPalette`: tras pulsar `settingsModeTag(DARK)`, un nodo de prueba que lee `Logros.palette.isDark` dentro de la app confirma `true`. Como alternativa, comprobar el valor guardado `appearance.mode = "DARK"` y que `AppContent` recompone con él; elegir lo más directo que pueda verificarse.
  - `sectionKeysSkipProfilesWithoutAccounts`: sin cuentas, desde Juegos Ctrl+AvPág → `Dest.Settings`.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.shell.AppNavigationTest"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew … :shared:ui:desktopTest :shared:data:desktopTest :androidApp:assembleDebug` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): el tema elegido en Ajustes se aplica en toda la app`

### Task 7: Verificación

- [ ] **Step 1:** `./gradlew … :shared:ui:desktopTest :shared:core:desktopTest :shared:data:desktopTest :androidApp:assembleDebug` → todo PASS.
- [ ] **Step 2:** `./gradlew … :desktopApp:run` y capturas de:
  - Ajustes en Oscuro con acento Morado;
  - Ajustes en Claro con acento Azul (elegidos desde la propia app);
  - el riel en una ventana estrecha.

  Se comparan con el arte conceptual.
- [ ] **Step 3:** Enviar las capturas al dueño y anotar aquí el resultado.

---

## Resultado de la ejecución (2026-11-26)

- Tareas 1–7 hechas y revisadas; revisión del plan completo y una tanda de 13 correcciones (contraste del acento en botones y campos, color de texto de las pantallas de vincular, riel comprobado a 640×360 y 960×540, deslizamiento también al entrar y salir de Ajustes, B e Y nunca llegan al «atrás» del sistema en Android, foco que vuelve al contenido al salir de la barra, anillo del acento elegido, acento en las pantallas heredadas).
- `:shared:ui:desktopTest` 293, `:shared:data:desktopTest` 76, `:shared:core:desktopTest` 26 en verde; `:androidApp:assembleDebug` compila. Escritorio comprobado en oscuro/Morado y cambio en vivo a Claro/Azul.
- **Pendiente en la Thor:** recorrer el riel, L2/R2, y que B dentro del inicio de sesión web de PSN permita salir (botón «Cancelar»).

### Decisiones tomadas durante la ejecución
1. Cada tarea termina con todas las pruebas en verde.
2. Inter Bold se descargó de la release oficial v4.1 de rsms/inter.
3. En la barra lateral, Arriba/Abajo no salen de ella; se entra y sale con Izquierda/Derecha.
4. Volver a un perfil desde su fila conserva el foco; si el perfil se abrió desde Inicio, su fila lleva a la sección Perfiles.
5. El panel heredado usa el acento elegido.
6. La tarjeta de Cuentas perdió su botón «Sincronizar»: queda solo «Sincronizar ahora», que muestra el resultado.
7. Bordes de campos y botones en `textMuted` al 70 % (al 60 % no llegaba a 3:1 en claro).
8. Android se traga el «atrás» de sistema de B **y de Y** (Y también lo traducía a atrás).

### Para los planes siguientes
- `material-icons-extended` pesa ~35 MB: copiar los 9 iconos usados a `LogrosIcons` o activar R8 en release.
- El manifiesto de Android no fija tema de ventana: fondo claro al arrancar en frío.
- Halos recortados en el Inicio y Juegos heredados (los rehacen 5c y 5d); pastillas de estado cortadas a 640 dp.
- `design/PlatformTag` importa de `games` y `sync`; `AccountsCard` vive en `AccountsScreen.kt`.
