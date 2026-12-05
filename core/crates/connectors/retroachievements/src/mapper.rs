use chrono::{DateTime, NaiveDate};
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameDetail,
    GameKey, GameMetadata, GameSummary, Platform, RaAwardKind, RaGameAward, Timestamp, Unlock,
};

use crate::api::{
    RA_MEDIA_BASE, RaCompletionEntryDto, RaGameProgressDto, RaProfileDto, RaRecentGameDto,
};

/// Las fechas que RA entrega sin zona están en UTC.
pub(super) fn parse_ra_date(raw: Option<&str>) -> Option<Timestamp> {
    let raw = raw?.trim();
    if raw.is_empty() {
        return None;
    }
    let parsed = if raw.contains('T') {
        DateTime::parse_from_rfc3339(raw)
    } else {
        DateTime::parse_from_rfc3339(&format!("{}Z", raw.replace(' ', "T")))
    };
    parsed.ok().map(|date| date.to_utc())
}

fn map_award_kind(raw: Option<&str>) -> Option<RaAwardKind> {
    match raw? {
        "beaten-softcore" => Some(RaAwardKind::BeatenSoftcore),
        "beaten-hardcore" => Some(RaAwardKind::BeatenHardcore),
        "completed" => Some(RaAwardKind::Completed),
        "mastered" => Some(RaAwardKind::Mastered),
        _ => None,
    }
}

fn ra_media_url(path: Option<&str>) -> Option<String> {
    let path = path.filter(|p| !p.trim().is_empty())?;
    let slash = if path.starts_with('/') { "" } else { "/" };
    Some(format!("{RA_MEDIA_BASE}{slash}{path}"))
}

impl RaProfileDto {
    pub fn into_account(self, username: String) -> Account {
        let native_stats = [
            ("TotalPoints", self.total_points),
            ("TotalSoftcorePoints", self.total_softcore_points),
        ]
        .into_iter()
        .filter_map(|(key, value)| Some((key.into(), value?.to_string())))
        .collect();
        Account {
            platform: Platform::RetroAchievements,
            external_id: self
                .ulid
                .filter(|id| !id.trim().is_empty())
                .unwrap_or_else(|| username.clone()),
            username,
            avatar_url: ra_media_url(self.user_pic.as_deref()),
            native_stats,
        }
    }
}

impl RaCompletionEntryDto {
    pub fn into_summary(self) -> GameSummary {
        let last_activity_at = parse_ra_date(self.most_recent_awarded_date.as_deref());
        let ra_award = map_award_kind(self.highest_award_kind.as_deref())
            .zip(parse_ra_date(self.highest_award_date.as_deref()))
            .map(|(kind, at)| RaGameAward { kind, at });
        GameSummary {
            metadata: None,
            game: Game {
                key: GameKey {
                    platform: Platform::RetroAchievements,
                    external_id: self.game_id.to_string(),
                },
                title: self.title,
                cover_url: None,
                icon_url: ra_media_url(self.image_icon.as_deref()),
                sub_platform: self.console_name,
                last_played_at: last_activity_at,
                playtime_minutes: None,
            },
            earned: Some(self.num_awarded),
            total: Some(self.max_possible),
            last_activity_at,
            ra_award,
        }
    }
}

impl RaRecentGameDto {
    pub fn into_summary(self) -> GameSummary {
        let played = parse_ra_date(self.last_played.as_deref());
        GameSummary {
            metadata: None,
            game: Game {
                key: GameKey {
                    platform: Platform::RetroAchievements,
                    external_id: self.game_id.to_string(),
                },
                title: self.title,
                cover_url: None,
                icon_url: ra_media_url(self.image_icon.as_deref()),
                sub_platform: self.console_name,
                last_played_at: played,
                playtime_minutes: None,
            },
            earned: Some(self.num_achieved),
            total: Some(self.num_possible_achievements),
            last_activity_at: played,
            ra_award: None,
        }
    }
}

pub(super) fn update_last_played(summary: &mut GameSummary, played: Option<Timestamp>) {
    if let Some(latest) = summary.last_activity_at.max(played) {
        summary.last_activity_at = Some(latest);
        summary.game.last_played_at = Some(latest);
    }
}

impl RaGameProgressDto {
    pub fn into_detail(mut self, key: &GameKey) -> GameDetail {
        let release_date = self
            .released
            .as_deref()
            .and_then(|raw| raw.split_whitespace().next())
            .and_then(|raw| NaiveDate::parse_from_str(raw, "%Y-%m-%d").ok())
            .map(|date| {
                date.format(match self.release_precision.as_deref() {
                    Some("day") => "%Y-%m-%d",
                    Some("month") => "%Y-%m",
                    _ => "%Y",
                })
                .to_string()
            });
        let values = |value: Option<String>| {
            value
                .iter()
                .map(|text| text.trim())
                .filter(|text| !text.is_empty())
                .map(str::to_owned)
                .collect()
        };
        let mut screenshots: Vec<_> = [self.image_ingame.as_deref(), self.image_title.as_deref()]
            .into_iter()
            .filter_map(ra_media_url)
            .collect();
        screenshots.dedup();
        let metadata = GameMetadata {
            release_date,
            developers: values(self.developer),
            publishers: values(self.publisher),
            genres: values(self.genre),
            screenshots,
            ..GameMetadata::default()
        };
        let game = Game {
            key: key.clone(),
            title: self.title,
            cover_url: ra_media_url(self.image_box_art.as_deref()),
            icon_url: ra_media_url(self.image_icon.as_deref()),
            sub_platform: self.console_name,
            last_played_at: None,
            playtime_minutes: self
                .playtime_seconds
                .filter(|seconds| *seconds >= 0)
                .and_then(|seconds| i32::try_from(seconds / 60).ok()),
        };
        self.achievements.sort_by_key(|a| a.display_order);
        let mut achievements = Vec::with_capacity(self.achievements.len());
        let mut unlocks = Vec::new();
        for dto in self.achievements {
            let achievement_key = AchievementKey {
                game: key.clone(),
                external_id: dto.id.to_string(),
            };
            let soft = parse_ra_date(dto.date_earned.as_deref());
            let hard = parse_ra_date(dto.date_earned_hardcore.as_deref());
            if let Some(unlocked_at) = soft.into_iter().chain(hard).min() {
                unlocks.push(Unlock {
                    achievement: achievement_key.clone(),
                    unlocked_at,
                    hardcore_at: hard,
                });
            }
            achievements.push(Achievement {
                key: achievement_key,
                group_id: BASE_GROUP_ID.into(),
                name: dto.title,
                description: dto.description,
                icon_url: dto
                    .badge_name
                    .filter(|badge| !badge.trim().is_empty())
                    .map(|badge| format!("{RA_MEDIA_BASE}/Badge/{badge}.png")),
                tier: None,
                points: dto.points,
                global_rarity_percent: (self.num_distinct_players > 0).then(|| {
                    f64::from(dto.num_awarded) / f64::from(self.num_distinct_players) * 100.0
                }),
                hidden: false,
                display_order: dto.display_order,
            });
        }
        GameDetail {
            game,
            metadata: Some(metadata),
            groups: vec![AchievementGroup {
                game: key.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Logros".into(),
                is_base: true,
            }],
            achievements,
            unlocks,
        }
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used)]

    use super::*;

    #[test]
    fn dates_are_utc() {
        for (raw, expected) in [
            ("2023-01-15 18:23:12", "2023-01-15T18:23:12Z"),
            ("2024-01-15T18:23:12+00:00", "2024-01-15T18:23:12Z"),
            ("2024-01-15T18:23:12+02:00", "2024-01-15T16:23:12Z"),
        ] {
            assert_eq!(parse_ra_date(Some(raw)), Some(expected.parse().unwrap()));
        }
        assert_eq!(parse_ra_date(None), None);
        assert_eq!(parse_ra_date(Some("")), None);
    }
}
