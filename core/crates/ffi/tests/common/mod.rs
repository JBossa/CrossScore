//! Utilidades y dobles compartidos por las pruebas de integración de `logros-ffi`.
#![allow(clippy::unwrap_used, clippy::expect_used, dead_code)]

use std::collections::{BTreeMap, VecDeque};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use async_trait::async_trait;
use logros_app::{
    ConnectorFactory, HttpConnectorFactory, MemorySecretStore, PsnAuthPort, SteamBorrowedStore,
    XboxAuthPort,
};
use logros_connector_psn::{PsnTitleMapStore, PsnTokenStore, PsnTokens};
use logros_connector_xbox::{XboxDeviceCode, XboxTokenStore, XboxTokens};
use logros_ffi::{
    CoreConfig, CoreListener, DataTopic, LogrosCore, SecretStore, SecretStoreError, SyncState,
};
use logros_http::testing::fixture;
use logros_http::{Clock, HttpRequest, HttpTransport, RawResponse, SystemClock, TransportError};
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameArt, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector,
};
use tempfile::TempDir;
use tokio::sync::{Notify, watch};

/// Adaptador de [`MemorySecretStore`] para el callback `SecretStore` exportado por UniFFI.
#[derive(Default)]
pub struct MemoryFfiSecretStore {
    inner: MemorySecretStore,
}

impl SecretStore for MemoryFfiSecretStore {
    fn get(&self, key: String) -> Result<Option<String>, SecretStoreError> {
        logros_app::SecretStore::get(&self.inner, &key).map_err(|_| SecretStoreError::Failed)
    }

    fn put(&self, key: String, value: String) -> Result<(), SecretStoreError> {
        logros_app::SecretStore::put(&self.inner, &key, &value)
            .map_err(|_| SecretStoreError::Failed)
    }

    fn remove(&self, key: String) -> Result<(), SecretStoreError> {
        logros_app::SecretStore::remove(&self.inner, &key).map_err(|_| SecretStoreError::Failed)
    }
}

/// Señal reutilizable entre hilos `std::thread` y tareas de Tokio: una vez abierta,
/// cualquier espera presente o futura vuelve de inmediato.
#[derive(Clone)]
pub struct Gate {
    inner: Arc<GateInner>,
}

struct GateInner {
    tx: watch::Sender<bool>,
    ready: Mutex<bool>,
    cv: Condvar,
}

impl Default for Gate {
    fn default() -> Self {
        Self::new()
    }
}

impl Gate {
    pub fn new() -> Self {
        let (tx, _rx) = watch::channel(false);
        Self {
            inner: Arc::new(GateInner {
                tx,
                ready: Mutex::new(false),
                cv: Condvar::new(),
            }),
        }
    }

    pub fn open(&self) {
        *self.inner.ready.lock().unwrap() = true;
        let _ = self.inner.tx.send_replace(true);
        self.inner.cv.notify_all();
    }

    pub async fn wait_async(&self) {
        let mut rx = self.inner.tx.subscribe();
        let _ = rx.wait_for(|&open| open).await;
    }

    pub fn wait_blocking(&self, timeout: Duration) -> bool {
        let guard = self.inner.ready.lock().unwrap();
        let (guard, _) = self
            .inner
            .cv
            .wait_timeout_while(guard, timeout, |ready| !*ready)
            .unwrap();
        *guard
    }
}

/// Almacén de secretos en memoria que abre una señal cada vez que se guarda una clave concreta.
pub struct NotifyingSecretStore {
    inner: MemorySecretStore,
    watched_key: &'static str,
    on_put: Gate,
}

impl NotifyingSecretStore {
    pub fn new(watched_key: &'static str, on_put: Gate) -> Arc<Self> {
        Arc::new(Self {
            inner: MemorySecretStore::new(),
            watched_key,
            on_put,
        })
    }

    pub fn seed(&self, key: &str, value: &str) {
        logros_app::SecretStore::put(&self.inner, key, value).unwrap();
    }
}

impl logros_app::SecretStore for NotifyingSecretStore {
    fn get(&self, key: &str) -> Result<Option<String>, logros_app::SecretStoreError> {
        self.inner.get(key)
    }

    fn put(&self, key: &str, value: &str) -> Result<(), logros_app::SecretStoreError> {
        self.inner.put(key, value)?;
        if key == self.watched_key {
            self.on_put.open();
        }
        Ok(())
    }

    fn remove(&self, key: &str) -> Result<(), logros_app::SecretStoreError> {
        self.inner.remove(key)
    }
}

/// Listener de pruebas que registra los avisos recibidos y permite esperarlos con tiempo límite.
#[derive(Default)]
pub struct RecordingListener {
    topics: Mutex<Vec<Vec<DataTopic>>>,
    sync_states: Mutex<Vec<SyncState>>,
    notify: Condvar,
}

impl RecordingListener {
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }

    /// Espera hasta que llegue algún lote que contenga `expected` o venza `timeout`.
    pub fn wait_for_topic(&self, expected: DataTopic, timeout: Duration) -> Option<Vec<DataTopic>> {
        let deadline = Instant::now() + timeout;
        let mut guard = self.topics.lock().unwrap();
        loop {
            if let Some(batch) = guard.iter().find(|batch| batch.contains(&expected)) {
                return Some(batch.clone());
            }
            let remaining = deadline.saturating_duration_since(Instant::now());
            if remaining.is_zero() {
                return None;
            }
            let (next_guard, wait) = self.notify.wait_timeout(guard, remaining).unwrap();
            guard = next_guard;
            if wait.timed_out() {
                return guard
                    .iter()
                    .find(|batch| batch.contains(&expected))
                    .cloned();
            }
        }
    }

    /// Espera hasta que algún [`SyncState`] recibido cumpla `predicate` o venza `timeout`.
    pub fn wait_for_sync_state(
        &self,
        predicate: impl Fn(&SyncState) -> bool,
        timeout: Duration,
    ) -> Option<SyncState> {
        let deadline = Instant::now() + timeout;
        let mut guard = self.sync_states.lock().unwrap();
        loop {
            if let Some(state) = guard.iter().rev().find(|state| predicate(state)) {
                return Some(state.clone());
            }
            let remaining = deadline.saturating_duration_since(Instant::now());
            if remaining.is_zero() {
                return None;
            }
            let (next_guard, wait) = self.notify.wait_timeout(guard, remaining).unwrap();
            guard = next_guard;
            if wait.timed_out() {
                return guard.iter().rev().find(|state| predicate(state)).cloned();
            }
        }
    }

    pub fn received_topics(&self) -> Vec<Vec<DataTopic>> {
        self.topics.lock().unwrap().clone()
    }

    pub fn received_sync_states(&self) -> Vec<SyncState> {
        self.sync_states.lock().unwrap().clone()
    }
}

impl CoreListener for RecordingListener {
    fn on_data_changed(&self, topics: Vec<DataTopic>) {
        self.topics.lock().unwrap().push(topics);
        self.notify.notify_all();
    }

    fn on_sync_state(&self, state: SyncState) {
        self.sync_states.lock().unwrap().push(state);
        self.notify.notify_all();
    }
}

/// Listener vacío para pruebas que no inspeccionan notificaciones.
#[derive(Default)]
pub struct NoopListener;

impl CoreListener for NoopListener {
    fn on_data_changed(&self, _topics: Vec<DataTopic>) {}

    fn on_sync_state(&self, _state: SyncState) {}
}

/// Conector falso configurable para las pruebas de integración de `logros-ffi`.
pub struct FakeConnector {
    platform: Platform,
    profile_result: Mutex<Result<Account, ConnectorError>>,
    games_result: Mutex<Result<Vec<GameSummary>, ConnectorError>>,
    details: Mutex<BTreeMap<String, Result<GameDetail, ConnectorError>>>,
    profile_notify: Mutex<Option<(Gate, Arc<Notify>)>>,
    profile_gate: Mutex<Option<(Gate, Gate)>>,
    detail_gate: Mutex<Option<(Gate, Gate)>>,
    panic_next_profile: AtomicBool,
    profile_calls: AtomicUsize,
    active_profile_calls: AtomicUsize,
    max_concurrent_profile_calls: AtomicUsize,
}

struct ConcurrencyGuard<'a> {
    active: &'a AtomicUsize,
}

impl Drop for ConcurrencyGuard<'_> {
    fn drop(&mut self) {
        self.active.fetch_sub(1, Ordering::AcqRel);
    }
}

impl FakeConnector {
    pub fn new(platform: Platform) -> Arc<Self> {
        Arc::new(Self {
            platform,
            profile_result: Mutex::new(Ok(Account {
                platform,
                external_id: format!("{platform:?}-user"),
                username: format!("usuario-{platform:?}"),
                avatar_url: None,
                native_stats: BTreeMap::new(),
            })),
            games_result: Mutex::new(Ok(Vec::new())),
            details: Mutex::new(BTreeMap::new()),
            profile_notify: Mutex::new(None),
            profile_gate: Mutex::new(None),
            detail_gate: Mutex::new(None),
            panic_next_profile: AtomicBool::new(false),
            profile_calls: AtomicUsize::new(0),
            active_profile_calls: AtomicUsize::new(0),
            max_concurrent_profile_calls: AtomicUsize::new(0),
        })
    }

    pub fn set_profile_result(&self, result: Result<Account, ConnectorError>) {
        *self.profile_result.lock().unwrap() = result;
    }

    pub fn set_games_result(&self, result: Result<Vec<GameSummary>, ConnectorError>) {
        *self.games_result.lock().unwrap() = result;
    }

    pub fn set_game_detail(&self, game_id: &str, result: Result<GameDetail, ConnectorError>) {
        self.details
            .lock()
            .unwrap()
            .insert(game_id.to_owned(), result);
    }

    pub fn set_profile_notify(&self, entered: Gate, notify: Arc<Notify>) {
        *self.profile_notify.lock().unwrap() = Some((entered, notify));
    }

    pub fn clear_profile_notify(&self) {
        *self.profile_notify.lock().unwrap() = None;
    }

    pub fn set_profile_gate(&self, entered: Gate, release: Gate) {
        *self.profile_gate.lock().unwrap() = Some((entered, release));
    }

    pub fn set_detail_gate(&self, entered: Gate, release: Gate) {
        *self.detail_gate.lock().unwrap() = Some((entered, release));
    }

    pub fn panic_next_profile(&self) {
        self.panic_next_profile.store(true, Ordering::Release);
    }

    pub fn profile_calls(&self) -> usize {
        self.profile_calls.load(Ordering::Acquire)
    }

    pub fn max_concurrent_profile_calls(&self) -> usize {
        self.max_concurrent_profile_calls.load(Ordering::Acquire)
    }
}

#[async_trait]
impl PlatformConnector for FakeConnector {
    fn platform(&self) -> Platform {
        self.platform
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let in_flight = self.active_profile_calls.fetch_add(1, Ordering::AcqRel) + 1;
        self.max_concurrent_profile_calls
            .fetch_max(in_flight, Ordering::AcqRel);
        let _concurrency_guard = ConcurrencyGuard {
            active: &self.active_profile_calls,
        };
        self.profile_calls.fetch_add(1, Ordering::AcqRel);
        if self.panic_next_profile.swap(false, Ordering::AcqRel) {
            panic!("pánico simulado en fetch_profile");
        }
        let notify = self.profile_notify.lock().unwrap().clone();
        if let Some((entered, notify)) = notify {
            entered.open();
            notify.notified().await;
        }
        let gate = self.profile_gate.lock().unwrap().clone();
        if let Some((entered, release)) = gate {
            entered.open();
            release.wait_async().await;
        }
        self.profile_result.lock().unwrap().clone()
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        self.games_result.lock().unwrap().clone()
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let gate = self.detail_gate.lock().unwrap().clone();
        if let Some((entered, release)) = gate {
            entered.open();
            release.wait_async().await;
        }
        self.details
            .lock()
            .unwrap()
            .get(&game.external_id)
            .cloned()
            .unwrap_or_else(|| {
                Ok(GameDetail {
                    group_awards: Default::default(),
                    metadata: None,
                    game: Game {
                        key: game.clone(),
                        title: format!("Juego {}", game.external_id),
                        cover_url: None,
                        icon_url: None,
                        sub_platform: None,
                        last_played_at: None,
                        playtime_minutes: None,
                    },
                    groups: Vec::new(),
                    achievements: Vec::new(),
                    unlocks: Vec::new(),
                })
            })
    }
}

/// Fuente de arte falsa para pruebas de sincronización de arte.
pub struct FakeArtSource {
    find_result: Mutex<Result<Option<GameArt>, ConnectorError>>,
    find_gate: Mutex<Option<(Gate, Gate)>>,
    titles: Mutex<Vec<String>>,
}

impl FakeArtSource {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            find_result: Mutex::new(Ok(None)),
            find_gate: Mutex::new(None),
            titles: Mutex::new(Vec::new()),
        })
    }

    pub fn set_find_result(&self, result: Result<Option<GameArt>, ConnectorError>) {
        *self.find_result.lock().unwrap() = result;
    }

    pub fn set_find_gate(&self, entered: Gate, release: Gate) {
        *self.find_gate.lock().unwrap() = Some((entered, release));
    }

    pub fn calls(&self) -> usize {
        self.titles.lock().unwrap().len()
    }

    pub fn titles(&self) -> Vec<String> {
        self.titles.lock().unwrap().clone()
    }
}

#[async_trait]
impl ArtSource for FakeArtSource {
    async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError> {
        self.titles.lock().unwrap().push(game.title.clone());
        let gate = self.find_gate.lock().unwrap().clone();
        if let Some((entered, release)) = gate {
            entered.open();
            release.wait_async().await;
        }
        self.find_result.lock().unwrap().clone()
    }
}

/// Autenticador de PSN falso para pruebas de vinculación.
pub struct FakePsnAuth {
    code_result: Mutex<Result<String, ConnectorError>>,
    tokens_result: Mutex<Result<PsnTokens, ConnectorError>>,
}

impl FakePsnAuth {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            code_result: Mutex::new(Ok("psn-code".to_owned())),
            tokens_result: Mutex::new(Ok(PsnTokens {
                access_token: "psn-access".to_owned(),
                access_expires_at: 1_000,
                refresh_token: "psn-refresh".to_owned(),
                refresh_expires_at: 2_000,
            })),
        })
    }
}

#[async_trait]
impl PsnAuthPort for FakePsnAuth {
    async fn code_from_npsso(&self, _npsso: &str) -> Result<String, ConnectorError> {
        self.code_result.lock().unwrap().clone()
    }

    async fn tokens_from_code(&self, _code: &str) -> Result<PsnTokens, ConnectorError> {
        self.tokens_result.lock().unwrap().clone()
    }
}

/// Autenticador de Xbox falso para pruebas de vinculación y cancelación.
pub struct FakeXboxAuth {
    device_code_result: Mutex<Result<XboxDeviceCode, ConnectorError>>,
    tokens_result: Mutex<Result<XboxTokens, ConnectorError>>,
    xsts_result: Mutex<Result<XboxTokens, ConnectorError>>,
    await_tokens_gate: Mutex<Option<(Gate, Gate)>>,
}

impl FakeXboxAuth {
    pub fn new() -> Arc<Self> {
        let default_tokens = XboxTokens {
            refresh_token: "xbox-refresh".to_owned(),
            access_token: "xbox-access".to_owned(),
            access_expires_at: 1_000,
            user_token: Some("ut".to_owned()),
            xsts: Some("xsts".to_owned()),
            xsts_expires_at: 2_000,
            user_hash: Some("uhs".to_owned()),
            xuid: Some("xuid".to_owned()),
        };
        Arc::new(Self {
            device_code_result: Mutex::new(Ok(XboxDeviceCode {
                user_code: "ABCD1234".to_owned(),
                verification_uri: "https://www.microsoft.com/link".to_owned(),
                device_code: "DEV-CODE".to_owned(),
                expires_in_seconds: 900,
                interval_seconds: 5,
            })),
            tokens_result: Mutex::new(Ok(default_tokens.clone())),
            xsts_result: Mutex::new(Ok(default_tokens)),
            await_tokens_gate: Mutex::new(None),
        })
    }

    pub fn set_device_code_result(&self, result: Result<XboxDeviceCode, ConnectorError>) {
        *self.device_code_result.lock().unwrap() = result;
    }

    pub fn set_await_tokens_gate(&self, entered: Gate, release: Gate) {
        *self.await_tokens_gate.lock().unwrap() = Some((entered, release));
    }
}

#[async_trait]
impl XboxAuthPort for FakeXboxAuth {
    async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError> {
        self.device_code_result.lock().unwrap().clone()
    }

    async fn await_tokens(&self, _code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError> {
        let gate = self.await_tokens_gate.lock().unwrap().clone();
        if let Some((entered, release)) = gate {
            entered.open();
            release.wait_async().await;
        }
        self.tokens_result.lock().unwrap().clone()
    }

    async fn authorize_xsts(&self, _tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        self.xsts_result.lock().unwrap().clone()
    }
}

/// Fábrica falsa reutilizable para pruebas de `LogrosCore`.
pub struct FakeConnectorFactory {
    ra: Arc<FakeConnector>,
    steam: Arc<FakeConnector>,
    psn: Arc<FakeConnector>,
    xbox: Arc<FakeConnector>,
    art: Arc<FakeArtSource>,
    psn_auth: Arc<FakePsnAuth>,
    xbox_auth: Arc<FakeXboxAuth>,
    resolve_steam_result: Mutex<Result<String, ConnectorError>>,
    xbox_auth_queue: Mutex<VecDeque<Arc<FakeXboxAuth>>>,
}

impl FakeConnectorFactory {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            ra: FakeConnector::new(Platform::RetroAchievements),
            steam: FakeConnector::new(Platform::Steam),
            psn: FakeConnector::new(Platform::Psn),
            xbox: FakeConnector::new(Platform::Xbox),
            art: FakeArtSource::new(),
            psn_auth: FakePsnAuth::new(),
            xbox_auth: FakeXboxAuth::new(),
            resolve_steam_result: Mutex::new(Ok("76561198000000000".to_owned())),
            xbox_auth_queue: Mutex::new(VecDeque::new()),
        })
    }

    pub fn ra(&self) -> &Arc<FakeConnector> {
        &self.ra
    }

    pub fn steam(&self) -> &Arc<FakeConnector> {
        &self.steam
    }

    pub fn psn(&self) -> &Arc<FakeConnector> {
        &self.psn
    }

    pub fn xbox(&self) -> &Arc<FakeConnector> {
        &self.xbox
    }

    pub fn art(&self) -> &Arc<FakeArtSource> {
        &self.art
    }

    pub fn xbox_auth_fake(&self) -> &Arc<FakeXboxAuth> {
        &self.xbox_auth
    }
}

#[async_trait]
impl ConnectorFactory for FakeConnectorFactory {
    fn retroachievements(&self, _username: &str, _api_key: &str) -> Arc<dyn PlatformConnector> {
        Arc::clone(&self.ra) as Arc<dyn PlatformConnector>
    }

    fn steam(
        &self,
        _steam_id: &str,
        _api_key: &str,
        _borrowed: Option<Arc<dyn SteamBorrowedStore>>,
    ) -> Arc<dyn PlatformConnector> {
        Arc::clone(&self.steam) as Arc<dyn PlatformConnector>
    }

    fn psn(
        &self,
        _tokens: Arc<dyn PsnTokenStore>,
        _titles: Arc<dyn PsnTitleMapStore>,
    ) -> Arc<dyn PlatformConnector> {
        Arc::clone(&self.psn) as Arc<dyn PlatformConnector>
    }

    fn xbox(&self, _tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector> {
        Arc::clone(&self.xbox) as Arc<dyn PlatformConnector>
    }

    fn steamgriddb(&self, _api_key: &str) -> Arc<dyn ArtSource> {
        Arc::clone(&self.art) as Arc<dyn ArtSource>
    }

    async fn resolve_steam_id(
        &self,
        _api_key: &str,
        _input: &str,
    ) -> Result<String, ConnectorError> {
        self.resolve_steam_result.lock().unwrap().clone()
    }

    fn psn_auth(&self) -> Arc<dyn PsnAuthPort> {
        Arc::clone(&self.psn_auth) as Arc<dyn PsnAuthPort>
    }

    fn xbox_auth(&self) -> Arc<dyn XboxAuthPort> {
        if let Some(queued) = self.xbox_auth_queue.lock().unwrap().pop_front() {
            queued as Arc<dyn XboxAuthPort>
        } else {
            Arc::clone(&self.xbox_auth) as Arc<dyn XboxAuthPort>
        }
    }
}

/// Transporte HTTP simulado para PSN que retiene la respuesta de `/token` hasta que la prueba la suelta.
pub struct HoldingPsnTransport {
    pub token_started: Gate,
    pub release_token: Gate,
}

impl HoldingPsnTransport {
    pub fn new(token_started: Gate, release_token: Gate) -> Arc<Self> {
        Arc::new(Self {
            token_started,
            release_token,
        })
    }
}

#[async_trait]
impl HttpTransport for HoldingPsnTransport {
    async fn send(&self, req: &HttpRequest) -> Result<RawResponse, TransportError> {
        let url = req.url().unwrap();
        let path = url.path();
        if path.ends_with("/token") {
            self.token_started.open();
            self.release_token.wait_async().await;
            return Ok(RawResponse {
                status: 200,
                headers: vec![("content-type".to_owned(), "application/json".to_owned())],
                body: fixture("psn/tokens.json"),
            });
        }
        let body = if path.ends_with("/trophySummary") {
            fixture("psn/trophy_summary.json")
        } else if path.ends_with("/profiles") {
            fixture("psn/profiles.json")
        } else if path.ends_with("/trophyTitles") {
            r#"{"trophyTitles":[],"totalItemCount":0}"#.to_owned()
        } else {
            return Ok(RawResponse {
                status: 404,
                headers: Vec::new(),
                body: String::new(),
            });
        };
        Ok(RawResponse {
            status: 200,
            headers: vec![("content-type".to_owned(), "application/json".to_owned())],
            body,
        })
    }
}

/// Crea una ruta temporal para una base de datos SQLite.
pub fn temp_db_path() -> (TempDir, PathBuf) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    (dir, path)
}

/// Copia el fixture `core/fixtures/db/<version>.db` a una carpeta temporal.
pub fn copy_db_fixture(version: u32) -> (TempDir, PathBuf) {
    let (dir, path) = temp_db_path();
    let source = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures/db")
        .join(format!("{version}.db"));
    std::fs::copy(source, &path).unwrap();
    (dir, path)
}

/// Abre un [`LogrosCore`] con `with_parts` sobre una BD temporal y un [`MemorySecretStore`].
pub fn open_test_core() -> (TempDir, Arc<LogrosCore>, Arc<RecordingListener>) {
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = Arc::new(HttpConnectorFactory::system().unwrap());
    let clock = Arc::new(SystemClock);
    open_test_core_with_parts(secrets, factory, clock)
}

/// Abre un [`LogrosCore`] con `with_parts` usando los dobles de prueba indicados.
pub fn open_test_core_with_parts(
    secrets: Arc<dyn logros_app::SecretStore>,
    factory: Arc<dyn ConnectorFactory>,
    clock: Arc<dyn Clock>,
) -> (TempDir, Arc<LogrosCore>, Arc<RecordingListener>) {
    let (dir, path) = temp_db_path();
    let listener = RecordingListener::new();
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        secrets,
        listener.clone(),
        factory,
        clock,
    )
    .unwrap();
    (dir, core, listener)
}
