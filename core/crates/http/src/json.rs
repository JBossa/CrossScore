//! Decodificación de las respuestas JSON de los conectores.

use logros_model::ConnectorError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Deserializer};
use serde_json::Value;

pub fn decode_or_unexpected<T: DeserializeOwned>(
    service: &str,
    text: &str,
) -> Result<T, ConnectorError> {
    serde_json::from_str(text)
        .map_err(|_| ConnectorError::Unexpected(format!("Respuesta inesperada de {service}")))
}

pub fn lenient_i64<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<i64>, D::Error> {
    Ok(match Value::deserialize(deserializer)? {
        Value::Number(n) => n.as_i64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    })
}

pub fn lenient_f64<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<f64>, D::Error> {
    Ok(match Value::deserialize(deserializer)? {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    })
}
