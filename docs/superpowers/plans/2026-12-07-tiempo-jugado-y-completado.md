# Tiempo jugado y tiempo de completado — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Descargar las horas jugadas de PSN y Xbox, y mostrar en el listado y la ficha de Windows y Android las horas jugadas junto a "Platino en X" / "Completado en X".

**Architecture:** El core (Rust) aporta datos: horas en `Game.playtime_minutes` (ya persistido con `COALESCE`) desde los conectores de PSN y Xbox, y un campo nuevo `last_unlock_at` en `GameListEntry`. Cada app amplía su lógica de presentación existente (`Format.Completion`), con las mismas reglas y pruebas en C# y Kotlin.

**Tech Stack:** Rust (rusqlite, serde, async-trait, uniffi 0.32), C# .NET 10 / WinUI (uniffi-bindgen-cs), Kotlin Multiplatform + Compose.

**Spec:** `docs/superpowers/specs/2026-12-07-tiempo-jugado-y-completado-design.md`

## Global Constraints

- Rama `feat/tiempo-jugado` desde `main`. Las tareas de Android (Task 6) empiezan solo después de que el PR #3 (`feat/android-paridad-windows`) se fusione en `main` y la rama se rebase sobre él; si no se ha fusionado, el controlador para y avisa al dueño.
- Commits en español, autor `Juan Bossa <juanseb100@gmail.com>`, **sin** líneas `Co-Authored-By`; sin `push`.
- Código, comentarios y textos de interfaz en español, siguiendo el estilo de cada archivo.
- `ConnectorError` y los `tracing::warn!` nunca llevan URLs, claves, tokens ni ids de cuenta.
- Ningún fallo al pedir horas (HTTP, 401/403, JSON) puede hacer fallar la sincronización: se registra un aviso y el juego se queda sin horas nuevas.
- Sin dato o con 0 minutos no se muestra texto de horas (nunca "0,0 h").
- Rust: `cargo fmt --check` y `cargo clippy --workspace --all-targets --all-features -- -D warnings` limpios (ejecutar desde `core/`).
- Datos reales confirmados por la sonda del 2026-12-07 (cuentas del dueño):
  - PSN gamelist: `GET https://m.np.playstation.com/api/gamelist/v2/users/me/titles?categories=ps4_game,ps5_native_game&limit=200&offset=N`; raíz `titles`, `totalItemCount`, `nextOffset` (ausente en la última página); por título `titleId`, `name`, `category` (`ps4_game` | `ps5_native_game` | `unknown`), `playDuration` (`PT37H46M13S`, `PT36M29S`, `PT59M`, `PT1H19S`, `PT6S`, `PT0S`).
  - PSN mapa: `GET https://m.np.playstation.com/api/trophy/v1/users/me/titles/trophyTitles?npTitleIds=A,B,C,D,E` → `{"titles":[{"npTitleId":"…","trophyTitles":[{"npCommunicationId":"…", …}]}]}`. **Máximo 5 ids por llamada** (con 10 devuelve 400). `CUSA02320_00` (colección Uncharted) devuelve **dos** listas.
  - Xbox: `POST https://userstats.xboxlive.com/batch`, `x-xbl-contract-version: 2`, cuerpo `{"arrangebyfield":"xuid","xuids":["<xuid>"],"groups":[],"stats":[{"name":"MinutesPlayed","titleId":"<id>"}, …]}`. Una sola petición con 113 títulos funcionó. Respuesta `{"groups":[],"statlistscollection":[{"arrangebyfield":"xuid","arrangebyfieldid":"…","stats":[{"xuid":"…","scid":"…","titleid":"1810924247","name":"MinutesPlayed","type":"Integer","value":"8","properties":{}}]}]}`. Títulos sin dato: o no aparecen o traen `value` vacío/ausente. Los de 360 no devuelven nada.

## Decisiones del controlador posteriores al diseño (actualizar el spec en la Task 1)

1. El mapa PSN `titleId → [npCommunicationId]` se guarda en el `SecretStore` existente bajo la clave `psn.titleMap` (JSON), mediante un trait nuevo inyectado al conector, en vez de una tabla nueva: los conectores no tienen acceso al `Store` y el mapa no cambia nunca. Solo se consultan los `titleId` que no están en el mapa; un `titleId` sin listas se guarda con lista vacía para no repetirlo.
2. Xbox: como el lote acepta toda la biblioteca, en cada sincronización se piden los minutos de **todos** los títulos no-360 en lotes de 100. Sustituye a "solo los que avanzaron" del diseño: es más simple y siempre está al día.

## Review Focus

1. PSN con lista de juegos privada o caída (403/500 en gamelist o en el mapa) → la sync de PSN termina bien, los juegos quedan sin horas nuevas y las guardadas no se borran. Prueba en Task 2.
2. Un `titleId` que mapea a dos listas (colección) → ninguna de las dos recibe horas; dos `titleId` (PS4 y PS5) a la misma lista → se suman. Prueba en Task 2.
3. Xbox con título ausente en la respuesta, `value` vacío o no numérico, y títulos de 360 → sin horas y los 360 nunca se piden. Prueba en Task 3.
4. Desbloqueos con fecha desconocida (`unlocked_at = 0`, `UNKNOWN_UNLOCK_TIME`) → no cuentan para `last_unlock_at` ni para el tiempo de completado. Pruebas en Task 1 y Task 4/5.
5. Horas a 0 (`PT6S`, `PT0S`) → no se muestra texto de horas en fila ni ficha. Pruebas en Task 4/5.

---

### Task 1: `last_unlock_at` en el listado de juegos (store + FFI)

**Files:**
- Modify: `core/crates/store/src/repo.rs` (CTE `unlock_agg` ~línea 82; `SELECT` principal; fila cruda ~línea 1534; lectura `r.get(..)` ~línea 625; construcción ~línea 710)
- Modify: `core/crates/store/src/types.rs:116-139` (`GameListEntry`)
- Modify: `core/crates/ffi/src/types.rs:629-670` (`GameListEntry` y su `From`)
- Modify: `core/crates/store/tests/game_list_equivalence.rs` si compara campos uno a uno
- Modify: `docs/superpowers/specs/2026-12-07-tiempo-jugado-y-completado-design.md` (añadir las dos "Decisiones del controlador" de arriba)
- Test: `core/crates/store/tests/repository.rs`, `core/crates/ffi/tests/` (el que ya cubre `GameListEntry`)

**Interfaces:**
- Produces: `store::GameListEntry.last_unlock_at: Option<Timestamp>` — desbloqueo más reciente con fecha conocida (`unlocked_at > 0`) de **cualquier** grupo; `ffi::GameListEntry.last_unlock_at_ms: Option<i64>` (último campo nuevo tras `last_base_unlock_at_ms`).

- [ ] **Step 1: Prueba que falla** — `game_list_reports_last_unlock_across_groups` en `core/crates/store/tests/repository.rs`: juego con grupo base (desbloqueos en t=1000 y t=2000) y un grupo DLC (desbloqueo en t=5000 y otro con `unlocked_at = 0`). Afirmar `last_base_unlock_at == Some(t2000)` y `last_unlock_at == Some(t5000)`. Segundo caso en la misma prueba: juego cuyo único desbloqueo tiene fecha 0 → `last_unlock_at == None`.
- [ ] **Step 2:** `cargo test -p logros-store game_list_reports_last_unlock_across_groups` → FAIL (campo inexistente).
- [ ] **Step 3:** Añadir `MAX(CASE WHEN unlocked_at > 0 THEN unlocked_at END) AS last_unlock_at` a `unlock_agg`, seleccionarlo como `ua.last_unlock_at` y propagarlo con `opt_from_ms`. Ajustar los índices `r.get(n)` posteriores. Añadir el campo a `ffi::GameListEntry` con `opt_ts_to_ms`.
- [ ] **Step 4:** `cargo test -p logros-store -p logros-ffi` → PASS; `cargo clippy --workspace --all-targets --all-features -- -D warnings` limpio.
- [ ] **Step 5: Commit** — `feat(core): expone el último desbloqueo de cualquier grupo en el listado`

### Task 2: Horas jugadas de PSN

**Files:**
- Create: `core/crates/connectors/psn/src/playtime.rs` (parseo de `playDuration`, agregación por lista)
- Create: `core/crates/connectors/psn/src/title_map.rs` (trait `PsnTitleMapStore` + `MemoryPsnTitleMapStore`)
- Modify: `core/crates/connectors/psn/src/api.rs` (DTOs y métodos nuevos)
- Modify: `core/crates/connectors/psn/src/connector.rs` (`PsnConnector::new` y `fetch_games`)
- Modify: `core/crates/connectors/psn/src/lib.rs` (exportar trait y memoria)
- Modify: `core/crates/app/src/factory.rs:55-60,107-113` (firma `psn`), `core/crates/app/src/secrets.rs` (impl sobre `SecretStore`, clave `psn.titleMap` en `secret_keys`), `core/crates/app/src/sources.rs:45-49`, `core/crates/app/src/link.rs:~256` (usar `MemoryPsnTitleMapStore`), `core/crates/connectors/psn/src/auth.rs:~190`
- Modify: fakes `core/crates/app/tests/common/mod.rs:~446`, `core/crates/ffi/tests/common/mod.rs:~579`
- Create fixtures: `core/fixtures/psn/played_titles.json`, `core/fixtures/psn/title_map.json` (los genera el controlador desde la sonda, anonimizados, antes de lanzar la tarea; ver nota)
- Test: `core/crates/connectors/psn/src/playtime.rs` (unitarias), `core/crates/connectors/psn/tests/games.rs`, `core/crates/app/tests/` (secretos)

**Nota para el controlador (antes de delegar):** copiar de `scratchpad/probe/out/psn_gamelist.json` y `psn_title_map.json` un subconjunto pequeño y anónimo cuyos `npCommunicationId` coincidan con los de `core/fixtures/psn/trophy_titles_1.json`/`_2.json`: un título simple, dos `titleId` (PS4 + PS5) que van a la misma lista, un `titleId` que va a dos listas, y uno sin listas. Sin `imageUrl`, `media` ni ids de cuenta.

**Interfaces:**
- Produces:
  - `pub fn parse_play_duration(raw: &str) -> Option<i32>` — minutos enteros (redondeo hacia abajo) de una duración ISO 8601 `PT[nH][nM][nS]` (admitir también `P[nD]T…`); cadena mal formada o vacía → `None`; `PT0S`/`PT6S` → `Some(0)`; saturar a `i32::MAX`.
  - `#[async_trait] pub trait PsnTitleMapStore: Send + Sync { async fn load(&self) -> HashMap<String, Vec<String>>; async fn save(&self, map: HashMap<String, Vec<String>>); }` y `pub struct MemoryPsnTitleMapStore` (con `new(initial: HashMap<…>)`).
  - `PsnConnector::new(http: ApiClient, tokens: Arc<dyn PsnTokenStore>, titles: Arc<dyn PsnTitleMapStore>, clock: Arc<dyn Clock>)`.
  - `ConnectorFactory::psn(&self, tokens: Arc<dyn PsnTokenStore>, titles: Arc<dyn PsnTitleMapStore>) -> Arc<dyn PlatformConnector>`.
  - `secret_keys::PSN_TITLE_MAP = "psn.titleMap"`; `pub struct SecretPsnTitleMap(pub Arc<dyn SecretStore>)` que lee/escribe el JSON (JSON ilegible → mapa vacío; error de escritura → `tracing::warn!` sin detalles).
  - En `PsnApi`: `played_titles(&self) -> Result<Vec<PsnPlayedTitleDto>, ConnectorError>` (todas las páginas, `limit=200`, sin cabecera de idioma de trofeos) y `title_lists(&self, title_ids: &[String]) -> Result<HashMap<String, Vec<String>>, ConnectorError>` (≤ 5 ids; `debug_assert!`).

- [ ] **Step 1: Pruebas unitarias de `parse_play_duration`** — `PT37H46M13S`→2266, `PT36M29S`→36, `PT59M`→59, `PT1H19S`→60, `PT6S`→0, `PT0S`→0, `P1DT2H`→1560, `""`→None, `"37:46"`→None, `"PT"`→None.
- [ ] **Step 2: Pruebas de integración en `tests/games.rs`** (con `MockTransport`, enrutar `/gamelist/v2/users/me/titles` → `played_titles.json` y `/users/me/titles/trophyTitles` → `title_map.json`):
  - `fetch_games_sets_psn_playtime_from_gamelist`: el título simple trae sus minutos; los dos `titleId` de la misma lista se suman; la lista ligada a la colección (dos listas) queda en `None`; los juegos sin entrada en el gamelist quedan en `None`.
  - `fetch_games_only_maps_unknown_title_ids`: con `MemoryPsnTitleMapStore` precargado con todos los ids → ninguna petición a `trophyTitles?npTitleIds`; sin precargar → peticiones con ≤ 5 ids cada una, y el almacén guarda el mapa (incluido el id sin listas con `vec![]`).
  - `fetch_games_survives_playtime_failures`: gamelist responde 403 → `fetch_games` devuelve `Ok` con todos los juegos y `playtime_minutes == None`; igual con 500 en el mapa.
- [ ] **Step 3:** `cargo test -p logros-connector-psn` → FAIL.
- [ ] **Step 4:** Implementar. En `fetch_games`, tras construir los resúmenes: pedir gamelist → resolver ids desconocidos en lotes de 5 → guardar el mapa si cambió → sumar minutos por `npCommunicationId` usando solo `titleId` con exactamente una lista → asignar `summary.game.playtime_minutes`. Cualquier error en este bloque: `tracing::warn!` con el tipo de error (como `error_kind` en `api.rs`) y devolver los resúmenes sin horas; conservar en el mapa lo resuelto antes del fallo.
- [ ] **Step 5:** Cablear factory, sources, link y fakes; prueba en `core/crates/app/tests/` `secret_psn_title_map_round_trips` (guardar y leer; JSON corrupto → vacío).
- [ ] **Step 6:** `cargo test --workspace` → PASS; fmt y clippy limpios.
- [ ] **Step 7: Commit** — `feat(psn): descarga las horas jugadas desde la lista de juegos`

### Task 3: Horas jugadas de Xbox

**Files:**
- Modify: `core/crates/connectors/xbox/src/api.rs` (DTOs + `minutes_played`; `request` ya admite cualquier `HttpRequest`, usar `HttpRequest::post_json`)
- Modify: `core/crates/connectors/xbox/src/connector.rs` (`fetch_games`)
- Create fixture: `core/fixtures/xbox/minutes_played.json` (el controlador lo genera desde `scratchpad/probe/out/xbox_batch_m5.json`, con `titleid` de `core/fixtures/xbox/title_history.json` y xuid falso)
- Test: `core/crates/connectors/xbox/tests/games.rs`

**Interfaces:**
- Produces: `XboxApi::minutes_played(&self, title_ids: &[String]) -> Result<HashMap<String, i32>, ConnectorError>` — una petición `POST {USERSTATS}/batch` con contrato `"2"`; clave = `titleid` de la respuesta; ignora stats sin `value` numérico o negativos.
- Constante: `const XBOX_USERSTATS_BASE: &str = "https://userstats.xboxlive.com";`, `const MINUTES_BATCH: usize = 100;`

- [ ] **Step 1: Pruebas** en `tests/games.rs`:
  - `fetch_games_sets_xbox_minutes_played`: dos títulos modernos con `value` "8" y "34" → `Some(8)`, `Some(34)`; un tercero ausente de la respuesta → `None`; uno con `value: ""` → `None`.
  - `fetch_games_never_requests_360_minutes`: el cuerpo JSON de la petición a `/batch` (`HttpRequest::json_body`) no contiene los `titleId` de títulos 360, y su `xuids` es el xuid de la sesión.
  - `fetch_games_batches_minutes_by_100`: 230 títulos modernos → 3 peticiones a `/batch` con 100, 100 y 30 stats.
  - `fetch_games_survives_userstats_failure`: `/batch` responde 500 → `Ok` con todos los juegos sin horas.
- [ ] **Step 2:** `cargo test -p logros-connector-xbox` → FAIL.
- [ ] **Step 3:** Implementar en `fetch_games`: tras `map_xbox_game`, ids de `known` con `!is_360`, lotes de `MINUTES_BATCH`, asignar minutos; errores → `tracing::warn!` sin detalles y seguir con el lote siguiente.
- [ ] **Step 4:** `cargo test --workspace` → PASS; fmt y clippy limpios.
- [ ] **Step 5: Commit** — `feat(xbox): descarga los minutos jugados desde las estadísticas de usuario`

### Task 4: Windows — completado total y horas en listado y ficha

**Files:**
- Modify: `apps/windows/src/Logros.Presentation/Common/Format.cs:10-12,90-119`
- Modify: `apps/windows/src/Logros.Presentation/Games/GameListLogic.cs:57-72,120-145` (`GameRowUi`, `ToRowUi`)
- Modify: `apps/windows/src/Logros.Presentation/Games/GameDetailLogic.cs:~80-90,~270-310` (`DetailHeader`)
- Modify: `apps/windows/src/Logros.App/Views/GamesPage.xaml:~64-66` y `GamesPage.xaml.cs:228-232`
- Modify: `apps/windows/src/Logros.App/Views/GameDetailPage.xaml(.cs)` (~línea 117-119)
- Revisar: `apps/windows/src/Logros.Presentation/Profile/ProfileLogic.cs:248` (usa `fila.CompletionText`; debe seguir compilando con la regla nueva)
- Test: `apps/windows/tests/Logros.Presentation.Tests/FormatTests.cs`, `GameListLogicTests.cs`, `GameDetailLogicTests.cs`

**Interfaces:**
- Consumes: `GameListEntry.LastUnlockAtMs` (Task 1; el binding C# se regenera solo al compilar `Logros.Core`).
- Produces (en `Format`):
  - `CompletionKind` gana `All`; etiquetas: `Platinum`→"Platino", `Full`→"100% base", `All`→"Completado", `RaCompleted`/`RaMastered` sin cambios.
  - `public static Completion? FullCompletion(Progress @base, Progress dlc, RaGameAward? raAward, long? firstUnlockAtMs, long? lastUnlockAtMs)` — `null` si hay `raAward`, si `base.Total == 0`, si falta algún desbloqueo de base o DLC, si alguna fecha falta o si `lastUnlockAtMs < firstUnlockAtMs`.
  - `public sealed record CompletionTexts(string? Row, string? Primary, string? Secondary)` y `public static CompletionTexts Completions(Progress @base, Progress dlc, long? platinumAtMs, RaGameAward? raAward, long? firstUnlockAtMs, long? lastBaseUnlockAtMs, long? lastUnlockAtMs)`.
  - `public static string? PlaytimeText(int? minutes)` → `null` si `minutes` es `null` o `<= 0`; si no, `"{FormatOneDecimal(minutes/60.0)} h jugadas"`.
  - `GameRowUi` gana `string? PlaytimeText = null`; `DetailHeader` gana `string? SecondaryCompletionText = null`.

Regla (copiar tal cual en Kotlin, Task 5):

```
base  = Completion(...)                     // existente
full  = FullCompletion(...)
showFull = full != null && (dlc.Total > 0 || base?.Kind != Platinum)
Row       = showFull ? text(full) : (base != null && base.Kind != Full ? text(base) : null)
Primary   = showFull ? text(full) : (base != null ? text(base) : null)
Secondary = showFull && base?.Kind == Platinum ? text(base) : null
```

- [ ] **Step 1: Pruebas de `Format`** (`FormatTests.cs`), con duraciones fijas y `FormatDurationEs`:
  - `Reanimal_PlatinoYDlcCompletos_MuestraCompletado`: platino a los 10 días, DLC completo a los 20 → `Row == "Completado en 2 semanas, 6 días"`, `Secondary == "Platino en 1 semana, 3 días"`.
  - `Sekiro_PlatinoSinDlc_MuestraPlatino`: → `Row == Primary == "Platino en …"`, `Secondary == null`.
  - `LittleMisfortune_SinPlatinoCompleto_MuestraCompletado`: base 15/15, sin DLC, sin platino → `Row == "Completado en …"`.
  - `BaseCompletaDlcPendiente_SinPlatino_SoloFicha`: → `Row == null`, `Primary == "100% base en …"`.
  - `PlatinoConDlcPendiente_MuestraPlatino`: → `Row == "Platino en …"`, `Secondary == null`.
  - `Ra_NoUsaCompletadoTotal`: premio `Mastered` y subsets completos → `Row == "Masterizado en …"`, `Secondary == null`.
  - `FechasDesconocidas_SinTexto`: `firstUnlockAtMs == null` → los tres `null`.
  - `PlaytimeText`: `null`→null, `0`→null, `30`→"0,5 h jugadas", `2538`→"42,3 h jugadas".
- [ ] **Step 2:** `GameListLogicTests`: `ToRowUi` rellena `CompletionText` con `Row` y `PlaytimeText` desde `Game.PlaytimeMinutes`. `GameDetailLogicTests`: la cabecera usa `Primary`/`Secondary` (calculando `lastUnlockAtMs` desde todos los logros ganados con fecha conocida) y `PlaytimeText` no aparece con 0 minutos.
- [ ] **Step 3:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → FAIL.
- [ ] **Step 4:** Implementar. En `GamesPage`, `EtiquetasAdicionales`/`MostrarEtiquetas` reciben también las horas y las unen en el orden puntos · completado · horas · DLC. En la ficha, mostrar `SecondaryCompletionText` junto a `CompletionText` con el mismo estilo (`MostrarTexto`), La ficha conserva su texto de horas actual ("42,3 h de juego" / chip "Tiempo de juego"); solo cambia su umbral de `>= 0` a `> 0`.
- [ ] **Step 5:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → PASS; `dotnet build apps/windows/src/Logros.App/Logros.App.csproj -p:Platform=x64` → 0 advertencias, 0 errores.
- [ ] **Step 6: Commit** — `feat(windows): muestra horas jugadas y tiempo de completado total`

### Task 5: Verificación manual en Windows (controlador)

- [ ] Ejecutar la app de Windows, sincronizar PSN y Xbox con las cuentas reales y comprobar: horas en filas de PSN/Xbox/Steam/RA; Reanimal "Completado en 2 semanas, 6 días" (la cifra de PSNProfiles), Sekiro "Platino en 5 años, 6 meses", la colección Uncharted sin horas; ficha con los dos tiempos.
- [ ] Revisar el registro (`%APPDATA%\logros\logs`) sin avisos nuevos salvo los esperados, y sin tokens ni ids.

### Task 6: Android — mismo comportamiento (tras fusionar el PR #3)

**Precondición:** PR #3 fusionado; `git rebase main` en `feat/tiempo-jugado` sin conflictos.

**Files:**
- Modify: `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/repo/AchievementRepository.kt` (`GameListEntry` gana `lastUnlockAt: Instant?`), `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/Mappers.kt` (~línea 358)
- Modify: `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt:~92-130`
- Modify: `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListLogic.kt` (`GameRowUi`, `toRowUi`), `GameDetailLogic.kt` (`DetailHeader`, ~línea 240 y ~284-315)
- Modify: el composable de la fila del listado que pinta `pointsText`/`completionText`/`dlcText`, y `parts/DetailHero.kt` / `parts/GameInformation.kt`
- Test: `apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/FormatTest.kt`, `GameListLogicTest.kt`, `GameDetailLogicTest.kt`; `apps/android/core-bindings/src/desktopTest/.../RustCoreTest.kt` (mapeo del campo)

**Interfaces:** las mismas de la Task 4 en Kotlin: `CompletionKind.ALL`, `fullCompletion(base, dlc, raAward, firstUnlockAt, lastUnlockAt): Completion?`, `data class CompletionTexts(val row: String?, val primary: String?, val secondary: String?)`, `completions(base, dlc, platinumAt, raAward, firstUnlockAt, lastBaseUnlockAt, lastUnlockAt): CompletionTexts`, `playtimeText(minutes: Int?): String?`; `GameRowUi.playtimeText: String? = null`; `DetailHeader.secondaryCompletionText: String? = null`. Misma regla y mismas etiquetas.

- [ ] **Step 1:** Portar las pruebas de la Task 4 (mismos nombres en camelCase, mismos valores esperados) a `FormatTest.kt`, `GameListLogicTest.kt`, `GameDetailLogicTest.kt`; prueba de mapeo de `lastUnlockAtMs` en `RustCoreTest.kt`.
- [ ] **Step 2:** `cd apps/android; .\gradlew.bat :core-bindings:desktopTest :shared:ui:desktopTest --console=plain` → FAIL.
- [ ] **Step 3:** Implementar; en la fila, unir puntos · completado · horas · DLC como en Windows.
- [ ] **Step 4:** `.\gradlew.bat :core-bindings:desktopTest :shared:ui:desktopTest :androidApp:assembleDebug --console=plain` → BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** — `feat(android): muestra horas jugadas y tiempo de completado total`

### Task 7: Verificación en el emulador (controlador)

- [ ] Instalar el APK en `Pixel_7`, vincular o usar la cuenta existente, sincronizar y comprobar las mismas filas y fichas que en la Task 5; `logcat` sin `FATAL`/`AndroidRuntime` de la app.
