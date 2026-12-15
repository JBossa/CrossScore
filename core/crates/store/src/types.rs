//! Tipos de lectura y escritura del almacenamiento local.

use std::collections::BTreeMap;
use std::fmt;
use std::str::FromStr;
use std::time::Duration;

use logros_model::{
    Achievement, AchievementGroup, AchievementKey, Game, GameKey, GameMetadata, Platform, Progress,
    RaGameAward, Tier, Timestamp, UnknownVariant, Unlock,
};

/// Cada cuánto se vuelve a buscar un juego «no encontrado» en SteamGridDB (30 días).
pub const ART_RETRY_NOT_FOUND: Duration = Duration::from_secs(30 * 86_400);

/// Cada cuánto se vuelve a buscar un juego cuya búsqueda de arte falló (1 día).
pub const ART_RETRY_FAILED: Duration = Duration::from_secs(86_400);

/// Estado de la última fase de arte; se guarda en `app_setting` con [`ArtStatus::SETTING_KEY`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum ArtStatus {
    Ok,
    InvalidKey,
}

impl ArtStatus {
    pub const SETTING_KEY: &'static str = "sgdb.status";

    pub const fn as_str(&self) -> &'static str {
        match self {
            Self::Ok => "OK",
            Self::InvalidKey => "INVALID_KEY",
        }
    }
}

impl FromStr for ArtStatus {
    type Err = UnknownVariant;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "OK" => Ok(Self::Ok),
            "INVALID_KEY" => Ok(Self::InvalidKey),
            other => Err(UnknownVariant(other.to_owned())),
        }
    }
}

impl fmt::Display for ArtStatus {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

/// Tipo de error de sincronización persistido en `sync_error`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SyncErrorKind {
    Unauthorized,
    Network,
    RateLimited,
    Unexpected,
}

impl SyncErrorKind {
    pub const fn as_str(&self) -> &'static str {
        match self {
            Self::Unauthorized => "UNAUTHORIZED",
            Self::Network => "NETWORK",
            Self::RateLimited => "RATE_LIMITED",
            Self::Unexpected => "UNEXPECTED",
        }
    }
}

impl FromStr for SyncErrorKind {
    type Err = UnknownVariant;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "UNAUTHORIZED" => Ok(Self::Unauthorized),
            "NETWORK" => Ok(Self::Network),
            "RATE_LIMITED" => Ok(Self::RateLimited),
            "UNEXPECTED" => Ok(Self::Unexpected),
            other => Err(UnknownVariant(other.to_owned())),
        }
    }
}

impl fmt::Display for SyncErrorKind {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

/// Último error de sincronización de una plataforma.
///
/// `message` solo se usa para [`SyncErrorKind::Unauthorized`] (texto propio, sin datos de la API).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SyncError {
    pub kind: SyncErrorKind,
    pub message: Option<String>,
    pub at: Timestamp,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GameWithProgress {
    pub game: Game,
    pub base: Progress,
    pub platinum_earned: bool,
    pub ra_award: Option<RaGameAward>,
    pub last_activity_at: Option<Timestamp>,
}

/// Fila de la lista de juegos.
#[derive(Debug, Clone, PartialEq)]
pub struct GameListEntry {
    pub game: Game,
    pub has_detail: bool,
    /// Como [`GameWithProgress`]: el resumen si no hay detalle.
    pub base: Progress,
    /// Suma de los grupos no base; `Progress(0, 0)` si no hay.
    pub dlc: Progress,
    pub dlc_groups: i32,
    /// Ganados por tipo en el grupo base; solo tipos con más de 0.
    pub earned_by_tier: BTreeMap<Tier, i32>,
    /// Puntos ganados / totales del grupo base; `None` si ningún logro base tiene `points`.
    pub points: Option<Progress>,
    pub platinum_at: Option<Timestamp>,
    /// Desbloqueo más antiguo con fecha conocida, de cualquier grupo.
    pub first_unlock_at: Option<Timestamp>,
    /// Desbloqueo más reciente con fecha conocida del grupo base.
    pub last_base_unlock_at: Option<Timestamp>,
    /// Desbloqueo más reciente con fecha conocida, de cualquier grupo.
    pub last_unlock_at: Option<Timestamp>,
    pub ra_award: Option<RaGameAward>,
    /// Premios de RA de los subsets (grupos no base), ordenados por `group_id`.
    pub subset_ra_awards: Vec<RaGameAward>,
    pub last_activity_at: Option<Timestamp>,
    /// Ganados con rareza global menor al 10 %, de todos los grupos.
    pub rare_earned: i32,
    /// Promedio de la rareza global de los logros que la tienen; `None` si ninguno.
    pub mean_rarity: Option<f64>,
}

/// Progreso de un grupo/subset individual de un juego con varios grupos.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GameGroupProgress {
    pub game: GameKey,
    pub group_id: String,
    pub name: String,
    pub is_base: bool,
    pub progress: Progress,
    /// Premio de RA del grupo: el del juego para el base, el del subset para los demás.
    pub ra_award: Option<RaGameAward>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct GameDetailData {
    pub game: Game,
    /// Username de la cuenta de esa plataforma.
    pub account_name: Option<String>,
    pub ra_award: Option<RaGameAward>,
    pub has_detail: bool,
    /// Base primero, luego por `group_id`.
    pub groups: Vec<AchievementGroup>,
    /// Por `display_order`, desempatado por `external_id`.
    pub achievements: Vec<Achievement>,
    pub unlocks: BTreeMap<AchievementKey, Unlock>,
    /// Contadores del resumen (lo desconocido cuenta 0); `None` si el resumen no trajo ninguno.
    pub summary: Option<Progress>,
    /// Premios de RA de los grupos no base, por `group_id`.
    pub group_awards: BTreeMap<String, RaGameAward>,
}

/// Datos del último guardado de detalle de un juego; `synced_at == None` significa que solo tiene resumen.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DetailState {
    pub has_metadata: bool,
    pub synced_at: Option<Timestamp>,
    pub activity_at: Option<Timestamp>,
    pub counts: Option<Progress>,
    pub earned: Option<i32>,
}

/// Un desbloqueo con fecha conocida, para la actividad reciente del Inicio.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RecentUnlock {
    pub game: GameKey,
    pub game_title: String,
    pub name: String,
    pub icon_url: Option<String>,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub at: Timestamp,
    pub key: AchievementKey,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GameSummaryRow {
    pub game: Game,
    pub metadata: Option<GameMetadata>,
    pub ra_award: Option<RaGameAward>,
    pub last_activity_at: Option<Timestamp>,
    pub counts: Option<Progress>,
    /// Ids de juegos fusionados en este; sus filas independientes se borran al guardar.
    pub merged_external_ids: Vec<String>,
}

/// Datos para guardar el detalle completo de un juego en una sola transacción.
#[derive(Debug, Clone)]
pub struct GameDetailWrite<'a> {
    pub game: &'a Game,
    pub metadata: Option<&'a GameMetadata>,
    pub groups: &'a [AchievementGroup],
    pub achievements: &'a [Achievement],
    pub unlocks: &'a [Unlock],
    pub synced_at: Timestamp,
    pub activity_at: Option<Timestamp>,
    pub summary_counts: Option<Progress>,
    /// `earned` del resumen aunque su total sea desconocido (Xbox); si hay `summary_counts`, manda su `earned`.
    pub summary_earned: Option<i32>,
    /// Premios de RA de los grupos no base (subsets), por `group_id`.
    pub group_awards: &'a BTreeMap<String, RaGameAward>,
}

/// Diagnóstico resumido del estado actual de la base de datos local.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DatabaseStats {
    pub accounts: i32,
    pub games_total: i32,
    pub games_with_detail: i32,
    pub games_with_art: i32,
    pub achievements_total: i32,
    pub unlocks_total: i32,
    pub unlocks_undated: i32,
}

/// Proyección ligera de un desbloqueo para agregaciones estadísticas (incluye fecha desconocida).
#[derive(Debug, Clone, PartialEq)]
pub struct UnlockStatRow {
    pub key: AchievementKey,
    pub game_title: String,
    pub achievement_name: String,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub global_rarity_percent: Option<f64>,
    /// [`logros_model::UNKNOWN_UNLOCK_TIME`] cuando `unlocked_at == 0`.
    pub unlocked_at: Timestamp,
    pub hardcore_at: Option<Timestamp>,
    pub icon_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct ProfileSnapshot {
    pub platform: Platform,
    pub at: Timestamp,
    pub games_count: i32,
    pub completed_count: i32,
    pub unlocks_count: i32,
    pub mean_completion: Option<f64>,
    pub native_level: Option<i32>,
    pub native_points: Option<i32>,
}
