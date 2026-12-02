use std::fmt;
use std::sync::{Mutex, PoisonError};

use async_trait::async_trait;
use logros_model::TokenSaveError;
use serde::{Deserialize, Deserializer, Serialize};
use serde_json::value::RawValue;

use crate::JsonObject;

/// Tokens de PSN con expiraciones en milisegundos desde la época.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct PsnTokens {
    pub access_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    pub access_expires_at: i64,
    pub refresh_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    pub refresh_expires_at: i64,
}

impl PsnTokens {
    pub fn to_json(&self) -> String {
        match serde_json::to_string(self) {
            Ok(json) => json,
            Err(_) => unreachable!("los campos de PsnTokens son cadenas y enteros"),
        }
    }

    pub fn from_json(json: &str) -> Option<Self> {
        serde_json::from_str::<JsonObject<Self>>(json)
            .ok()
            .map(|object| object.0)
    }
}

impl fmt::Debug for PsnTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("PsnTokens(***)")
    }
}

impl fmt::Display for PsnTokens {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        fmt::Debug::fmt(self, f)
    }
}

pub(super) fn deserialize_long<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<i64, D::Error> {
    let raw = Box::<RawValue>::deserialize(deserializer)?;
    parse_long(raw.get().trim_matches('"'))
        .ok_or_else(|| serde::de::Error::custom("se esperaba un entero"))
}

// Kotlin acepta enteros entre comillas y exponentes que producen un entero.
fn parse_long(literal: &str) -> Option<i64> {
    if literal.starts_with('+') {
        return None;
    }
    let Some((digits, exponent)) = literal.split_once(['e', 'E']) else {
        return literal.parse().ok();
    };
    let negative = digits.starts_with('-');
    // El lector de Kotlin acumula el coeficiente como un entero negativo.
    let coefficient = if negative {
        digits.parse::<i64>().ok()?
    } else {
        i64::try_from(-i128::from(digits.parse::<u64>().ok()?)).ok()?
    };
    let scale = 10.0_f64.powf(exponent.parse::<i64>().ok()? as f64);
    let value = coefficient as f64 * scale;
    if value.fract() != 0.0 || value < i64::MIN as f64 {
        return None;
    }
    let value = value as i64;
    if negative {
        Some(value)
    } else {
        value.checked_neg()
    }
}

#[async_trait]
pub trait PsnTokenStore: Send + Sync {
    async fn load(&self) -> Option<PsnTokens>;
    async fn save(&self, tokens: PsnTokens) -> Result<(), TokenSaveError>;
}

/// Almacén en memoria para validar la sesión durante la vinculación.
pub struct MemoryPsnTokenStore {
    current: Mutex<Option<PsnTokens>>,
}

impl MemoryPsnTokenStore {
    pub fn new(initial: Option<PsnTokens>) -> Self {
        Self {
            current: Mutex::new(initial),
        }
    }
}

#[async_trait]
impl PsnTokenStore for MemoryPsnTokenStore {
    async fn load(&self) -> Option<PsnTokens> {
        self.current
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    async fn save(&self, tokens: PsnTokens) -> Result<(), TokenSaveError> {
        *self.current.lock().unwrap_or_else(PoisonError::into_inner) = Some(tokens);
        Ok(())
    }
}
