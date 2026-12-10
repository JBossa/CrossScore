use std::cmp::Reverse;
use std::collections::{BTreeMap, HashMap, HashSet};

use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameDetail,
    GameKey, GameSummary, Platform, Tier, Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};
use serde_json::Value;

use crate::api::{
    PsnEarnedDto, PsnGroupDto, PsnProfileDto, PsnTitleDto, PsnTrophyDto, PsnTrophySummaryDto,
};

pub(super) fn non_blank(value: &str) -> bool {
    !value.trim().is_empty()
}

impl PsnProfileDto {
    fn best_avatar(&self) -> Option<String> {
        self.avatars
            .iter()
            .filter_map(|avatar| {
                Some((
                    avatar.url.as_ref().filter(|url| non_blank(url))?,
                    avatar.size.as_deref(),
                ))
            })
            .min_by_key(|(_, size)| {
                Reverse(match size {
                    Some(size) if size.eq_ignore_ascii_case("xl") => 4,
                    Some(size) if size.eq_ignore_ascii_case("l") => 3,
                    Some(size) if size.eq_ignore_ascii_case("m") => 2,
                    Some(size) if size.eq_ignore_ascii_case("s") => 1,
                    _ => 0,
                })
            })
            .map(|(url, _)| url.clone())
    }
}

pub(super) fn build_psn_account(
    summary: PsnTrophySummaryDto,
    account_id: String,
    profile: Option<PsnProfileDto>,
) -> Account {
    let earned = summary.earned_trophies.unwrap_or_default();
    let mut native_stats = BTreeMap::new();
    for (name, value) in [
        ("level", summary.trophy_level),
        ("levelProgress", summary.progress),
        ("tier", summary.tier),
    ] {
        if let Some(value) = value {
            native_stats.insert(name.into(), value.to_string());
        }
    }
    for (name, count) in [
        ("platinum", earned.platinum),
        ("gold", earned.gold),
        ("silver", earned.silver),
        ("bronze", earned.bronze),
    ] {
        native_stats.insert(name.into(), count.unwrap_or_default().to_string());
    }
    let avatar_url = profile.as_ref().and_then(PsnProfileDto::best_avatar);
    let username = profile
        .and_then(|profile| profile.online_id)
        .filter(|id| non_blank(id))
        .unwrap_or_else(|| account_id.clone());
    Account {
        platform: Platform::Psn,
        external_id: account_id,
        username,
        avatar_url,
        native_stats,
    }
}

fn parse_instant(value: Option<&str>) -> Option<Timestamp> {
    value?.parse().ok()
}

fn clamped_int(number: i64) -> i32 {
    number.clamp(0, i64::from(i32::MAX)) as i32
}

impl PsnEarnedDto {
    fn sum(self) -> i32 {
        clamped_int(
            [self.bronze, self.silver, self.gold, self.platinum]
                .into_iter()
                .flatten()
                .fold(0, i64::wrapping_add),
        )
    }
}

impl PsnTitleDto {
    pub(super) fn into_summary(self) -> Option<GameSummary> {
        let external_id = self.np_communication_id.filter(|id| non_blank(id))?;
        let updated = parse_instant(self.last_updated_date_time.as_deref());
        let icon = self.trophy_title_icon_url.filter(|icon| non_blank(icon));
        Some(GameSummary {
            metadata: None,
            game: Game {
                title: self
                    .trophy_title_name
                    .filter(|name| non_blank(name))
                    .unwrap_or_else(|| external_id.clone()),
                key: GameKey {
                    platform: Platform::Psn,
                    external_id,
                },
                cover_url: icon.clone(),
                icon_url: icon,
                sub_platform: self
                    .trophy_title_platform
                    .filter(|platform| non_blank(platform)),
                last_played_at: updated,
                playtime_minutes: None,
            },
            earned: self.earned_trophies.map(PsnEarnedDto::sum),
            total: self.defined_trophies.map(PsnEarnedDto::sum),
            last_activity_at: updated,
            ra_award: None,
            merged_external_ids: Vec::new(),
        })
    }
}

fn tier_of(trophy_type: &str) -> Option<Tier> {
    match trophy_type.to_ascii_lowercase().as_str() {
        "platinum" => Some(Tier::Platinum),
        "gold" => Some(Tier::Gold),
        "silver" => Some(Tier::Silver),
        "bronze" => Some(Tier::Bronze),
        _ => None,
    }
}

fn group_id(id: Option<&str>) -> &str {
    id.filter(|id| non_blank(id) && *id != "default")
        .unwrap_or(BASE_GROUP_ID)
}

fn achievement_group(key: &GameKey, id: &str, name: Option<String>) -> AchievementGroup {
    let is_base = id == BASE_GROUP_ID;
    let name = if is_base {
        "Juego base".into()
    } else {
        name.filter(|name| non_blank(name))
            .unwrap_or_else(|| format!("DLC {id}"))
    };
    AchievementGroup {
        game: key.clone(),
        group_id: id.into(),
        name,
        is_base,
    }
}

fn rate_of(value: &Value) -> Option<f64> {
    match value {
        Value::Number(number) => number.as_f64(),
        Value::String(text) => text.trim().replace(',', ".").parse().ok(),
        _ => None,
    }
}

pub(super) fn build_psn_detail(
    key: &GameKey,
    title: String,
    groups: Vec<PsnGroupDto>,
    definitions: Vec<PsnTrophyDto>,
    earned: Vec<PsnTrophyDto>,
) -> GameDetail {
    let has_groups = !groups.is_empty();
    let mut group_list = Vec::new();
    for group in groups {
        let id = group_id(group.trophy_group_id.as_deref());
        if !group_list
            .iter()
            .any(|g: &AchievementGroup| g.group_id == id)
        {
            group_list.push(achievement_group(key, id, group.trophy_group_name));
        }
    }
    if !group_list.iter().any(|g| g.is_base) {
        group_list.insert(0, achievement_group(key, BASE_GROUP_ID, None));
    }

    let earned_by_id: HashMap<_, _> = earned
        .into_iter()
        .filter_map(|e| Some((e.trophy_id?, e)))
        .collect();
    let mut seen = HashSet::new();
    let mut achievements = Vec::new();
    let mut unlocks = Vec::new();
    for definition in definitions {
        let Some(id) = definition.trophy_id else {
            continue;
        };
        if !seen.insert(id) {
            continue;
        }
        let group = if has_groups {
            group_id(definition.trophy_group_id.as_deref())
        } else {
            BASE_GROUP_ID
        };
        if !group_list.iter().any(|g| g.group_id == group) {
            group_list.push(achievement_group(key, group, None));
        }
        let earned = earned_by_id.get(&id);
        let achievement_key = AchievementKey {
            game: key.clone(),
            external_id: id.to_string(),
        };
        if let Some(earned) = earned.filter(|earned| earned.earned == Some(true)) {
            unlocks.push(Unlock {
                achievement: achievement_key.clone(),
                unlocked_at: parse_instant(earned.earned_date_time.as_deref())
                    .unwrap_or(UNKNOWN_UNLOCK_TIME),
                hardcore_at: None,
            });
        }
        achievements.push(Achievement {
            name: definition
                .trophy_name
                .filter(|name| non_blank(name))
                .unwrap_or_else(|| achievement_key.external_id.clone()),
            key: achievement_key,
            group_id: group.into(),
            description: definition.trophy_detail.unwrap_or_default(),
            icon_url: definition.trophy_icon_url.filter(|icon| non_blank(icon)),
            tier: definition
                .trophy_type
                .as_deref()
                .or_else(|| earned.and_then(|e| e.trophy_type.as_deref()))
                .and_then(tier_of),
            points: None,
            global_rarity_percent: earned
                .and_then(|e| e.trophy_earned_rate.as_ref())
                .and_then(rate_of),
            hidden: definition.trophy_hidden == Some(true),
            display_order: clamped_int(id),
        });
    }

    GameDetail {
        metadata: None,
        game: Game {
            key: key.clone(),
            title,
            cover_url: None,
            icon_url: None,
            sub_platform: None,
            last_played_at: None,
            playtime_minutes: None,
        },
        groups: group_list,
        achievements,
        unlocks,
        group_awards: BTreeMap::new(),
    }
}
