use std::sync::Arc;

use async_trait::async_trait;
use logros_connector_psn::{PsnAuth, PsnConnector, PsnTitleMapStore, PsnTokenStore, PsnTokens};
use logros_connector_ra::RetroAchievementsConnector;
use logros_connector_steam::{SteamBorrowedStore, SteamConnector};
use logros_connector_steamgriddb::{SteamGridDbApi, SteamGridDbArtSource};
use logros_connector_xbox::{XboxAuth, XboxConnector, XboxDeviceCode, XboxTokenStore, XboxTokens};
use logros_http::{ApiClient, Clock, ReqwestTransport, SystemClock};
use logros_model::{ArtSource, ConnectorError, PlatformConnector};

/// Puerto de autenticación de PlayStation Network.
#[async_trait]
pub trait PsnAuthPort: Send + Sync {
    async fn code_from_npsso(&self, npsso: &str) -> Result<String, ConnectorError>;
    async fn tokens_from_code(&self, code: &str) -> Result<PsnTokens, ConnectorError>;
}

#[async_trait]
impl PsnAuthPort for PsnAuth {
    async fn code_from_npsso(&self, npsso: &str) -> Result<String, ConnectorError> {
        PsnAuth::code_from_npsso(self, npsso).await
    }

    async fn tokens_from_code(&self, code: &str) -> Result<PsnTokens, ConnectorError> {
        PsnAuth::tokens_from_code(self, code).await
    }
}

/// Puerto de autenticación de Xbox Live.
#[async_trait]
pub trait XboxAuthPort: Send + Sync {
    async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError>;
    async fn await_tokens(&self, code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError>;
    async fn authorize_xsts(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError>;
}

#[async_trait]
impl XboxAuthPort for XboxAuth {
    async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError> {
        XboxAuth::start_device_code(self).await
    }

    async fn await_tokens(&self, code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError> {
        XboxAuth::await_tokens(self, code).await
    }

    async fn authorize_xsts(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        XboxAuth::authorize_xsts(self, tokens).await
    }
}

/// Fábrica de conectores, fuente de arte y servicios de autenticación.
#[async_trait]
pub trait ConnectorFactory: Send + Sync {
    fn retroachievements(&self, username: &str, api_key: &str) -> Arc<dyn PlatformConnector>;
    fn steam(
        &self,
        steam_id: &str,
        api_key: &str,
        borrowed: Option<Arc<dyn SteamBorrowedStore>>,
    ) -> Arc<dyn PlatformConnector>;
    fn psn(
        &self,
        tokens: Arc<dyn PsnTokenStore>,
        titles: Arc<dyn PsnTitleMapStore>,
    ) -> Arc<dyn PlatformConnector>;
    fn xbox(&self, tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector>;
    fn steamgriddb(&self, api_key: &str) -> Arc<dyn ArtSource>;
    async fn resolve_steam_id(&self, api_key: &str, input: &str) -> Result<String, ConnectorError>;
    fn psn_auth(&self) -> Arc<dyn PsnAuthPort>;
    /// Devuelve una instancia nueva en cada llamada porque la cookie de dispositivo vive en ella.
    fn xbox_auth(&self) -> Arc<dyn XboxAuthPort>;
    /// Número de tareas de fondo en curso asociadas a esta fábrica (p. ej. renovaciones de tokens).
    fn background_tasks(&self) -> usize {
        0
    }
}

/// Fábrica real que construye los conectores sobre [`ApiClient`] y [`Clock`].
pub struct HttpConnectorFactory {
    client: ApiClient,
    clock: Arc<dyn Clock>,
}

impl HttpConnectorFactory {
    pub fn new(client: ApiClient, clock: Arc<dyn Clock>) -> Self {
        Self { client, clock }
    }

    pub fn system() -> Result<Self, ConnectorError> {
        let transport = Arc::new(ReqwestTransport::new()?);
        Ok(Self::new(ApiClient::new(transport), Arc::new(SystemClock)))
    }

    /// Número de tareas de fondo actualmente en curso en el cliente HTTP compartido.
    pub fn background_tasks(&self) -> usize {
        self.client.background_tasks()
    }
}

#[async_trait]
impl ConnectorFactory for HttpConnectorFactory {
    fn retroachievements(&self, username: &str, api_key: &str) -> Arc<dyn PlatformConnector> {
        Arc::new(RetroAchievementsConnector::new(
            self.client.clone(),
            username,
            api_key,
        ))
    }

    fn steam(
        &self,
        steam_id: &str,
        api_key: &str,
        borrowed: Option<Arc<dyn SteamBorrowedStore>>,
    ) -> Arc<dyn PlatformConnector> {
        let conector = SteamConnector::new(self.client.clone(), steam_id, api_key);
        Arc::new(match borrowed {
            Some(almacen) => conector.with_borrowed(almacen, Arc::clone(&self.clock)),
            None => conector,
        })
    }

    fn psn(
        &self,
        tokens: Arc<dyn PsnTokenStore>,
        titles: Arc<dyn PsnTitleMapStore>,
    ) -> Arc<dyn PlatformConnector> {
        Arc::new(PsnConnector::new(
            self.client.clone(),
            tokens,
            titles,
            Arc::clone(&self.clock),
        ))
    }

    fn xbox(&self, tokens: Arc<dyn XboxTokenStore>) -> Arc<dyn PlatformConnector> {
        Arc::new(XboxConnector::new(
            self.client.clone(),
            tokens,
            Arc::clone(&self.clock),
        ))
    }

    fn steamgriddb(&self, api_key: &str) -> Arc<dyn ArtSource> {
        Arc::new(SteamGridDbArtSource::new(SteamGridDbApi::new(
            self.client.clone(),
            api_key,
        )))
    }

    async fn resolve_steam_id(&self, api_key: &str, input: &str) -> Result<String, ConnectorError> {
        logros_connector_steam::resolve_steam_id(&self.client, api_key, input).await
    }

    fn psn_auth(&self) -> Arc<dyn PsnAuthPort> {
        Arc::new(PsnAuth::new(self.client.clone(), Arc::clone(&self.clock)))
    }

    fn xbox_auth(&self) -> Arc<dyn XboxAuthPort> {
        // Instancia nueva en cada llamada: la cookie de dispositivo vive en `XboxAuth`.
        Arc::new(XboxAuth::new(self.client.clone(), Arc::clone(&self.clock)))
    }

    fn background_tasks(&self) -> usize {
        Self::background_tasks(self)
    }
}
