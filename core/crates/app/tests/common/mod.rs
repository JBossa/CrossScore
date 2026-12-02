#![allow(clippy::unwrap_used, dead_code)]

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use logros_app::{ConnectorFactory, PsnAuthPort, SecretStore, SecretStoreError, XboxAuthPort};
use logros_connector_psn::{PsnTokenStore, PsnTokens};
use logros_connector_xbox::{XboxDeviceCode, XboxTokenStore, XboxTokens};
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameArt, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector,
};

/// Conector falso configurable para las pruebas de `logros-app`.
pub struct FakeConnector {
    platform: Platform,
    profile_result: Mutex<Result<Account, ConnectorError>>,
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
        })
    }

    pub fn set_profile_result(&self, result: Result<Account, ConnectorError>) {
        *self.profile_result.lock().unwrap() = result;
    }
}

#[async_trait]
impl PlatformConnector for FakeConnector {
    fn platform(&self) -> Platform {
        self.platform
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        self.profile_result.lock().unwrap().clone()
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        Ok(Vec::new())
    }

    async fn fetch_game_detail(&self, _game: &GameKey) -> Result<GameDetail, ConnectorError> {
        Err(ConnectorError::Unexpected(
            "no implementado en prueba".into(),
        ))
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
        })
    }

    pub fn set_code_result(&self, result: Result<String, ConnectorError>) {
        *self.code_result.lock().unwrap() = result;
    }

    pub fn set_tokens_result(&self, result: Result<PsnTokens, ConnectorError>) {
        *self.tokens_result.lock().unwrap() = result;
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

/// Autenticador de Xbox falso para pruebas.
pub struct FakeXboxAuth {
    device_code_result: Mutex<Result<XboxDeviceCode, ConnectorError>>,
    tokens_result: Mutex<Result<XboxTokens, ConnectorError>>,
    xsts_result: Mutex<Result<XboxTokens, ConnectorError>>,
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
                user_code: "ABCD-1234".to_owned(),
                verification_uri: "https://www.microsoft.com/link".to_owned(),
                device_code: "device".to_owned(),
                expires_in_seconds: 900,
                interval_seconds: 5,
            })),
            tokens_result: Mutex::new(Ok(default_tokens.clone())),
            xsts_result: Mutex::new(Ok(default_tokens)),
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
}

#[async_trait]
impl XboxAuthPort for FakeXboxAuth {
    async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError> {
        self.device_code_result.lock().unwrap().clone()
    }

    async fn await_tokens(&self, _code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError> {
        self.tokens_result.lock().unwrap().clone()
    }

    async fn authorize_xsts(&self, _tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        self.xsts_result.lock().unwrap().clone()
    }
}

/// Registro de cada conector o fuente de arte construido por [`FakeConnectorFactory`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BuiltCall {
    RetroAchievements { username: String, api_key: String },
    Steam { steam_id: String, api_key: String },
    Psn,
    Xbox,
    SteamGridDb { api_key: String },
}

struct FakeFactoryState {
    calls: Vec<BuiltCall>,
    psn_stores: Vec<Arc<dyn PsnTokenStore>>,
    xbox_stores: Vec<Arc<dyn XboxTokenStore>>,
    resolve_steam_result: Result<String, ConnectorError>,
}

/// Fábrica falsa reutilizable que registra qué conectores y fuentes construye.
pub struct FakeConnectorFactory {
    state: Mutex<FakeFactoryState>,
    ra_connector: Arc<FakeConnector>,
    steam_connector: Arc<FakeConnector>,
    psn_connector: Arc<FakeConnector>,
    xbox_connector: Arc<FakeConnector>,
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
                resolve_steam_result: Ok("76561198000000000".to_owned()),
            }),
            ra_connector: FakeConnector::new(Platform::RetroAchievements),
            steam_connector: FakeConnector::new(Platform::Steam),
            psn_connector: FakeConnector::new(Platform::Psn),
            xbox_connector: FakeConnector::new(Platform::Xbox),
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

    pub fn art_source_fake(&self) -> &Arc<FakeArtSource> {
        &self.art_source
    }

    pub fn psn_auth_fake(&self) -> &Arc<FakePsnAuth> {
        &self.psn_auth
    }

    pub fn xbox_auth_fake(&self) -> &Arc<FakeXboxAuth> {
        &self.xbox_auth
    }

    pub fn set_resolve_steam_result(&self, result: Result<String, ConnectorError>) {
        self.state.lock().unwrap().resolve_steam_result = result;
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

    fn steam(&self, steam_id: &str, api_key: &str) -> Arc<dyn PlatformConnector> {
        self.state.lock().unwrap().calls.push(BuiltCall::Steam {
            steam_id: steam_id.to_owned(),
            api_key: api_key.to_owned(),
        });
        Arc::clone(&self.steam_connector) as Arc<dyn PlatformConnector>
    }

    fn psn(&self, tokens: Arc<dyn PsnTokenStore>) -> Arc<dyn PlatformConnector> {
        let mut state = self.state.lock().unwrap();
        state.calls.push(BuiltCall::Psn);
        state.psn_stores.push(tokens);
        Arc::clone(&self.psn_connector) as Arc<dyn PlatformConnector>
    }

    fn xbox(&self, tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector> {
        let mut state = self.state.lock().unwrap();
        state.calls.push(BuiltCall::Xbox);
        state.xbox_stores.push(tokens);
        Arc::clone(&self.xbox_connector) as Arc<dyn PlatformConnector>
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

    async fn resolve_steam_id(
        &self,
        _api_key: &str,
        _input: &str,
    ) -> Result<String, ConnectorError> {
        self.state.lock().unwrap().resolve_steam_result.clone()
    }

    fn psn_auth(&self) -> Arc<dyn PsnAuthPort> {
        Arc::clone(&self.psn_auth) as Arc<dyn PsnAuthPort>
    }

    fn xbox_auth(&self) -> Arc<dyn XboxAuthPort> {
        Arc::clone(&self.xbox_auth) as Arc<dyn XboxAuthPort>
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
