# Plan 12 — Fase 5: Android sobre el core en Rust

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Completar la fachada UniFFI (`logros-ffi`), conectar la interfaz Compose (Android y escritorio) al core en Rust y borrar el core Kotlin (`shared/core`, `shared/data`, `shared/connectors/*`), sin que el usuario pierda cuentas ni historial.

**Architecture:** Un crate nuevo, `logros-app`, reúne la lógica de aplicación que hoy vive en la interfaz Kotlin: secretos, conectores a partir de secretos y vinculación de cuentas. `logros-ffi` es una capa fina: un objeto `LogrosCore` con runtime Tokio multihilo propio, funciones bloqueantes, tipos espejo `uniffi::Record`/`Enum`, `CancelToken` para operaciones largas y avisos por `CoreListener`. En Kotlin, `:core-bindings` pasa a ser un módulo KMP (Android + escritorio) que contiene los tipos de dominio y las interfaces que ya usa la interfaz, **con los mismos paquetes de hoy** (`dev.logros.core.model`, `dev.logros.data.repo`…), más su implementación sobre los bindings generados (`RustCore`). Así los ViewModels apenas cambian y las pruebas de interfaz siguen corriendo en la JVM contra el core real (biblioteca del PC vía JNA).

**Tech Stack:** Rust 1.100 (edición 2024), `uniffi = 0.32.2`, `tokio` (`rt-multi-thread`), `chrono-tz`; Kotlin 2.4.21 KMP, JNA 5.19.1, Koin, Compose Multiplatform; WorkManager en Android.

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 5 de §8; §6.1 frontera; §6.2 lo que queda en cada plataforma; §10 preferencia de interfaces Kotlin sobre UniFFI). Lista de paridad: `docs/paridad-core-rust.md` (incluidas sus «Notas para las fases siguientes», que este plan cumple).

## Global Constraints

- **Comprobado el 2026-12-02:** en un módulo KMP cuyos únicos destinos son Android y `jvm("desktop")`, `commonMain` puede usar JNA y el JDK. Gradle omite `compileCommonMainKotlinMetadata` y cada destino compila `commonMain` con su propio classpath. Por eso los bindings generados y `RustCore` van en `commonMain` de `:core-bindings`. JNA se declara solo en `androidMain` (`jna@aar`) y en `desktopMain` (`libs.jna`).
- Dependencias del core (spec §5, ampliado): `connectors/*` + `store` + `sync` ← **`app`** ← `ffi`; `metrics` ← `ffi`. Solo `logros-ffi` conoce UniFFI. `logros-app` no conoce UniFFI ni JNA.
- Frontera (spec §6.1): funciones **bloqueantes**, sin `async` exportado. Runtime `new_multi_thread().worker_threads(2).thread_name("logros-core").enable_all()` que vive tanto como `LogrosCore`. Kotlin llama siempre desde `Dispatchers.IO`.
- Instantes en la frontera: `i64` en milisegundos desde la época, con sufijo `_ms`. Las duraciones también son `i64` en milisegundos. `UNKNOWN_UNLOCK_TIME` es `0`.
- Los tipos espejo de la fachada llevan el mismo nombre que en Rust (`Platform`, `GameKey`, `GameListEntry`…). En Kotlin se importan con alias (`import dev.logros.core.ffi.Platform as FfiPlatform`). Las variantes de enum y los campos son los de Rust en `snake_case`.
- Ningún mensaje de error que cruce la frontera lleva texto de la BD, de la API, de una excepción ajena ni de un secreto. Los únicos textos permitidos son `Unauthorized.message` (textos propios de los conectores) y los mensajes de vinculación copiados de Kotlin.
- La fachada no puede contener `unwrap`/`expect`/`panic!` (lints). Un pánico dentro de una operación se reporta como `CoreError::Unexpected` y el core sigue usable.
- Continuidad de datos (anti-objetivo de la spec §2): Android abre `context.getDatabasePath("logros.db")`. El escritorio abre `%APPDATA%\logros\logros.db`, o `~/.config/logros/logros.db` si no hay `APPDATA`, y crea la carpeta. Son las rutas actuales. Las claves de `SecretKeys` no cambian (`ra.username`, `ra.apiKey`, `steam.id`, `steam.apiKey`, `psn.tokens`, `xbox.tokens`, `sgdb.apiKey`). Los almacenes de secretos (Tink/Keystore en Android y DPAPI en escritorio) siguen en Kotlin y con el mismo formato.
- Los textos de vinculación se copian tal cual de Kotlin (`RaLinkViewModel.kt`, `SteamLinkViewModel.kt`, `PsnLinkViewModel.kt`, `XboxLinkViewModel.kt`, `AccountLinker.kt`). Entre ellos: `NETWORK_ERROR_MESSAGE`, `SAVE_ERROR_MESSAGE`, `UNLINK_ERROR_MESSAGE` y `"No se pudo validar la cuenta. Inténtalo de nuevo."`.
- `apps/windows` debe seguir compilando (`dotnet build apps/windows/Logros.slnx`): regenera los bindings de C# desde la DLL. Si `uniffi-bindgen-cs` no admite una construcción, se cambia la API de Rust, no el generador.
- Cada tarea de Rust termina con `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings` y `cargo fmt --check` en verde (desde `core/`). Cada tarea de Kotlin termina con las tareas de Gradle que indica, en verde (desde `apps/android/`).
- Cada prueba Kotlin que deja de existir queda en `docs/paridad-core-rust.md` como **Portada** (con su destino) o **Sustituida** (con la prueba que la cubre).
- Commits en español, sin líneas de atribución (sin `Co-Authored-By`). Sin `push`.

## Review Focus

1. **Cancelar una corrutina debe cancelar la operación en Rust.** WorkManager corta el worker a los ~10 min. El escritorio usa `collectLatest`, que cancela `syncAll` al cambiar el intervalo. El usuario puede salir de la pantalla de Xbox mientras se espera el código. En todos los casos el core debe quedar libre y la siguiente sincronización debe correr. → `cancel_token_stops_sync_all_and_next_sync_runs` y `finish_xbox_link_can_be_cancelled` (Task 4); `cancelling_the_coroutine_cancels_the_token` (Task 5).
2. **Actualizar la app no debe borrar datos.** Una BD v6 creada por la app actual abre por la fachada con sus filas intactas. Una BD con `user_version` futuro devuelve `CoreError::UnsupportedDatabaseVersion` y no provoca un pánico. → `opening_existing_v6_database_keeps_rows` y `future_schema_version_is_a_typed_error` (Task 3).
3. **Un fallo del almacén de secretos no filtra texto.** Si la implementación de la plataforma lanza una excepción con `key=SECRET` en el mensaje, ni el error devuelto ni nada guardado en la BD contiene `SECRET`. → `secret_read_failure_is_unexpected_without_text` (Task 1) y `secret_store_exception_text_is_not_leaked` (Task 5).
4. **Reentrada desde los avisos.** Un `CoreListener` que consulta el core dentro de `on_data_changed` o `on_sync_state` no se bloquea; es lo que hace Kotlin al recargar. → `listener_can_query_core_from_callback` (Task 3).
5. **Dos sincronizaciones a la vez** (worker y botón): las dos terminan sin pánico y la segunda espera a la primera. Un conector que entra en pánico deja el core usable. → `two_threads_calling_sync_all_both_finish` y `panicking_connector_is_reported_as_unexpected_and_core_stays_usable` (Task 4).

---

### Task 1: `logros-app` — secretos, fábrica de conectores y fuentes de sincronización

**Files:**
- Create: `core/crates/app/{Cargo.toml,src/lib.rs,src/secrets.rs,src/factory.rs,src/sources.rs}`; Modify: `core/Cargo.toml` (miembro `crates/app` y `logros-app` en `[workspace.dependencies]`)
- Test: `core/crates/app/tests/common/mod.rs` (fábrica y conectores falsos), `core/crates/app/tests/sources.rs` (port de `shared/ui/src/desktopTest/…/di/ConnectorsFromSecretsTest.kt`, 4)

**Interfaces — Produces (exportado desde `logros_app`):**
- `pub trait SecretStore: Send + Sync { fn get(&self, key: &str) -> Result<Option<String>, SecretStoreError>; fn put(&self, key: &str, value: &str) -> Result<(), SecretStoreError>; fn remove(&self, key: &str) -> Result<(), SecretStoreError>; }` — síncrono, porque la implementación de la plataforma es bloqueante.
- `#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)] #[error("secret store failure")] pub struct SecretStoreError;`. No lleva texto.
- `pub mod secret_keys` con `RA_USERNAME`, `RA_API_KEY`, `STEAM_ID`, `STEAM_API_KEY`, `PSN_TOKENS`, `XBOX_TOKENS`, `SGDB_API_KEY` (valores en Global Constraints).
- `pub struct MemorySecretStore` (`Default`, `Mutex<BTreeMap>`), para pruebas.
- `pub struct SecretPsnTokens(pub Arc<dyn SecretStore>)` implementa `PsnTokenStore`, y `SecretXboxTokens` implementa `XboxTokenStore`. `load` devuelve `None` si la lectura falla o el JSON no se puede leer. `save` traduce un fallo a `TokenSaveError`.
- `#[async_trait] pub trait PsnAuthPort: Send + Sync { async fn code_from_npsso(&self, npsso: &str) -> Result<String, ConnectorError>; async fn tokens_from_code(&self, code: &str) -> Result<PsnTokens, ConnectorError>; }` implementado para `PsnAuth`.
- `#[async_trait] pub trait XboxAuthPort: Send + Sync { async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError>; async fn await_tokens(&self, code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError>; async fn authorize_xsts(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError>; }` implementado para `XboxAuth`.
- `#[async_trait] pub trait ConnectorFactory: Send + Sync` con `fn retroachievements(&self, username: &str, api_key: &str) -> Arc<dyn PlatformConnector>`, `fn steam(&self, steam_id: &str, api_key: &str) -> Arc<dyn PlatformConnector>`, `fn psn(&self, tokens: Arc<dyn PsnTokenStore>) -> Arc<dyn PlatformConnector>`, `fn xbox(&self, tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector>`, `fn steamgriddb(&self, api_key: &str) -> Arc<dyn ArtSource>`, `async fn resolve_steam_id(&self, api_key: &str, input: &str) -> Result<String, ConnectorError>`, `fn psn_auth(&self) -> Arc<dyn PsnAuthPort>` y `fn xbox_auth(&self) -> Arc<dyn XboxAuthPort>`. `xbox_auth` crea una instancia **nueva** en cada llamada: la cookie vive en la instancia.
- `pub struct HttpConnectorFactory` con `new(client: ApiClient, clock: Arc<dyn Clock>) -> Self`, `system() -> Result<Self, ConnectorError>` (`ReqwestTransport::new()` + `SystemClock`) e `impl ConnectorFactory` con los conectores reales.
- `pub struct SecretSyncSources { pub secrets: Arc<dyn SecretStore>, pub factory: Arc<dyn ConnectorFactory> }` implementa `logros_sync::SyncSources`. Copia exacta de `connectorsFromSecrets`/`artSourceFromSecrets` en `shared/ui/src/commonMain/…/di/SharedModule.kt`. Orden RA, Steam, PSN, Xbox. Un valor en blanco cuenta como ausente. PSN y Xbox entran con cualquier secreto de tokens no vacío, aunque no se pueda leer. Un fallo al leer secretos devuelve `Err(ConnectorError::Unexpected("SecretStoreError".into()))`. `art_source` devuelve `None` sin clave o si la lectura falla.

- [ ] **Step 1:** Portar las 4 pruebas de `ConnectorsFromSecretsTest.kt` a `tests/sources.rs` con una fábrica falsa que registre qué conectores construyó. Añadir `secret_read_failure_is_unexpected_without_text` (Review Focus 3): un `SecretStore` cuyo `get` falla da `Err(Unexpected("SecretStoreError"))`.
- [ ] **Step 2:** `cargo test -p logros-app` → falla (el crate no existe o faltan tipos).
- [ ] **Step 3:** Crear el crate e implementar las firmas de arriba. Dependencias: `logros-model`, `logros-http`, los 5 conectores, `logros-store`, `logros-sync`, `async-trait`, `thiserror`, `tokio`. Añadir `#![forbid(unsafe_code)]`.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): crate logros-app con secretos, fábrica de conectores y fuentes de sincronización`.

### Task 2: `logros-app` — vinculación de cuentas

**Files:**
- Create: `core/crates/app/src/link.rs`; Modify: `core/crates/app/src/lib.rs`
- Test: `core/crates/app/tests/link.rs`: port de `AccountLinkerTest.kt` (11), `RaLinkViewModelTest.kt` (6), `SteamLinkViewModelTest.kt` (5), `PsnLinkViewModelTest.kt` (7) y `XboxLinkViewModelTest.kt` (7), incluidas sus pruebas de `xboxLinkUrl`. Todas están en `apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/link/`.

**Interfaces:**
- Consumes: todo lo de la Task 1; `Store` (`account_of`, `clear_platform`, `clear_sync_error`, `primary_platform`, `set_primary_platform`, `clear_steam_showcase`); `SyncEngine::run_exclusive`.
- Produces:
  - `#[derive(Debug, Clone, PartialEq, Eq)] pub enum LinkResult { Ok, Error(String) }`
  - `#[derive(Debug, Clone, PartialEq, Eq)] pub enum XboxLinkStep { ShowCode { user_code: String, uri: String, prefilled_uri: String }, Error(String) }`
  - `pub const NETWORK_ERROR_MESSAGE`, `SAVE_ERROR_MESSAGE`, `UNLINK_ERROR_MESSAGE`, `GENERIC_LINK_ERROR_MESSAGE` (textos de Kotlin).
  - `pub fn xbox_link_url(verification_uri: &str, user_code: &str) -> String`. Es la de `XboxLinkViewModel.kt` y codifica el código como `encodeURLParameter`.
  - `pub struct AccountLinker` con `new(secrets: Arc<dyn SecretStore>, store: Arc<Store>, engine: Arc<SyncEngine>, factory: Arc<dyn ConnectorFactory>) -> Self` y los métodos `async fn link_retroachievements(&self, username: &str, api_key: &str) -> LinkResult`, `async fn link_steam(&self, profile_input: &str, api_key: &str) -> LinkResult`, `async fn link_psn_with_npsso(&self, input: &str) -> LinkResult`, `async fn link_psn_with_code(&self, code: &str) -> LinkResult`, `async fn start_xbox_link(&self) -> XboxLinkStep`, `async fn finish_xbox_link(&self) -> LinkResult` y `async fn unlink(&self, platform: Platform) -> LinkResult`.
- Semántica: la validación de cada `*LinkViewModel` más `AccountLinker.complete`/`unlink`, sin cambios. Guardar secretos y borrar datos ocurre dentro de `engine.run_exclusive`. Si falla, se quitan los secretos nuevos y se devuelve `SAVE_ERROR_MESSAGE`. Si la cuenta guardada tiene otro `external_id`, se borra la plataforma (y, en Steam, la vitrina). `clear_sync_error` es tolerante a fallos. En PSN y Xbox se guarda el JSON de los tokens **finales** de un `MemoryPsnTokenStore`/`MemoryXboxTokenStore` tras `fetch_profile`. Steam resuelve el SteamID, llama a `fetch_profile` y después a `fetch_games`. `unlink` quita los secretos de la plataforma (RA: usuario y clave; Steam: id y clave; PSN y Xbox: tokens), borra la plataforma, quita la vitrina si es Steam y la plataforma principal si coincide, y siempre intenta todos los pasos. El intento de Xbox pendiente (`Mutex<Option<(Arc<dyn XboxAuthPort>, XboxDeviceCode)>>`) se reemplaza en `start_xbox_link` y se limpia con `LinkResult::Ok`. La llamada a `onLinked` **no** está aquí: la hace la interfaz cuando recibe `Ok`.

- [ ] **Step 1:** Portar las 36 pruebas (nombres en `snake_case`) con la fábrica falsa de la Task 1. Las aserciones sobre `onLinked` se traducen a «devuelve `Ok`». Las aserciones sobre `runExclusive` se traducen a «una `run_exclusive` paralela espera hasta que termina la vinculación».
- [ ] **Step 2:** `cargo test -p logros-app --test link` → falla.
- [ ] **Step 3:** Implementar `link.rs`.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde.
- [ ] **Step 5:** Commit `feat(core): vinculación de cuentas en Rust (logros-app)`.

### Task 3: Fachada, parte 1 — `LogrosCore`, lecturas, escrituras, ajustes, avisos y funciones puras

**Files:**
- Create: `core/crates/ffi/src/{error.rs,types.rs,core.rs,listener.rs,secrets.rs,functions.rs}`; Modify: `core/crates/ffi/src/lib.rs`, `core/crates/ffi/Cargo.toml` (añadir `logros-app`, `logros-store`, `logros-metrics`, `logros-http`, `logros-sync`, `chrono`, `chrono-tz`, `thiserror`, `tokio` con `rt-multi-thread`; dev: `tempfile`)
- Test: `core/crates/ffi/tests/{common/mod.rs,core_reads.rs,functions.rs}`

**Interfaces — Produces:**
- `#[derive(uniffi::Error)] pub enum CoreError { Unauthorized { message: String }, RateLimited { retry_after_seconds: Option<u64> }, Network, Storage, UnsupportedDatabaseVersion { found: u32 }, Cancelled, Closed, Unexpected }`. Tiene `From<ConnectorError>` y `From<StoreError>`. Un `StoreError` se convierte en `Storage` sin texto, salvo `UnsupportedSchemaVersion`.
- `#[derive(uniffi::Record)] pub struct CoreConfig { pub database_path: String }`
- `#[uniffi::export(callback_interface)] pub trait SecretStore: Send + Sync { fn get(&self, key: String) -> Result<Option<String>, SecretStoreError>; fn put(&self, key: String, value: String) -> Result<(), SecretStoreError>; fn remove(&self, key: String) -> Result<(), SecretStoreError>; }`. `#[derive(uniffi::Error)] pub enum SecretStoreError { Failed }`, con `From<uniffi::UnexpectedUniFFICallbackError>` hacia `Failed`. Un adaptador lo implementa como `logros_app::SecretStore`.
- `#[derive(uniffi::Enum)] pub enum DataTopic` refleja `ChangeTopic`. `#[uniffi::export(callback_interface)] pub trait CoreListener: Send + Sync { fn on_data_changed(&self, topics: Vec<DataTopic>); fn on_sync_state(&self, state: SyncState); }`. Los registros de sincronización (`SyncProgress`, `SyncPhase`, `PlatformRunProgress`, `ArtRunProgress`, `SyncRunSnapshot`, `ConnectorFailure`, `PlatformSyncResult`, `PlatformSyncOutcome` y `SyncState`) se definen aquí, en `types.rs` (detalle en la Task 4).
- Tipos espejo (`types.rs`) de todo lo que cruza: modelo (`Platform`, `Tier`, `RaAwardKind`, `GameKey`, `AchievementKey`, `Account`, `Game`, `AchievementGroup`, `Achievement`, `Unlock`, `RaGameAward`, `Progress`, `GameArt`), lecturas de `logros-store` (`GameWithProgress`, `GameListEntry`, `GameDetailData`, `RecentUnlock`, `SyncError`, `SyncErrorKind`, `DatabaseStats`, `UnlockStatRow`, `ProfileSnapshot`, `UserPreferences`, `SyncInterval`), entradas de escritura (`GameDetailInput` = `GameDetailWrite` con propiedad) y el informe de estadísticas completo de `logros-metrics`. Los mapas se exponen como `Vec` de registros: `PlatformTime { platform, at_ms }`, `PlatformSyncError { platform, error }`, `GameArtEntry { key, art }`, `TierCount`, `AwardCount`.
- `#[derive(uniffi::Object)] pub struct LogrosCore` con:
  - `#[uniffi::constructor] fn new(config: CoreConfig, secrets: Box<dyn SecretStore>, listener: Box<dyn CoreListener>) -> Result<Arc<Self>, CoreError>`. Usa `HttpConnectorFactory::system()` y `SystemClock`.
  - Constructor solo de Rust (`pub`, sin exportar), para pruebas: `fn with_parts(config: CoreConfig, secrets: Arc<dyn logros_app::SecretStore>, listener: Arc<dyn CoreListener>, factory: Arc<dyn ConnectorFactory>, clock: Arc<dyn Clock>) -> Result<Arc<Self>, CoreError>`.
  - Lecturas: `accounts`, `account_of(platform)`, `games(platform: Option<Platform>, limit: Option<u32>)`, `game_list`, `game_detail(key)`, `recent_unlocks(limit: u32)`, `unlock_times_since(since_ms) -> Vec<i64>`, `sync_states`, `sync_errors`, `database_stats`, `unlock_stats(platform: Option<Platform>)`, `profile_snapshots(platform: Option<Platform>)` y `found_art`. Todas devuelven `Result<_, CoreError>`.
  - Escrituras (las usan las pruebas de interfaz y los adaptadores Kotlin): `upsert_account`, `save_game_summary(game, ra_award, last_activity_at_ms: Option<i64>, counts: Option<Progress>)`, `save_game_detail(input: GameDetailInput)`, `clear_platform`, `set_sync_state(platform, at_ms)`, `set_sync_error`, `clear_sync_error`, `save_profile_snapshot_if_changed`, `save_art_found(key, art, at_ms)` y `save_art_not_found(key, at_ms)`.
  - Ajustes: `setting(key) -> Option<String>`, `put_setting(key, value: Option<String>)`, `user_preferences`, `set_sync_interval`, `set_primary_platform(Option<Platform>)`, `set_steam_showcase(Vec<String>)` y `clear_steam_showcase`.
  - `fn shutdown(&self)`: no se llama `close`, porque el binding de Kotlin ya genera `AutoCloseable.close()` y chocaría. Lo completa la Task 4. Aquí deja el core cerrado: las llamadas siguientes devuelven `CoreError::Closed`. Se puede llamar dos veces.
- Avisos: al crear el core se lanza en el runtime una tarea que lee `store.subscribe()` y llama a `listener.on_data_changed`. Nunca se llama al listener desde dentro de una escritura ni con un cerrojo tomado.
- Funciones exportadas (`functions.rs`): `rank(base_percent: f64) -> Rank`, `rarity(global_percent: f64) -> Rarity`, `is_completed(base: Progress, platinum_earned: bool, ra_award: Option<RaAwardKind>) -> bool`, `mean_completion(progresses: Vec<Progress>) -> Option<f64>`, `format_duration_es(duration_ms: i64) -> String`, `build_stats_report(filter: Option<Platform>, games: Vec<StatGameInput>, unlocks: Vec<StatUnlockInput>, now_ms: i64, zone_id: String) -> StatsReport` (zona IANA con `chrono-tz`; si no es válida, UTC), `psn_authorize_url()`, `psn_code_from_redirect(url: String) -> Option<String>`, `clean_npsso(input: String) -> String`, `psn_web_login_url()`, `psn_redirect_uri()` y `psn_npsso_page_url()`. Se mantiene `core_version()`.

- [ ] **Step 1:** Escribir las pruebas con un `LogrosCore` sobre una BD temporal (`tempfile`) y un `MemorySecretStore`:
  - `writes_through_facade_are_read_back`: cuenta, resumen, detalle, error y estado de sincronización, arte e instantánea; se leen con los mismos valores.
  - `listener_receives_topics_after_write`: tras `upsert_account`, el listener recibe `[Accounts]` en menos de 2 s.
  - `listener_can_query_core_from_callback` (Review Focus 4): el listener llama a `accounts()` dentro de `on_data_changed` y la prueba termina sin bloquearse (tiempo límite de 5 s).
  - `opening_existing_v6_database_keeps_rows` (Review Focus 2): se copia `core/fixtures/db/6.db`, se insertan filas con `rusqlite`, se abre con la fachada y se leen con `accounts()` y `game_list()`.
  - `future_schema_version_is_a_typed_error`: con `PRAGMA user_version = 99`, `new` devuelve `Err(UnsupportedDatabaseVersion { found: 99 })`.
  - `calls_after_shutdown_fail_with_closed`.
  - En `functions.rs`: `rank`/`rarity`/`format_duration_es` con los valores de `core/crates/metrics/tests`, y `unknown_zone_id_falls_back_to_utc`.
- [ ] **Step 2:** `cargo test -p logros-ffi` → falla.
- [ ] **Step 3:** Implementar. Cada método de lectura y escritura del `Store` es síncrono y se llama directamente; no necesita el runtime. El runtime se guarda como `Mutex<Option<Runtime>>` más un `Handle` clonado, para que `shutdown` pueda apagarlo. Los avisos se reenvían desde un hilo dedicado (`std::thread`), nunca desde una tarea del runtime. Así el listener puede llamar a cualquier método del core, incluidos los que hacen `block_on` y `shutdown`, y no ocupa un worker. `shutdown`/`Drop` ejecutados en un hilo del runtime usan `shutdown_background()` en lugar de `shutdown_timeout`.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde. `dotnet build apps/windows/Logros.slnx` en verde.
- [ ] **Step 5:** Commit `feat(core): fachada LogrosCore con lecturas, ajustes, avisos y funciones puras`.

### Task 4: Fachada, parte 2 — sincronización, vinculación, cancelación y cierre

**Files:**
- Create: `core/crates/ffi/src/{cancel.rs,sync.rs,link.rs}`; Modify: `core/crates/ffi/src/{core.rs,types.rs,lib.rs}`
- Test: `core/crates/ffi/tests/{sync.rs,link.rs}` (conectores falsos de `common/mod.rs` y `logros_http::testing` para PSN real)

**Interfaces:**
- Consumes: `LogrosCore` y `with_parts` de la Task 3; `AccountLinker` y `SecretSyncSources` de las Tasks 1 y 2; `SyncEngine` (`sync_all`, `sync_art_only`, `subscribe_*`).
- Produces:
  - `#[derive(uniffi::Object)] pub struct CancelToken` con `#[uniffi::constructor] fn new() -> Arc<Self>`, `fn cancel(&self)` y `fn is_cancelled(&self) -> bool`. Por dentro usa `tokio::sync::watch::Sender<bool>`.
  - Ayuda interna `fn run_cancellable<T: Send + 'static>(&self, cancel: &CancelToken, fut: impl Future<Output = T> + Send + 'static) -> Result<T, CoreError>`. Hace `spawn` en el runtime y `block_on` de un `select!` entre el `JoinHandle` y la cancelación. Si se cancela, aborta, espera el `JoinHandle` y devuelve `Cancelled`. Un `JoinError` por pánico devuelve `Unexpected`. Un token ya cancelado devuelve `Cancelled` sin lanzar nada. Si el core está cerrado, devuelve `Closed`.
  - Forma de los registros de sincronización (ya declarados en la Task 3): `PlatformRunProgress` lleva `error: Option<ConnectorFailure>`; `SyncState { is_syncing: bool, progress: SyncProgress, snapshot: SyncRunSnapshot }`. `ConnectorFailure` es un enum espejo de `ConnectorError` con `Unauthorized { message }`, `RateLimited { retry_after_seconds }`, `Network` y `Unexpected`, este último sin texto. `PlatformSyncResult` tiene `Ok { games_updated, skipped }`, `Failed { error: ConnectorFailure }` y `Stopped`, y `PlatformSyncOutcome { platform, result }`.
  - En `LogrosCore`: `sync_state() -> Result<SyncState, CoreError>`, `sync_all(cancel: Arc<CancelToken>) -> Result<Vec<PlatformSyncOutcome>, CoreError>` (en el orden de `Platform::ALL`) y `sync_art_only(limit: Option<u32>, cancel: Arc<CancelToken>) -> Result<(), CoreError>`. Vinculación, todas con `cancel: Arc<CancelToken>` y resultado `Result<LinkResult, CoreError>`: `link_retroachievements(username, api_key, cancel)`, `link_steam(profile_input, api_key, cancel)`, `link_psn_with_npsso(input, cancel)`, `link_psn_with_code(code, cancel)` y `finish_xbox_link(cancel)`. Además, `start_xbox_link(cancel) -> Result<XboxLinkStep, CoreError>` y `unlink(platform) -> Result<LinkResult, CoreError>`. `LinkResult` y `XboxLinkStep` son enums espejo de los de `logros-app`.
  - Reenvío del progreso: una tarea del runtime espera con `select!` los `changed()` de los tres `watch` del motor. Después clona con `borrow_and_update().clone()`, suelta el préstamo y llama a `listener.on_sync_state`.
  - `shutdown`: marca el core como cerrado, cancela las operaciones en curso y aborta las tareas de reenvío. Después espera hasta 30 s a que `runtime.metrics().num_alive_tasks() == 0`, consultando cada 50 ms (así terminan las renovaciones de tokens), y apaga el runtime con `shutdown_timeout(5 s)`. El reenvío del progreso de sincronización también corre en un hilo dedicado, como los avisos de datos (Task 3). **Enmienda (revisión de la Task 4):** `num_alive_tasks` no llega a 0 mientras el pool de hyper tenga conexiones ociosas, así que se sustituyó por esperar a `active_ops == 0` y a las tareas registradas con `ApiClient::spawn_background` (renovaciones de PSN y Xbox).

- [ ] **Step 1:** Escribir las pruebas (runtime multihilo real de la fachada; los hilos de prueba son `std::thread`):
  - `sync_all_through_facade_saves_games_and_reports_state`: un conector falso RA con 1 juego da `Ok { games_updated: 1, .. }`. `game_list()` tiene 1 fila. El listener recibe un `SyncState` con `is_syncing == true` y, al final, uno con `is_syncing == false` y `snapshot.running == false`.
  - `cancel_token_stops_sync_all_and_next_sync_runs` (Review Focus 1): el conector espera un `Notify`. Otro hilo cancela a los 100 ms y la llamada devuelve `Err(Cancelled)`. Después `sync_state().is_syncing == false` y un segundo `sync_all` (con el conector ya liberado) devuelve `Ok`.
  - `two_threads_calling_sync_all_both_finish` (Review Focus 5) y `panicking_connector_is_reported_as_unexpected_and_core_stays_usable`. En esta, `fetch_profile` llama a `panic!` dentro de la prueba; se espera `Err(Unexpected)` y el siguiente `sync_all` funciona.
  - `cancelled_sync_during_psn_renewal_still_saves_rotated_tokens` (nota de la fase 4): `HttpConnectorFactory` con transporte simulado, tokens de PSN con el acceso caducado y la respuesta de renovación retenida hasta que la prueba la suelta. Se cancela durante la renovación, se suelta la respuesta y, en menos de 5 s, el `SecretStore` tiene los tokens nuevos.
  - `link_retroachievements_through_facade_returns_ok_and_saves_secrets`, `finish_xbox_link_can_be_cancelled` (`await_tokens` falso que nunca termina; cancelar da `Err(Cancelled)`) y `shutdown_waits_for_running_work_and_later_calls_fail_with_closed`.
- [ ] **Step 2:** `cargo test -p logros-ffi` → fallan las nuevas.
- [ ] **Step 3:** Implementar. `LogrosCore` guarda `Arc<SyncEngine>`, `Arc<AccountLinker>` y `Arc<Store>`. El motor se crea con `SecretSyncSources`, `Store` como `repo`, `art_repo` y `settings`, y el reloj recibido.
- [ ] **Step 4:** Pruebas, clippy y fmt en verde. `dotnet build apps/windows/Logros.slnx` en verde.
- [ ] **Step 5:** Commit `feat(core): sincronización, vinculación y cancelación en la fachada FFI`.

### Task 5: `:core-bindings` como módulo KMP con el dominio y `RustCore`

**Files:**
- Modify: `apps/android/core-bindings/build.gradle.kts` y `apps/android/androidApp/build.gradle.kts` (quitar **temporalmente** `implementation(project(":core-bindings"))`), además de `androidApp/src/main/kotlin/dev/logros/android/LogrosApplication.kt` (quitar el registro de `coreVersion()` hasta la Task 6; sin esto el APK tendría clases duplicadas)
- Create en `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/`: **copias** (la Task 6 borra los originales) de `core/model/Model.kt`, `core/art/Art.kt`, `core/connector/PlatformConnector.kt` (solo `ConnectorError`), `core/metrics/{Metrics,DurationFormat,PsnLevel,Stats}.kt` (solo tipos), `data/repo/AchievementRepository.kt`, `data/art/{ArtStatus,GameArtRepository}.kt` (sin `SqlGameArtRepository`), `data/secrets/SecretStore.kt`, `data/settings/{SettingsStore,UserPreferences}.kt` (sin implementaciones SQL) y los tipos de progreso de `data/sync/SyncEngine.kt`. Nuevos: `data/link/AccountService.kt`, `connectors/psn/PsnWeb.kt` y `core/rust/{RustCore,Mappers,CoreCalls,LiveQueries,SecretStoreBridge}.kt`
- Move: `shared/data/src/androidMain/…/secrets/AndroidSecretStore.kt` → `core-bindings/src/androidMain/…` y `shared/data/src/desktopMain/…/secrets/DpapiSecretStore.kt` + `DpapiSecretStoreTest.kt` → `core-bindings/src/desktop{Main,Test}/…` (son copias hasta la Task 6)
- Create: `core-bindings/src/desktopMain/kotlin/dev/logros/core/rust/testing/TestCores.kt`
- Test: `core-bindings/src/desktopTest/kotlin/dev/logros/core/rust/RustCoreTest.kt` y `CoreVersionTest.kt` (movida de `src/test`)

**Interfaces:**
- Consumes: la fachada de las Tasks 3 y 4 (paquete generado `dev.logros.core.ffi`).
- Produces (paquetes iguales a los actuales, para que la interfaz no cambie sus `import`):
  - Tipos de dominio: los mismos nombres y campos que hoy.
  - `dev.logros.core.metrics`: `rank`, `rarity`, `isCompleted`, `meanCompletion`, `formatDurationEs(Duration)` y `buildStatsReport(filter, games, unlocks, now: Instant, zone: TimeZone)`. Tienen la misma firma que hoy, delegan en la fachada y pasan `zone.id`.
  - `dev.logros.connectors.psn`: `PSN_WEB_LOGIN`, `PSN_REDIRECT_URI` y `PSN_NPSSO_PAGE` como `val`, más `psnAuthorizeUrl()`, `psnCodeFromRedirect(url)` y `cleanNpsso(input)`. Todo delega en la fachada.
  - `interface AchievementRepository`: la actual **sin** `saveGameSummaries`, `detailStates`, `detailSyncedAt`, `storedLastActivity`, `storedDetailCounts` ni `syncState`, que solo usaba el motor Kotlin. `interface GameArtRepository { fun observeArt(): Flow<Map<GameKey, GameArt>>; suspend fun saveFound(key, art, at); suspend fun saveNotFound(key, at) }`. `SettingsStore` no cambia. `interface UserPreferencesRepository`: los mismos miembros públicos que la clase actual.
  - `dev.logros.data.sync.SyncEngine` pasa a ser una interfaz: `val isSyncing: StateFlow<Boolean>`, `val progress: StateFlow<SyncProgress>`, `val runSnapshot: StateFlow<SyncRunSnapshot>`, `suspend fun syncAll(): Map<Platform, PlatformSyncResult>` y `suspend fun syncArtOnly(limit: Int = Int.MAX_VALUE)` (la fachada recibe `min(limit, u32::MAX)`).
  - `dev.logros.data.link`: `sealed interface LinkResult { object Ok; data class Error(val message: String) }`, `sealed interface XboxLinkStep { data class ShowCode(userCode, uri, prefilledUri); data class Error(message) }` e `interface AccountService` con `suspend fun linkRetroAchievements(username: String, apiKey: String): LinkResult`, `linkSteam(profileInput, apiKey)`, `linkPsnWithNpsso(input)`, `linkPsnWithCode(code)`, `startXboxLink(): XboxLinkStep`, `finishXboxLink(): LinkResult` y `unlink(platform: Platform): LinkResult`.
  - `class RustCore : AutoCloseable` con `val achievements: AchievementRepository`, `val art: GameArtRepository`, `val settings: SettingsStore`, `val preferences: UserPreferencesRepository`, `val sync: SyncEngine`, `val accounts: AccountService` y `companion fun open(databasePath: String, secrets: SecretStore): RustCore`.
  - `CoreCalls.kt`: `suspend fun <T> cancellableCall(block: (CancelToken) -> T): T`. Ejecuta `block` en `Dispatchers.IO`. Si la corrutina se cancela, llama a `token.cancel()`, espera a que `block` vuelva y relanza la `CancellationException`. `CoreException.Cancelled` se convierte en `CancellationException`. `Unauthorized`, `Network` y `RateLimited` pasan a la `ConnectorError` equivalente. El resto pasa a `IllegalStateException` con un texto fijo.
  - `LiveQueries.kt`: un contador `MutableStateFlow<Long>` por `DataTopic`, que incrementa `onDataChanged`. `fun <T> observe(vararg topics: DataTopic, query: () -> T): Flow<T>` = `combine(contadores) { query() }` en `Dispatchers.IO`, con `distinctUntilChanged()`. Combinar contadores de estado evita perder un cambio ocurrido durante la consulta. Mapa de temas: el comentario de `core/crates/store/src/notify.rs`; los ajustes y preferencias usan `Settings`.
  - `SecretStoreBridge`: implementa el `SecretStore` generado con `runBlocking` sobre el `SecretStore` de Kotlin. Captura **cualquier** excepción y lanza `SecretStoreException.Failed()`, sin el texto original.
  - `TestCores.kt`: `fun openTestCore(secrets: SecretStore = InMemorySecretStore()): RustCore`. Usa una carpeta temporal que se borra al cerrar el core. Lo usan las pruebas de `:shared:ui`.
- Gradle: el plugin `logros.kmp.library`. `buildRustHost` (`cargo build -p logros-ffi`) alimenta a `generateUniffiKotlin`, que ahora genera desde la biblioteca del PC (`core/target/debug/logros_ffi.dll` o el nombre de `System.mapLibraryName`) hacia `build/generated/uniffi`, añadido a `commonMain`. Todas las tareas de compilación de Kotlin dependen de `generateUniffiKotlin`. `buildRustAndroid` (cargo-ndk) alimenta `jniLibs` de Android. Una tarea `Sync` copia la biblioteca del PC a `build/rustHostResources/<prefijo JNA>/` (`win32-x86-64`, `linux-x86-64`, `darwin-aarch64` o `darwin-x86-64`, según `os.name`/`os.arch`), que se añade a los recursos de `desktopMain`: JNA la encuentra en el classpath tanto en las pruebas como en `desktopApp`. Se quita el `systemProperty("jna.library.path", …)`. Dependencias: `androidMain` lleva `jna@aar`, `libs.tink.android` y `libs.androidx.datastore.preferences` (por `AndroidSecretStore`); `desktopMain` lleva `libs.jna` y `libs.jna.platform` (por `DpapiSecretStore`); `commonMain` lleva `kotlinx-coroutines-core` y `kotlinx-datetime`; `desktopTest` lleva `kotlin-test` y `kotlinx-coroutines-test`.

- [ ] **Step 1:** Escribir `RustCoreTest` con `openTestCore()`:
  - `observeAccounts_reemits_after_upsert`: la primera emisión está vacía y tras `upsertAccount` llega la cuenta.
  - `preferences_round_trip_through_core`: `setSyncInterval(HOURS_6)` y `syncInterval.first() == HOURS_6`; un valor corrupto escrito con `settings.put` vuelve al valor por defecto.
  - `cancelling_the_coroutine_cancels_the_token` (Review Focus 1): `cancellableCall` con un bloque que espera a que el token se cancele. Se cancela el `Job`, el bloque ve `isCancelled() == true` y el `Job` termina cancelado.
  - `secret_store_exception_text_is_not_leaked` (Review Focus 3): un `SecretStore` que lanza `IllegalStateException("key=SECRET")` hace que `sync.syncAll()` termine sin excepción, y ningún `observeSyncErrors()` ni mensaje contiene `SECRET`.
  - `metrics_functions_delegate_to_core`: `rank(100.0) == Rank.S` y `formatDurationEs(30.minutes) == "menos de 1 hora"`.
- [ ] **Step 2:** `./gradlew :core-bindings:desktopTest` → falla.
- [ ] **Step 3:** Implementar el módulo, los mapeadores (`Mappers.kt`: FFI ↔ dominio, `Instant` ↔ `_ms`) y las clases de arriba.
- [ ] **Step 4:** `./gradlew :core-bindings:desktopTest :core-bindings:assembleDebug :androidApp:assembleDebug :shared:ui:desktopTest` en verde (la interfaz aún usa el core Kotlin).
- [ ] **Step 5:** Commit `feat(android): core-bindings KMP con el dominio Kotlin sobre el core en Rust`.

### Task 6: La interfaz usa el core en Rust y se borra el core Kotlin

**Files:**
- Modify: `apps/android/shared/ui/build.gradle.kts` (cambiar las dependencias de `:shared:core`, `:shared:data` y `:shared:connectors:*` por `api(project(":core-bindings"))`), `shared/ui/src/commonMain/…/di/SharedModule.kt`, `androidMain/…/di/AndroidModule.kt`, `desktopMain/…/di/DesktopModule.kt`, `AppRoot.kt`, `link/{Ra,Steam,Psn,Xbox}LinkViewModel.kt`, `link/*Screen.kt` y `accounts/AccountsScreen.kt` (desvincular), `androidMain`/`desktopMain` `link/PsnWebLogin.*.kt` (solo si cambian los `import`), `apps/android/androidApp/build.gradle.kts`, `LogrosApplication.kt` y `sync/SyncWorker.kt`, `desktopApp/src/…/Main.kt`, `apps/android/settings.gradle.kts`
- Delete: `apps/android/shared/core/`, `shared/data/`, `shared/connectors/`, `shared/ui/src/commonMain/…/link/AccountLinker.kt`, `shared/ui/src/desktopTest/…/di/ConnectorsFromSecretsTest.kt` y `…/link/AccountLinkerTest.kt`
- Test: las pruebas de `shared/ui/src/desktopTest/` que usan `SqlAchievementRepository`, `LogrosDatabase`, `InMemorySettingsStore` con `UserPreferencesRepository`, `SqlGameArtRepository` o `SyncEngine(...)` (lista exacta en la nota de abajo), más `desktopTest/…/testing/{FakeSyncEngine,FakeAccountService}.kt` (nuevos)

**Interfaces:**
- Consumes: todo lo de la Task 5.
- Produces:
  - DI: `sharedModule` define `AppScope` y los puertos (`single<AchievementRepository> { get<RustCore>().achievements }`, y lo mismo para `GameArtRepository`, `SettingsStore`, `UserPreferencesRepository`, `SyncEngine` y `AccountService`). `androidModule(context)` define `single<SecretStore> { AndroidSecretStore(ctx) }` y `single { RustCore.open(ctx.getDatabasePath("logros.db").absolutePath, get()) }`. `desktopModule()` hace lo mismo con `DpapiSecretStore` y la ruta de escritorio de Global Constraints. `HttpClient` y `VideoCache` siguen igual.
  - `RaLinkViewModel(accounts: AccountService, onLinked: suspend () -> Unit)`, y lo mismo para `SteamLinkViewModel`, `PsnLinkViewModel` y `XboxLinkViewModel`. Sus métodos públicos son los de hoy y delegan en `AccountService`. Llaman a `onLinked()` solo si el resultado es `LinkResult.Ok`.
  - `SyncWorker.doWork()` llama a `engine.syncAll()` sobre el puerto: cancelar el worker cancela la sincronización en Rust (Task 5). `desktopApp`, al cerrar, llama a `koin.get<RustCore>().close()` (que hace `shutdown()` y después `destroy()` del objeto generado) después de liberar los videos.
- Nota para las pruebas: `GameDetailScreenTest`, `GameListScreenTest`, `GameViewModelsTest`, `HomeScreenTest`, `HomeViewModelsTest`, `ProfileScreenTest`, `StatsScreenTest` y `StatsViewModelTest` siembran ahora con `openTestCore().achievements` (mismas llamadas `saveGameSummary`, `saveGameDetail`, `upsertAccount`, `setSyncError`…) y cierran el core al terminar. Las que construían `SyncEngine(...)` con conectores falsos (`AccountsFocusTest`, `AppNavigationTest`, `SettingsScreenTest` y `SyncStatusTest`) usan `FakeSyncEngine`. Este implementa el puerto con `MutableStateFlow` y un `syncAll` configurable que puede sembrar el core de prueba. Las 4 suites `*LinkViewModelTest` se reescriben contra `FakeAccountService` y comprueban tres cosas: delegación, `onLinked` solo con `Ok` y propagación de la cancelación. La lógica ya está portada en la Task 2. `LinkScreensFocusTest` usa `FakeAccountService`. Ninguna prueba de interfaz depende de la red.

- [ ] **Step 1:** Cambiar las dependencias de `:shared:ui`, quitar los `include` de `:shared:core`, `:shared:data` y `:shared:connectors:*` en `settings.gradle.kts` y borrar esos módulos con `git rm -r`. Volver a añadir `implementation(project(":core-bindings"))` en `androidApp` y el registro de `coreVersion()`.
- [ ] **Step 2:** `./gradlew :shared:ui:compileKotlinDesktop` → falla; los errores marcan cada punto que hay que adaptar.
- [ ] **Step 3:** Adaptar DI, `AppRoot`, los ViewModels de vinculación, `AccountsScreen`, `SyncWorker`, `LogrosApplication` y `desktopApp/Main.kt` a los puertos de la Task 5.
- [ ] **Step 4:** Adaptar las pruebas según la nota y borrar las dos suites portadas a Rust.
- [ ] **Step 5:** `./gradlew :shared:ui:desktopTest :core-bindings:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlinJvm` en verde.
- [ ] **Step 6:** Commit `feat(android): la interfaz usa el core en Rust y se borra el core Kotlin`.

### Task 7: Verificación en dispositivo, paridad y documentación

**Files:**
- Modify: `docs/paridad-core-rust.md` (sección `ui` con `ConnectorsFromSecretsTest` → `core/crates/app/tests/sources.rs`, `AccountLinkerTest` y la lógica de los `*LinkViewModelTest` → `core/crates/app/tests/link.rs`, `DpapiSecretStoreTest` → `apps/android/core-bindings/src/desktopTest/…`; «Diferencias de la fase 5»; notas para las fases 6 y 7), `docs/superpowers/specs/2026-12-01-core-rust-design.md` (§5: crate `app/`, regla de dependencias y el módulo `core-bindings` KMP), `README.md` (módulos)

- [ ] **Step 1:** Comprobar la continuidad en un emulador o dispositivo. Instalar el APK de `main` (`git worktree add` de `main`, `./gradlew :androidApp:installDebug`), vincular al menos una cuenta y sincronizar. Instalar encima el APK de esta rama **sin desinstalar** y comprobar que la cuenta y los juegos siguen ahí, que sincronizar funciona y que el ajuste de intervalo reprograma el worker. Si no hay emulador, dejar la lista de comprobación y los comandos en el informe para el dueño.
- [ ] **Step 2:** `./gradlew :desktopApp:run`: abre la BD de escritorio existente y muestra los datos.
- [ ] **Step 3:** Actualizar los tres documentos.
- [ ] **Step 4:** Verificación completa: `cargo test --workspace --all-features`, clippy y fmt desde `core/`; `./gradlew :shared:ui:desktopTest :core-bindings:desktopTest :androidApp:assembleDebug` desde `apps/android/`; `dotnet build apps/windows/Logros.slnx`.
- [ ] **Step 5:** Commit `docs: paridad de la fase 5 (Android sobre Rust)`.
