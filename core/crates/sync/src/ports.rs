//! Puertos (traits) que desacoplan el motor de sincronización de las fuentes externas y del almacenamiento.

use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameArt, GameKey, Platform, PlatformConnector,
    Timestamp,
};
use logros_store::{
    DetailState, GameDetailWrite, GameListEntry, GameSummaryRow, ProfileSnapshot, Store,
    StoreError, SyncError,
};

/// Proveedor de conectores de plataformas y de fuente de arte para cada corrida de sincronización.
#[async_trait]
pub trait SyncSources: Send + Sync {
    async fn connectors(&self) -> Result<Vec<Arc<dyn PlatformConnector>>, ConnectorError>;

    async fn art_source(&self) -> Option<Arc<dyn ArtSource>> {
        None
    }
}

/// Operaciones de almacenamiento que usa el motor de sincronización de plataformas.
pub trait SyncRepository: Send + Sync {
    fn upsert_account(&self, account: &Account) -> Result<(), StoreError>;

    fn detail_states(
        &self,
        platform: Platform,
    ) -> Result<BTreeMap<GameKey, DetailState>, StoreError>;

    fn save_game_summaries(&self, items: &[GameSummaryRow]) -> Result<(), StoreError>;

    fn save_game_detail(&self, detail: &GameDetailWrite<'_>) -> Result<(), StoreError>;

    fn set_sync_state(
        &self,
        platform: Platform,
        last_success_at: Timestamp,
    ) -> Result<(), StoreError>;

    fn set_sync_error(&self, platform: Platform, error: &SyncError) -> Result<(), StoreError>;

    fn clear_sync_error(&self, platform: Platform) -> Result<(), StoreError>;

    fn game_list(&self) -> Result<Vec<GameListEntry>, StoreError>;

    fn save_profile_snapshot_if_changed(
        &self,
        snapshot: &ProfileSnapshot,
    ) -> Result<bool, StoreError>;
}

/// Operaciones de almacenamiento que usa la fase de arte del motor.
pub trait ArtRepository: Send + Sync {
    fn games_needing_art(
        &self,
        now: Timestamp,
        retry_not_found_after: Duration,
        limit: i32,
    ) -> Result<Vec<Game>, StoreError>;

    fn save_art_found(&self, key: &GameKey, art: &GameArt, at: Timestamp)
    -> Result<(), StoreError>;

    fn save_art_not_found(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError>;

    fn save_art_failed(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError>;
}

/// Escritura de ajustes clave/valor de la aplicación.
pub trait SettingsWriter: Send + Sync {
    fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError>;
}

impl SyncRepository for Store {
    fn upsert_account(&self, account: &Account) -> Result<(), StoreError> {
        Store::upsert_account(self, account)
    }

    fn detail_states(
        &self,
        platform: Platform,
    ) -> Result<BTreeMap<GameKey, DetailState>, StoreError> {
        Store::detail_states(self, platform)
    }

    fn save_game_summaries(&self, items: &[GameSummaryRow]) -> Result<(), StoreError> {
        Store::save_game_summaries(self, items)
    }

    fn save_game_detail(&self, detail: &GameDetailWrite<'_>) -> Result<(), StoreError> {
        Store::save_game_detail(self, detail)
    }

    fn set_sync_state(
        &self,
        platform: Platform,
        last_success_at: Timestamp,
    ) -> Result<(), StoreError> {
        Store::set_sync_state(self, platform, last_success_at)
    }

    fn set_sync_error(&self, platform: Platform, error: &SyncError) -> Result<(), StoreError> {
        Store::set_sync_error(self, platform, error)
    }

    fn clear_sync_error(&self, platform: Platform) -> Result<(), StoreError> {
        Store::clear_sync_error(self, platform)
    }

    fn game_list(&self) -> Result<Vec<GameListEntry>, StoreError> {
        Store::game_list(self)
    }

    fn save_profile_snapshot_if_changed(
        &self,
        snapshot: &ProfileSnapshot,
    ) -> Result<bool, StoreError> {
        Store::save_profile_snapshot_if_changed(self, snapshot)
    }
}

impl ArtRepository for Store {
    fn games_needing_art(
        &self,
        now: Timestamp,
        retry_not_found_after: Duration,
        limit: i32,
    ) -> Result<Vec<Game>, StoreError> {
        Store::games_needing_art(self, now, retry_not_found_after, limit)
    }

    fn save_art_found(
        &self,
        key: &GameKey,
        art: &GameArt,
        at: Timestamp,
    ) -> Result<(), StoreError> {
        Store::save_art_found(self, key, art, at)
    }

    fn save_art_not_found(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        Store::save_art_not_found(self, key, at)
    }

    fn save_art_failed(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        Store::save_art_failed(self, key, at)
    }
}

impl SettingsWriter for Store {
    fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError> {
        Store::put_setting(self, key, value)
    }
}
