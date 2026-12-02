//! Preferencias tipadas del usuario sobre `app_setting`.
//!
//! Cualquier valor corrupto o desconocido vuelve al valor por defecto, nunca falla.

use std::fmt;
use std::str::FromStr;

use logros_model::{Platform, UnknownVariant};

use crate::error::StoreError;
use crate::settings::select_setting;
use crate::store::Store;

/// Número máximo de juegos fijados en la vitrina de Steam.
pub const MAX_STEAM_SHOWCASE: usize = 4;

/// Clave de `app_setting` para el intervalo de sincronización.
pub const KEY_SYNC_INTERVAL: &str = "sync.interval";

/// Clave de `app_setting` para la plataforma principal del perfil.
pub const KEY_PRIMARY_PLATFORM: &str = "profile.primary_platform";

/// Clave de `app_setting` para la lista JSON de juegos en la vitrina de Steam.
pub const KEY_STEAM_SHOWCASE: &str = "profile.steam.showcase";

/// Frecuencia de sincronización automática elegida por el usuario.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum SyncInterval {
    Minutes30,
    Hours1,
    #[default]
    Hours2,
    Hours6,
    Hours12,
    Manual,
}

impl SyncInterval {
    /// Todas las variantes, en el mismo orden que en Kotlin.
    pub const ALL: [Self; 6] = [
        Self::Minutes30,
        Self::Hours1,
        Self::Hours2,
        Self::Hours6,
        Self::Hours12,
        Self::Manual,
    ];

    /// Nombre con el que se guarda en `app_setting`.
    pub const fn as_str(&self) -> &'static str {
        match self {
            Self::Minutes30 => "MINUTES_30",
            Self::Hours1 => "HOURS_1",
            Self::Hours2 => "HOURS_2",
            Self::Hours6 => "HOURS_6",
            Self::Hours12 => "HOURS_12",
            Self::Manual => "MANUAL",
        }
    }

    /// Minutos entre sincronizaciones, o `None` en modo manual.
    pub const fn minutes(&self) -> Option<i64> {
        match self {
            Self::Minutes30 => Some(30),
            Self::Hours1 => Some(60),
            Self::Hours2 => Some(120),
            Self::Hours6 => Some(360),
            Self::Hours12 => Some(720),
            Self::Manual => None,
        }
    }
}

impl FromStr for SyncInterval {
    type Err = UnknownVariant;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "MINUTES_30" => Ok(Self::Minutes30),
            "HOURS_1" => Ok(Self::Hours1),
            "HOURS_2" => Ok(Self::Hours2),
            "HOURS_6" => Ok(Self::Hours6),
            "HOURS_12" => Ok(Self::Hours12),
            "MANUAL" => Ok(Self::Manual),
            other => Err(UnknownVariant(other.to_owned())),
        }
    }
}

impl fmt::Display for SyncInterval {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

/// Preferencias de comportamiento del usuario.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct UserPreferences {
    pub sync_interval: SyncInterval,
    /// `None` = orden automático (PSN, Steam, RA, Xbox).
    pub primary_platform: Option<Platform>,
    /// Lista ordenada de `external_id` de juegos de Steam (máx. 4); vacía = modo automático por rareza.
    pub steam_showcase_game_ids: Vec<String>,
}

fn parse_sync_interval(raw: Option<&str>) -> SyncInterval {
    raw.and_then(|s| s.parse().ok()).unwrap_or_default()
}

fn parse_primary_platform(raw: Option<&str>) -> Option<Platform> {
    raw.and_then(|s| s.parse().ok())
}

fn normalize_showcase(game_ids: &[String]) -> Vec<String> {
    let mut out = Vec::with_capacity(MAX_STEAM_SHOWCASE);
    for id in game_ids {
        let trimmed = id.trim();
        if trimmed.is_empty() || out.iter().any(|existing: &String| existing == trimmed) {
            continue;
        }
        out.push(trimmed.to_owned());
        if out.len() == MAX_STEAM_SHOWCASE {
            break;
        }
    }
    out
}

fn decode_showcase(raw: Option<&str>) -> Vec<String> {
    let Some(text) = raw else {
        return Vec::new();
    };
    if text.trim().is_empty() {
        return Vec::new();
    }
    match serde_json::from_str::<Vec<String>>(text) {
        Ok(ids) => normalize_showcase(&ids),
        Err(_) => Vec::new(),
    }
}

impl Store {
    pub fn sync_interval(&self) -> Result<SyncInterval, StoreError> {
        let raw = self.setting(KEY_SYNC_INTERVAL)?;
        Ok(parse_sync_interval(raw.as_deref()))
    }

    pub fn primary_platform(&self) -> Result<Option<Platform>, StoreError> {
        let raw = self.setting(KEY_PRIMARY_PLATFORM)?;
        Ok(parse_primary_platform(raw.as_deref()))
    }

    pub fn steam_showcase_game_ids(&self) -> Result<Vec<String>, StoreError> {
        let raw = self.setting(KEY_STEAM_SHOWCASE)?;
        Ok(decode_showcase(raw.as_deref()))
    }

    pub fn user_preferences(&self) -> Result<UserPreferences, StoreError> {
        let (raw_interval, raw_platform, raw_showcase) = {
            let conn = self.lock_conn();
            (
                select_setting(&conn, KEY_SYNC_INTERVAL)?,
                select_setting(&conn, KEY_PRIMARY_PLATFORM)?,
                select_setting(&conn, KEY_STEAM_SHOWCASE)?,
            )
        };
        Ok(UserPreferences {
            sync_interval: parse_sync_interval(raw_interval.as_deref()),
            primary_platform: parse_primary_platform(raw_platform.as_deref()),
            steam_showcase_game_ids: decode_showcase(raw_showcase.as_deref()),
        })
    }

    pub fn set_sync_interval(&self, interval: SyncInterval) -> Result<(), StoreError> {
        self.put_setting(KEY_SYNC_INTERVAL, Some(interval.as_str()))
    }

    pub fn set_primary_platform(&self, platform: Option<Platform>) -> Result<(), StoreError> {
        self.put_setting(KEY_PRIMARY_PLATFORM, platform.map(|p| p.as_str()))
    }

    pub fn set_steam_showcase(&self, game_ids: &[String]) -> Result<(), StoreError> {
        let normalized = normalize_showcase(game_ids);
        if normalized.is_empty() {
            self.put_setting(KEY_STEAM_SHOWCASE, None)
        } else {
            let encoded = serde_json::to_string(&normalized)?;
            self.put_setting(KEY_STEAM_SHOWCASE, Some(&encoded))
        }
    }

    pub fn clear_steam_showcase(&self) -> Result<(), StoreError> {
        self.put_setting(KEY_STEAM_SHOWCASE, None)
    }
}
