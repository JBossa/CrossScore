//! Almacenamiento SQLite: esquema, migraciones, repositorio y avisos de cambio.
#![forbid(unsafe_code)]

mod art;
mod error;
mod notify;
mod preferences;
mod repo;
mod schema;
mod settings;
mod store;
mod tier_list_file;
mod tier_lists;
mod types;

pub use error::StoreError;
pub use notify::{ChangeCallback, ChangeReceiver, ChangeTopic, ListenerId};
pub use preferences::{
    KEY_PRIMARY_PLATFORM, KEY_STEAM_SHOWCASE, KEY_SYNC_INTERVAL, MAX_STEAM_SHOWCASE, SyncInterval,
    UserPreferences,
};
pub use schema::SCHEMA_VERSION;
pub use store::Store;
pub use tier_list_file::TierListImport;
pub use tier_lists::{
    TierDraft, TierListGame, TierListSource, TierListSourceKind, TierListSummary, TierListTier,
    TierListView,
};
pub use types::{
    ART_RETRY_FAILED, ART_RETRY_NOT_FOUND, ArtStatus, DatabaseStats, DetailState, GameDetailData,
    GameDetailWrite, GameGroupProgress, GameListEntry, GameSummaryRow, GameWithProgress,
    ProfileSnapshot, RecentUnlock, SyncError, SyncErrorKind, UnlockStatRow,
};
