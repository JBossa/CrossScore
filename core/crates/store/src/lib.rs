//! Almacenamiento SQLite: esquema, migraciones, repositorio y avisos de cambio.
#![forbid(unsafe_code)]

mod art;
mod error;
mod notify;
mod repo;
mod schema;
mod store;
mod types;

pub use error::StoreError;
pub use notify::{ChangeCallback, ChangeReceiver, ChangeTopic, ListenerId};
pub use schema::SCHEMA_VERSION;
pub use store::Store;
pub use types::{
    ART_RETRY_FAILED, ART_RETRY_NOT_FOUND, ArtStatus, DatabaseStats, DetailState, GameDetailData,
    GameDetailWrite, GameListEntry, GameSummaryRow, GameWithProgress, ProfileSnapshot,
    RecentUnlock, SyncError, SyncErrorKind, UnlockStatRow,
};
