# Plan 5e — Pantalla de Perfiles y retirada de `LegacyPanel`

**Goal:** Rehacer la pantalla de Perfiles con el estilo del arte conceptual del dueño, integrar el arte de SteamGridDB en el expositor y la actividad reciente, pulir las pantallas de vinculación sobre `Logros.palette` y retirar por completo `LegacyPanel` y `LogrosColors`.

- **Banner superior:** fondo de la cuenta (en Steam, el video/imagen de perfil con `AnimatedBackground` pausado al salir de vista; en PSN, RA y Xbox, el avatar difuminado/tintado con el color de la plataforma o degradado), avatar grande con aro de plataforma, usuario, dato principal de la plataforma en grande y pastillas clave.
- **Métricas:** tarjetas `glass` con los datos de la plataforma acentuados con `Logros.palette.lineOf(platform)` (en PSN incluye el desglose de trofeos por tipo; en Steam, las insignias si existen).
- **Expositor de completista (Steam):** fila desplazable de `CoverCard` verticales (con arte de SteamGridDB y respaldo de carátula).
- **Actividad reciente:** panel `glass` con filas enfocables (portada/arte, título, detalle, progreso y dato extra en el color de la plataforma).
- **Retirada de legado:** las cuatro pantallas `Link*` pasan a mostrarse directamente sobre el tema activo (en tarjeta `glass`), y se eliminan `LegacyPanel`, `LogrosColors` y los componentes heredados sin uso (`Cover`, `PlatformBadge`, `TierCounts`).

**Architecture:** La lógica sigue siendo pura en `dev.logros.ui.profile` (`ProfileLogic`, `ProfileViewModel`), extendida con `GameArtRepository? = null`. Las piezas visuales nuevas viven en `dev.logros.ui.profile.parts` (`ProfileBanner`, `ProfileStats`, `ProfileShowcase`, `ProfileActivity`).

**Spec:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md` §4.5, `docs/superpowers/specs/2026-11-25-rediseno-ui-iisu-design.md` §7.6 y `docs/superpowers/specs/2026-11-24-plan-3b-inicio-perfiles-design.md`.

## Global Constraints

- Colores exclusivamente desde `Logros.palette` (modos Sistema/Claro/Oscuro + 6 acentos), cumpliendo contraste en los dos modos.
- El banner de perfil usa siempre paleta oscura (`paletteFor(dark = true, accent = Logros.palette.accent)`), igual que `FeaturedHero` y `DetailHero`, para mantener la legibilidad sobre el video/avatar difuminado en ambos modos.
- El video de Steam en el banner se pausa/desmonta cuando el banner sale de pantalla al hacer scroll (`videoPlaying`).
- Navegación 100 % usable con D-pad: foco inicial en la primera fila de actividad (o primer elemento del expositor si no hay actividad; o en el banner si no hay juegos), foco restaurado al volver de un juego, L1/R1 cambian de plataforma sin apilar, y `B` nunca cierra la app (en la raíz de Perfiles no hace nada; abierto desde Inicio vuelve al Inicio).
- Textos y commits en español, sin atribuciones. La UI solo pide a la red imágenes y el video de fondo de Steam.

## Review Focus

- **Sin juegos en el perfil:** el foco inicial cae en el banner (`profile-header`) como parada única y se puede bajar con D-pad a las estadísticas sin quedar atrapado ni perder el foco.
- **Pantallas compactas (960×540 y 640×360):** banner, métricas, expositor y actividad son alcanzables con D-pad y traen el halo entero a la vista (`bringIntoViewWithHalo`).
- **Modo claro y modo oscuro:** todo el contenido fuera del banner sigue `Logros.palette` (fondo claro u oscuro, tarjetas `glass`, contraste ≥ 4,5:1); el banner conserva contraste sobre el arte.
- **Sin `LegacyPanel` ni `LogrosColors`:** todas las pantallas (`Home`, `Games`, `GameDetail`, `Profile`, `Settings`, `Link*`) usan `LogrosTheme` y `Logros.palette`.

---

### Task 1: Datos de Perfiles con arte y estadística principal

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt`, `ProfileViewModel.kt`, `AppRoot.kt` (pasar `artRepo` a `ProfileViewModel`)
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/profile/ProfileLogicTest.kt`

**Interfaces:**
- `ShowcaseUi` añade `coverArtUrl: String? = null` (`portraitThumbUrl ?: portraitUrl`) y `percent: Double? = 100.0`.
- `ActivityRowUi` añade `coverArtUrl: String? = null` (`portraitThumbUrl ?: portraitUrl`) y `percent: Double? = null` (calculado sobre `allProgress()` si tiene total > 0).
- `ProfileUi` añade `primaryStat: StatUi?` para el dato principal destacado en el banner:
  - Steam: nivel (`"Nv. <n>"` o `"<n>"` + `"Nivel de Steam"` si hay nivel).
  - PSN: nivel (`"<n>"` + `"Nivel de trofeos"` si hay nivel).
  - RA: puntos hardcore (`TotalPoints` formateado + `"Puntos (hardcore)"`).
  - Xbox: gamerscore (`gamerscore` formateado + `"Gamerscore"`).
- `buildProfileUi(account, games, zone, artByGame: Map<GameKey, GameArt> = emptyMap())`.
- `ProfileViewModel(repo, platform, scope, zone = TimeZone.currentSystemDefault(), artRepo: GameArtRepository? = null)`.

### Task 2: Piezas visuales de Perfiles y pantalla rediseñada

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/parts/ProfileBanner.kt`, `ProfileStats.kt`, `ProfileShowcase.kt`, `ProfileActivity.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileScreen.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/profile/ProfileScreenTest.kt`

**Interfaces:**
- `PROFILE_HEADER_TAG = "profile-header"`, `PROFILE_STATS_TAG = "profile-stats"`, `PROFILE_TROPHIES_TAG = "profile-trophies"`, `PROFILE_VIDEO_TAG = "profile-hero-video"`.
- Se conservan `SHOWCASE_TITLE`, `ACTIVITY_TITLE`, `TROPHIES_TITLE`, `PROFILE_HINTS`, `profileActivityTag(key)` y `profileShowcaseTag(key)`.
- `ProfileBanner`: escenario oscuro; fondo con `AnimatedBackground` (Steam) o avatar difuminado + degradado del color de plataforma (PSN/RA/Xbox); avatar grande con aro + `PlatformTag`, usuario, pastillas de subdatos y dato principal en grande (con barra de progreso de nivel en PSN).
- `ProfileStats`: tarjetas `glass` responsivas con las métricas y, en PSN, tarjeta `glass` de `Trofeos` con `palette.platinum/gold/silver/bronze`.
- `ProfileShowcase`: `LazyRow` con `widenBy(EdgeRoom)` de `CoverCard` verticales para los juegos completados de Steam.
- `ProfileActivity`: `GlassPanel` con filas enfocables de juegos recientes, portada/arte redondeado, título, detalle, barra/progreso y `extra` en `palette.lineOf(platform)`.

### Task 3: Pantallas de vinculación en tarjeta `glass` y retirada de `LegacyPanel`

**Files:**
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt` (eliminar `LegacyPanel` y condicional `redesigned`)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkScreen.kt`, `SteamLinkScreen.kt`, `PsnLinkScreen.kt`, `XboxLinkScreen.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt` (retirar `LegacyPanel`)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/components/ProgressBar.kt`, `ProgressRing.kt` (usar `Logros.palette`)
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/LogrosTheme.kt` (retirar `LogrosColors`)
- Delete: `shared/ui/src/commonMain/kotlin/dev/logros/ui/components/Cover.kt`, `PlatformBadge.kt`, `TierCounts.kt`
- Modify: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/AppShellTest.kt`, `shared/ui/src/desktopTest/kotlin/dev/logros/ui/theme/ThemeTest.kt`

### Task 4: Verificación completa

- [x] Ejecutar `:shared:ui:desktopTest` (377 pruebas en verde), `:shared:data:desktopTest`, `:shared:core:desktopTest`, `:shared:connectors:steamgriddb:desktopTest`, `:desktopApp:compileKotlinJvm` y `:androidApp:assembleDebug`.
- [x] Verificar visualmente Perfiles (Steam, PSN, RA) en oscuro y claro a `1280×720`, `960×540` y `640×360` con capturas desechables.
- [x] Anotar el resultado al final de este documento y del Plan 5d, y actualizar `docs/superpowers/handoff-rediseno-frontend.md`.

---

## Resultado

- Implementado en la rama `feat/plan-5e-perfiles` (a partir de `5ddebaf`).
- `ProfileScreen` rediseñada con `ProfileBanner`, `ProfileStats`, `ProfileShowcase` (`CoverCard`) y `ProfileActivity`, con arte de `GameArtRepository` y pausa del video de Steam al salir de vista.
- Las cuatro pantallas `Link*` (`RaLinkScreen`, `SteamLinkScreen`, `PsnLinkScreen`, `XboxLinkScreen`) envueltas en tarjeta `glass` usando `Logros.palette` y `Logros.type`.
- Retirados por completo `LegacyPanel`, `LogrosColors` y los componentes heredados sin uso (`Cover`, `PlatformBadge`, `TierCounts`).
- Pendiente de prueba manual del dueño en escritorio (`:desktopApp:run`) y AYN Thor antes de integrar a `main`.
