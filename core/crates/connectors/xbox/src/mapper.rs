use std::collections::{BTreeMap, HashMap, HashSet};

use chrono::DateTime;
use logros_http::json::primitive_content;
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, ConnectorError, Game,
    GameDetail, GameKey, GameMetadata, GameSummary, Platform, Timestamp, UNKNOWN_UNLOCK_TIME,
    Unlock,
};

use crate::api::{LegacyAchievement, ModernAchievement, ProfileUser, Text, Title};
use crate::auth::unexpected;

const XBOX_360_IMAGE_BASE: &str = "https://image-ssl.xboxlive.com/global/t.";

pub(super) fn build_xbox_account(
    user: ProfileUser,
    xuid: String,
) -> Result<Account, ConnectorError> {
    let setting = |id| {
        let value = user
            .settings
            .iter()
            .find(|s| text_ref(&s.id) == Some(id))?
            .value
            .as_deref()?;
        primitive_content(value).filter(|value| non_blank(value))
    };
    let native_stats = setting("Gamerscore").map_or_else(BTreeMap::new, |score| {
        BTreeMap::from([("gamerscore".into(), score)])
    });
    let external_id = Some(xuid)
        .filter(|id| non_blank(id))
        .or_else(|| {
            text_ref(&user.id)
                .filter(|id| non_blank(id))
                .map(str::to_owned)
        })
        .ok_or_else(unexpected)?;
    Ok(Account {
        platform: Platform::Xbox,
        external_id,
        username: setting("Gamertag").ok_or_else(unexpected)?,
        avatar_url: setting("GameDisplayPicRaw").and_then(|url| normalize_xbox_image_url(&url)),
        native_stats,
    })
}

#[derive(Clone)]
pub(super) struct TitleInfo {
    pub game: Game,
    pub is_360: bool,
}

fn xbox_device_names<'a>(devices: impl IntoIterator<Item = &'a str>) -> Option<String> {
    let mut seen = HashSet::new();
    let names = devices
        .into_iter()
        .map(|device| match device {
            "XboxSeries" => "Xbox Series X|S",
            "XboxOne" => "Xbox One",
            "PC" | "Win32" => "PC",
            "Xbox360" => "Xbox 360",
            "Mobile" | "iOS" | "Android" => "Móvil",
            _ => device,
        })
        .filter(|name| non_blank(name) && seen.insert(*name))
        .collect::<Vec<_>>();
    (!names.is_empty()).then(|| names.join(", "))
}

fn text_ref(text: &Option<Text>) -> Option<&str> {
    text.as_ref().map(|text| text.0.as_str())
}

fn non_blank(value: &str) -> bool {
    !value.trim().is_empty()
}

/// Normaliza URLs de imágenes de Xbox a HTTPS y reescribe los hosts antiguos sin SSL
/// (`images-eds.xboxlive.com`, `image.xboxlive.com`) a sus equivalentes TLS vigentes.
fn normalize_xbox_image_url(url: &str) -> Option<String> {
    let url = url.trim();
    let (scheme, rest) = url.split_once("://")?;
    if !scheme.eq_ignore_ascii_case("http") && !scheme.eq_ignore_ascii_case("https") {
        return None;
    }
    let boundary = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let (authority, tail) = rest.split_at(boundary);
    if authority.is_empty() {
        return None;
    }
    let normalized_authority = if authority.eq_ignore_ascii_case("images-eds.xboxlive.com") {
        "images-eds-ssl.xboxlive.com"
    } else if authority.eq_ignore_ascii_case("image.xboxlive.com") {
        "image-ssl.xboxlive.com"
    } else {
        authority
    };
    Some(format!("https://{normalized_authority}{tail}"))
}

fn valid_360_id(raw: Option<i64>) -> Option<u32> {
    raw.and_then(|value| u32::try_from(value).ok())
        .filter(|&value| value > 0)
}

fn parse_360_id(raw: &str) -> Option<u32> {
    raw.trim().parse::<u32>().ok().filter(|&value| value > 0)
}

fn legacy_achievement_icon_url(title_id: Option<u32>, image_id: Option<u32>) -> Option<String> {
    let (title_id, image_id) = (title_id?, image_id?);
    Some(format!(
        "{XBOX_360_IMAGE_BASE}{title_id:08x}/ach/0/{image_id:x}"
    ))
}

fn parse_xbox_instant(value: &str) -> Option<Timestamp> {
    DateTime::parse_from_rfc3339(value)
        .ok()
        .map(|instant| instant.to_utc())
}

fn unlock_time(value: Option<&str>) -> Timestamp {
    value
        .filter(|value| !value.starts_with("0001-"))
        .and_then(parse_xbox_instant)
        .unwrap_or(UNKNOWN_UNLOCK_TIME)
}

pub(super) fn map_xbox_game(title: Title) -> Option<(GameSummary, TitleInfo)> {
    let Text(id) = title.title_id.filter(|id| non_blank(&id.0))?;
    let info = title.achievement?;
    let source = info.source_version?.0;
    let total = info.total_achievements.map_or(0, |total| total.0);
    let earned = info.current_achievements.map(|earned| earned.0);
    let gamerscore = info.total_gamerscore.map_or(0, |score| score.0);
    if text_ref(&title.kind) != Some("Game")
        || !matches!(source, 1 | 2)
        || (total <= 0 && earned.unwrap_or(0) <= 0 && gamerscore <= 0)
    {
        return None;
    }
    let last = title
        .title_history
        .and_then(|history| text_ref(&history.last_time_played).and_then(parse_xbox_instant));
    let name = title
        .name
        .filter(|name| non_blank(&name.0))
        .map_or_else(|| id.clone(), |name| name.0);
    let images = title.images.unwrap_or_default();
    let media = |kind: &'static str| {
        images
            .iter()
            .filter(move |image| text_ref(&image.kind) == Some(kind))
            .filter_map(|image| text_ref(&image.url))
            .filter_map(normalize_xbox_image_url)
    };
    let mut seen = HashSet::new();
    let metadata = GameMetadata {
        screenshots: media("Screenshot")
            .filter(|url| seen.insert(url.clone()))
            .take(24)
            .collect(),
        cover_url: media("Poster").chain(media("BoxArt")).next(),
        hero_url: media("SuperHeroArt").chain(media("TitledHeroArt")).next(),
        ..GameMetadata::default()
    };
    let image = title
        .display_image
        .as_ref()
        .and_then(|image| normalize_xbox_image_url(&image.0))
        .or_else(|| metadata.cover_url.clone());
    let game = Game {
        key: GameKey {
            platform: Platform::Xbox,
            external_id: id,
        },
        title: name,
        cover_url: image.clone(),
        icon_url: image,
        sub_platform: xbox_device_names(title.devices.iter().map(|device| device.0.as_str())),
        last_played_at: last,
        playtime_minutes: None,
    };
    let summary = GameSummary {
        game: game.clone(),
        metadata: (metadata != GameMetadata::default()).then_some(metadata),
        // Titlehub puede dar total cero aunque haya logros ganados.
        earned: earned.or((total > 0).then_some(0)),
        total: (total > 0).then_some(total),
        last_activity_at: last,
        ra_award: None,
        merged_external_ids: Vec::new(),
    };
    Some((
        summary,
        TitleInfo {
            game,
            is_360: source == 1,
        },
    ))
}

fn base_detail(game: Game) -> GameDetail {
    GameDetail {
        metadata: None,
        groups: vec![AchievementGroup {
            game: game.key.clone(),
            group_id: BASE_GROUP_ID.into(),
            name: "Logros".into(),
            is_base: true,
        }],
        game,
        achievements: Vec::new(),
        unlocks: Vec::new(),
        group_awards: BTreeMap::new(),
    }
}

fn achievement_description(description: Option<Text>, locked_description: Option<Text>) -> String {
    description
        .filter(|text| non_blank(&text.0))
        .or(locked_description)
        .map(|text| text.0)
        .unwrap_or_default()
}

pub(super) fn build_modern_detail(game: Game, list: Vec<ModernAchievement>) -> GameDetail {
    let mut detail = base_detail(game);
    for (index, dto) in list.into_iter().enumerate() {
        let Some(Text(id)) = dto.id.filter(|id| non_blank(&id.0)) else {
            continue;
        };
        let key = AchievementKey {
            game: detail.game.key.clone(),
            external_id: id,
        };
        if text_ref(&dto.progress_state) == Some("Achieved") {
            detail.unlocks.push(Unlock {
                achievement: key.clone(),
                unlocked_at: unlock_time(
                    dto.progression
                        .as_ref()
                        .and_then(|p| text_ref(&p.time_unlocked)),
                ),
                hardcore_at: None,
            });
        }
        detail.achievements.push(Achievement {
            key,
            group_id: BASE_GROUP_ID.into(),
            name: dto.name.map(|name| name.0).unwrap_or_default(),
            description: achievement_description(dto.description, dto.locked_description),
            icon_url: dto.media_assets.into_iter().find_map(|asset| {
                if text_ref(&asset.kind).is_some_and(|kind| kind.eq_ignore_ascii_case("Icon")) {
                    asset
                        .url
                        .as_ref()
                        .and_then(|url| normalize_xbox_image_url(&url.0))
                } else {
                    None
                }
            }),
            tier: None,
            points: dto
                .rewards
                .iter()
                .find(|r| text_ref(&r.kind) == Some("Gamerscore"))
                .and_then(|r| text_ref(&r.value))
                .and_then(|value| value.parse().ok()),
            global_rarity_percent: dto
                .rarity
                .and_then(|r| r.current_percentage)
                .map(|percent| percent.0),
            hidden: dto.is_secret,
            display_order: index as i32,
        });
    }
    detail
}

pub(super) fn build_360_detail(
    game: Game,
    all: Vec<LegacyAchievement>,
    earned: Vec<LegacyAchievement>,
) -> GameDetail {
    let mut detail = base_detail(game);
    let fallback_title_id = parse_360_id(&detail.game.key.external_id);
    let earned_by_id: HashMap<_, _> = earned
        .into_iter()
        .filter_map(|dto| Some((dto.id?, dto)))
        .collect();
    for (index, dto) in all.into_iter().enumerate() {
        let Some(id) = dto.id else {
            continue;
        };
        let key = AchievementKey {
            game: detail.game.key.clone(),
            external_id: id.0.to_string(),
        };
        let earned_dto = earned_by_id.get(&id);
        // Aunque «todos» traiga timeUnlocked, el estado sale de la lista de ganados.
        if let Some(earned_dto) = earned_dto {
            detail.unlocks.push(Unlock {
                achievement: key.clone(),
                unlocked_at: unlock_time(text_ref(&earned_dto.time_unlocked)),
                hardcore_at: None,
            });
        }
        let title_id = valid_360_id(dto.title_id)
            .or_else(|| earned_dto.and_then(|item| valid_360_id(item.title_id)))
            .or(fallback_title_id);
        let image_id = valid_360_id(dto.image_id)
            .or_else(|| earned_dto.and_then(|item| valid_360_id(item.image_id)));
        detail.achievements.push(Achievement {
            key,
            group_id: BASE_GROUP_ID.into(),
            name: dto.name.map(|name| name.0).unwrap_or_default(),
            description: achievement_description(dto.description, dto.locked_description),
            icon_url: legacy_achievement_icon_url(title_id, image_id),
            tier: None,
            points: dto.gamerscore.map(|score| score.0),
            global_rarity_percent: None,
            hidden: dto.is_secret,
            display_order: index as i32,
        });
    }
    detail
}

#[cfg(test)]
mod tests {
    use super::{
        legacy_achievement_icon_url, normalize_xbox_image_url, parse_360_id, valid_360_id,
        xbox_device_names,
    };

    #[test]
    fn device_names_translate_and_dedupe() {
        let devices = ["Win32", "PC", "iOS", "Android", "Mobile"];
        assert_eq!(xbox_device_names(devices).as_deref(), Some("PC, Móvil"));
        assert_eq!(xbox_device_names([]), None);
    }

    #[test]
    fn normalizes_xbox_image_urls_and_ssl_hosts() {
        assert_eq!(
            normalize_xbox_image_url("http://store-images.s-microsoft.com/image/apps.123")
                .as_deref(),
            Some("https://store-images.s-microsoft.com/image/apps.123")
        );
        assert_eq!(
            normalize_xbox_image_url("http://images-eds.xboxlive.com/image?url=abc").as_deref(),
            Some("https://images-eds-ssl.xboxlive.com/image?url=abc")
        );
        assert_eq!(
            normalize_xbox_image_url("https://images-eds.xboxlive.com/image?url=abc").as_deref(),
            Some("https://images-eds-ssl.xboxlive.com/image?url=abc")
        );
        assert_eq!(
            normalize_xbox_image_url("HTTP://IMAGE.XBOXLIVE.COM/global/t.43430817/ach/0/20")
                .as_deref(),
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/20")
        );
        assert_eq!(
            normalize_xbox_image_url("https://image.xboxlive.com/global/t.43430817/ach/0/20")
                .as_deref(),
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/20")
        );
        assert_eq!(normalize_xbox_image_url("   "), None);
        assert_eq!(normalize_xbox_image_url("ftp://example.com/a.png"), None);
        assert_eq!(normalize_xbox_image_url("https:///sin-host"), None);
    }

    #[test]
    fn builds_legacy_360_icon_urls_in_hex() {
        assert_eq!(
            legacy_achievement_icon_url(parse_360_id("1128466455"), valid_360_id(Some(32)))
                .as_deref(),
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/20")
        );
        assert_eq!(
            legacy_achievement_icon_url(valid_360_id(Some(0x0012_abcd)), valid_360_id(Some(10)))
                .as_deref(),
            Some("https://image-ssl.xboxlive.com/global/t.0012abcd/ach/0/a")
        );
        assert_eq!(
            legacy_achievement_icon_url(
                valid_360_id(Some(i64::from(u32::MAX))),
                valid_360_id(Some(0x8000_0001))
            )
            .as_deref(),
            Some("https://image-ssl.xboxlive.com/global/t.ffffffff/ach/0/80000001")
        );
        assert_eq!(
            legacy_achievement_icon_url(valid_360_id(Some(1128466455)), valid_360_id(Some(0))),
            None
        );
        assert_eq!(
            legacy_achievement_icon_url(valid_360_id(Some(1128466455)), valid_360_id(Some(-5))),
            None
        );
    }
}
