//! Tipos espejo exportados por UniFFI para el modelo, almacenamiento, métricas y sincronización.
//!
//! Todos los instantes y duraciones cruzan la frontera como `i64` en milisegundos con sufijo `_ms`.
//! `0` representa una fecha de desbloqueo desconocida (`UNKNOWN_UNLOCK_TIME`).

use std::collections::HashMap;

use chrono::{DateTime, Utc};
use logros_metrics as metrics;
use logros_model as model;
use logros_store as store;
use logros_sync as sync;

use crate::error::CoreError;

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GameMetadata {
    pub igdb_id: Option<i64>,
    pub summary: Option<String>,
    pub release_date: Option<String>,
    pub developers: Vec<String>,
    pub publishers: Vec<String>,
    pub genres: Vec<String>,
    pub screenshots: Vec<String>,
    pub cover_url: Option<String>,
    pub hero_url: Option<String>,
}

impl From<model::GameMetadata> for GameMetadata {
    fn from(data: model::GameMetadata) -> Self {
        let model::GameMetadata {
            igdb_id,
            summary,
            release_date,
            developers,
            publishers,
            genres,
            screenshots,
            cover_url,
            hero_url,
        } = data;
        Self {
            igdb_id,
            summary,
            release_date,
            developers,
            publishers,
            genres,
            screenshots,
            cover_url,
            hero_url,
        }
    }
}

impl From<GameMetadata> for model::GameMetadata {
    fn from(data: GameMetadata) -> Self {
        let GameMetadata {
            igdb_id,
            summary,
            release_date,
            developers,
            publishers,
            genres,
            screenshots,
            cover_url,
            hero_url,
        } = data;
        Self {
            igdb_id,
            summary,
            release_date,
            developers,
            publishers,
            genres,
            screenshots,
            cover_url,
            hero_url,
        }
    }
}

pub(crate) fn ts_to_ms(ts: model::Timestamp) -> i64 {
    ts.timestamp_millis()
}

pub(crate) fn opt_ts_to_ms(ts: Option<model::Timestamp>) -> Option<i64> {
    ts.map(ts_to_ms)
}

pub(crate) fn ms_to_ts(ms: i64) -> Result<model::Timestamp, CoreError> {
    DateTime::<Utc>::from_timestamp_millis(ms).ok_or(CoreError::Unexpected)
}

pub(crate) fn opt_ms_to_ts(ms: Option<i64>) -> Result<Option<model::Timestamp>, CoreError> {
    ms.map(ms_to_ts).transpose()
}

/// Convierte un instante en ms sin fallar (para funciones puras de métricas).
pub(crate) fn ms_to_ts_lossy(ms: i64) -> model::Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap_or(model::UNKNOWN_UNLOCK_TIME)
}

// ---------------------------------------------------------------------------
// Modelo (`logros-model`)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum Platform {
    Psn,
    Steam,
    RetroAchievements,
    Xbox,
}

impl From<model::Platform> for Platform {
    fn from(value: model::Platform) -> Self {
        match value {
            model::Platform::Psn => Self::Psn,
            model::Platform::Steam => Self::Steam,
            model::Platform::RetroAchievements => Self::RetroAchievements,
            model::Platform::Xbox => Self::Xbox,
        }
    }
}

impl From<Platform> for model::Platform {
    fn from(value: Platform) -> Self {
        match value {
            Platform::Psn => Self::Psn,
            Platform::Steam => Self::Steam,
            Platform::RetroAchievements => Self::RetroAchievements,
            Platform::Xbox => Self::Xbox,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum Tier {
    Platinum,
    Gold,
    Silver,
    Bronze,
}

impl From<model::Tier> for Tier {
    fn from(value: model::Tier) -> Self {
        match value {
            model::Tier::Platinum => Self::Platinum,
            model::Tier::Gold => Self::Gold,
            model::Tier::Silver => Self::Silver,
            model::Tier::Bronze => Self::Bronze,
        }
    }
}

impl From<Tier> for model::Tier {
    fn from(value: Tier) -> Self {
        match value {
            Tier::Platinum => Self::Platinum,
            Tier::Gold => Self::Gold,
            Tier::Silver => Self::Silver,
            Tier::Bronze => Self::Bronze,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum RaAwardKind {
    BeatenSoftcore,
    BeatenHardcore,
    Completed,
    Mastered,
}

impl From<model::RaAwardKind> for RaAwardKind {
    fn from(value: model::RaAwardKind) -> Self {
        match value {
            model::RaAwardKind::BeatenSoftcore => Self::BeatenSoftcore,
            model::RaAwardKind::BeatenHardcore => Self::BeatenHardcore,
            model::RaAwardKind::Completed => Self::Completed,
            model::RaAwardKind::Mastered => Self::Mastered,
        }
    }
}

impl From<RaAwardKind> for model::RaAwardKind {
    fn from(value: RaAwardKind) -> Self {
        match value {
            RaAwardKind::BeatenSoftcore => Self::BeatenSoftcore,
            RaAwardKind::BeatenHardcore => Self::BeatenHardcore,
            RaAwardKind::Completed => Self::Completed,
            RaAwardKind::Mastered => Self::Mastered,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Record)]
pub struct GameKey {
    pub platform: Platform,
    pub external_id: String,
}

impl From<model::GameKey> for GameKey {
    fn from(value: model::GameKey) -> Self {
        Self {
            platform: value.platform.into(),
            external_id: value.external_id,
        }
    }
}

impl From<GameKey> for model::GameKey {
    fn from(value: GameKey) -> Self {
        Self {
            platform: value.platform.into(),
            external_id: value.external_id,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Record)]
pub struct AchievementKey {
    pub game: GameKey,
    pub external_id: String,
}

impl From<model::AchievementKey> for AchievementKey {
    fn from(value: model::AchievementKey) -> Self {
        Self {
            game: value.game.into(),
            external_id: value.external_id,
        }
    }
}

impl From<AchievementKey> for model::AchievementKey {
    fn from(value: AchievementKey) -> Self {
        Self {
            game: value.game.into(),
            external_id: value.external_id,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Account {
    pub platform: Platform,
    pub external_id: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub native_stats: HashMap<String, String>,
}

impl From<model::Account> for Account {
    fn from(value: model::Account) -> Self {
        Self {
            platform: value.platform.into(),
            external_id: value.external_id,
            username: value.username,
            avatar_url: value.avatar_url,
            native_stats: value.native_stats.into_iter().collect(),
        }
    }
}

impl From<Account> for model::Account {
    fn from(value: Account) -> Self {
        Self {
            platform: value.platform.into(),
            external_id: value.external_id,
            username: value.username,
            avatar_url: value.avatar_url,
            native_stats: value.native_stats.into_iter().collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Game {
    pub key: GameKey,
    pub title: String,
    pub cover_url: Option<String>,
    pub icon_url: Option<String>,
    pub sub_platform: Option<String>,
    pub last_played_at_ms: Option<i64>,
    pub playtime_minutes: Option<i32>,
}

impl From<model::Game> for Game {
    fn from(value: model::Game) -> Self {
        Self {
            key: value.key.into(),
            title: value.title,
            cover_url: value.cover_url,
            icon_url: value.icon_url,
            sub_platform: value.sub_platform,
            last_played_at_ms: opt_ts_to_ms(value.last_played_at),
            playtime_minutes: value.playtime_minutes,
        }
    }
}

impl TryFrom<Game> for model::Game {
    type Error = CoreError;

    fn try_from(value: Game) -> Result<Self, Self::Error> {
        Ok(Self {
            key: value.key.into(),
            title: value.title,
            cover_url: value.cover_url,
            icon_url: value.icon_url,
            sub_platform: value.sub_platform,
            last_played_at: opt_ms_to_ts(value.last_played_at_ms)?,
            playtime_minutes: value.playtime_minutes,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AchievementGroup {
    pub game: GameKey,
    pub group_id: String,
    pub name: String,
    pub is_base: bool,
}

impl From<model::AchievementGroup> for AchievementGroup {
    fn from(value: model::AchievementGroup) -> Self {
        Self {
            game: value.game.into(),
            group_id: value.group_id,
            name: value.name,
            is_base: value.is_base,
        }
    }
}

impl From<AchievementGroup> for model::AchievementGroup {
    fn from(value: AchievementGroup) -> Self {
        Self {
            game: value.game.into(),
            group_id: value.group_id,
            name: value.name,
            is_base: value.is_base,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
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

impl From<model::Achievement> for Achievement {
    fn from(value: model::Achievement) -> Self {
        Self {
            key: value.key.into(),
            group_id: value.group_id,
            name: value.name,
            description: value.description,
            icon_url: value.icon_url,
            tier: value.tier.map(Into::into),
            points: value.points,
            global_rarity_percent: value.global_rarity_percent,
            hidden: value.hidden,
            display_order: value.display_order,
        }
    }
}

impl From<Achievement> for model::Achievement {
    fn from(value: Achievement) -> Self {
        Self {
            key: value.key.into(),
            group_id: value.group_id,
            name: value.name,
            description: value.description,
            icon_url: value.icon_url,
            tier: value.tier.map(Into::into),
            points: value.points,
            global_rarity_percent: value.global_rarity_percent,
            hidden: value.hidden,
            display_order: value.display_order,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Unlock {
    pub achievement: AchievementKey,
    pub unlocked_at_ms: i64,
    pub hardcore_at_ms: Option<i64>,
}

impl From<model::Unlock> for Unlock {
    fn from(value: model::Unlock) -> Self {
        Self {
            achievement: value.achievement.into(),
            unlocked_at_ms: ts_to_ms(value.unlocked_at),
            hardcore_at_ms: opt_ts_to_ms(value.hardcore_at),
        }
    }
}

impl TryFrom<Unlock> for model::Unlock {
    type Error = CoreError;

    fn try_from(value: Unlock) -> Result<Self, Self::Error> {
        Ok(Self {
            achievement: value.achievement.into(),
            unlocked_at: ms_to_ts(value.unlocked_at_ms)?,
            hardcore_at: opt_ms_to_ts(value.hardcore_at_ms)?,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RaGameAward {
    pub kind: RaAwardKind,
    pub at_ms: i64,
}

impl From<model::RaGameAward> for RaGameAward {
    fn from(value: model::RaGameAward) -> Self {
        Self {
            kind: value.kind.into(),
            at_ms: ts_to_ms(value.at),
        }
    }
}

impl TryFrom<RaGameAward> for model::RaGameAward {
    type Error = CoreError;

    fn try_from(value: RaGameAward) -> Result<Self, Self::Error> {
        Ok(Self {
            kind: value.kind.into(),
            at: ms_to_ts(value.at_ms)?,
        })
    }
}

/// Premio de RA de un grupo no base (subset) de un juego.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GroupRaAward {
    pub group_id: String,
    pub award: RaGameAward,
}

pub(crate) fn group_awards_to_ffi(
    awards: std::collections::BTreeMap<String, model::RaGameAward>,
) -> Vec<GroupRaAward> {
    awards
        .into_iter()
        .map(|(group_id, award)| GroupRaAward {
            group_id,
            award: award.into(),
        })
        .collect()
}

pub(crate) fn group_awards_from_ffi(
    awards: Vec<GroupRaAward>,
) -> Result<std::collections::BTreeMap<String, model::RaGameAward>, CoreError> {
    awards
        .into_iter()
        .map(|entry| Ok((entry.group_id, entry.award.try_into()?)))
        .collect()
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct Progress {
    pub earned: i32,
    pub total: i32,
}

impl From<model::Progress> for Progress {
    fn from(value: model::Progress) -> Self {
        Self {
            earned: value.earned,
            total: value.total,
        }
    }
}

impl From<Progress> for model::Progress {
    fn from(value: Progress) -> Self {
        Self {
            earned: value.earned,
            total: value.total,
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct GameArt {
    pub sgdb_id: Option<i64>,
    pub hero_url: Option<String>,
    pub logo_url: Option<String>,
    pub portrait_url: Option<String>,
    pub portrait_thumb_url: Option<String>,
}

impl From<model::GameArt> for GameArt {
    fn from(value: model::GameArt) -> Self {
        Self {
            sgdb_id: value.sgdb_id,
            hero_url: value.hero_url,
            logo_url: value.logo_url,
            portrait_url: value.portrait_url,
            portrait_thumb_url: value.portrait_thumb_url,
        }
    }
}

impl From<GameArt> for model::GameArt {
    fn from(value: GameArt) -> Self {
        Self {
            sgdb_id: value.sgdb_id,
            hero_url: value.hero_url,
            logo_url: value.logo_url,
            portrait_url: value.portrait_url,
            portrait_thumb_url: value.portrait_thumb_url,
        }
    }
}

// ---------------------------------------------------------------------------
// Registros para mapas expuestos como `Vec`
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlatformTime {
    pub platform: Platform,
    pub at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlatformSyncError {
    pub platform: Platform,
    pub error: SyncError,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GameArtEntry {
    pub key: GameKey,
    pub art: GameArt,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct TierCount {
    pub tier: Tier,
    pub count: i32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct AwardCount {
    pub kind: RaAwardKind,
    pub count: i32,
}

// ---------------------------------------------------------------------------
// Lecturas y escrituras del almacenamiento (`logros-store`)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum SyncErrorKind {
    Unauthorized,
    Network,
    RateLimited,
    Unexpected,
}

impl From<store::SyncErrorKind> for SyncErrorKind {
    fn from(value: store::SyncErrorKind) -> Self {
        match value {
            store::SyncErrorKind::Unauthorized => Self::Unauthorized,
            store::SyncErrorKind::Network => Self::Network,
            store::SyncErrorKind::RateLimited => Self::RateLimited,
            store::SyncErrorKind::Unexpected => Self::Unexpected,
        }
    }
}

impl From<SyncErrorKind> for store::SyncErrorKind {
    fn from(value: SyncErrorKind) -> Self {
        match value {
            SyncErrorKind::Unauthorized => Self::Unauthorized,
            SyncErrorKind::Network => Self::Network,
            SyncErrorKind::RateLimited => Self::RateLimited,
            SyncErrorKind::Unexpected => Self::Unexpected,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SyncError {
    pub kind: SyncErrorKind,
    pub message: Option<String>,
    pub at_ms: i64,
}

impl From<store::SyncError> for SyncError {
    fn from(value: store::SyncError) -> Self {
        Self {
            kind: value.kind.into(),
            message: value.message,
            at_ms: ts_to_ms(value.at),
        }
    }
}

impl TryFrom<SyncError> for store::SyncError {
    type Error = CoreError;

    fn try_from(value: SyncError) -> Result<Self, Self::Error> {
        Ok(Self {
            kind: value.kind.into(),
            message: value.message,
            at: ms_to_ts(value.at_ms)?,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GameWithProgress {
    pub game: Game,
    pub base: Progress,
    pub platinum_earned: bool,
    pub ra_award: Option<RaGameAward>,
    pub last_activity_at_ms: Option<i64>,
}

impl From<store::GameWithProgress> for GameWithProgress {
    fn from(value: store::GameWithProgress) -> Self {
        Self {
            game: value.game.into(),
            base: value.base.into(),
            platinum_earned: value.platinum_earned,
            ra_award: value.ra_award.map(Into::into),
            last_activity_at_ms: opt_ts_to_ms(value.last_activity_at),
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GameListEntry {
    pub game: Game,
    pub has_detail: bool,
    pub base: Progress,
    pub dlc: Progress,
    pub dlc_groups: i32,
    pub earned_by_tier: Vec<TierCount>,
    pub points: Option<Progress>,
    pub platinum_at_ms: Option<i64>,
    pub first_unlock_at_ms: Option<i64>,
    pub last_base_unlock_at_ms: Option<i64>,
    pub last_unlock_at_ms: Option<i64>,
    pub ra_award: Option<RaGameAward>,
    /// Premios de los subsets de RA, ordenados por `group_id`.
    pub subset_ra_awards: Vec<RaGameAward>,
    pub last_activity_at_ms: Option<i64>,
    pub rare_earned: i32,
    pub mean_rarity: Option<f64>,
}

impl From<store::GameListEntry> for GameListEntry {
    fn from(value: store::GameListEntry) -> Self {
        Self {
            game: value.game.into(),
            has_detail: value.has_detail,
            base: value.base.into(),
            dlc: value.dlc.into(),
            dlc_groups: value.dlc_groups,
            earned_by_tier: value
                .earned_by_tier
                .into_iter()
                .map(|(tier, count)| TierCount {
                    tier: tier.into(),
                    count,
                })
                .collect(),
            points: value.points.map(Into::into),
            platinum_at_ms: opt_ts_to_ms(value.platinum_at),
            first_unlock_at_ms: opt_ts_to_ms(value.first_unlock_at),
            last_base_unlock_at_ms: opt_ts_to_ms(value.last_base_unlock_at),
            last_unlock_at_ms: opt_ts_to_ms(value.last_unlock_at),
            ra_award: value.ra_award.map(Into::into),
            subset_ra_awards: value.subset_ra_awards.into_iter().map(Into::into).collect(),
            last_activity_at_ms: opt_ts_to_ms(value.last_activity_at),
            rare_earned: value.rare_earned,
            mean_rarity: value.mean_rarity,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GameGroupProgress {
    pub game: GameKey,
    pub group_id: String,
    pub name: String,
    pub is_base: bool,
    pub progress: Progress,
    /// Premio de RA del grupo (el del juego para el base, el del subset para los demás).
    pub ra_award: Option<RaGameAward>,
}

impl From<store::GameGroupProgress> for GameGroupProgress {
    fn from(value: store::GameGroupProgress) -> Self {
        Self {
            game: value.game.into(),
            group_id: value.group_id,
            name: value.name,
            is_base: value.is_base,
            progress: value.progress.into(),
            ra_award: value.ra_award.map(Into::into),
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GameDetailData {
    pub game: Game,
    pub account_name: Option<String>,
    pub ra_award: Option<RaGameAward>,
    pub has_detail: bool,
    pub groups: Vec<AchievementGroup>,
    pub achievements: Vec<Achievement>,
    pub unlocks: Vec<Unlock>,
    pub summary: Option<Progress>,
    /// Premios de RA de los grupos no base (subsets), ordenados por `group_id`.
    pub group_awards: Vec<GroupRaAward>,
}

impl From<store::GameDetailData> for GameDetailData {
    fn from(value: store::GameDetailData) -> Self {
        Self {
            game: value.game.into(),
            account_name: value.account_name,
            ra_award: value.ra_award.map(Into::into),
            has_detail: value.has_detail,
            groups: value.groups.into_iter().map(Into::into).collect(),
            achievements: value.achievements.into_iter().map(Into::into).collect(),
            unlocks: value.unlocks.into_values().map(Into::into).collect(),
            summary: value.summary.map(Into::into),
            group_awards: group_awards_to_ffi(value.group_awards),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RecentUnlock {
    pub game: GameKey,
    pub game_title: String,
    pub name: String,
    pub icon_url: Option<String>,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub at_ms: i64,
    pub key: AchievementKey,
}

impl From<store::RecentUnlock> for RecentUnlock {
    fn from(value: store::RecentUnlock) -> Self {
        Self {
            game: value.game.into(),
            game_title: value.game_title,
            name: value.name,
            icon_url: value.icon_url,
            tier: value.tier.map(Into::into),
            points: value.points,
            at_ms: ts_to_ms(value.at),
            key: value.key.into(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DatabaseStats {
    pub accounts: i32,
    pub games_total: i32,
    pub games_with_detail: i32,
    pub games_with_art: i32,
    pub achievements_total: i32,
    pub unlocks_total: i32,
    pub unlocks_undated: i32,
}

impl From<store::DatabaseStats> for DatabaseStats {
    fn from(value: store::DatabaseStats) -> Self {
        Self {
            accounts: value.accounts,
            games_total: value.games_total,
            games_with_detail: value.games_with_detail,
            games_with_art: value.games_with_art,
            achievements_total: value.achievements_total,
            unlocks_total: value.unlocks_total,
            unlocks_undated: value.unlocks_undated,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct UnlockStatRow {
    pub key: AchievementKey,
    pub game_title: String,
    pub achievement_name: String,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub global_rarity_percent: Option<f64>,
    pub unlocked_at_ms: i64,
    pub hardcore_at_ms: Option<i64>,
    pub icon_url: Option<String>,
}

impl From<store::UnlockStatRow> for UnlockStatRow {
    fn from(value: store::UnlockStatRow) -> Self {
        Self {
            key: value.key.into(),
            game_title: value.game_title,
            achievement_name: value.achievement_name,
            tier: value.tier.map(Into::into),
            points: value.points,
            global_rarity_percent: value.global_rarity_percent,
            unlocked_at_ms: ts_to_ms(value.unlocked_at),
            hardcore_at_ms: opt_ts_to_ms(value.hardcore_at),
            icon_url: value.icon_url,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ProfileSnapshot {
    pub platform: Platform,
    pub at_ms: i64,
    pub games_count: i32,
    pub completed_count: i32,
    pub unlocks_count: i32,
    pub mean_completion: Option<f64>,
    pub native_level: Option<i32>,
    pub native_points: Option<i32>,
}

impl From<store::ProfileSnapshot> for ProfileSnapshot {
    fn from(value: store::ProfileSnapshot) -> Self {
        Self {
            platform: value.platform.into(),
            at_ms: ts_to_ms(value.at),
            games_count: value.games_count,
            completed_count: value.completed_count,
            unlocks_count: value.unlocks_count,
            mean_completion: value.mean_completion,
            native_level: value.native_level,
            native_points: value.native_points,
        }
    }
}

impl TryFrom<ProfileSnapshot> for store::ProfileSnapshot {
    type Error = CoreError;

    fn try_from(value: ProfileSnapshot) -> Result<Self, Self::Error> {
        Ok(Self {
            platform: value.platform.into(),
            at: ms_to_ts(value.at_ms)?,
            games_count: value.games_count,
            completed_count: value.completed_count,
            unlocks_count: value.unlocks_count,
            mean_completion: value.mean_completion,
            native_level: value.native_level,
            native_points: value.native_points,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, uniffi::Enum)]
pub enum SyncInterval {
    Minutes30,
    Hours1,
    #[default]
    Hours2,
    Hours6,
    Hours12,
    Manual,
}

impl From<store::SyncInterval> for SyncInterval {
    fn from(value: store::SyncInterval) -> Self {
        match value {
            store::SyncInterval::Minutes30 => Self::Minutes30,
            store::SyncInterval::Hours1 => Self::Hours1,
            store::SyncInterval::Hours2 => Self::Hours2,
            store::SyncInterval::Hours6 => Self::Hours6,
            store::SyncInterval::Hours12 => Self::Hours12,
            store::SyncInterval::Manual => Self::Manual,
        }
    }
}

impl From<SyncInterval> for store::SyncInterval {
    fn from(value: SyncInterval) -> Self {
        match value {
            SyncInterval::Minutes30 => Self::Minutes30,
            SyncInterval::Hours1 => Self::Hours1,
            SyncInterval::Hours2 => Self::Hours2,
            SyncInterval::Hours6 => Self::Hours6,
            SyncInterval::Hours12 => Self::Hours12,
            SyncInterval::Manual => Self::Manual,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default, uniffi::Record)]
pub struct UserPreferences {
    pub sync_interval: SyncInterval,
    pub primary_platform: Option<Platform>,
    pub steam_showcase_game_ids: Vec<String>,
}

impl From<store::UserPreferences> for UserPreferences {
    fn from(value: store::UserPreferences) -> Self {
        Self {
            sync_interval: value.sync_interval.into(),
            primary_platform: value.primary_platform.map(Into::into),
            steam_showcase_game_ids: value.steam_showcase_game_ids,
        }
    }
}

/// Versión con propiedad de [`store::GameDetailWrite`] para escrituras a través de la fachada.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GameDetailInput {
    pub game: Game,
    pub groups: Vec<AchievementGroup>,
    pub achievements: Vec<Achievement>,
    pub unlocks: Vec<Unlock>,
    pub synced_at_ms: i64,
    pub activity_at_ms: Option<i64>,
    pub summary_counts: Option<Progress>,
    pub summary_earned: Option<i32>,
    /// Premios de RA de los grupos no base (subsets).
    pub group_awards: Vec<GroupRaAward>,
}

// ---------------------------------------------------------------------------
// Tier lists
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TierListSourceKind {
    Played,
    Completed,
    Platinum,
    Manual,
}

impl From<store::TierListSourceKind> for TierListSourceKind {
    fn from(value: store::TierListSourceKind) -> Self {
        match value {
            store::TierListSourceKind::Played => Self::Played,
            store::TierListSourceKind::Completed => Self::Completed,
            store::TierListSourceKind::Platinum => Self::Platinum,
            store::TierListSourceKind::Manual => Self::Manual,
        }
    }
}

impl From<TierListSourceKind> for store::TierListSourceKind {
    fn from(value: TierListSourceKind) -> Self {
        match value {
            TierListSourceKind::Played => Self::Played,
            TierListSourceKind::Completed => Self::Completed,
            TierListSourceKind::Platinum => Self::Platinum,
            TierListSourceKind::Manual => Self::Manual,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct TierListSource {
    pub kind: TierListSourceKind,
    pub platform: Option<Platform>,
}

impl From<store::TierListSource> for TierListSource {
    fn from(value: store::TierListSource) -> Self {
        Self {
            kind: value.kind.into(),
            platform: value.platform.map(Into::into),
        }
    }
}

impl From<TierListSource> for store::TierListSource {
    fn from(value: TierListSource) -> Self {
        Self {
            kind: value.kind.into(),
            platform: value.platform.map(Into::into),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierListGame {
    pub game: Game,
    pub completed: bool,
}

impl From<store::TierListGame> for TierListGame {
    fn from(value: store::TierListGame) -> Self {
        Self {
            game: value.game.into(),
            completed: value.completed,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierListTier {
    pub id: i64,
    pub name: String,
    pub color: String,
    pub games: Vec<TierListGame>,
}

impl From<store::TierListTier> for TierListTier {
    fn from(value: store::TierListTier) -> Self {
        Self {
            id: value.id,
            name: value.name,
            color: value.color,
            games: value.games.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierListView {
    pub id: i64,
    pub name: String,
    pub source: TierListSource,
    pub tiers: Vec<TierListTier>,
    pub unranked: Vec<TierListGame>,
}

impl From<store::TierListView> for TierListView {
    fn from(value: store::TierListView) -> Self {
        Self {
            id: value.id,
            name: value.name,
            source: value.source.into(),
            tiers: value.tiers.into_iter().map(Into::into).collect(),
            unranked: value.unranked.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierListSummary {
    pub id: i64,
    pub name: String,
    pub source: TierListSource,
    pub ranked: u32,
    pub total: u32,
    pub preview: Vec<TierListGame>,
}

impl From<store::TierListSummary> for TierListSummary {
    fn from(value: store::TierListSummary) -> Self {
        Self {
            id: value.id,
            name: value.name,
            source: value.source.into(),
            ranked: value.ranked,
            total: value.total,
            preview: value.preview.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierDraft {
    pub id: Option<i64>,
    pub name: String,
    pub color: String,
}

impl From<TierDraft> for store::TierDraft {
    fn from(value: TierDraft) -> Self {
        Self {
            id: value.id,
            name: value.name,
            color: value.color,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TierListImport {
    pub list_id: i64,
    pub skipped: u32,
}

impl From<store::TierListImport> for TierListImport {
    fn from(value: store::TierListImport) -> Self {
        Self {
            list_id: value.list_id,
            skipped: value.skipped,
        }
    }
}

// ---------------------------------------------------------------------------
// Progreso y resultado de sincronización (`logros-sync`)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, uniffi::Record)]
pub struct SyncProgress {
    pub platform: Option<Platform>,
    pub done: i32,
    pub total: i32,
}

impl From<sync::SyncProgress> for SyncProgress {
    fn from(value: sync::SyncProgress) -> Self {
        Self {
            platform: value.platform.map(Into::into),
            done: value.done,
            total: value.total,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum SyncPhase {
    Pending,
    Profile,
    Games,
    Details,
    Done,
    Failed,
    Stopped,
}

impl From<sync::SyncPhase> for SyncPhase {
    fn from(value: sync::SyncPhase) -> Self {
        match value {
            sync::SyncPhase::Pending => Self::Pending,
            sync::SyncPhase::Profile => Self::Profile,
            sync::SyncPhase::Games => Self::Games,
            sync::SyncPhase::Details => Self::Details,
            sync::SyncPhase::Done => Self::Done,
            sync::SyncPhase::Failed => Self::Failed,
            sync::SyncPhase::Stopped => Self::Stopped,
        }
    }
}

/// Espejo saneado de [`model::ConnectorError`]: `Network` y `Unexpected` nunca arrastran texto.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum ConnectorFailure {
    Unauthorized { message: String },
    RateLimited { retry_after_seconds: Option<u64> },
    Network,
    Unexpected,
}

impl From<model::ConnectorError> for ConnectorFailure {
    fn from(value: model::ConnectorError) -> Self {
        match value {
            model::ConnectorError::Unauthorized(message) => Self::Unauthorized { message },
            model::ConnectorError::RateLimited {
                retry_after_seconds,
            } => Self::RateLimited {
                retry_after_seconds,
            },
            model::ConnectorError::Network(_) => Self::Network,
            model::ConnectorError::Unexpected(_) => Self::Unexpected,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlatformRunProgress {
    pub platform: Platform,
    pub phase: SyncPhase,
    pub done: i32,
    pub total: i32,
    pub games_updated: i32,
    pub skipped: i32,
    pub error: Option<ConnectorFailure>,
}

impl From<sync::PlatformRunProgress> for PlatformRunProgress {
    fn from(value: sync::PlatformRunProgress) -> Self {
        Self {
            platform: value.platform.into(),
            phase: value.phase.into(),
            done: value.done,
            total: value.total,
            games_updated: value.games_updated,
            skipped: value.skipped,
            error: value.error.map(Into::into),
        }
    }
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, uniffi::Record)]
pub struct ArtRunProgress {
    pub active: bool,
    pub done: i32,
    pub total: i32,
}

impl From<sync::ArtRunProgress> for ArtRunProgress {
    fn from(value: sync::ArtRunProgress) -> Self {
        Self {
            active: value.active,
            done: value.done,
            total: value.total,
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct SyncRunSnapshot {
    pub running: bool,
    pub active_platform: Option<Platform>,
    pub platforms: Vec<PlatformRunProgress>,
    pub art: ArtRunProgress,
}

impl From<sync::SyncRunSnapshot> for SyncRunSnapshot {
    fn from(value: sync::SyncRunSnapshot) -> Self {
        Self {
            running: value.running,
            active_platform: value.active_platform.map(Into::into),
            platforms: value.platforms.into_iter().map(Into::into).collect(),
            art: value.art.into(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum PlatformSyncResult {
    Ok { games_updated: i32, skipped: i32 },
    Failed { error: ConnectorFailure },
    Stopped,
}

impl From<sync::PlatformSyncResult> for PlatformSyncResult {
    fn from(value: sync::PlatformSyncResult) -> Self {
        match value {
            sync::PlatformSyncResult::Ok {
                games_updated,
                skipped,
            } => Self::Ok {
                games_updated,
                skipped,
            },
            sync::PlatformSyncResult::Failed(err) => Self::Failed { error: err.into() },
            sync::PlatformSyncResult::Stopped => Self::Stopped,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlatformSyncOutcome {
    pub platform: Platform,
    pub result: PlatformSyncResult,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct SyncState {
    pub is_syncing: bool,
    pub progress: SyncProgress,
    pub snapshot: SyncRunSnapshot,
}

// ---------------------------------------------------------------------------
// Vinculación de cuentas (`logros-app`)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum LinkResult {
    Ok,
    Error { message: String },
}

impl From<logros_app::LinkResult> for LinkResult {
    fn from(value: logros_app::LinkResult) -> Self {
        match value {
            logros_app::LinkResult::Ok => Self::Ok,
            logros_app::LinkResult::Error(message) => Self::Error { message },
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum XboxLinkStep {
    ShowCode {
        user_code: String,
        uri: String,
        prefilled_uri: String,
    },
    Error {
        message: String,
    },
}

impl From<logros_app::XboxLinkStep> for XboxLinkStep {
    fn from(value: logros_app::XboxLinkStep) -> Self {
        match value {
            logros_app::XboxLinkStep::ShowCode {
                user_code,
                uri,
                prefilled_uri,
            } => Self::ShowCode {
                user_code,
                uri,
                prefilled_uri,
            },
            logros_app::XboxLinkStep::Error(message) => Self::Error { message },
        }
    }
}

// ---------------------------------------------------------------------------
// Métricas e informe de estadísticas (`logros-metrics`)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum Rank {
    S,
    A,
    B,
    C,
    D,
    E,
    F,
}

impl From<metrics::Rank> for Rank {
    fn from(value: metrics::Rank) -> Self {
        match value {
            metrics::Rank::S => Self::S,
            metrics::Rank::A => Self::A,
            metrics::Rank::B => Self::B,
            metrics::Rank::C => Self::C,
            metrics::Rank::D => Self::D,
            metrics::Rank::E => Self::E,
            metrics::Rank::F => Self::F,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum Rarity {
    UltraRare,
    VeryRare,
    Rare,
    Uncommon,
    Common,
}

impl From<metrics::Rarity> for Rarity {
    fn from(value: metrics::Rarity) -> Self {
        match value {
            metrics::Rarity::UltraRare => Self::UltraRare,
            metrics::Rarity::VeryRare => Self::VeryRare,
            metrics::Rarity::Rare => Self::Rare,
            metrics::Rarity::Uncommon => Self::Uncommon,
            metrics::Rarity::Common => Self::Common,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum CompletionBucket {
    Zero,
    Low,
    MidLow,
    MidHigh,
    NearFull,
    Complete,
}

impl From<metrics::CompletionBucket> for CompletionBucket {
    fn from(value: metrics::CompletionBucket) -> Self {
        match value {
            metrics::CompletionBucket::Zero => Self::Zero,
            metrics::CompletionBucket::Low => Self::Low,
            metrics::CompletionBucket::MidLow => Self::MidLow,
            metrics::CompletionBucket::MidHigh => Self::MidHigh,
            metrics::CompletionBucket::NearFull => Self::NearFull,
            metrics::CompletionBucket::Complete => Self::Complete,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StatGameInput {
    pub key: GameKey,
    pub title: String,
    pub sub_platform: Option<String>,
    pub base: Progress,
    pub dlc: Progress,
    pub platinum_at_ms: Option<i64>,
    pub first_unlock_at_ms: Option<i64>,
    pub last_base_unlock_at_ms: Option<i64>,
    pub ra_award: Option<RaGameAward>,
    /// Premios de los subsets de RA (cuentan en el desglose de premios, no en la compleción).
    pub subset_ra_awards: Vec<RaGameAward>,
    pub cover_url: Option<String>,
}

impl From<StatGameInput> for metrics::StatGameInput {
    fn from(value: StatGameInput) -> Self {
        Self {
            key: value.key.into(),
            title: value.title,
            sub_platform: value.sub_platform,
            base: value.base.into(),
            dlc: value.dlc.into(),
            platinum_at: value.platinum_at_ms.map(ms_to_ts_lossy),
            first_unlock_at: value.first_unlock_at_ms.map(ms_to_ts_lossy),
            last_base_unlock_at: value.last_base_unlock_at_ms.map(ms_to_ts_lossy),
            ra_award: value.ra_award.map(ra_award_lossy),
            subset_ra_awards: value
                .subset_ra_awards
                .into_iter()
                .map(ra_award_lossy)
                .collect(),
            cover_url: value.cover_url,
        }
    }
}

fn ra_award_lossy(award: RaGameAward) -> model::RaGameAward {
    model::RaGameAward {
        kind: award.kind.into(),
        at: ms_to_ts_lossy(award.at_ms),
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StatUnlockInput {
    pub key: AchievementKey,
    pub game_title: String,
    pub achievement_name: String,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub global_rarity_percent: Option<f64>,
    pub unlocked_at_ms: i64,
    pub hardcore_at_ms: Option<i64>,
    pub icon_url: Option<String>,
}

impl From<StatUnlockInput> for metrics::StatUnlockInput {
    fn from(value: StatUnlockInput) -> Self {
        Self {
            key: value.key.into(),
            game_title: value.game_title,
            achievement_name: value.achievement_name,
            tier: value.tier.map(Into::into),
            points: value.points,
            global_rarity_percent: value.global_rarity_percent,
            unlocked_at: ms_to_ts_lossy(value.unlocked_at_ms),
            hardcore_at: value.hardcore_at_ms.map(ms_to_ts_lossy),
            icon_url: value.icon_url,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Record)]
pub struct YearMonth {
    pub year: i32,
    pub month: u32,
}

impl From<metrics::YearMonth> for YearMonth {
    fn from(value: metrics::YearMonth) -> Self {
        Self {
            year: value.year,
            month: value.month,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CategorySlice {
    pub key: String,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<String>> for CategorySlice {
    fn from(value: metrics::DistributionSlice<String>) -> Self {
        Self {
            key: value.key,
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PlatformSlice {
    pub key: Platform,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<model::Platform>> for PlatformSlice {
    fn from(value: metrics::DistributionSlice<model::Platform>) -> Self {
        Self {
            key: value.key.into(),
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RaritySlice {
    pub key: Rarity,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<metrics::Rarity>> for RaritySlice {
    fn from(value: metrics::DistributionSlice<metrics::Rarity>) -> Self {
        Self {
            key: value.key.into(),
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CompletionBucketSlice {
    pub key: CompletionBucket,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<metrics::CompletionBucket>> for CompletionBucketSlice {
    fn from(value: metrics::DistributionSlice<metrics::CompletionBucket>) -> Self {
        Self {
            key: value.key.into(),
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RankSlice {
    pub key: Rank,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<metrics::Rank>> for RankSlice {
    fn from(value: metrics::DistributionSlice<metrics::Rank>) -> Self {
        Self {
            key: value.key.into(),
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RarityBreakdown {
    pub slices: Vec<RaritySlice>,
    pub unknown_count: i32,
}

impl From<metrics::RarityBreakdown> for RarityBreakdown {
    fn from(value: metrics::RarityBreakdown) -> Self {
        Self {
            slices: value.slices.into_iter().map(Into::into).collect(),
            unknown_count: value.unknown_count,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct MonthlyActivityPoint {
    pub month: YearMonth,
    pub unlocks: i32,
    pub completions: i32,
}

impl From<metrics::MonthlyActivityPoint> for MonthlyActivityPoint {
    fn from(value: metrics::MonthlyActivityPoint) -> Self {
        Self {
            month: value.month.into(),
            unlocks: value.unlocks,
            completions: value.completions,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum DayPeriod {
    EarlyMorning,
    Morning,
    Afternoon,
    Night,
}

impl From<metrics::DayPeriod> for DayPeriod {
    fn from(value: metrics::DayPeriod) -> Self {
        match value {
            metrics::DayPeriod::EarlyMorning => Self::EarlyMorning,
            metrics::DayPeriod::Morning => Self::Morning,
            metrics::DayPeriod::Afternoon => Self::Afternoon,
            metrics::DayPeriod::Night => Self::Night,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DayPeriodSlice {
    pub key: DayPeriod,
    pub count: i32,
    pub fraction: f64,
}

impl From<metrics::DistributionSlice<metrics::DayPeriod>> for DayPeriodSlice {
    fn from(value: metrics::DistributionSlice<metrics::DayPeriod>) -> Self {
        Self {
            key: value.key.into(),
            count: value.count,
            fraction: value.fraction,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct CumulativePoint {
    pub month: YearMonth,
    pub total_unlocks: i32,
}

impl From<metrics::CumulativePoint> for CumulativePoint {
    fn from(value: metrics::CumulativePoint) -> Self {
        Self {
            month: value.month.into(),
            total_unlocks: value.total_unlocks,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct CumulativeUnlockPoint {
    pub at_ms: i64,
    pub total_unlocks: i32,
}

impl From<metrics::CumulativeUnlockPoint> for CumulativeUnlockPoint {
    fn from(value: metrics::CumulativeUnlockPoint) -> Self {
        Self {
            at_ms: ts_to_ms(value.at),
            total_unlocks: value.total_unlocks,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct HourlyActivityPoint {
    pub hour: u32,
    pub unlocks: i32,
}

impl From<metrics::HourlyActivityPoint> for HourlyActivityPoint {
    fn from(value: metrics::HourlyActivityPoint) -> Self {
        Self {
            hour: value.hour,
            unlocks: value.unlocks,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct TimeOfDayActivity {
    pub hours: Vec<HourlyActivityPoint>,
    pub periods: Vec<DayPeriodSlice>,
    pub peak_hour: Option<HourlyActivityPoint>,
    pub peak_period: Option<DayPeriodSlice>,
}

impl From<metrics::TimeOfDayActivity> for TimeOfDayActivity {
    fn from(value: metrics::TimeOfDayActivity) -> Self {
        Self {
            hours: value.hours.into_iter().map(Into::into).collect(),
            periods: value.periods.into_iter().map(Into::into).collect(),
            peak_hour: value.peak_hour.map(Into::into),
            peak_period: value.peak_period.map(Into::into),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct PsnLevel {
    pub level: i32,
    pub progress_percent: f64,
}

impl From<metrics::PsnLevel> for PsnLevel {
    fn from(value: metrics::PsnLevel) -> Self {
        Self {
            level: value.level,
            progress_percent: value.progress_percent,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PsnLevelMilestone {
    pub level: i32,
    pub at_ms: i64,
    pub trophy_key: AchievementKey,
    pub trophy_name: String,
    pub game_title: String,
}

impl From<metrics::PsnLevelMilestone> for PsnLevelMilestone {
    fn from(value: metrics::PsnLevelMilestone) -> Self {
        Self {
            level: value.level,
            at_ms: ts_to_ms(value.at),
            trophy_key: value.trophy_key.into(),
            trophy_name: value.trophy_name,
            game_title: value.game_title,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PsnLevelTimeline {
    pub milestones: Vec<PsnLevelMilestone>,
    pub current_from_dated: PsnLevel,
    pub current_from_all: PsnLevel,
    pub undated_trophies: i32,
}

impl From<metrics::PsnLevelTimeline> for PsnLevelTimeline {
    fn from(value: metrics::PsnLevelTimeline) -> Self {
        Self {
            milestones: value.milestones.into_iter().map(Into::into).collect(),
            current_from_dated: value.current_from_dated.into(),
            current_from_all: value.current_from_all.into(),
            undated_trophies: value.undated_trophies,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CompletionRecord {
    pub game: GameKey,
    pub title: String,
    pub duration_ms: i64,
    pub cover_url: Option<String>,
}

impl From<metrics::CompletionRecord> for CompletionRecord {
    fn from(value: metrics::CompletionRecord) -> Self {
        Self {
            game: value.game.into(),
            title: value.title,
            duration_ms: value.duration.num_milliseconds(),
            cover_url: value.cover_url,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RareUnlockHighlight {
    pub key: AchievementKey,
    pub achievement_name: String,
    pub game_title: String,
    pub rarity_percent: f64,
    pub unlocked_at_ms: i64,
    pub icon_url: Option<String>,
}

impl From<metrics::RareUnlockHighlight> for RareUnlockHighlight {
    fn from(value: metrics::RareUnlockHighlight) -> Self {
        Self {
            key: value.key.into(),
            achievement_name: value.achievement_name,
            game_title: value.game_title,
            rarity_percent: value.rarity_percent,
            unlocked_at_ms: ts_to_ms(value.unlocked_at),
            icon_url: value.icon_url,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StatsHighlights {
    pub total_games: i32,
    pub started_games: i32,
    pub completed_games: i32,
    pub platinum_or_full_games: i32,
    pub ra_beaten_games: i32,
    pub total_unlocks: i32,
    pub dated_unlocks: i32,
    pub undated_unlocks: i32,
    pub mean_completion: Option<f64>,
    pub best_month: Option<MonthlyActivityPoint>,
    pub longest_streak_days: i32,
    pub fastest_completion: Option<CompletionRecord>,
    pub slowest_completion: Option<CompletionRecord>,
    pub rarest_unlocks: Vec<RareUnlockHighlight>,
}

impl From<metrics::StatsHighlights> for StatsHighlights {
    fn from(value: metrics::StatsHighlights) -> Self {
        Self {
            total_games: value.total_games,
            started_games: value.started_games,
            completed_games: value.completed_games,
            platinum_or_full_games: value.platinum_or_full_games,
            ra_beaten_games: value.ra_beaten_games,
            total_unlocks: value.total_unlocks,
            dated_unlocks: value.dated_unlocks,
            undated_unlocks: value.undated_unlocks,
            mean_completion: value.mean_completion,
            best_month: value.best_month.map(Into::into),
            longest_streak_days: value.longest_streak_days,
            fastest_completion: value.fastest_completion.map(Into::into),
            slowest_completion: value.slowest_completion.map(Into::into),
            rarest_unlocks: value.rarest_unlocks.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlatformSpecificBreakdown {
    pub psn_trophies: Vec<TierCount>,
    pub psn_points: i64,
    pub ra_hardcore_unlocks: i32,
    pub ra_softcore_only_unlocks: i32,
    pub ra_hardcore_points: i64,
    pub ra_softcore_points: i64,
    pub ra_awards: Vec<AwardCount>,
    pub xbox_gamerscore_earned: i64,
}

impl From<metrics::PlatformSpecificBreakdown> for PlatformSpecificBreakdown {
    fn from(value: metrics::PlatformSpecificBreakdown) -> Self {
        Self {
            psn_trophies: value
                .psn_trophies
                .into_iter()
                .map(|(tier, count)| TierCount {
                    tier: tier.into(),
                    count,
                })
                .collect(),
            psn_points: value.psn_points,
            ra_hardcore_unlocks: value.ra_hardcore_unlocks,
            ra_softcore_only_unlocks: value.ra_softcore_only_unlocks,
            ra_hardcore_points: value.ra_hardcore_points,
            ra_softcore_points: value.ra_softcore_points,
            ra_awards: value
                .ra_awards
                .into_iter()
                .map(|(kind, count)| AwardCount {
                    kind: kind.into(),
                    count,
                })
                .collect(),
            xbox_gamerscore_earned: value.xbox_gamerscore_earned,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StatsReport {
    pub filter: Option<Platform>,
    pub highlights: StatsHighlights,
    pub games_by_category: Vec<CategorySlice>,
    pub unlocks_by_platform: Vec<PlatformSlice>,
    pub rarity: RarityBreakdown,
    pub completion_buckets: Vec<CompletionBucketSlice>,
    pub ranks: Vec<RankSlice>,
    pub monthly_activity: Vec<MonthlyActivityPoint>,
    pub cumulative_progression: Vec<CumulativePoint>,
    pub cumulative_timeline: Vec<CumulativeUnlockPoint>,
    pub time_of_day: TimeOfDayActivity,
    pub psn_level_timeline: Option<PsnLevelTimeline>,
    pub platform_breakdown: PlatformSpecificBreakdown,
}

impl From<metrics::StatsReport> for StatsReport {
    fn from(value: metrics::StatsReport) -> Self {
        Self {
            filter: value.filter.map(Into::into),
            highlights: value.highlights.into(),
            games_by_category: value
                .games_by_category
                .into_iter()
                .map(Into::into)
                .collect(),
            unlocks_by_platform: value
                .unlocks_by_platform
                .into_iter()
                .map(Into::into)
                .collect(),
            rarity: value.rarity.into(),
            completion_buckets: value
                .completion_buckets
                .into_iter()
                .map(Into::into)
                .collect(),
            ranks: value.ranks.into_iter().map(Into::into).collect(),
            monthly_activity: value.monthly_activity.into_iter().map(Into::into).collect(),
            cumulative_progression: value
                .cumulative_progression
                .into_iter()
                .map(Into::into)
                .collect(),
            cumulative_timeline: value
                .cumulative_timeline
                .into_iter()
                .map(Into::into)
                .collect(),
            time_of_day: value.time_of_day.into(),
            psn_level_timeline: value.psn_level_timeline.map(Into::into),
            platform_breakdown: value.platform_breakdown.into(),
        }
    }
}
