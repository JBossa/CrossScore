# Plan 4a — Sistema de diseño y navegación nueva

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Construir el sistema de diseño claro/oscuro al estilo iiSU (paletas, fuentes, vidrio, pastillas, foco con degradado, icono con marco) y cambiar el armazón de la app: se quita el riel y entran la barra superior, el dock de secciones con L2/R2 y una pila de pantallas por sección.

**Architecture:** Tokens en `dev.logros.ui.theme` servidos por `CompositionLocal` (`Logros.palette`, `Logros.type`); componentes nuevos en el paquete `dev.logros.ui.design`; el armazón (`dev.logros.ui.shell`) pasa a barra superior + contenido + barra inferior; `Navigator` guarda una pila por `Section`. Las pantallas actuales **no** se rediseñan aquí (son los planes 4b–4f): se muestran dentro de un panel oscuro heredado (`legacyContent`) para que sus textos claros sigan leyéndose en modo claro, y ganan ya el foco nuevo porque `focusHalo` pasa a usar el degradado.

**Tech Stack:** el de los planes 3a/3b, más `org.jetbrains.compose.components:components-resources` (misma versión que Compose Multiplatform, `1.10.3`) para las fuentes Cal Sans e Inter (OFL).

**Spec:** `docs/superpowers/specs/2026-11-25-rediseno-ui-iisu-design.md` (secciones 1, 4, 5, 7.1 y 7.2; fases 1 y 2 de la sección 8).

**Quedan para los planes siguientes:**
- La hoja inferior de 7.1 va en el 4b, con «Detalles» del juego, que es su primer uso.
- El vuelo de la carátula al abrir un juego va en el 4b.
- El fondo con el arte difuminado en modo oscuro va en el 4b (juego) y en el 4e (perfiles).
- Volver al detalle de un juego con el foco en el mismo logro va en el 4b. En este plan, volver a la sección de un juego abierto lo muestra con su foco inicial.

Orden previsto: 4b Detalle de juego, 4c Juegos, 4d Inicio, 4e Perfiles, 4f Cuentas y vincular. SteamGridDB tiene su propio plan.

## Global Constraints

- Todo lo de Global Constraints de los planes anteriores sigue vigente: paquete `dev.logros`; Gradle con `-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr`; UTF-8 y textos en español; **los commits no llevan `Co-Authored-By` ni ninguna otra atribución, y nunca se borran ramas**; todo manejable con el mando (foco inicial definido, foco visible, nada inalcanzable, el foco nunca se pierde); nunca letras ni números como atajos en Windows; claves de listas perezosas como `String`.
- **Colores:** el código nuevo toma los colores **solo** de `Logros.palette`. `LogrosColors` queda como heredado para las pantallas viejas y no se usa en archivos nuevos.
- **Sin parecido literal a iiSU:** nada de su logo, iconos, música ni su degradado cian→lila. Acento propio menta→azul.
- **Formas:** `PanelShape` = 16 dp, `TileShape` = 14 dp, `PillShape` = 50 %.
- **Foco:** crece a 1,05 (120 ms), borde de 3 dp con el degradado de acento y halo de 7 dp en `focusHalo` de la paleta. El degradado de acento se reserva para el foco y para lo seleccionado del dock.
- **Secciones y orden:** Inicio, Juegos, Perfiles, Cuentas; L2/R2 no dan la vuelta y saltan las desactivadas (Perfiles sin cuentas vinculadas).
- **Teclas:** L2/R2 y Ctrl+RePág/Ctrl+AvPág = sección anterior/siguiente; L1/R1 y RePág/AvPág = pestañas (como hoy); Select, Start y F3 = Detalles (en este plan no hacen nada, pero se consumen).
- **Textos fijos:** dock `Inicio`, `Juegos`, `Perfiles`, `Cuentas`; títulos `Inicio`, `Juegos`, `Cuentas`, `Perfil · <plataforma>`, `Vincular <plataforma>` (con `platformLabel`); estado `Sincronizado hace <syncAgo>`; hora `"12:38 p. m. · 25/11"`; pistas de Detalles: `Select` (mando) / `F3` (teclado).
- **Sin red nueva y sin cambios de esquema.**

## Review Focus

- Sin cuentas vinculadas: Perfiles se ve desactivado, no responde al clic y L2/R2 lo saltan (de Juegos con R2 se va a Cuentas). → Tarea 7 (`stepSectionSkipsDisabled`) y Tarea 7 (`disabledDockItemIgnoresClick`).
- Gatillo analógico con ruido, o un mando que manda a la vez tecla y eje: un solo cambio de sección por pulsación. → Tarea 4 (`TriggerKeysTest`).
- La plataforma que era raíz de Perfiles se desvincula mientras estás en otra sección: al elegir Perfiles se abre la primera vinculada, no un perfil vacío. → Tarea 8 (`profilesSectionSkipsUnlinkedPlatform`).
- Título de juego larguísimo: la pastilla de hora y estado sigue visible y el título se corta con «…». → Tarea 7 (`longTitleKeepsStatusVisible`).
- Ventana baja en Windows (800×480): las barras y el dock se ven y el contenido no queda tapado. → Tarea 7 (`shortWindowKeepsBarsAndContent`).

---

### Task 1: Paletas, fuentes y tema

**Files:**
- Modify: `gradle/libs.versions.toml` (librería `compose-components-resources`, `version.ref = "compose-multiplatform"`)
- Modify: `shared/ui/build.gradle.kts` (dependencia en `commonMain`; `compose.resources { packageOfResClass = "dev.logros.ui.resources" }`)
- Create: `shared/ui/src/commonMain/composeResources/font/cal_sans_regular.ttf`, `inter_regular.ttf`, `inter_semibold.ttf`
- Create: `shared/ui/licenses/FONTS.md` (las dos licencias OFL y de dónde salió cada archivo)
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Palette.kt`, `Type.kt`, `Shapes.kt`, `Contrast.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/LogrosTheme.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/theme/ThemeTest.kt`

**Interfaces:**
- Produces:
  - `@Immutable data class LogrosPalette(isDark: Boolean, background, dots, glass, glassBorder, shadow, text, textMuted, onAccent, accentStart, accentEnd, focusHalo, track, danger, earnedRim, platinum, gold, silver, bronze, psn, steam, ra, xbox: Color)`; `val LightPalette`, `val DarkPalette`; `fun LogrosPalette.frameOf(p: Platform): Color`; `val LocalPalette`.
  - `@Immutable data class LogrosType(display, title, number, body, label: TextStyle)`; `val LocalType`; `@Composable fun rememberLogrosType(): LogrosType`.
  - `object Logros { val palette: LogrosPalette; val type: LogrosType }` (getters `@Composable @ReadOnlyComposable`).
  - `val PanelShape`, `TileShape`, `PillShape`.
  - `fun contrastRatio(a: Color, b: Color): Float` (WCAG, con `Color.luminance()`).
  - `@Composable fun LogrosTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit)`: provee `LocalPalette`, `LocalType` y un `MaterialTheme` claro u oscuro mapeado desde la paleta.

Valores (punto de partida; el constructor puede afinar el tono, siempre que pasen las pruebas de contraste):

| Token | Claro | Oscuro |
|---|---|---|
| background / dots | `#EEEFF3` / `#D9DBE3` | `#15161C` / `#23252E` |
| glass / glassBorder | blanco α 0,72 / blanco α 0,90 | `#1E2029` α 0,85 / blanco α 0,10 |
| shadow | `#1A1D2B` α 0,10 | negro α 0,40 |
| text / textMuted | `#2B2E38` / `#5C6172` | `#ECEDF2` / `#9BA1B0` |
| accentStart → accentEnd | `#3EE6B0` → `#3A7BFF` | igual |
| focusHalo | `#3A7BFF` α 0,30 | `#3A7BFF` α 0,40 |
| onAccent / track / danger | `#FFFFFF` / `#DCDFE7` / `#E5484D` | `#FFFFFF` / `#2C2F3A` / `#FF6369` |
| earnedRim | `#FFF6E5` | `#FFF1D6` |
| platinum / gold / silver / bronze | los de `LogrosColors` | igual |
| psn / steam / ra / xbox | `#2D64E6` / `#2A475E` / `#F2A33A` / `#1E9E3A` | igual |

Tipos: `display` Cal Sans 28 sp; `title` Cal Sans 18 sp; `number` Cal Sans 22 sp; `body` Inter 14 sp, interlineado 20 sp; `label` Inter SemiBold 12 sp.

- [ ] **Step 1: Escribir las pruebas que fallan** — `ThemeTest`:
  - `paletteFollowsDarkFlag`: con `LogrosTheme(dark = false)` se captura `Logros.palette == LightPalette`; con `dark = true`, `DarkPalette`.
  - `textIsReadableOnBothPalettes`: para cada paleta, `contrastRatio(text, background) >= 7f`, `contrastRatio(textMuted, background) >= 4.5f`, y lo mismo sobre `glass.compositeOver(background)`; `contrastRatio(onAccent, accentEnd) >= 3f`.
  - `typeUsesBundledFonts`: `rememberLogrosType().display.fontFamily` y `.body.fontFamily` no son null y son distintos.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.theme.ThemeTest"` → FAIL (no compila).
- [ ] **Step 3:** Añadir la dependencia de recursos y las fuentes. Cal Sans: `https://github.com/google/fonts/raw/main/ofl/calsans/CalSans-Regular.ttf`. Inter: `Inter-Regular.ttf` e `Inter-SemiBold.ttf` de `extras/ttf/` en la release oficial v4.1 de `rsms/inter` en GitHub. Copiar sus OFL a `licenses/FONTS.md`.
- [ ] **Step 4:** Implementar `Palette.kt`, `Type.kt`, `Shapes.kt`, `Contrast.kt` y el nuevo `LogrosTheme`. `LogrosColors` se queda tal cual, con KDoc «heredado: se elimina cuando la última pantalla use `Logros.palette`».
- [ ] **Step 5:** la misma orden del paso 2 → PASS; `./gradlew :shared:ui:desktopTest` → todo PASS (las pantallas viejas siguen compilando).
- [ ] **Step 6: Commit** — `feat(ui): paletas claro/oscuro, Cal Sans e Inter`

### Task 2: Foco con degradado y componentes de vidrio

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/FocusGlow.kt`, `Glass.kt`, `Pill.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/components/Focus.kt` (`focusHalo` delega)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/design/GlassTest.kt`

**Interfaces:**
- Consumes: `Logros.palette`, `PanelShape`, `PillShape` (Tarea 1).
- Produces:
  - `@Composable fun Modifier.focusGlow(shape: Shape, grow: Boolean = true): Modifier` (va antes de `clickable`/`focusable`, como `focusHalo`).
  - `focusHalo(shape)` = `focusGlow(shape, grow = false)`; se mantienen `FocusBorderWidth` (3 dp) y `FocusHaloWidth` (7 dp).
  - `@Composable fun Modifier.glass(shape: Shape = PanelShape): Modifier` (sombra 8 dp con `palette.shadow`, relleno `glass`, borde 1 dp `glassBorder`).
  - `@Composable fun GlassPanel(modifier: Modifier = Modifier, shape: Shape = PanelShape, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit)`.
  - `enum class PillEmphasis { GLASS, ACCENT, MUTED }`; `@Composable fun Pill(text: String, modifier: Modifier = Modifier, emphasis: PillEmphasis = PillEmphasis.GLASS, leading: (@Composable () -> Unit)? = null)`. `ACCENT` = relleno con el degradado y texto `onAccent`.
  - `@Composable fun DataChip(label: String, value: String, modifier: Modifier = Modifier)`: pastilla con `label` en `textMuted` y `value` en una pastilla interior.

- [ ] **Step 1: Pruebas que fallan** — `GlassTest`:
  - `pillShowsText`: `Pill("Jugado")` → nodo con texto `Jugado`.
  - `dataChipShowsLabelAndValue`: `DataChip("Jugado", "52 h")` → nodos con `Jugado` y `52 h`.
  - `focusGlowKeepsElementFocusable`: `Box(Modifier.testTag("t").focusGlow(PillShape).focusable())`; `requestFocus()` → `assertIsFocused()`.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.design.GlassTest"` → FAIL.
- [ ] **Step 3:** Implementar. Crecer con `graphicsLayer { scaleX = s; scaleY = s }` y `animateFloatAsState(tween(120))`, sin cambiar el tamaño de layout. Borde con `Brush.linearGradient(accentStart, accentEnd)`.
- [ ] **Step 4:** `./gradlew :shared:ui:desktopTest` → todo PASS (las pruebas de foco existentes siguen pasando con el nuevo `focusHalo`).
- [ ] **Step 5: Commit** — `feat(ui): foco con degradado, vidrio y pastillas`

### Task 3: Icono con marco de plataforma y fondo de puntos

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/FramedIcon.kt`, `Background.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/design/FramedIconTest.kt`

**Interfaces:**
- Consumes: `Logros.palette.frameOf`, `TileShape` (Tarea 1); `platformBadge(p)` de `games/Format.kt`.
- Produces:
  - `@Composable fun FramedIcon(platform: Platform, imageUrl: String?, title: String, modifier: Modifier = Modifier, size: Dp = 96.dp, progress: Float? = null)`: cuadrado con `TileShape`, marco de 4 dp del color de la plataforma, pestaña en la esquina superior izquierda con `platformBadge(platform)` y la imagen recortada al cuadrado (`ContentScale.Crop`). Sin imagen: la inicial de `title` sobre el degradado de acento. Con `progress` (0–1), barra fina abajo. `contentDescription = title`.
  - `@Composable fun LogrosBackground(modifier: Modifier = Modifier)`: color `background` y trama de puntos `dots` (separación 14 dp, radio 1 dp) dibujada con `Canvas`.

- [ ] **Step 1: Pruebas que fallan** — `FramedIconTest`:
  - `showsPlatformTabAndTitleDescription`: `FramedIcon(PSN, null, "Hollow Knight")` → texto `PS` y `contentDescription` `Hollow Knight`.
  - `withoutImageShowsInitial`: el mismo → texto `H`.
  - `blankTitleDoesNotCrash`: `FramedIcon(XBOX, null, "")` → existe el texto `XB` (sin inicial).
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.design.FramedIconTest"` → FAIL.
- [ ] **Step 3:** Implementar ambos composables.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(ui): icono con marco de plataforma y fondo de puntos`

### Task 4: Acciones nuevas del mando y gatillos analógicos

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/input/Pad.kt`
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/input/TriggerKeys.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/input/PadTest.kt` (ampliar), `TriggerKeysTest.kt`

**Interfaces:**
- Produces:
  - `enum class PadAction { BACK, PREV_TAB, NEXT_TAB, SORT, SYNC, PREV_SECTION, NEXT_SECTION, DETAILS }`.
  - `fun padActionOf(key: Key, ctrl: Boolean = false): PadAction?` — `ButtonL2` → `PREV_SECTION`, `ButtonR2` → `NEXT_SECTION`, Ctrl+`PageUp`/`PageDown` → `PREV_SECTION`/`NEXT_SECTION` (sin Ctrl siguen siendo pestañas), `ButtonSelect`/`ButtonStart`/`F3` → `DETAILS`. `onPadAction` y `onRootPadAction` le pasan `e.isCtrlPressed`.
  - `fun Modifier.onRootPadAction(onSync: () -> Unit, onBack: () -> Boolean, onSection: (Int) -> Unit): Modifier` — `PREV_SECTION` → `onSection(-1)`, `NEXT_SECTION` → `onSection(1)`; `DETAILS` se consume sin hacer nada; sigue consumiendo todo.
  - `HintAction.DETAILS` → `hintKeys` = `["Select"]` con mando, `["F3"]` con teclado.
  - `enum class Trigger { L2, R2 }`, `enum class TriggerEdge { DOWN, UP }`, `class TriggerKeys(pressAt: Float = 0.6f, releaseAt: Float = 0.3f)` con `fun onKey(device: Int, trigger: Trigger)` (el mando manda tecla real: desde entonces se ignoran sus ejes para ese gatillo) y `fun onAxis(device: Int, trigger: Trigger, value: Float): TriggerEdge?`.

- [ ] **Step 1: Pruebas que fallan**:
  - `PadTest.sectionAndDetailsKeys`: `ButtonL2`→`PREV_SECTION`, `ButtonR2`→`NEXT_SECTION`, `padActionOf(Key.PageUp, ctrl = true)`→`PREV_SECTION`, `padActionOf(Key.PageDown, ctrl = true)`→`NEXT_SECTION`, `padActionOf(Key.PageUp)`→`PREV_TAB`, `ButtonSelect`/`ButtonStart`/`F3`→`DETAILS`; `hintKeys(DETAILS, true) == listOf("Select")`, `hintKeys(DETAILS, false) == listOf("F3")`.
  - `TriggerKeysTest.crossingPressThresholdFiresDownOnce`: valores 0.2, 0.7, 0.9 → `null, DOWN, null`.
  - `TriggerKeysTest.hysteresisIgnoresJitter`: tras `DOWN`, 0.55, 0.65, 0.4 → `null`; 0.2 → `UP`.
  - `TriggerKeysTest.realKeyDisablesAxisForThatDevice`: `onKey(1, L2)` y luego `onAxis(1, L2, 0.9f)` → `null`; `onAxis(2, L2, 0.9f)` → `DOWN`.
  - `TriggerKeysTest.triggersAreIndependent`: `L2` presionado no cambia el estado de `R2`.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.input.*"` → FAIL.
- [ ] **Step 3:** Implementar. Todas las llamadas actuales a `onRootPadAction` (solo `AppContent` y `ShellFocusTest`) pasan `onSection = {}` hasta la Tarea 8.
- [ ] **Step 4:** la misma orden → PASS; `./gradlew :shared:ui:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): L2/R2, Select y gatillos analógicos`

### Task 5: Gatillos y Select en Android

**Files:**
- Modify: `androidApp/src/main/kotlin/dev/logros/android/MainActivity.kt`

**Interfaces:**
- Consumes: `TriggerKeys`, `Trigger`, `TriggerEdge` (Tarea 4).

- [ ] **Step 1:** En `MainActivity`, un `TriggerKeys` por actividad. `dispatchKeyEvent`: si el código es `KEYCODE_BUTTON_L2`/`R2`, llamar `onKey(event.deviceId, …)` y dejarlo pasar (se conserva la traducción de A). `dispatchGenericMotionEvent`: si la fuente es `SOURCE_JOYSTICK` y la acción es `ACTION_MOVE`, leer L2 = máx(`AXIS_LTRIGGER`, `AXIS_BRAKE`) y R2 = máx(`AXIS_RTRIGGER`, `AXIS_GAS`); ante un `TriggerEdge`, enviar con `super.dispatchKeyEvent` un `KeyEvent` `ACTION_DOWN`/`ACTION_UP` con `KEYCODE_BUTTON_L2`/`R2` y el mismo `deviceId`. No consumir el movimiento.
- [ ] **Step 2:** `./gradlew :androidApp:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 3: Commit** — `feat(android): gatillos analógicos como L2/R2`
- [ ] **Step 4: Comprobación en la Thor (la hace el dueño al final de la Tarea 9)** — L2/R2 cambian de sección una sola vez por pulsación, también si se mantienen; Select y Start no sacan de la app. Si el sistema se queda L2/R2 o Select, se anota en el plan 4b: el dock sigue siendo alcanzable con el D-pad (Tarea 7) y «Detalles» se moverá a Start.

### Task 6: Una pila de pantallas por sección

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/nav/Navigator.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/nav/NavigatorTest.kt`

**Interfaces:**
- Produces:
  - `enum class Section { HOME, GAMES, PROFILES, ACCOUNTS }`.
  - `fun sectionOf(root: Dest): Section` — `Home`→`HOME`; `Games`, `GameDetail`→`GAMES`; `Profile`→`PROFILES`; `Accounts`, `Link*`→`ACCOUNTS`.
  - `val Dest.isLink: Boolean` (`LinkRa`, `LinkSteam`, `LinkPsn`, `LinkXbox`).
  - `class Navigator(start: Dest = Dest.Home)` con:
    - `current: StateFlow<Dest>` y `section: StateFlow<Section>`; `canGoBack` es de la pila de la sección actual.
    - `push`, `back(): Boolean` y `replaceTop` actúan sobre esa pila.
    - `switchTo(top: Dest)`: la sección pasa a ser `sectionOf(top)`, su pila queda en `[top]` y las demás no se tocan.
    - `selectSection(s: Section, root: () -> Dest?): Boolean`:
      1. Si `s` es la sección actual, no hace nada y devuelve false.
      2. Si no, quita de la pila que se deja todos los `isLink` del tope.
      3. Si `s` ya tiene pila, la restaura tal como estaba.
      4. Si no la tiene, crea `[root()]`. Si `root()` es null, no cambia nada y devuelve false.
    - `resetSection(s: Section)`: olvida la pila de `s`.
    - `stackOf(s: Section): List<Dest>`: para las pruebas.
  - Las pilas se indexan por la sección de su raíz: un `Profile` o un `GameDetail` apilados sobre `Home` siguen siendo de `HOME`.

- [ ] **Step 1: Pruebas que fallan** — se adaptan las de `NavigatorTest` que ya existen. Así:
  - `switchToResetsStack` pasa a ser `switchToResetsOnlyThatSection`: con `Home → Profile(PSN)` apilados y una pila `GAMES` `[Games, GameDetail(a)]`, `switchTo(Dest.Home)` deja `HOME` en `[Home]` y `GAMES` intacta.
  - Las demás pruebas de `back`, `push` y `replaceTop` se quedan igual.

  Pruebas nuevas:
  - `sectionsKeepTheirStacks`: `selectSection(GAMES) { Games }`, `push(GameDetail(a))`, `selectSection(PROFILES) { Profile(PSN) }`, `selectSection(GAMES) { Games }` → `current == GameDetail(a)`.
  - `selectingCurrentSectionDoesNothing`: en `HOME` con `Profile(PSN)` apilado, `selectSection(HOME) { Home }` → false y `current == Profile(PSN)`.
  - `leavingDiscardsLinkFlow`: `Home`, `push(LinkPsn)`, `selectSection(GAMES) { Games }`, `selectSection(HOME) { Home }` → `current == Home`.
  - `nullRootKeepsSection`: `selectSection(PROFILES) { null }` → false, `section == HOME`.
  - `resetSectionForgetsStack`: tras visitar `PROFILES` con `Profile(PSN)`, `resetSection(PROFILES)` y `selectSection(PROFILES) { Profile(STEAM) }` → `current == Profile(STEAM)`.
  - `pushedProfileBelongsToHome`: `Home`, `push(Profile(PSN))` → `section == HOME` y `back()` → `Home`.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.nav.NavigatorTest"` → FAIL.
- [ ] **Step 3:** Implementar con un `MutableMap<Section, ArrayDeque<Dest>>`.
- [ ] **Step 4:** la misma orden → PASS; `./gradlew :shared:ui:desktopTest` → todo PASS. `AppContent` sigue compilando sin cambios de comportamiento, porque `push`, `back`, `replaceTop` y `switchTo` mantienen su firma.
- [ ] **Step 5: Commit** — `feat(ui): una pila de pantallas por sección`

### Task 7: Barra superior, dock y tarjetas de botones

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sections.kt`, `Clock.kt`, `TopBar.kt`, `BottomBar.kt`, `ShellTitle.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt` (se quitan `Rail`, `RailItem`, `railItems`, `HintsBar`; `neighbourProfile` se queda)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/ShellLogicTest.kt`, `AppShellTest.kt` (reescrita), `ShellFocusTest.kt` (reescrita)

**Interfaces:**
- Consumes: `Section` (Tarea 6); `Pill`, `glass`, `focusGlow`, `LogrosBackground` (Tareas 2–3); `PadAction`, `HintAction.DETAILS`, `onRootPadAction(…, onSection)` (Tarea 4); `syncAgo` (`home/HomeLogic.kt`).
- Produces:
  - `fun sectionLabel(s: Section): String`.
  - `fun stepSection(current: Section, enabled: Set<Section>, step: Int): Section?`: orden `HOME, GAMES, PROFILES, ACCOUNTS`; salta las que no están en `enabled` y no da la vuelta.
  - `fun formatClock(at: Instant, zone: TimeZone): String` → `"12:38 p. m. · 25/11"`, con el mismo criterio de 12 h que `formatUnlockTime`.
  - `@Composable fun rememberNow(): State<Instant>`: se actualiza al empezar cada minuto.
  - `fun shellStatus(transient: String?, lastSync: Instant?, now: Instant): String?` = `transient ?: lastSync?.let { "Sincronizado hace ${syncAgo(it, now)}" }`.
  - `fun splitHints(hints: List<Hint>): Pair<List<Hint>, List<Hint>>`: a la izquierda `BACK` y `DETAILS`; a la derecha el resto, en su orden.
  - `class ShellTitleState`, `val LocalShellTitle`, `@Composable fun ShellTitle(text: String?)`: una pantalla sustituye el título de la barra mientras está en composición y lo libera al salir.
  - `fun dockTag(s: Section): String = "dock-${s.name}"`.
  - `@Composable fun AppShell(section: Section, enabled: Set<Section>, onSection: (Section) -> Unit, title: String, status: String?, avatarUrl: String?, hints: List<Hint>, legacyContent: Boolean = true, content: @Composable () -> Unit)`. Estructura:
    - **Fondo:** `LogrosBackground`.
    - **Barra superior (56 dp):**
      - pastilla de título en `Logros.type.title`, una línea, con «…» si no cabe; muestra `LocalShellTitle` si una pantalla lo fijó y, si no, `title`;
      - pastilla de `status · hora`;
      - avatar circular de 36 dp, con el degradado de acento si no hay imagen.
    - **Contenido:** cuando `legacyContent` es true, va dentro de un recuadro `PanelShape` con fondo `LogrosColors.Background` y recortado; es temporal, hasta que los planes 4b–4f migren cada pantalla.
    - **Barra inferior:**
      - tarjeta de vidrio a la izquierda con las pistas de la izquierda;
      - en el centro, el dock: una pastilla de vidrio con 4 botones `focusGlow`;
      - tarjeta de vidrio a la derecha con las pistas de la derecha.
    - **Dock:**
      - la sección seleccionada lleva relleno con el degradado y texto `onAccent`;
      - las desactivadas van al 38 % de opacidad, marcadas `disabled` para accesibilidad, siguen siendo enfocables y el clic no hace nada;
      - etiquetas `L2` y `R2` en sus esquinas, solo si `isGamepadPlatform`.
    - **Foco de respaldo:** si nada tiene el foco durante 1,5 s, `moveFocus(FocusDirection.Next)`; si sigue sin foco, el botón del dock de `section`. Se reintenta cada 250 ms.

- [ ] **Step 1: Pruebas que fallan**:
  - `ShellLogicTest`:
    - `stepSectionSkipsDisabled`: `stepSection(GAMES, {HOME,GAMES,ACCOUNTS}, 1) == ACCOUNTS`, `stepSection(HOME, all, -1) == null`, `stepSection(ACCOUNTS, all, 1) == null`.
    - `formatClockUses12h`: 2026-11-25 00:05 → `"12:05 a. m. · 25/11"`, 13:40 → `"1:40 p. m. · 25/11"`.
    - `shellStatusPrefersTransient`: `shellStatus("Sincronizando…", t, now) == "Sincronizando…"`; `shellStatus(null, now - 5.minutes, now) == "Sincronizado hace 5 min"`; `shellStatus(null, null, now) == null`.
    - `splitHintsPutsBackAndDetailsLeft`: `[CONFIRM, BACK, SYNC, DETAILS]` → izquierda `[BACK, DETAILS]`, derecha `[CONFIRM, SYNC]`.
  - `AppShellTest`:
    - `showsTitleStatusDockAndHints`: se ven `Juegos` (título), el estado, los 4 rótulos del dock, `F5` y `Sincronizar`; clic en `dockTag(ACCOUNTS)` → `onSection(ACCOUNTS)`.
    - `disabledDockItemIgnoresClick`: `enabled` sin `PROFILES`; clic en `dockTag(PROFILES)` → `onSection` no se llama.
    - `shellTitleOverridesTitle`: un contenido con `ShellTitle("Hollow Knight")` → se ve `Hollow Knight`; al quitarlo de composición vuelve `Juegos`.
    - `longTitleKeepsStatusVisible`: ventana de 800×480 dp, un título de 200 caracteres → el nodo del estado `assertIsDisplayed()`.
    - `shortWindowKeepsBarsAndContent`: ventana de 800×480 dp → los 4 botones del dock y el texto del contenido `assertIsDisplayed()`.
  - `ShellFocusTest`:
    - `nothingFocusedFallsBackToFirstContentElement`: un contenido con el botón `Vincular` y sin foco inicial → `Vincular` enfocado.
    - `noFocusableContentFallsBackToDock`: un contenido solo con texto → `dockTag(section)` enfocado.
    - `rootHandlesAndConsumesEveryPadAction`: la de hoy, más `ButtonL2`, `ButtonR2`, Ctrl+`PageUp`, Ctrl+`PageDown`, `ButtonSelect`, `ButtonStart` y `F3` → `onSection` recibe `-1, 1, -1, 1` y `leaked == 0`.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.shell.*"` → FAIL.
- [ ] **Step 3:** Implementar los archivos. `AppContent` se adapta lo mínimo para compilar: `section = Section.HOME`, `enabled` = las cuatro, `onSection = {}`. El cableado real es la Tarea 8.
- [ ] **Step 4:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.shell.ShellLogicTest" --tests "dev.logros.ui.shell.AppShellTest" --tests "dev.logros.ui.shell.ShellFocusTest"` → PASS. `AppNavigationTest` puede fallar hasta la Tarea 8.
- [ ] **Step 5: Commit** — `feat(ui): barra superior, dock de secciones y tarjetas de botones`

### Task 8: Cablear secciones, títulos y estado en la app

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt` (extraer `mainIdentity`)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileScreen.kt` (parámetro `canGoBack`)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailScreen.kt` (llama `ShellTitle(<título del juego>)`)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/AppNavigationTest.kt`, `home/HomeLogicTest.kt`

**Interfaces:**
- Consumes: todo lo anterior.
- Produces:
  - `fun mainIdentity(accounts: List<Account>): Account?`: la primera cuenta en el orden PSN, Steam, RA, Xbox. `buildHomeUi` la usa.
  - `ProfileScreen(…, canGoBack: Boolean = true)`: registra `PlatformBackHandler(canGoBack, onBack)`.
- Comportamiento en `AppContent`:
  - **Secciones activas:** `enabled` = `HOME`, `GAMES` y `ACCOUNTS`, más `PROFILES` si hay alguna cuenta vinculada.
  - **Raíz de cada sección:** `Home`, `Games`, `Accounts`. La de `PROFILES` es `Profile(<primera vinculada en el orden PSN, Steam, RA, Xbox>)`, o null si no hay ninguna.
  - **Al elegir `PROFILES`:** si la raíz de su pila es de una plataforma que ya no está vinculada, primero se hace `resetSection(PROFILES)`.
  - **Dock y L2/R2:** el clic del dock llama a `selectSection`. `onRootPadAction(onSection = { step -> stepSection(section, enabled, step)?.let(::select) })`.
  - **Foco recordado:** cambiar de sección **no** limpia `homeFocus`, `profileFocus` ni `lastOpened`. `switchTo` (al vincular → Cuentas, al desvincular → Inicio, «Ir a Cuentas») sí limpia lo de la sección destino, como hoy.
  - **Atrás en el perfil:** `onBack = { navigator.back() }` y `canGoBack = navigator.canGoBack`. En la raíz de Perfiles, B no hace nada. Abierto desde el Inicio, B vuelve al Inicio como hoy.
  - **Títulos:** `Inicio`, `Juegos`, `Juego` (que `GameDetailScreen` sustituye con `ShellTitle`), `Perfil · <platformLabel>`, `Cuentas` y `Vincular <platformLabel>`.
  - **Estado:** `shellStatus(syncStatusText, <máx de observeSyncStates>, rememberNow())`.
  - **Avatar:** `mainIdentity(accounts)?.avatarUrl`.
  - **Pantallas viejas:** todas las pantallas usan `legacyContent = true`.

- [ ] **Step 1: Pruebas que fallan**:
  - `HomeLogicTest.mainIdentityPrefersPsn`: con cuentas de Steam y PSN → la de PSN; con solo Xbox → Xbox; vacía → null.
  - En `AppNavigationTest`:
    - `backOnProfileAtStackRootGoesHome` se sustituye por `backAtProfilesSectionRootDoesNothing`: clic en `dockTag(PROFILES)` → `Profile(PSN)`; Esc → sigue en `Profile(PSN)` y `section == PROFILES`.
    - `railNavigationKeepsTheDocumentedInitialFocus` se sustituye por `switchingSectionsKeepsHomeFocus`: se enfoca la tarjeta de Steam, Ctrl+AvPág → `Games`, Ctrl+RePág → `Home`, y el foco está en `homeProfileTag(STEAM)`.
    - `sectionRemembersOpenGame` (nueva): Ctrl+AvPág → `Games`; `runOnIdle { nav.push(Dest.GameDetail(alfa)) }`; Ctrl+AvPág → `Profile(PSN)`; Ctrl+RePág → `GameDetail(alfa)`.
    - `leavingSectionDiscardsLinkFlow` (nueva): con aviso, «Volver a vincular» → `LinkPsn`; Ctrl+AvPág → `Games`; Ctrl+RePág → `Home`.
    - `profilesSectionSkipsUnlinkedPlatform` (nueva): dock Perfiles → `Profile(PSN)`; dock Inicio; `repo.clearPlatform(PSN)`; dock Perfiles → `Profile(STEAM)`.
    - Las demás pruebas de `AppNavigationTest` siguen igual y tienen que pasar.
  - Para mandar las teclas: `performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) } }` sobre el nodo enfocado.
- [ ] **Step 2:** `./gradlew :shared:ui:desktopTest --tests "dev.logros.ui.shell.AppNavigationTest" --tests "dev.logros.ui.home.HomeLogicTest"` → FAIL.
- [ ] **Step 3:** Implementar en `AppContent` y en los tres archivos.
- [ ] **Step 4:** `./gradlew :shared:ui:desktopTest` → **todo** PASS.
- [ ] **Step 5:** Deslizamiento al cambiar de sección. El contenido se anima con `AnimatedContent` según `section`: 220 ms, entra por la derecha si la sección nueva va después en el orden y por la izquierda si va antes. Los cambios dentro de una sección no se animan. Si alguna prueba de foco se vuelve inestable, cambiar el deslizamiento por un fundido de 150 ms. Volver a ejecutar `./gradlew :shared:ui:desktopTest` → todo PASS.
- [ ] **Step 6: Commit** — `feat(ui): navegación por secciones con L2/R2 y dock`

### Task 9: Verificación final

- [ ] **Step 1:** `./gradlew :shared:ui:desktopTest :shared:core:desktopTest :shared:data:desktopTest :androidApp:assembleDebug` → todo PASS y BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew :desktopApp:run`. Con Windows en modo claro y después en oscuro, comprobar y capturar:
  - la barra superior con título, estado, hora y avatar;
  - el dock con la sección marcada;
  - las tarjetas de botones;
  - el foco con degradado al moverse con el teclado;
  - Ctrl+RePág/AvPág cambia de sección y vuelve a donde estabas;
  - las pantallas viejas se leen dentro de su panel.
- [ ] **Step 3:** Entregar al dueño el APK de `androidApp/build/outputs/apk/debug/` para la comprobación de la Tarea 5 (paso 4) en la Thor, y anotar el resultado en este plan.

---

## Resultado de la ejecución (2026-11-25)

- Tareas 1–8 hechas y revisadas; revisión de la rama completa y una tanda de correcciones. `:shared:ui:desktopTest` 250 pruebas en verde; `:androidApp:assembleDebug` compila.
- Escritorio comprobado en modo oscuro. **Pendiente:** modo claro y la comprobación en la Thor (Tarea 5, paso 4; B en la raíz de Inicio y de Perfiles no cierra la app).
- Desviaciones: Cal Sans solo existe ya como fuente variable en google/fonts (se usa su instancia por defecto); `onAccent` pasó a tinta oscura `#101116` (el blanco no llegaba a 4,5:1 sobre el degradado), así que los botones primarios de Material de las pantallas viejas muestran texto oscuro; en Windows, mantener Ctrl+AvPág puede avanzar más de una sección (en Android no).

### Para los planes siguientes

- **4b (Detalle):** recordar pestaña, orden y logro enfocado al volver a un juego abierto en otra sección; atenuar lo no enfocado de un grupo (spec 7.1, no hecho en 4a); el área de contenido en la Thor baja a ~416 dp, la gráfica vieja del detalle tendrá scroll hasta que pase a la hoja de «Detalles».
- **Antes de 4c (Juegos):** `FramedIcon` usa el degradado de acento en la barra de progreso y en el relleno sin imagen, pero el degradado está reservado al foco; decidir un relleno sólido o del color de la plataforma.
- **Pequeños, cuando toque:** `LogrosBackground` sin `drawWithCache`; la nota de sincronización que sigue visible si empieza otra sincronización dentro de sus 10 s; al revincular otra cuenta de la misma plataforma no se poda un detalle abierto; la sección que sale sigue pudiendo recibir el foco un instante (sus teclas ya se ignoran).
