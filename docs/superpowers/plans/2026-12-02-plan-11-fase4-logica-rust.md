# Plan 11 — Fase 4: lógica en Rust (`logros-metrics`, `logros-sync`, preferencias)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Portar a Rust las métricas y estadísticas puras (`logros-metrics`), los ajustes y preferencias del usuario (`logros-store`) y el motor de sincronización con su fase de arte de SteamGridDB (`logros-sync`), con paridad de pruebas con el core Kotlin.

**Architecture:** `logros-metrics` son funciones puras sobre `logros-model` (sin E/S); las estadísticas reciben la zona horaria como parámetro genérico `chrono::TimeZone`. Los ajustes son una tabla clave/valor (`app_setting`) que ya existe en el esquema v6; `Store` gana lectura/escritura de ajustes y las preferencias tipadas encima. `logros-sync` define *puertos* (traits) para lo que el motor necesita —fuentes de conectores/arte, repositorio, repositorio de arte, escritor de ajustes— y los implementa para `Store`; así las pruebas pueden envolver un `Store` real con fallos inyectados, como hace Kotlin con `AchievementRepository by real`. El estado observable del motor (`progress`, `run_snapshot`, `is_syncing`) vive en canales `tokio::sync::watch`; la exclusión mutua es un `tokio::sync::Mutex` y las peticiones de parada un contador atómico.

**Tech Stack:** Rust 1.100 (edición 2024); `chrono` (rasgo `TimeZone`, `FixedOffset`, `NaiveDate`), `tokio` (`sync`, `time`, `macros`, `rt`), `async-trait`, `serde_json`; `logros-http::Clock` para reloj y esperas.

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 4 de §8; §3 invariantes; §5 dependencias entre crates; §6.1 sincronización única y progreso). Lista de paridad: `docs/paridad-core-rust.md`.

## Global Constraints

- Fuente de verdad del comportamiento (rutas relativas a `apps/android/shared/`):
  - Métricas: `core/src/commonMain/kotlin/dev/logros/core/metrics/{DurationFormat,Metrics,PsnLevel,Stats}.kt` y sus 4 suites en `core/src/commonTest/…/metrics/`.
  - Ajustes: `data/src/commonMain/kotlin/dev/logros/data/settings/{SettingsStore,UserPreferences}.kt`, suites `SqlSettingsStoreTest.kt` y `UserPreferencesRepositoryTest.kt`.
  - Sincronización: `data/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt`, suites `SyncEngineTest.kt` (31), `SyncEngineArtTest.kt` (14) y la 4.ª prueba de `data/…/repo/StatsQueriesTest.kt` (`syncEngineSavesProfileSnapshotWithoutDuplicatesWhenUnchanged`).
- Cada `@Test` de Kotlin se porta con el mismo nombre en `snake_case` y las mismas aserciones. Toda prueba que no se pueda portar tal cual se anota como **Sustituida** o **No aplica** (con motivo) en `docs/paridad-core-rust.md`.
- Dependencias (§5): `logros-metrics` solo depende de `logros-model` (+ `chrono`). `logros-sync` depende de conectores, `logros-store`, `logros-metrics`, `logros-model` y además de `logros-http` (solo para el rasgo `Clock`). Ningún crate de esta fase depende de `uniffi`.
- `Progress` es `logros_model::Progress` (ya existe con `percent()`); `logros-metrics` no define otro.
- Constantes que fija Kotlin, copiadas tal cual: `MAX_RETRIES = 3`, `NETWORK_RETRIES = 2`, `MAX_WAIT = 60 s`, espera por defecto ante `RateLimited` sin cabecera `2^intento` s (2, 4, 8), espera de red `2^intento` s (2, 4), `ART_LIMIT = 40`, `ART_PACING = 250 ms`, `ART_MAX_FAILURES_IN_A_ROW = 3`, `ART_RETRY_NOT_FOUND` y `ART_RETRY_FAILED` (ya en `logros-store`), `RAREST_LIMIT = 5`, categoría `"Otras"`, `MAX_STEAM_SHOWCASE = 4`, claves `"sync.interval"`, `"profile.primary_platform"`, `"profile.steam.showcase"`, `ArtStatus::SETTING_KEY = "sgdb.status"`.
- Ningún error que salga del motor lleva texto de la BD ni de la API más allá de lo que Kotlin ya permite (`Unauthorized(msg)` del conector). Un error de almacenamiento se reporta como `ConnectorError::Unexpected("StoreError")`.
- El futuro de `SyncEngine::sync_all` y `sync_art_only` debe ser `Send` (la fachada de la fase 5 lo ejecuta en un runtime multihilo) y `SyncEngine` debe ser `Send + Sync`.
- Soltar (*drop*) el futuro de `sync_all` equivale a la cancelación de Kotlin: debe dejar `is_syncing = false`, `run_snapshot.running = false`, `active_platform = None`, `art.active = false` y `progress = (None, 0, 0)` (usar un guardia con `Drop`), y liberar el mutex.
- Lints del workspace intactos (`unwrap_used`/`expect_used` denegados fuera de pruebas; `#![forbid(unsafe_code)]`). Nada de `panic!`/indexación que pueda fallar en código de producción.
- Cada tarea termina con `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings` y `cargo fmt --check` en verde (desde `core/`).
- Commits en español, sin líneas de atribución (sin `Co-Authored-By`). Sin `push`.

## Review Focus

1. **Cancelación por *drop* a mitad de detalle:** soltar `sync_all` mientras un conector espera deja el snapshot en reposo y la siguiente `sync_all` corre normalmente (la prueba Kotlin solo mira `is_syncing`). → prueba `dropping_sync_all_resets_snapshot_and_releases_lock` en la Task 4.
2. **Zona horaria distinta de UTC en estadísticas:** un desbloqueo a las `2026-03-01T03:00Z` con zona `UTC−5` cuenta en febrero y la racha se calcula con días locales. → prueba `non_utc_zone_buckets_by_local_month_and_day` en la Task 2.
3. **Errores de almacenamiento sin fuga de texto:** si `upsert_account` falla con un error cuyo texto contiene `key=SECRET`, el resultado es `Failed(Unexpected("StoreError"))` y nada guardado contiene `SECRET`. → Task 4 (`unexpected_exception_message_is_not_leaked`).
4. **`Retry-After` enorme:** `RateLimited { retry_after_seconds: Some(u64::MAX) }` espera exactamente 60 s sin desbordar. → prueba `huge_retry_after_is_capped_without_overflow` en la Task 4.
5. **Valores corruptos o fuera de rango en ajustes y niveles:** ajustes con basura vuelven al valor por defecto sin error; `psn_points_for_level(0)` y `psn_points_for_level(5000)` se acotan a 1 y 999; `psn_level(-10)` es nivel 1. → Tasks 1 y 3.

---

### Task 1: Métricas básicas — progreso, rango, rareza, duración y nivel de PSN

**Files:**
- Create: `core/crates/metrics/src/{metrics.rs,duration.rs,psn_level.rs}`; Modify: `core/crates/metrics/src/lib.rs`, `core/crates/metrics/Cargo.toml` (añadir `chrono.workspace = true`)
- Test: `core/crates/metrics/tests/{metrics.rs,duration_format.rs,psn_level.rs}` (port de `MetricsTest.kt` 10, `DurationFormatTest.kt` 5, `PsnLevelTest.kt` 8)

**Interfaces — Produces (exportado desde `logros_metrics`):**
- `fn group_progress(achievements: &[Achievement], unlocked: &BTreeSet<AchievementKey>) -> Progress`
- `fn mean_completion(progresses: &[Progress]) -> Option<f64>` — solo `earned >= 1 && total > 0`.
- `fn is_completed(base: Progress, platinum_earned: bool, ra_award: Option<RaAwardKind>) -> bool`
- `enum Rank { S, A, B, C, D, E, F }` con `Rank::ALL`; `fn rank(base_percent: f64) -> Rank`
- `enum Rarity { UltraRare, VeryRare, Rare, Uncommon, Common }` con `Rarity::ALL`; `fn rarity(global_percent: f64) -> Rarity`
- `fn time_to_completion(first_unlock: Timestamp, completed_at: Timestamp) -> chrono::TimeDelta`
- `fn format_duration_es(d: TimeDelta) -> String` — mismas cadenas que Kotlin (`"menos de 1 hora"`, `"1 mes, 2 semanas"`…).
- `fn psn_trophy_points(tier: Tier) -> i32` (15/30/90/300); `struct PsnLevel { level: i32, progress_percent: f64 }`; `fn psn_points_for_level(level: i32) -> i64`; `fn psn_level(points: i64) -> PsnLevel`; `struct PsnLevelUp { level: i32, at: Timestamp, trophy: AchievementKey }`; `fn psn_level_history(unlocks: &[(AchievementKey, Tier, Timestamp)]) -> Vec<PsnLevelUp>` — orden por fecha, luego `Platform` (orden de `Platform::ALL`), `game.external_id`, `external_id`; excluye `UNKNOWN_UNLOCK_TIME`.
- Bandas de PSN, nivel máximo 999 y `psn_points_for_level(999) == 1_631_340`: copiar de `PsnLevel.kt`.

- [ ] **Step 1:** Portar las 23 pruebas a los tres archivos de `tests/`, más `psn_level_clamps_out_of_range_inputs` (Review Focus 5: `psn_points_for_level(0) == 0`, `psn_points_for_level(5000) == 1_631_340`, `psn_level(-10) == PsnLevel { level: 1, progress_percent: 0.0 }`).
- [ ] **Step 2:** `cargo test -p logros-metrics` → falla por funciones no definidas.
- [ ] **Step 3:** Implementar las firmas de arriba. `format_duration_es` usa horas/días enteros truncados como `inWholeHours`/`inWholeDays` (`TimeDelta::num_hours`/`num_days`).
- [ ] **Step 4:** `cargo test -p logros-metrics` en verde; clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): métricas básicas y nivel de PSN en Rust (logros-metrics)`.

### Task 2: Informe de estadísticas (`build_stats_report`)

**Files:**
- Create: `core/crates/metrics/src/stats.rs`; Modify: `core/crates/metrics/src/lib.rs`
- Test: `core/crates/metrics/tests/stats.rs` (port de `StatsTest.kt`, 9 pruebas)

**Interfaces:**
- Consumes: todo lo de la Task 1.
- Produces: los tipos de `Stats.kt` con nombres Rust: `StatGameInput`, `StatUnlockInput`, `YearMonth { year: i32, month: u32 }` (`YearMonth::new(year, month) -> Option<Self>` que rechaza meses fuera de 1..=12, `next()`, `Ord` por año y mes), `DistributionSlice<K> { key: K, count: i32, fraction: f64 }`, `CompletionBucket { Zero, Low, MidLow, MidHigh, NearFull, Complete }` con `ALL`, `RarityBreakdown`, `MonthlyActivityPoint`, `CumulativePoint`, `PsnLevelMilestone`, `PsnLevelTimeline`, `CompletionRecord { …, duration: TimeDelta, … }`, `RareUnlockHighlight`, `StatsHighlights`, `PlatformSpecificBreakdown` (`psn_trophies: BTreeMap<Tier, i32>`, `ra_awards: BTreeMap<RaAwardKind, i32>`, puntos en `i64`), `StatsReport`.
- `fn build_stats_report<Tz: chrono::TimeZone>(filter: Option<Platform>, games: &[StatGameInput], unlocks: &[StatUnlockInput], now: Timestamp, zone: &Tz) -> StatsReport`
- `games_by_category` usa `Platform::as_str()` (p. ej. `"PSN"`) como clave sin filtro, y `sub_platform` recortado o `"Otras"` con filtro. Desempates y órdenes: exactamente los de `Stats.kt` (orden de enumeración = orden de `ALL`).

- [ ] **Step 1:** Portar las 9 pruebas (`zone = Utc`) y añadir `non_utc_zone_buckets_by_local_month_and_day` (Review Focus 2): con `FixedOffset::west_opt(5 * 3600)`, desbloqueos en `2026-03-01T03:00Z` y `2026-03-01T06:00Z`, `now = 2026-03-15T00:00Z` → `monthly_activity` = `[2026-02: 1, 2026-03: 1]` y `longest_streak_days == 2`.
- [ ] **Step 2:** `cargo test -p logros-metrics --test stats` → falla.
- [ ] **Step 3:** Implementar en `stats.rs`. Mes y día local con `ts.with_timezone(zone).date_naive()`.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): informe de estadísticas en Rust (logros-metrics)`.

### Task 3: Ajustes y preferencias de usuario en `logros-store`

**Files:**
- Create: `core/crates/store/src/{settings.rs,preferences.rs}`; Modify: `core/crates/store/src/lib.rs`
- Test: `core/crates/store/tests/settings.rs` (port de `SqlSettingsStoreTest.kt` 2 y `UserPreferencesRepositoryTest.kt` 4)

**Interfaces — Produces:**
- `impl Store { fn setting(&self, key: &str) -> Result<Option<String>, StoreError>; fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError> }` — `None` borra (`DELETE`), si no `INSERT OR REPLACE`. Emite `ChangeTopic::Settings` solo si `changes() > 0`, después del commit y fuera del cerrojo (regla de la fase 3).
- `pub const MAX_STEAM_SHOWCASE: usize = 4;` y `KEY_SYNC_INTERVAL`, `KEY_PRIMARY_PLATFORM`, `KEY_STEAM_SHOWCASE` (valores en Global Constraints).
- `enum SyncInterval { Minutes30, Hours1, Hours2, Hours6, Hours12, Manual }` con `ALL`, `as_str()` (`"MINUTES_30"`, `"HOURS_1"`, `"HOURS_2"`, `"HOURS_6"`, `"HOURS_12"`, `"MANUAL"`), `FromStr`, `minutes() -> Option<i64>` (30, 60, 120, 360, 720, `None`), `Default = Hours2`.
- `struct UserPreferences { sync_interval: SyncInterval, primary_platform: Option<Platform>, steam_showcase_game_ids: Vec<String> }` con `Default`.
- `impl Store { fn sync_interval(&self) -> Result<SyncInterval, StoreError>; fn primary_platform(&self) -> Result<Option<Platform>, StoreError>; fn steam_showcase_game_ids(&self) -> Result<Vec<String>, StoreError>; fn user_preferences(&self) -> Result<UserPreferences, StoreError>; fn set_sync_interval(&self, SyncInterval) -> Result<(), StoreError>; fn set_primary_platform(&self, Option<Platform>) -> Result<(), StoreError>; fn set_steam_showcase(&self, game_ids: &[String]) -> Result<(), StoreError>; fn clear_steam_showcase(&self) -> Result<(), StoreError> }`
- Normalización de la vitrina: recortar, quitar vacías, deduplicar conservando el primer orden, máximo 4; lista vacía borra la clave. Se guarda como JSON compacto (`["620","400"]`). Valor corrupto (JSON inválido o no lista de cadenas, enum desconocido) → valor por defecto, nunca error.

- [ ] **Step 1:** Portar las 6 pruebas; añadir `put_setting_emits_settings_only_when_something_changed` (borrar una clave inexistente no avisa; escribir sí).
- [ ] **Step 2:** `cargo test -p logros-store --test settings` → falla.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): ajustes y preferencias de usuario en Rust (logros-store)`.

### Task 4: Motor de sincronización de plataformas (`logros-sync`)

**Files:**
- Create: `core/crates/sync/src/{ports.rs,engine.rs,progress.rs}`; Modify: `core/crates/sync/src/lib.rs`, `core/crates/sync/Cargo.toml` (añadir `logros-http`, `async-trait`, `tokio`, `chrono`; dev: `tokio` con `macros`/`rt`)
- Test: `core/crates/sync/tests/common/mod.rs` (conector falso, reloj falso que registra esperas y devuelve al instante, envoltorio de `Store` con fallos inyectables), `core/crates/sync/tests/engine.rs` (port de `SyncEngineTest.kt`, 31), `core/crates/sync/tests/profile_snapshot.rs` (4.ª prueba de `StatsQueriesTest.kt`)

**Interfaces — Produces:**
- `ports.rs`:
  - `#[async_trait] trait SyncSources: Send + Sync { async fn connectors(&self) -> Result<Vec<Arc<dyn PlatformConnector>>, ConnectorError>; async fn art_source(&self) -> Option<Arc<dyn ArtSource>>; }`
  - `trait SyncRepository: Send + Sync` con exactamente lo que usa el motor, mismas firmas que los métodos de `Store`: `upsert_account`, `detail_states`, `save_game_summaries`, `save_game_detail`, `set_sync_state`, `set_sync_error`, `clear_sync_error`, `game_list`, `save_profile_snapshot_if_changed`.
  - `trait ArtRepository: Send + Sync`: `games_needing_art`, `save_art_found`, `save_art_not_found`, `save_art_failed` (firmas de `Store`).
  - `trait SettingsWriter: Send + Sync { fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError>; }`
  - Los tres traits de repositorio/ajustes implementados para `Store` delegando.
- `progress.rs` (los tipos de Kotlin): `enum PlatformSyncResult { Ok { games_updated: i32, skipped: i32 }, Failed(ConnectorError), Stopped }`, `struct SyncProgress { platform: Option<Platform>, done: i32, total: i32 }`, `enum SyncPhase { Pending, Profile, Games, Details, Done, Failed, Stopped }`, `struct PlatformRunProgress { platform, phase, done, total, games_updated, skipped, error: Option<ConnectorError> }`, `struct ArtRunProgress { active: bool, done: i32, total: i32 }`, `struct SyncRunSnapshot { running: bool, active_platform: Option<Platform>, platforms: Vec<PlatformRunProgress>, art: ArtRunProgress }` + `fn platform(&self, p: Platform) -> Option<&PlatformRunProgress>`. `platforms` conserva el orden de los conectores (como `LinkedHashMap`). Todos `Clone + PartialEq + Debug`, con `Default` donde Kotlin lo tiene.
- `engine.rs`: `struct SyncEngineDeps { sources: Arc<dyn SyncSources>, repo: Arc<dyn SyncRepository>, clock: Arc<dyn logros_http::Clock>, art_repo: Option<Arc<dyn ArtRepository>>, settings: Option<Arc<dyn SettingsWriter>> }` y `struct SyncEngine` con:
  - `fn new(deps: SyncEngineDeps) -> Self`
  - `async fn sync_all(&self) -> BTreeMap<Platform, PlatformSyncResult>`
  - `async fn run_exclusive<T, F, Fut>(&self, f: F) -> T where F: FnOnce() -> Fut, Fut: Future<Output = T>`
  - `fn is_syncing(&self) -> bool`, `fn progress(&self) -> SyncProgress`, `fn run_snapshot(&self) -> SyncRunSnapshot` y `subscribe_is_syncing/subscribe_progress/subscribe_run_snapshot` que devuelven `tokio::sync::watch::Receiver<_>`.
- Semántica: idéntica a `SyncEngine.kt` (decisión `needs_detail`, `with_retry`, paradas por `run_exclusive` comprobadas entre juegos, entre plataformas y antes/después de cada espera, `Failed` con parada pedida → `Stopped`, persistencia de error que no detiene a las demás, instantánea de perfil con `level`/`xp`/`TotalPoints`/`gamerscore` y fallos silenciados). Esta tarea deja `sync_art` como un `async fn` privado que no hace nada; la Task 5 lo rellena.
- Traducción de excepciones que Rust no tiene: donde Kotlin lanza una excepción no-`ConnectorError` desde un conector, la prueba Rust inyecta un `StoreError` en el envoltorio de `Store` en el mismo punto (`save_game_detail` para el juego envenenado → se omite y cuenta en `skipped`; `upsert_account` → `Failed(Unexpected("StoreError"))`). Documentarlo en la paridad.

- [ ] **Step 1:** Escribir `tests/common/mod.rs` y portar las 31 pruebas + la de instantánea de perfil. Añadir: `dropping_sync_all_resets_snapshot_and_releases_lock` (Review Focus 1: soltar el futuro con el conector bloqueado en el detalle; snapshot en reposo, `is_syncing == false`, y una `sync_all` posterior termina `Ok`), `huge_retry_after_is_capped_without_overflow` (Review Focus 4: esperas registradas `[60 s]` ×3 y luego `Failed(RateLimited)`), y `sync_all_future_is_send` (`fn assert_send<T: Send>(_: &T)` sobre el futuro).
- [ ] **Step 2:** `cargo test -p logros-sync` → falla.
- [ ] **Step 3:** Implementar `ports.rs`, `progress.rs`, `engine.rs`.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): motor de sincronización en Rust (logros-sync)`.

### Task 5: Fase de arte de SteamGridDB en el motor

**Files:**
- Modify: `core/crates/sync/src/engine.rs`
- Test: `core/crates/sync/tests/engine_art.rs` (port de `SyncEngineArtTest.kt`, 14; repositorio de arte falso como `FakeArtRepo`, ajustes en memoria implementando `SettingsWriter`)

**Interfaces:**
- Consumes: Task 4 (`SyncSources::art_source`, `ArtRepository`, `SettingsWriter`, `ArtRunProgress`).
- Produces: `async fn sync_art_only(&self, limit: Option<usize>)` (`None` = sin tope, como `Int.MAX_VALUE`); `sync_all` ejecuta la fase con `ART_LIMIT = 40` tras las plataformas.
- Semántica idéntica a `syncArt`/`syncArtSafely`: `Unauthorized` corta y guarda `ArtStatus::InvalidKey`; `Network`/`RateLimited`/parada cortan sin marcar; `Unexpected` marca el juego como fallido y sigue; 3 fallos seguidos cortan sin marcar el último; un éxito reinicia la cuenta; espera `ART_PACING` tras cada juego; algún éxito → `ArtStatus::Ok`. La fase nunca cambia los resultados de plataformas.
- `anyOtherExceptionIsAPoisonedGame` queda **Sustituida** por `one_poisoned_game_is_marked_and_the_rest_continue` (un `ArtSource` de Rust solo devuelve `ConnectorError`). Un fallo de `ArtRepository` al guardar termina la fase sin marcar (añadir `art_repo_save_failure_ends_phase_quietly`).

- [ ] **Step 1:** Portar las pruebas (+ la nueva).
- [ ] **Step 2:** `cargo test -p logros-sync --test engine_art` → falla.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `cargo test --workspace --all-features`, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): fase de arte de SteamGridDB en el motor de sincronización`.

### Task 6: Cierre de la fase — verificación en todas las plataformas y paridad

- [ ] **Step 1:** Desde `core/`: `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings`, `cargo fmt --check`.
- [ ] **Step 2:** Android (desde `apps/android/`): `./gradlew :core-bindings:testDebugUnitTest :androidApp:assembleDebug` en verde.
- [ ] **Step 3:** Windows: `dotnet test --solution apps/windows/Logros.slnx -p:Platform=x64` en verde.
- [ ] **Step 4:** Actualizar `docs/paridad-core-rust.md`: filas de métricas, ajustes, `SyncEngineTest`, `SyncEngineArtTest` y `StatsQueriesTest` (4/4) en **Portada**/**Sustituida** con destino; sección «Diferencias de la fase 4» (traducción de excepciones a `StoreError`, *drop* como cancelación, `"StoreError"` como mensaje de `Unexpected`); notas para la fase 5 (la fachada crea `SyncEngine` con `Store` y una implementación de `SyncSources` basada en `SecretStore`; `cancel_sync` = soltar el futuro / abortar la tarea; reenviar `subscribe_run_snapshot` a `CoreListener.on_sync_progress`; la zona horaria la da la plataforma).
- [ ] **Step 5:** `README.md`: estado **fase 4 de 8** (lógica en Rust).
- [ ] **Step 6:** Commit `docs: paridad de la fase 4 (lógica en Rust)`.
