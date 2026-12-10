use std::collections::BTreeMap;

use chrono::{DateTime, NaiveDate};
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameDetail,
    GameKey, GameMetadata, GameSummary, Platform, RaAwardKind, RaGameAward, Timestamp,
    UNKNOWN_UNLOCK_TIME, Unlock,
};

use crate::api::{
    RA_MEDIA_BASE, RaAchievementSet, RaCompletionEntryDto, RaGameProgressDto, RaProfileDto,
    RaRecentGameDto, V2AchievementDto, V2PlayerAchievementDto, V2PlayerAchievementSetAttributes,
};

/// Mínimo de logros publicados para que RA otorgue la maestría o la compleción de un conjunto
/// (`PlayerBadge::MINIMUM_ACHIEVEMENTS_COUNT_FOR_MASTERY` en RAWeb).
pub(super) const MIN_ACHIEVEMENTS_FOR_MASTERY: i32 = 6;

const SUBSET_MARKER: &str = "[subset -";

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

pub(super) fn map_award_kind(raw: Option<&str>) -> Option<RaAwardKind> {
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
            merged_external_ids: Vec::new(),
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
            merged_external_ids: Vec::new(),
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
            group_awards: BTreeMap::new(),
        }
    }

    /// Resumen de un juego padre que solo aparece en el historial a través de un subset.
    pub fn into_parent_summary(self, game_id: i64) -> GameSummary {
        let award_date = parse_ra_date(self.highest_award_date.as_deref());
        let latest = self
            .achievements
            .iter()
            .flat_map(|a| {
                [
                    parse_ra_date(a.date_earned.as_deref()),
                    parse_ra_date(a.date_earned_hardcore.as_deref()),
                ]
            })
            .fold(award_date, Option::max);
        let earned_fallback = || {
            let earned = self
                .achievements
                .iter()
                .filter(|a| a.date_earned.is_some() || a.date_earned_hardcore.is_some())
                .count();
            i32::try_from(earned).unwrap_or(i32::MAX)
        };
        let earned = self.num_awarded_to_user.unwrap_or_else(earned_fallback);
        let total = self
            .num_achievements
            .unwrap_or_else(|| i32::try_from(self.achievements.len()).unwrap_or(i32::MAX));
        let ra_award = map_award_kind(self.highest_award_kind.as_deref())
            .zip(award_date)
            .map(|(kind, at)| RaGameAward { kind, at });
        GameSummary {
            metadata: None,
            game: Game {
                key: GameKey {
                    platform: Platform::RetroAchievements,
                    external_id: game_id.to_string(),
                },
                title: self.title,
                cover_url: ra_media_url(self.image_box_art.as_deref()),
                icon_url: ra_media_url(self.image_icon.as_deref()),
                sub_platform: self.console_name,
                last_played_at: latest,
                playtime_minutes: None,
            },
            earned: Some(earned),
            total: Some(total),
            last_activity_at: latest,
            ra_award,
            merged_external_ids: Vec::new(),
        }
    }
}

// ---------------------------------------------------------------------------
// Subsets (multiset)
// ---------------------------------------------------------------------------

/// Título de un juego «respaldo» de subset, p. ej. `Pokémon Emerald [Subset - Bonus]`.
pub(super) fn is_subset_title(title: &str) -> bool {
    title.to_ascii_lowercase().contains(SUBSET_MARKER)
}

/// Nombre del subset entre `[Subset -` y `]`, sin distinguir mayúsculas.
pub(super) fn subset_name(title: &str) -> Option<String> {
    // `to_ascii_lowercase` conserva las posiciones en bytes del texto original.
    let start = title.to_ascii_lowercase().find(SUBSET_MARKER)? + SUBSET_MARKER.len();
    let rest = title.get(start..)?;
    let name = rest.split(']').next().unwrap_or(rest).trim();
    (!name.is_empty()).then(|| name.to_owned())
}

/// Clave para comparar el nombre de un subset de la API v1 con el título del conjunto de la v2.
pub(super) fn normalize_subset_name(name: &str) -> String {
    name.split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

/// Suma un subset al resumen de su juego padre sin tocar el premio base del padre.
pub(super) fn merge_subset_summary(parent: &mut GameSummary, subset: &GameSummary) {
    update_last_played(parent, subset.last_activity_at);
    if parent.earned.is_some() || subset.earned.is_some() {
        parent.earned = Some(
            parent
                .earned
                .unwrap_or(0)
                .saturating_add(subset.earned.unwrap_or(0)),
        );
    }
    if parent.total.is_some() || subset.total.is_some() {
        parent.total = Some(
            parent
                .total
                .unwrap_or(0)
                .saturating_add(subset.total.unwrap_or(0)),
        );
    }
    parent
        .merged_external_ids
        .push(subset.game.key.external_id.clone());
}

/// Subset (conjunto no núcleo) de un juego.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct RaSubset {
    pub set_id: String,
    pub group_id: String,
    pub name: String,
    pub achievements_published: i32,
}

/// Conjuntos con logros publicados cuyo tipo para `game_id` no es `core`.
pub(super) fn select_subsets(game_id: i64, sets: Vec<RaAchievementSet>) -> Vec<RaSubset> {
    sets.into_iter()
        .filter(|set| set.achievements_published > 0)
        .filter(|set| {
            let own: Vec<&str> = set
                .types
                .iter()
                .filter(|(owner, _)| *owner == Some(game_id))
                .map(|(_, kind)| kind.as_str())
                .collect();
            let kinds: Vec<&str> = if own.is_empty() {
                set.types.iter().map(|(_, kind)| kind.as_str()).collect()
            } else {
                own
            };
            kinds.iter().any(|kind| !kind.eq_ignore_ascii_case("core"))
        })
        .map(|set| {
            let name = set
                .title
                .as_deref()
                .map(str::trim)
                .filter(|title| !title.is_empty())
                .map_or_else(|| format!("Subset {}", set.id), str::to_owned);
            RaSubset {
                group_id: format!("set:{}", set.id),
                set_id: set.id,
                name,
                achievements_published: set.achievements_published,
            }
        })
        .collect()
}

pub(super) fn subset_group(key: &GameKey, subset: &RaSubset) -> AchievementGroup {
    AchievementGroup {
        game: key.clone(),
        group_id: subset.group_id.clone(),
        name: subset.name.clone(),
        is_base: false,
    }
}

impl V2AchievementDto {
    pub fn into_achievement(self, key: &GameKey, subset: &RaSubset) -> Achievement {
        let attributes = self.attributes;
        let attributes = attributes.as_ref();
        Achievement {
            key: AchievementKey {
                game: key.clone(),
                external_id: self.id,
            },
            group_id: subset.group_id.clone(),
            name: attributes.and_then(|a| a.title.clone()).unwrap_or_default(),
            description: attributes
                .and_then(|a| a.description.clone())
                .unwrap_or_default(),
            icon_url: attributes
                .and_then(|a| a.badge_url.clone())
                .filter(|url| !url.trim().is_empty()),
            tier: None,
            points: attributes.and_then(|a| a.points),
            // RAWeb da la fracción `unlocks / players` en `0..=1`.
            global_rarity_percent: attributes
                .and_then(|a| a.unlock_percentage)
                .filter(|fraction| fraction.is_finite())
                .map(|fraction| (fraction * 100.0).clamp(0.0, 100.0)),
            hidden: false,
            display_order: attributes.and_then(|a| a.order_column).unwrap_or(0),
        }
    }
}

impl V2PlayerAchievementDto {
    /// Desbloqueo con la fecha más temprana entre softcore y hardcore.
    pub fn into_unlock(self, achievement: AchievementKey) -> Unlock {
        let attributes = self.attributes.as_ref();
        let soft = parse_ra_date(attributes.and_then(|a| a.unlocked_at.as_deref()));
        let hard = parse_ra_date(attributes.and_then(|a| a.unlocked_hardcore_at.as_deref()));
        Unlock {
            achievement,
            unlocked_at: soft
                .into_iter()
                .chain(hard)
                .min()
                .unwrap_or(UNKNOWN_UNLOCK_TIME),
            hardcore_at: hard,
        }
    }
}

/// Premio de un subset según su progreso v2. RA solo otorga maestría o compleción a conjuntos
/// con al menos [`MIN_ACHIEVEMENTS_FOR_MASTERY`] logros publicados.
pub(super) fn derive_subset_award(
    subset: &RaSubset,
    progress: Option<&V2PlayerAchievementSetAttributes>,
) -> Option<RaGameAward> {
    if subset.achievements_published < MIN_ACHIEVEMENTS_FOR_MASTERY {
        return None;
    }
    let progress = progress?;
    if let Some(at) = parse_ra_date(progress.completed_hardcore_at.as_deref()) {
        return Some(RaGameAward {
            kind: RaAwardKind::Mastered,
            at,
        });
    }
    parse_ra_date(progress.completed_at.as_deref()).map(|at| RaGameAward {
        kind: RaAwardKind::Completed,
        at,
    })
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

    #[test]
    fn subset_names_are_case_insensitive() {
        assert!(is_subset_title("Pokémon Emerald [SUBSET - Bonus]"));
        assert!(!is_subset_title("Pokémon Emerald"));
        assert_eq!(
            subset_name("Pokémon Emerald [subset -  Exclusive  ]").as_deref(),
            Some("Exclusive")
        );
        assert_eq!(
            subset_name("Kirby [Subset - Bonus").as_deref(),
            Some("Bonus")
        );
        assert_eq!(subset_name("Kirby [Subset - ]"), None);
        assert_eq!(subset_name("Kirby"), None);
        assert_eq!(normalize_subset_name("  Bonus   Set "), "bonus set");
    }

    #[test]
    fn selects_only_published_non_core_sets() {
        let set = |id: &str, published: i32, types: &[(Option<i64>, &str)]| RaAchievementSet {
            id: id.into(),
            title: Some(format!(" Set {id} ")),
            achievements_published: published,
            types: types.iter().map(|(g, k)| (*g, (*k).to_owned())).collect(),
        };
        let subsets = select_subsets(
            10,
            vec![
                set("1", 20, &[(Some(10), "core")]),
                set("2", 5, &[(Some(10), "bonus")]),
                set("3", 0, &[(Some(10), "challenge")]),
                set("4", 7, &[(Some(11), "core"), (Some(10), "specialty")]),
                set("5", 7, &[(Some(99), "exclusive")]),
                set("6", 7, &[(Some(10), "core"), (Some(99), "bonus")]),
                set("7", 7, &[]),
            ],
        );
        let ids: Vec<_> = subsets.iter().map(|s| s.set_id.as_str()).collect();
        assert_eq!(ids, ["2", "4", "5"]);
        assert_eq!(subsets[0].group_id, "set:2");
        assert_eq!(subsets[0].name, "Set 2");
    }
}
