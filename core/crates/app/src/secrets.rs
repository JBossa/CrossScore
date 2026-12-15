use std::collections::{BTreeMap, HashMap};
use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};

use async_trait::async_trait;
use logros_connector_psn::{PsnTitleMapStore, PsnTokenStore, PsnTokens};
use logros_connector_steam::{BorrowedCache, SteamBorrowedStore};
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
    pub const STEAM_BORROWED: &str = "steam.borrowed";
    pub const PSN_TOKENS: &str = "psn.tokens";
    pub const PSN_TITLE_MAP: &str = "psn.titleMap";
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

/// Guarda el mapa de títulos de PSN como un único secreto JSON.
pub struct SecretPsnTitleMap(pub Arc<dyn SecretStore>);

#[async_trait]
impl PsnTitleMapStore for SecretPsnTitleMap {
    async fn load(&self) -> HashMap<String, Vec<String>> {
        self.0
            .get(secret_keys::PSN_TITLE_MAP)
            .ok()
            .flatten()
            .and_then(|raw| serde_json::from_str(&raw).ok())
            .unwrap_or_default()
    }

    async fn save(&self, map: HashMap<String, Vec<String>>) {
        let saved = serde_json::to_string(&map)
            .map_err(|_| SecretStoreError)
            .and_then(|json| self.0.put(secret_keys::PSN_TITLE_MAP, &json));
        if saved.is_err() {
            tracing::warn!("No se pudo guardar el mapa de títulos de PSN");
        }
    }
}

/// Guarda la caché de juegos prestados de Steam como un único secreto JSON.
pub struct SecretSteamBorrowed(pub Arc<dyn SecretStore>);

#[async_trait]
impl SteamBorrowedStore for SecretSteamBorrowed {
    async fn load(&self) -> Option<BorrowedCache> {
        let json = self.0.get(secret_keys::STEAM_BORROWED).ok()??;
        serde_json::from_str(&json).ok()
    }

    async fn save(&self, cache: BorrowedCache) {
        let guardado = serde_json::to_string(&cache)
            .map_err(|_| SecretStoreError)
            .and_then(|json| self.0.put(secret_keys::STEAM_BORROWED, &json));
        if guardado.is_err() {
            tracing::warn!("No se pudo guardar la caché de juegos prestados de Steam");
        }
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
