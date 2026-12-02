//! Conector de RetroAchievements: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod api;
mod connector;
mod mapper;

pub use api::RA_UNAUTHORIZED_MESSAGE;
pub use connector::RetroAchievementsConnector;
