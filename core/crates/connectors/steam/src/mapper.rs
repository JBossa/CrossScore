use std::collections::{BTreeMap, HashMap, HashSet};

use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameDetail,
    GameKey, GameSummary, Platform, Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};

use crate::api::{
    SteamBadgesDto, SteamItemsDto, SteamOwnedGameDto, SteamPercentDto, SteamPlayerDto,
    SteamPlayerStatsDto, SteamRecentGameDto, SteamSchemaGameDto,
};
use crate::borrowed::BorrowedProgress;

const STEAM_ASSETS_BASE: &str =
    "https://shared.cloudflare.steamstatic.com/community_assets/images/";

/// Host vigente para iconos de juegos y logros de Steam.
const STEAM_COMMUNITY_APPS_BASE: &str =
    "https://shared.akamai.steamstatic.com/community_assets/images/apps/";

const LEGACY_STEAM_APPS_PATH: &str = "steamcommunity/public/images/apps/";

const LEGACY_STEAM_ICON_HOSTS: &[&str] = &[
    "steamcdn-a.akamaihd.net",
    "cdn.akamai.steamstatic.com",
    "cdn.cloudflare.steamstatic.com",
    "media.steampowered.com",
];

/// Reescribe los hosts antiguos de iconos de Steam con ruta `/steamcommunity/public/images/apps/`
/// al host vigente; cualquier otra URL queda intacta.
fn normalize_icon_url(url: String) -> String {
    let Some((scheme, rest)) = url.split_once("://") else {
        return url;
    };
    if !scheme.eq_ignore_ascii_case("https") && !scheme.eq_ignore_ascii_case("http") {
        return url;
    }
    let Some((host, path)) = rest.split_once('/') else {
        return url;
    };
    if !LEGACY_STEAM_ICON_HOSTS
        .iter()
        .any(|known| host.eq_ignore_ascii_case(known))
    {
        return url;
    }
    let Some(suffix) = path.strip_prefix(LEGACY_STEAM_APPS_PATH) else {
        return url;
    };
    if suffix.is_empty() {
        return url;
    }
    format!("{STEAM_COMMUNITY_APPS_BASE}{suffix}")
}

fn asset(path: Option<String>) -> Option<String> {
    path.filter(|path| !path.trim().is_empty()).map(|path| {
        if path.starts_with("http") {
            path
        } else {
            format!("{STEAM_ASSETS_BASE}{}", path.trim_start_matches('/'))
        }
    })
}

fn seconds_or_none(seconds: Option<i64>) -> Option<Timestamp> {
    seconds
        .filter(|&seconds| seconds > 0)
        .map(|seconds| Timestamp::from_timestamp_secs(seconds).unwrap_or(Timestamp::MAX_UTC))
}

fn cover_url(app_id: &str) -> String {
    format!("https://cdn.cloudflare.steamstatic.com/steam/apps/{app_id}/library_600x900.jpg")
}

fn icon_url(app_id: &str, hash: Option<String>) -> Option<String> {
    hash.filter(|hash| !hash.trim().is_empty())
        .map(|hash| format!("{STEAM_COMMUNITY_APPS_BASE}{app_id}/{hash}.jpg"))
}

impl SteamOwnedGameDto {
    pub fn into_summary(self) -> Option<GameSummary> {
        let mut resumen = borrowed_summary(
            self.appid?,
            self.name,
            self.img_icon_url,
            self.playtime_forever,
            None,
        );
        let jugado = seconds_or_none(self.rtime_last_played);
        resumen.game.last_played_at = jugado;
        resumen.last_activity_at = jugado;
        Some(resumen)
    }
}

pub(super) fn borrowed_summary(
    app_id: i64,
    name: Option<String>,
    icon_hash: Option<String>,
    playtime_minutes: Option<i64>,
    progress: Option<BorrowedProgress>,
) -> GameSummary {
    let app_id = app_id.to_string();
    GameSummary {
        metadata: None,
        game: Game {
            key: GameKey {
                platform: Platform::Steam,
                external_id: app_id.clone(),
            },
            title: name
                .filter(|name| !name.trim().is_empty())
                .unwrap_or_else(|| app_id.clone()),
            cover_url: Some(cover_url(&app_id)),
            icon_url: icon_url(&app_id, icon_hash),
            sub_platform: None,
            last_played_at: None,
            playtime_minutes: playtime_minutes
                .map(|minutes| i32::try_from(minutes.max(0)).unwrap_or(i32::MAX)),
        },
        earned: progress.map(|progress| progress.earned),
        total: progress.map(|progress| progress.total),
        last_activity_at: None,
        ra_award: None,
        merged_external_ids: Vec::new(),
    }
}

pub(super) fn build_steam_detail(
    key: &GameKey,
    title: String,
    schema: SteamSchemaGameDto,
    stats: Option<SteamPlayerStatsDto>,
    percents: Vec<SteamPercentDto>,
) -> GameDetail {
    let rarity: HashMap<_, _> = percents
        .into_iter()
        .filter_map(|entry| Some((entry.name?, entry.percent)))
        .collect();
    let mut achievements = Vec::new();
    for dto in schema
        .available_game_stats
        .into_iter()
        .flat_map(|stats| stats.achievements)
    {
        let Some(id) = dto.name.filter(|id| !id.trim().is_empty()) else {
            continue;
        };
        achievements.push(Achievement {
            global_rarity_percent: rarity.get(&id).copied().flatten(),
            name: dto
                .display_name
                .filter(|name| !name.trim().is_empty())
                .unwrap_or_else(|| id.clone()),
            key: AchievementKey {
                game: key.clone(),
                external_id: id,
            },
            group_id: BASE_GROUP_ID.into(),
            description: dto.description.unwrap_or_default(),
            icon_url: dto
                .icon
                .filter(|icon| !icon.trim().is_empty())
                .map(normalize_icon_url),
            tier: None,
            points: None,
            hidden: dto.hidden == Some(1),
            display_order: i32::try_from(achievements.len()).unwrap_or(i32::MAX),
        });
    }

    let known: HashSet<_> = achievements
        .iter()
        .map(|achievement| achievement.key.external_id.as_str())
        .collect();
    let unlocks = stats
        .into_iter()
        .flat_map(|stats| stats.achievements)
        .filter(|entry| entry.achieved == Some(1))
        .filter_map(|entry| {
            let id = entry.apiname.filter(|id| known.contains(id.as_str()))?;
            Some(Unlock {
                achievement: AchievementKey {
                    game: key.clone(),
                    external_id: id,
                },
                unlocked_at: seconds_or_none(entry.unlocktime).unwrap_or(UNKNOWN_UNLOCK_TIME),
                hardcore_at: None,
            })
        })
        .collect();

    GameDetail {
        metadata: None,
        game: Game {
            key: key.clone(),
            title,
            cover_url: Some(cover_url(&key.external_id)),
            icon_url: None,
            sub_platform: None,
            last_played_at: None,
            playtime_minutes: None,
        },
        groups: vec![AchievementGroup {
            game: key.clone(),
            group_id: BASE_GROUP_ID.into(),
            name: "Logros".into(),
            is_base: true,
        }],
        achievements,
        unlocks,
        group_awards: BTreeMap::new(),
    }
}

impl SteamPlayerDto {
    pub fn into_account(
        self,
        fallback_id: &str,
        badges: Option<SteamBadgesDto>,
        items: Option<SteamItemsDto>,
        recent: Vec<SteamRecentGameDto>,
    ) -> Account {
        let mut stats = BTreeMap::new();
        if let Some(badges) = badges {
            for (key, value) in [
                ("level", badges.player_level),
                ("xp", badges.player_xp),
                ("xpNeeded", badges.player_xp_needed_to_level_up),
            ] {
                if let Some(value) = value {
                    stats.insert(key.into(), value.to_string());
                }
            }
            stats.insert("badgeCount".into(), badges.badges.len().to_string());
        }
        if !recent.is_empty() {
            let minutes = recent
                .into_iter()
                .map(|game| game.playtime_2weeks.unwrap_or_default().max(0))
                .fold(0, i64::wrapping_add);
            stats.insert("playtime2WeeksMinutes".into(), minutes.to_string());
        }
        if let Some(background) = items.and_then(|items| items.profile_background) {
            for (key, path) in [
                ("backgroundImage", background.image_large),
                ("backgroundWebm", background.movie_webm),
                ("backgroundMp4", background.movie_mp4),
            ] {
                if let Some(url) = asset(path) {
                    stats.insert(key.into(), url);
                }
            }
        }
        Account {
            platform: Platform::Steam,
            external_id: self
                .steamid
                .filter(|id| !id.trim().is_empty())
                .unwrap_or_else(|| fallback_id.into()),
            username: self
                .personaname
                .filter(|name| !name.trim().is_empty())
                .unwrap_or_else(|| fallback_id.into()),
            avatar_url: self.avatarfull.filter(|avatar| !avatar.trim().is_empty()),
            native_stats: stats,
        }
    }
}
