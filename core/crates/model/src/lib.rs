//! Tipos de dominio (plataformas, juegos, logros, desbloqueos) y errores de los conectores.
#![forbid(unsafe_code)]

mod art;
mod connector;
mod game;
mod metadata;
mod platform;

pub use art::{ArtSource, GameArt};
pub use connector::{ConnectorError, GameDetail, GameSummary, PlatformConnector, TokenSaveError};
pub use game::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameKey, Progress,
    RaGameAward, Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};
pub use metadata::GameMetadata;
pub use platform::{Platform, RaAwardKind, Tier, UnknownVariant};
