use std::sync::Arc;

use async_trait::async_trait;
use logros_model::{ArtSource, ConnectorError, PlatformConnector};
use logros_sync::SyncSources;

use crate::{
    ConnectorFactory, SecretPsnTitleMap, SecretPsnTokens, SecretSteamBorrowed, SecretStore,
    SecretXboxTokens, secret_keys,
};

const SECRET_STORE_ERROR_DETAIL: &str = "SecretStoreError";

/// Fuentes de sincronización construidas a partir de los secretos guardados.
pub struct SecretSyncSources {
    pub secrets: Arc<dyn SecretStore>,
    pub factory: Arc<dyn ConnectorFactory>,
}

impl SecretSyncSources {
    fn non_blank_secret(&self, key: &str) -> Result<Option<String>, ConnectorError> {
        let value = self
            .secrets
            .get(key)
            .map_err(|_| ConnectorError::Unexpected(SECRET_STORE_ERROR_DETAIL.into()))?;
        Ok(value.filter(|value| !value.trim().is_empty()))
    }
}

#[async_trait]
impl SyncSources for SecretSyncSources {
    async fn connectors(&self) -> Result<Vec<Arc<dyn PlatformConnector>>, ConnectorError> {
        let mut result = Vec::new();

        let ra_user = self.non_blank_secret(secret_keys::RA_USERNAME)?;
        let ra_key = self.non_blank_secret(secret_keys::RA_API_KEY)?;
        if let (Some(user), Some(key)) = (ra_user, ra_key) {
            result.push(self.factory.retroachievements(&user, &key));
        }

        let steam_id = self.non_blank_secret(secret_keys::STEAM_ID)?;
        let steam_key = self.non_blank_secret(secret_keys::STEAM_API_KEY)?;
        if let (Some(id), Some(key)) = (steam_id, steam_key) {
            let prestados = Arc::new(SecretSteamBorrowed(Arc::clone(&self.secrets)));
            result.push(self.factory.steam(&id, &key, Some(prestados)));
        }

        // PSN entra siempre que haya un secreto de tokens no vacío, aunque sea ilegible:
        // PsnApi devuelve Unauthorized(sesión vencida) y la interfaz pide volver a vincular.
        if self.non_blank_secret(secret_keys::PSN_TOKENS)?.is_some() {
            let tokens = Arc::new(SecretPsnTokens(Arc::clone(&self.secrets)));
            let titles = Arc::new(SecretPsnTitleMap(Arc::clone(&self.secrets)));
            result.push(self.factory.psn(tokens, titles));
        }

        // Xbox, igual que PSN: siempre que haya un secreto de tokens no vacío, aunque sea ilegible.
        if self.non_blank_secret(secret_keys::XBOX_TOKENS)?.is_some() {
            let tokens = Arc::new(SecretXboxTokens(Arc::clone(&self.secrets)));
            result.push(self.factory.xbox(tokens));
        }

        Ok(result)
    }

    async fn art_source(&self) -> Option<Arc<dyn ArtSource>> {
        let key = self.secrets.get(secret_keys::SGDB_API_KEY).ok()??;
        if key.trim().is_empty() {
            return None;
        }
        Some(self.factory.steamgriddb(&key))
    }
}
