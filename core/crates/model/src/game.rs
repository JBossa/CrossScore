//! Entidades del dominio: cuentas, juegos, logros y desbloqueos.

use std::collections::BTreeMap;

use chrono::{DateTime, Utc};

use crate::platform::{Platform, RaAwardKind, Tier};

/// Instante en UTC. En la base de datos se guarda en milisegundos desde la época.
pub type Timestamp = DateTime<Utc>;

/// Identificador del grupo base de logros de un juego (el conjunto principal).
pub const BASE_GROUP_ID: &str = "base";

/// Desbloqueo cuya fecha la plataforma no conoce. La UI y las estadísticas no lo ubican en el tiempo.
pub const UNKNOWN_UNLOCK_TIME: Timestamp = DateTime::<Utc>::UNIX_EPOCH;

#[derive(Debug, Clone, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct GameKey {
    pub platform: Platform,
    pub external_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct AchievementKey {
    pub game: GameKey,
    pub external_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Account {
    pub platform: Platform,
    pub external_id: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub native_stats: BTreeMap<String, String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Game {
    pub key: GameKey,
    pub title: String,
    pub cover_url: Option<String>,
    pub icon_url: Option<String>,
    pub sub_platform: Option<String>,
    pub last_played_at: Option<Timestamp>,
    pub playtime_minutes: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AchievementGroup {
    pub game: GameKey,
    pub group_id: String,
    pub name: String,
    pub is_base: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Achievement {
    pub key: AchievementKey,
    pub group_id: String,
    pub name: String,
    pub description: String,
    pub icon_url: Option<String>,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub global_rarity_percent: Option<f64>,
    pub hidden: bool,
    pub display_order: i32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Unlock {
    pub achievement: AchievementKey,
    /// [`UNKNOWN_UNLOCK_TIME`] si la plataforma no da la fecha.
    pub unlocked_at: Timestamp,
    pub hardcore_at: Option<Timestamp>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RaGameAward {
    pub kind: RaAwardKind,
    pub at: Timestamp,
}

/// Conteo de logros o puntos ganados sobre el total de un conjunto.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Progress {
    pub earned: i32,
    pub total: i32,
}

impl Progress {
    pub const fn new(earned: i32, total: i32) -> Self {
        Self { earned, total }
    }

    /// Porcentaje ganado, o `None` si el conjunto no tiene logros.
    pub fn percent(&self) -> Option<f64> {
        if self.total == 0 {
            None
        } else {
            Some(f64::from(self.earned) * 100.0 / f64::from(self.total))
        }
    }
}
