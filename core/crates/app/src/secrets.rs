use std::collections::BTreeMap;
use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};

use async_trait::async_trait;
use logros_connector_psn::{PsnTokenStore, PsnTokens};
use logros_connector_xbox::{XboxTokenStore, XboxTokens};
use logros_model::TokenSaveError;

/// Error genérico del almacén de secretos. Nunca incluye texto ni valores.
#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)]
#[error("secret store failure")]
pub struct SecretStoreError;

/// Almacén síncrono de secretos del usuario (claves de API y tokens).
/// Nunca registrar los valores.
pub trait SecretStore: Send + Sync {
    fn get(&self, key: &str) -> Result<Option<String>, SecretStoreError>;
    fn put(&self, key: &str, value: &str) -> Result<(), SecretStoreError>;
    fn remove(&self, key: &str) -> Result<(), SecretStoreError>;
}

/// Claves de secretos persistidas (mismos valores que la versión Kotlin).
pub mod secret_keys {
    pub const RA_USERNAME: &str = "ra.username";
    pub const RA_API_KEY: &str = "ra.apiKey";
    pub const STEAM_ID: &str = "steam.id";
    pub const STEAM_API_KEY: &str = "steam.apiKey";
    pub const PSN_TOKENS: &str = "psn.tokens";
    pub const XBOX_TOKENS: &str = "xbox.tokens";
    pub const SGDB_API_KEY: &str = "sgdb.apiKey";
}

/// Almacén de secretos en memoria para pruebas.
#[derive(Default)]
pub struct MemorySecretStore {
    entries: Mutex<BTreeMap<String, String>>,
}

impl MemorySecretStore {
    pub fn new() -> Self {
        Self::default()
    }
}

impl fmt::Debug for MemorySecretStore {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MemorySecretStore").finish_non_exhaustive()
    }
}

impl SecretStore for MemorySecretStore {
    fn get(&self, key: &str) -> Result<Option<String>, SecretStoreError> {
        Ok(self
            .entries
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .get(key)
            .cloned())
    }

    fn put(&self, key: &str, value: &str) -> Result<(), SecretStoreError> {
        self.entries
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .insert(key.to_owned(), value.to_owned());
        Ok(())
    }

    fn remove(&self, key: &str) -> Result<(), SecretStoreError> {
        self.entries
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .remove(key);
        Ok(())
    }
}

/// Guarda los tokens de PSN como un único secreto JSON; `load` devuelve `None`
/// si la lectura falla o el JSON no se puede leer.
pub struct SecretPsnTokens(pub Arc<dyn SecretStore>);

impl fmt::Debug for SecretPsnTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_tuple("SecretPsnTokens").finish_non_exhaustive()
    }
}

#[async_trait]
impl PsnTokenStore for SecretPsnTokens {
    async fn load(&self) -> Option<PsnTokens> {
        let raw = self.0.get(secret_keys::PSN_TOKENS).ok()??;
        PsnTokens::from_json(&raw)
    }

    async fn save(&self, tokens: PsnTokens) -> Result<(), TokenSaveError> {
        self.0
            .put(secret_keys::PSN_TOKENS, &tokens.to_json())
            .map_err(|_| TokenSaveError)
    }
}

/// Guarda los tokens de Xbox como un único secreto JSON; `load` devuelve `None`
/// si la lectura falla o el JSON no se puede leer.
pub struct SecretXboxTokens(pub Arc<dyn SecretStore>);

impl fmt::Debug for SecretXboxTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_tuple("SecretXboxTokens").finish_non_exhaustive()
    }
}

#[async_trait]
impl XboxTokenStore for SecretXboxTokens {
    async fn load(&self) -> Option<XboxTokens> {
        let raw = self.0.get(secret_keys::XBOX_TOKENS).ok()??;
        XboxTokens::from_json(&raw)
    }

    async fn save(&self, tokens: XboxTokens) -> Result<(), TokenSaveError> {
        self.0
            .put(secret_keys::XBOX_TOKENS, &tokens.to_json())
            .map_err(|_| TokenSaveError)
    }
}
