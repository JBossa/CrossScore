#![allow(clippy::unwrap_used, dead_code)]

use std::collections::{BTreeMap, VecDeque};
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use logros_app::{
    ConnectorFactory, PsnAuthPort, SecretStore, SecretStoreError, SteamBorrowedStore, XboxAuthPort,
};
use logros_connector_psn::{PsnTitleMapStore, PsnTokenStore, PsnTokens};
use logros_connector_xbox::{XboxDeviceCode, XboxTokenStore, XboxTokens};
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameArt, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector,
};
use tokio::sync::watch;

/// Equivale a `CompletableDeferred<Unit>` en Kotlin: una vez abierto, toda espera
/// actual o futura vuelve de inmediato.
#[derive(Clone)]
pub struct Gate {
    tx: watch::Sender<bool>,
}

impl Gate {
    pub fn new() -> Self {
        let (tx, _rx) = watch::channel(false);
        Self { tx }
    }

    pub fn complete(&self) {
        self.tx.send_replace(true);
    }

    pub async fn wait(&self) {
        let mut rx = self.tx.subscribe();
        let _ = rx.wait_for(|&open| open).await;
    }
}

/// Conector falso configurable para las pruebas de `logros-app`.
pub struct FakeConnector {
    platform: Platform,
    profile_result: Mutex<Result<Account, ConnectorError>>,
    games_result: Mutex<Result<Vec<GameSummary>, ConnectorError>>,
    call_log: Mutex<Vec<&'static str>>,
}

impl FakeConnector {
    pub fn new(platform: Platform) -> Arc<Self> {
        Arc::new(Self {
            platform,
            profile_result: Mutex::new(Ok(Account {
                platform,
                external_id: "u".to_owned(),
                username: "user".to_owned(),
                avatar_url: None,
                native_stats: BTreeMap::new(),
            })),
            games_result: Mutex::new(Ok(Vec::new())),
            call_log: Mutex::new(Vec::new()),
        })
    }

    pub fn set_profile_result(&self, result: Result<Account, ConnectorError>) {
        *self.profile_result.lock().unwrap() = result;
    }

    pub fn set_games_result(&self, result: Result<Vec<GameSummary>, ConnectorError>) {
        *self.games_result.lock().unwrap() = result;
    }

    pub fn call_log(&self) -> Vec<&'static str> {
        self.call_log.lock().unwrap().clone()
    }
}

#[async_trait]
impl PlatformConnector for FakeConnector {
    fn platform(&self) -> Platform {
        self.platform
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        self.call_log.lock().unwrap().push("fetch_profile");
        self.profile_result.lock().unwrap().clone()
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        self.call_log.lock().unwrap().push("fetch_games");
        self.games_result.lock().unwrap().clone()
    }

    async fn fetch_game_detail(&self, _game: &GameKey) -> Result<GameDetail, ConnectorError> {
        Err(ConnectorError::Unexpected(
            "no implementado en prueba".into(),
        ))
    }
}

/// Conector de PSN que recibe el almacén de tokens para simular una renovación durante `fetch_profile`.
struct PsnStoreConnector {
    inner: Arc<FakeConnector>,
    store: Arc<dyn PsnTokenStore>,
    refreshed: Option<PsnTokens>,
}

#[async_trait]
impl PlatformConnector for PsnStoreConnector {
    fn platform(&self) -> Platform {
        Platform::Psn
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        if let Some(tokens) = &self.refreshed {
            let _ = self.store.save(tokens.clone()).await;
        }
        self.inner.fetch_profile().await
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        self.inner.fetch_games().await
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        self.inner.fetch_game_detail(game).await
    }
}

/// Conector de Xbox que inspecciona y opcionalmente renueva los tokens del almacén durante `fetch_profile`.
struct XboxStoreConnector {
    inner: Arc<FakeConnector>,
    store: Arc<dyn XboxTokenStore>,
    refreshed: Option<XboxTokens>,
    seen_xsts: Arc<Mutex<Vec<Option<String>>>>,
}

#[async_trait]
impl PlatformConnector for XboxStoreConnector {
    fn platform(&self) -> Platform {
        Platform::Xbox
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let xsts = self.store.load().await.and_then(|t| t.xsts);
        self.seen_xsts.lock().unwrap().push(xsts);
        if let Some(tokens) = &self.refreshed {
            let _ = self.store.save(tokens.clone()).await;
        }
        self.inner.fetch_profile().await
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        self.inner.fetch_games().await
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        self.inner.fetch_game_detail(game).await
    }
}

/// Fuente de arte falsa para las pruebas de `logros-app`.
pub struct FakeArtSource {
    find_result: Mutex<Result<Option<GameArt>, ConnectorError>>,
}

impl FakeArtSource {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            find_result: Mutex::new(Ok(None)),
        })
    }

    pub fn set_find_result(&self, result: Result<Option<GameArt>, ConnectorError>) {
        *self.find_result.lock().unwrap() = result;
    }
}

#[async_trait]
impl ArtSource for FakeArtSource {
    async fn find(&self, _game: &Game) -> Result<Option<GameArt>, ConnectorError> {
        self.find_result.lock().unwrap().clone()
    }
}

/// Autenticador de PSN falso para pruebas.
pub struct FakePsnAuth {
    code_result: Mutex<Result<String, ConnectorError>>,
    tokens_result: Mutex<Result<PsnTokens, ConnectorError>>,
    npsso_calls: Mutex<Vec<String>>,
    code_calls: Mutex<Vec<String>>,
}

impl FakePsnAuth {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            code_result: Mutex::new(Ok("code".to_owned())),
            tokens_result: Mutex::new(Ok(PsnTokens {
                access_token: "access".to_owned(),
                access_expires_at: 1_000,
                refresh_token: "refresh".to_owned(),
                refresh_expires_at: 2_000,
            })),
            npsso_calls: Mutex::new(Vec::new()),
            code_calls: Mutex::new(Vec::new()),
        })
    }

    pub fn set_code_result(&self, result: Result<String, ConnectorError>) {
        *self.code_result.lock().unwrap() = result;
    }

    pub fn set_tokens_result(&self, result: Result<PsnTokens, ConnectorError>) {
        *self.tokens_result.lock().unwrap() = result;
    }

    pub fn npsso_calls(&self) -> Vec<String> {
        self.npsso_calls.lock().unwrap().clone()
    }

    pub fn code_calls(&self) -> Vec<String> {
        self.code_calls.lock().unwrap().clone()
    }
}

#[async_trait]
impl PsnAuthPort for FakePsnAuth {
    async fn code_from_npsso(&self, npsso: &str) -> Result<String, ConnectorError> {
        self.npsso_calls.lock().unwrap().push(npsso.to_owned());
        self.code_result.lock().unwrap().clone()
    }

    async fn tokens_from_code(&self, code: &str) -> Result<PsnTokens, ConnectorError> {
        self.code_calls.lock().unwrap().push(code.to_owned());
        self.tokens_result.lock().unwrap().clone()
    }
}

/// Autenticador de Xbox falso para pruebas.
pub struct FakeXboxAuth {
    device_code_result: Mutex<Result<XboxDeviceCode, ConnectorError>>,
    tokens_result: Mutex<Result<XboxTokens, ConnectorError>>,
    xsts_result: Mutex<Result<XboxTokens, ConnectorError>>,
    await_tokens_gate: Mutex<Option<(Gate, Gate)>>,
    await_calls: Mutex<Vec<String>>,
}

impl FakeXboxAuth {
    pub fn new() -> Arc<Self> {
        let default_tokens = XboxTokens {
            refresh_token: "refresh".to_owned(),
            access_token: "access".to_owned(),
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
                device_code: "DEV-SECRET".to_owned(),
                expires_in_seconds: 900,
                interval_seconds: 5,
            })),
            tokens_result: Mutex::new(Ok(default_tokens.clone())),
            xsts_result: Mutex::new(Ok(default_tokens)),
            await_tokens_gate: Mutex::new(None),
            await_calls: Mutex::new(Vec::new()),
        })
    }

    pub fn set_device_code_result(&self, result: Result<XboxDeviceCode, ConnectorError>) {
        *self.device_code_result.lock().unwrap() = result;
    }

    pub fn set_tokens_result(&self, result: Result<XboxTokens, ConnectorError>) {
        *self.tokens_result.lock().unwrap() = result;
    }

    pub fn set_xsts_result(&self, result: Result<XboxTokens, ConnectorError>) {
        *self.xsts_result.lock().unwrap() = result;
    }

    pub fn set_await_tokens_gate(&self, entered: Gate, release: Gate) {
        *self.await_tokens_gate.lock().unwrap() = Some((entered, release));
    }

    pub fn await_calls(&self) -> Vec<String> {
        self.await_calls.lock().unwrap().clone()
    }
}

#[async_trait]
impl XboxAuthPort for FakeXboxAuth {
    async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError> {
        self.device_code_result.lock().unwrap().clone()
    }

    async fn await_tokens(&self, code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError> {
        self.await_calls
            .lock()
            .unwrap()
            .push(code.user_code.clone());
        let gate = self.await_tokens_gate.lock().unwrap().clone();
        if let Some((entered, release)) = gate {
            entered.complete();
            release.wait().await;
        }
        self.tokens_result.lock().unwrap().clone()
    }

    async fn authorize_xsts(&self, _tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        self.xsts_result.lock().unwrap().clone()
    }
}

/// Registro de cada conector o fuente de arte construido por [`FakeConnectorFactory`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BuiltCall {
    RetroAchievements {
        username: String,
        api_key: String,
    },
    Steam {
        steam_id: String,
        api_key: String,
        borrowed: bool,
    },
    Psn,
    Xbox,
    SteamGridDb {
        api_key: String,
    },
}

struct FakeFactoryState {
    calls: Vec<BuiltCall>,
    psn_stores: Vec<Arc<dyn PsnTokenStore>>,
    xbox_stores: Vec<Arc<dyn XboxTokenStore>>,
    resolve_steam_calls: Vec<(String, String)>,
    resolve_steam_result: Result<String, ConnectorError>,
    psn_refreshed_tokens: Option<PsnTokens>,
    xbox_refreshed_tokens: Option<XboxTokens>,
    xbox_auth_queue: VecDeque<Arc<FakeXboxAuth>>,
}

/// Fábrica falsa reutilizable que registra qué conectores y fuentes construye.
pub struct FakeConnectorFactory {
    state: Mutex<FakeFactoryState>,
    ra_connector: Arc<FakeConnector>,
    steam_connector: Arc<FakeConnector>,
    psn_connector: Arc<FakeConnector>,
    xbox_connector: Arc<FakeConnector>,
    xbox_seen_xsts: Arc<Mutex<Vec<Option<String>>>>,
    art_source: Arc<FakeArtSource>,
    psn_auth: Arc<FakePsnAuth>,
    xbox_auth: Arc<FakeXboxAuth>,
}

impl FakeConnectorFactory {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            state: Mutex::new(FakeFactoryState {
                calls: Vec::new(),
                psn_stores: Vec::new(),
                xbox_stores: Vec::new(),
                resolve_steam_calls: Vec::new(),
                resolve_steam_result: Ok("76561198000000000".to_owned()),
                psn_refreshed_tokens: None,
                xbox_refreshed_tokens: None,
                xbox_auth_queue: VecDeque::new(),
            }),
            ra_connector: FakeConnector::new(Platform::RetroAchievements),
            steam_connector: FakeConnector::new(Platform::Steam),
            psn_connector: FakeConnector::new(Platform::Psn),
            xbox_connector: FakeConnector::new(Platform::Xbox),
            xbox_seen_xsts: Arc::new(Mutex::new(Vec::new())),
            art_source: FakeArtSource::new(),
            psn_auth: FakePsnAuth::new(),
            xbox_auth: FakeXboxAuth::new(),
        })
    }

    pub fn calls(&self) -> Vec<BuiltCall> {
        self.state.lock().unwrap().calls.clone()
    }

    pub fn clear_calls(&self) {
        self.state.lock().unwrap().calls.clear();
    }

    pub fn psn_stores(&self) -> Vec<Arc<dyn PsnTokenStore>> {
        self.state.lock().unwrap().psn_stores.clone()
    }

    pub fn xbox_stores(&self) -> Vec<Arc<dyn XboxTokenStore>> {
        self.state.lock().unwrap().xbox_stores.clone()
    }

    pub fn resolve_steam_calls(&self) -> Vec<(String, String)> {
        self.state.lock().unwrap().resolve_steam_calls.clone()
    }

    pub fn ra_connector(&self) -> &Arc<FakeConnector> {
        &self.ra_connector
    }

    pub fn steam_connector(&self) -> &Arc<FakeConnector> {
        &self.steam_connector
    }

    pub fn psn_connector(&self) -> &Arc<FakeConnector> {
        &self.psn_connector
    }

    pub fn xbox_connector(&self) -> &Arc<FakeConnector> {
        &self.xbox_connector
    }

    pub fn xbox_seen_xsts(&self) -> Vec<Option<String>> {
        self.xbox_seen_xsts.lock().unwrap().clone()
    }

    pub fn art_source_fake(&self) -> &Arc<FakeArtSource> {
        &self.art_source
    }

    pub fn psn_auth_fake(&self) -> &Arc<FakePsnAuth> {
        &self.psn_auth
    }

    pub fn xbox_auth_fake(&self) -> &Arc<FakeXboxAuth> {
        &self.xbox_auth
    }

    pub fn push_xbox_auth(&self, auth: Arc<FakeXboxAuth>) {
        self.state.lock().unwrap().xbox_auth_queue.push_back(auth);
    }

    pub fn set_resolve_steam_result(&self, result: Result<String, ConnectorError>) {
        self.state.lock().unwrap().resolve_steam_result = result;
    }

    pub fn set_psn_refreshed_tokens(&self, tokens: Option<PsnTokens>) {
        self.state.lock().unwrap().psn_refreshed_tokens = tokens;
    }

    pub fn set_xbox_refreshed_tokens(&self, tokens: Option<XboxTokens>) {
        self.state.lock().unwrap().xbox_refreshed_tokens = tokens;
    }
}

#[async_trait]
impl ConnectorFactory for FakeConnectorFactory {
    fn retroachievements(&self, username: &str, api_key: &str) -> Arc<dyn PlatformConnector> {
        self.state
            .lock()
            .unwrap()
            .calls
            .push(BuiltCall::RetroAchievements {
                username: username.to_owned(),
                api_key: api_key.to_owned(),
            });
        Arc::clone(&self.ra_connector) as Arc<dyn PlatformConnector>
    }

    fn steam(
        &self,
        steam_id: &str,
        api_key: &str,
        borrowed: Option<Arc<dyn SteamBorrowedStore>>,
    ) -> Arc<dyn PlatformConnector> {
        self.state.lock().unwrap().calls.push(BuiltCall::Steam {
            steam_id: steam_id.to_owned(),
            api_key: api_key.to_owned(),
            borrowed: borrowed.is_some(),
        });
        Arc::clone(&self.steam_connector) as Arc<dyn PlatformConnector>
    }

    fn psn(
        &self,
        tokens: Arc<dyn PsnTokenStore>,
        _titles: Arc<dyn PsnTitleMapStore>,
    ) -> Arc<dyn PlatformConnector> {
        let refreshed = {
            let mut state = self.state.lock().unwrap();
            state.calls.push(BuiltCall::Psn);
            state.psn_stores.push(Arc::clone(&tokens));
            state.psn_refreshed_tokens.clone()
        };
        Arc::new(PsnStoreConnector {
            inner: Arc::clone(&self.psn_connector),
            store: tokens,
            refreshed,
        })
    }

    fn xbox(&self, tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector> {
        let refreshed = {
            let mut state = self.state.lock().unwrap();
            state.calls.push(BuiltCall::Xbox);
            state.xbox_stores.push(Arc::clone(&tokens));
            state.xbox_refreshed_tokens.clone()
        };
        Arc::new(XboxStoreConnector {
            inner: Arc::clone(&self.xbox_connector),
            store: tokens,
            refreshed,
            seen_xsts: Arc::clone(&self.xbox_seen_xsts),
        })
    }

    fn steamgriddb(&self, api_key: &str) -> Arc<dyn ArtSource> {
        self.state
            .lock()
            .unwrap()
            .calls
            .push(BuiltCall::SteamGridDb {
                api_key: api_key.to_owned(),
            });
        Arc::clone(&self.art_source) as Arc<dyn ArtSource>
    }

    async fn resolve_steam_id(&self, api_key: &str, input: &str) -> Result<String, ConnectorError> {
        let mut state = self.state.lock().unwrap();
        state
            .resolve_steam_calls
            .push((api_key.to_owned(), input.to_owned()));
        state.resolve_steam_result.clone()
    }

    fn psn_auth(&self) -> Arc<dyn PsnAuthPort> {
        Arc::clone(&self.psn_auth) as Arc<dyn PsnAuthPort>
    }

    fn xbox_auth(&self) -> Arc<dyn XboxAuthPort> {
        if let Some(queued) = self.state.lock().unwrap().xbox_auth_queue.pop_front() {
            queued as Arc<dyn XboxAuthPort>
        } else {
            Arc::clone(&self.xbox_auth) as Arc<dyn XboxAuthPort>
        }
    }
}

/// Almacén de secretos que falla en las operaciones configuradas.
pub struct FailingSecretStore {
    fail_get: bool,
    fail_put: bool,
    fail_remove: bool,
}

impl FailingSecretStore {
    pub fn failing_all() -> Arc<Self> {
        Arc::new(Self {
            fail_get: true,
            fail_put: true,
            fail_remove: true,
        })
    }

    pub fn failing_get() -> Arc<Self> {
        Arc::new(Self {
            fail_get: true,
            fail_put: false,
            fail_remove: false,
        })
    }

    pub fn failing_put() -> Arc<Self> {
        Arc::new(Self {
            fail_get: false,
            fail_put: true,
            fail_remove: false,
        })
    }
}

impl SecretStore for FailingSecretStore {
    fn get(&self, _key: &str) -> Result<Option<String>, SecretStoreError> {
        if self.fail_get {
            Err(SecretStoreError)
        } else {
            Ok(None)
        }
    }

    fn put(&self, _key: &str, _value: &str) -> Result<(), SecretStoreError> {
        if self.fail_put {
            Err(SecretStoreError)
        } else {
            Ok(())
        }
    }

    fn remove(&self, _key: &str) -> Result<(), SecretStoreError> {
        if self.fail_remove {
            Err(SecretStoreError)
        } else {
            Ok(())
        }
    }
}
