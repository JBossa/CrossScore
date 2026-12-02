use std::fmt;
use std::sync::{Mutex, PoisonError};

use async_trait::async_trait;
use logros_http::json::{JsonObject, deserialize_long};
use logros_model::TokenSaveError;
use serde::{Deserialize, Serialize};

/// Código de dispositivo de Microsoft. El `device_code` vive solo en memoria.
#[derive(Clone, PartialEq, Eq)]
pub struct XboxDeviceCode {
    pub user_code: String,
    pub verification_uri: String,
    pub device_code: String,
    pub expires_in_seconds: i32,
    pub interval_seconds: i32,
}

impl fmt::Debug for XboxDeviceCode {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "XboxDeviceCode(userCode={}, verificationUri={}, deviceCode=***)",
            self.user_code, self.verification_uri
        )
    }
}

impl fmt::Display for XboxDeviceCode {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        fmt::Debug::fmt(self, f)
    }
}

/// Tokens de Xbox con expiraciones en milisegundos desde la época.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct XboxTokens {
    pub refresh_token: String,
    pub access_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    pub access_expires_at: i64,
    // Kotlin exige que estos campos estén presentes, incluso si son nulos.
    #[serde(deserialize_with = "Deserialize::deserialize")]
    pub user_token: Option<String>,
    #[serde(deserialize_with = "Deserialize::deserialize")]
    pub xsts: Option<String>,
    #[serde(deserialize_with = "deserialize_long")]
    pub xsts_expires_at: i64,
    #[serde(deserialize_with = "Deserialize::deserialize")]
    pub user_hash: Option<String>,
    #[serde(deserialize_with = "Deserialize::deserialize")]
    pub xuid: Option<String>,
}

impl XboxTokens {
    pub fn to_json(&self) -> String {
        match serde_json::to_string(self) {
            Ok(json) => json,
            Err(_) => unreachable!("los campos de XboxTokens son cadenas y enteros"),
        }
    }

    pub fn from_json(json: &str) -> Option<Self> {
        serde_json::from_str::<JsonObject<Self>>(json)
            .ok()
            .map(|object| object.0)
    }
}

impl fmt::Debug for XboxTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("XboxTokens(***)")
    }
}

impl fmt::Display for XboxTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        fmt::Debug::fmt(self, f)
    }
}

#[async_trait]
pub trait XboxTokenStore: Send + Sync {
    async fn load(&self) -> Option<XboxTokens>;
    async fn save(&self, tokens: XboxTokens) -> Result<(), TokenSaveError>;
}

/// Almacén en memoria para validar la sesión durante la vinculación.
pub struct MemoryXboxTokenStore {
    current: Mutex<Option<XboxTokens>>,
}

impl MemoryXboxTokenStore {
    pub fn new(initial: Option<XboxTokens>) -> Self {
        Self {
            current: Mutex::new(initial),
        }
    }
}

#[async_trait]
impl XboxTokenStore for MemoryXboxTokenStore {
    async fn load(&self) -> Option<XboxTokens> {
        self.current
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    async fn save(&self, tokens: XboxTokens) -> Result<(), TokenSaveError> {
        *self.current.lock().unwrap_or_else(PoisonError::into_inner) = Some(tokens);
        Ok(())
    }
}
