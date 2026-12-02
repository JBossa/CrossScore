//! Conector de PlayStation Network: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod api;
mod auth;
mod connector;
mod mapper;
mod tokens;

pub use api::{PSN_PRIVATE_MESSAGE, PSN_SESSION_SAVE_MESSAGE};
pub use auth::{
    PSN_API_BASE, PSN_AUTH_BASE, PSN_BASIC_AUTH, PSN_CLIENT_ID, PSN_INVALID_NPSSO_MESSAGE,
    PSN_NPSSO_PAGE, PSN_REDIRECT_URI, PSN_SCOPE, PSN_SERVICE, PSN_SESSION_EXPIRED_MESSAGE,
    PSN_WEB_LOGIN, PsnAuth, clean_npsso, psn_authorize_url, psn_code_from_redirect,
};
pub use connector::PsnConnector;
pub use tokens::{MemoryPsnTokenStore, PsnTokenStore, PsnTokens};

use std::fmt;
use std::marker::PhantomData;

use serde::de::{MapAccess, Visitor, value::MapAccessDeserializer};
use serde::{Deserialize, Deserializer};

// Serde admite arreglos posicionales para structs. PSN espera objetos JSON.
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
