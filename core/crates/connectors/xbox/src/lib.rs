//! Conector de Xbox: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod auth;
mod tokens;

pub use auth::{
    XBOX_CLIENT_ID, XBOX_CODE_DECLINED_MESSAGE, XBOX_CODE_EXPIRED_MESSAGE, XBOX_DEVICE_CODE_URL,
    XBOX_LINK_PAGE, XBOX_SCOPE, XBOX_SERVICE, XBOX_SESSION_EXPIRED_MESSAGE, XBOX_TOKEN_URL,
    XBOX_USER_AUTH_URL, XBOX_XSTS_URL, XboxAuth, xsts_error_message,
};
pub use tokens::{MemoryXboxTokenStore, XboxDeviceCode, XboxTokenStore, XboxTokens};

use std::fmt;
use std::marker::PhantomData;

use serde::de::{MapAccess, Visitor, value::MapAccessDeserializer};
use serde::{Deserialize, Deserializer};

// Serde admite arreglos posicionales para structs. Xbox espera objetos JSON.
struct JsonObject<T>(T);

impl<'de, T: Deserialize<'de>> Deserialize<'de> for JsonObject<T> {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct ObjectVisitor<T>(PhantomData<T>);

        impl<'de, T: Deserialize<'de>> Visitor<'de> for ObjectVisitor<T> {
            type Value = JsonObject<T>;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("un objeto JSON")
            }

            fn visit_map<M: MapAccess<'de>>(self, map: M) -> Result<Self::Value, M::Error> {
                T::deserialize(MapAccessDeserializer::new(map)).map(JsonObject)
            }
        }

        deserializer.deserialize_map(ObjectVisitor(PhantomData))
    }
}
