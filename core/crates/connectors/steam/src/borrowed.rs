use std::sync::{Mutex, PoisonError};

use async_trait::async_trait;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BorrowedProgress {
    pub earned: i32,
    pub total: i32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BorrowedGame {
    pub app_id: i64,
    pub name: Option<String>,
    pub icon_hash: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct BorrowedCache {
    pub steam_id: String,
    pub scanned_at_ms: Option<i64>,
    pub games: Vec<BorrowedGame>,
}

/// Guarda los juegos prestados descubiertos para una cuenta de Steam.
#[async_trait]
pub trait SteamBorrowedStore: Send + Sync {
    async fn load(&self) -> Option<BorrowedCache>;
    async fn save(&self, cache: BorrowedCache);
}

#[derive(Default)]
pub struct MemorySteamBorrowedStore {
    current: Mutex<Option<BorrowedCache>>,
}

impl MemorySteamBorrowedStore {
    pub fn new(initial: Option<BorrowedCache>) -> Self {
        Self {
            current: Mutex::new(initial),
        }
    }

    pub fn current(&self) -> Option<BorrowedCache> {
        self.current
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }
}

#[async_trait]
impl SteamBorrowedStore for MemorySteamBorrowedStore {
    async fn load(&self) -> Option<BorrowedCache> {
        self.current()
    }

    async fn save(&self, cache: BorrowedCache) {
        *self.current.lock().unwrap_or_else(PoisonError::into_inner) = Some(cache);
    }
}
