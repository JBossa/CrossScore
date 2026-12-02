//! Conector de Steam: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod api;
mod connector;
mod id_resolver;
mod mapper;

pub use api::{STEAM_INVALID_KEY_MESSAGE, STEAM_NOT_FOUND_MESSAGE, STEAM_PRIVATE_MESSAGE};
pub use connector::SteamConnector;
pub use id_resolver::resolve_steam_id;
