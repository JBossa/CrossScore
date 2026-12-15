#![allow(clippy::unwrap_used)]

use std::sync::Arc;

use logros_connector_steam::{STEAM_PRIVATE_MESSAGE, SteamConnector};
use logros_http::ApiClient;
use logros_http::testing::{MockReply, MockTransport, fixture};
use logros_model::{
    ConnectorError, GameKey, Platform, PlatformConnector, Timestamp, UNKNOWN_UNLOCK_TIME,
};

const API_KEY: &str = "SECRETKEY123";
const STEAM_ID: &str = "76561197960287930";
const OWNED: &str = "GetOwnedGames";
const RECENT: &str = "GetRecentlyPlayedGames";
const SCHEMA: &str = "GetSchemaForGame";
const PLAYER: &str = "GetPlayerAchievements";
const GLOBAL: &str = "GetGlobalAchievementPercentagesForApp";

fn connector(
    override_reply: impl Fn(&str) -> Option<MockReply> + Send + Sync + 'static,
) -> (SteamConnector, MockTransport) {
    let transport = MockTransport::new(move |request| {
        let url = request.url().unwrap();
        let endpoint = url.path_segments().unwrap().nth(1).unwrap();
        let reply = override_reply(endpoint).unwrap_or_else(|| {
            if endpoint == RECENT {
                return MockReply::new(200, r#"{"response":{"total_count":0}}"#);
            }
            let file = match endpoint {
                OWNED => "steam/owned_games.json",
                SCHEMA => "steam/schema.json",
                PLAYER => "steam/player_achievements.json",
                GLOBAL => "steam/global_percentages.json",
                _ => panic!("ruta inesperada: {endpoint}"),
            };
            MockReply::new(200, fixture(file))
        });
        Ok(reply.header("Content-Type", "application/json"))
    });
    let http = ApiClient::new(Arc::new(transport.clone()));
    (SteamConnector::new(http, STEAM_ID, API_KEY), transport)
}

fn requested_urls(transport: &MockTransport) -> Vec<String> {
    transport
        .requests()
        .iter()
        .map(|request| request.url().unwrap().to_string())
        .collect()
}

fn portal() -> GameKey {
    GameKey {
        platform: Platform::Steam,
        external_id: "620".into(),
    }
}

#[tokio::test]
async fn owned_games_skips_never_played() {
    let (c, transport) = connector(|_| None);
    let games = c.fetch_games().await.unwrap();
    assert_eq!(games.len(), 2);
    let portal2 = games
        .iter()
        .find(|entry| entry.game.key.external_id == "620")
        .unwrap();
    assert_eq!(portal2.game.key.platform, Platform::Steam);
    assert_eq!(portal2.game.title, "Portal 2");
    assert_eq!(
        portal2.game.cover_url.as_deref(),
        Some("https://cdn.cloudflare.steamstatic.com/steam/apps/620/library_600x900.jpg")
    );
    assert_eq!(
        portal2.game.icon_url.as_deref(),
        Some(
            "https://shared.akamai.steamstatic.com/community_assets/images/apps/620/2e478fc6874d06ae5baf0d147f6f21203291aa02.jpg"
        )
    );
    assert_eq!(portal2.game.playtime_minutes, Some(1234));
    assert_eq!(portal2.game.sub_platform, None);
    assert_eq!(
        portal2.last_activity_at,
        Some(Timestamp::from_timestamp_secs(1700000000).unwrap())
    );
    assert_eq!(portal2.last_activity_at, portal2.game.last_played_at);
    assert_eq!(portal2.earned, None);
    assert_eq!(portal2.total, None);
    assert_eq!(portal2.ra_award, None);
    let tf2 = games
        .iter()
        .find(|entry| entry.game.key.external_id == "440")
        .unwrap();
    assert_eq!(tf2.game.icon_url, None);
    let urls = requested_urls(&transport);
    assert_eq!(urls.len(), 2);
    assert!(urls[0].contains("include_appinfo=1"));
    assert!(urls[1].contains(RECENT));
    assert!(urls.iter().all(|url| !url.contains(API_KEY)));
}

#[tokio::test]
async fn private_game_details_is_unauthorized() {
    let (c, _) = connector(|endpoint| {
        (endpoint == OWNED).then(|| MockReply::new(200, fixture("steam/owned_games_private.json")))
    });
    assert_eq!(
        c.fetch_games().await.unwrap_err(),
        ConnectorError::Unauthorized(STEAM_PRIVATE_MESSAGE.into())
    );
}

#[tokio::test]
async fn empty_library_is_empty_list() {
    let (c, _) = connector(|endpoint| {
        (endpoint == OWNED).then(|| MockReply::new(200, r#"{"response":{"game_count":0}}"#))
    });
    assert!(c.fetch_games().await.unwrap().is_empty());
}

#[tokio::test]
async fn maps_detail_with_rarity_and_unlocks() {
    let (c, transport) = connector(|_| None);
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    assert_eq!(detail.groups.len(), 1);
    assert!(detail.groups[0].is_base);
    assert_eq!(detail.groups[0].name, "Logros");
    assert_eq!(detail.achievements.len(), 3);
    let first = &detail.achievements[0];
    assert_eq!(first.key.external_id, "ACH.SURVIVE_CONTAINER_RIDE");
    assert_eq!(first.name, "Sobreviviente");
    assert_eq!(first.description, "Sobrevive al viaje en contenedor");
    assert_eq!(
        first.icon_url.as_deref(),
        Some("https://shared.akamai.steamstatic.com/community_assets/images/apps/620/abc.jpg")
    );
    assert_eq!(first.global_rarity_percent, Some(12.5));
    assert_eq!(detail.achievements[1].global_rarity_percent, Some(3.25));
    assert_eq!(detail.achievements[2].global_rarity_percent, None);
    assert_eq!(
        detail
            .achievements
            .iter()
            .map(|achievement| achievement.display_order)
            .collect::<Vec<_>>(),
        [0, 1, 2]
    );
    assert_eq!(first.tier, None);
    assert_eq!(first.points, None);
    assert!(!first.hidden);
    let unlock = detail
        .unlocks
        .iter()
        .find(|unlock| unlock.achievement.external_id == "ACH.SURVIVE_CONTAINER_RIDE")
        .unwrap();
    assert_eq!(
        unlock.unlocked_at,
        Timestamp::from_timestamp_secs(1300000000).unwrap()
    );
    assert_eq!(unlock.hardcore_at, None);
    assert_eq!(detail.unlocks.len(), 2);
    assert!(
        requested_urls(&transport)
            .iter()
            .all(|url| !url.contains(API_KEY))
    );
}

#[tokio::test]
async fn achieved_without_time_uses_unknown_unlock_time() {
    let (c, _) = connector(|_| None);
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    let unlock = detail
        .unlocks
        .iter()
        .find(|unlock| unlock.achievement.external_id == "ACH.HIDDEN")
        .unwrap();
    assert_eq!(unlock.unlocked_at, UNKNOWN_UNLOCK_TIME);
}

#[tokio::test]
async fn hidden_achievement_without_description() {
    let (c, _) = connector(|_| None);
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    let hidden = detail
        .achievements
        .iter()
        .find(|achievement| achievement.key.external_id == "ACH.HIDDEN")
        .unwrap();
    assert!(hidden.hidden);
    assert_eq!(hidden.description, "");
}

#[tokio::test]
async fn no_stats_game_gives_empty_detail() {
    let (c, _) = connector(|endpoint| match endpoint {
        PLAYER => Some(MockReply::new(
            400,
            fixture("steam/player_achievements_no_stats.json"),
        )),
        SCHEMA => Some(MockReply::new(
            200,
            fixture("steam/schema_no_achievements.json"),
        )),
        _ => None,
    });
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    assert_eq!(detail.groups.len(), 1);
    assert!(detail.achievements.is_empty());
    assert!(detail.unlocks.is_empty());
}

/// Steam responde 403 «Profile is not public» a algunos juegos prestados (p. ej. Golf With
/// Your Friends) aunque el perfil sea público. El perfil privado ya lo detecta GetOwnedGames
/// antes de pedir detalles, así que aquí es un fallo de ese juego: se omite, no tumba Steam.
#[tokio::test]
async fn forbidden_player_achievements_is_game_error() {
    for body in [
        fixture("steam/player_achievements_private.json"),
        String::new(),
    ] {
        let (c, _) = connector(move |endpoint| {
            (endpoint == PLAYER).then(|| MockReply::new(403, body.clone()))
        });
        assert!(matches!(
            c.fetch_game_detail(&portal()).await.unwrap_err(),
            ConnectorError::Unexpected(_)
        ));
    }
}

#[tokio::test]
async fn detail_title_comes_from_owned_games() {
    let (c, _) = connector(|_| None);
    c.fetch_games().await.unwrap();
    assert_eq!(
        c.fetch_game_detail(&portal()).await.unwrap().game.title,
        "Portal 2"
    );
    assert_eq!(
        connector(|_| None)
            .0
            .fetch_game_detail(&portal())
            .await
            .unwrap()
            .game
            .title,
        "Portal 2"
    );

    let (c, _) = connector(|endpoint| {
        (endpoint == OWNED).then(|| MockReply::new(
            200,
            r#"{"response":{"game_count":1,"games":[{"appid":620,"name":"Recordado","playtime_forever":5,"rtime_last_played":1}]}}"#,
        ))
    });
    c.fetch_games().await.unwrap();
    assert_eq!(
        c.fetch_game_detail(&portal()).await.unwrap().game.title,
        "Recordado"
    );
}

#[tokio::test]
async fn global_percentages429_is_rate_limited() {
    let (c, _) = connector(|endpoint| (endpoint == GLOBAL).then(|| MockReply::new(429, "slow")));
    assert!(matches!(
        c.fetch_game_detail(&portal()).await.unwrap_err(),
        ConnectorError::RateLimited { .. }
    ));
}

#[tokio::test]
async fn other_bad_request_is_unexpected() {
    let (c, _) = connector(|endpoint| {
        (endpoint == PLAYER).then(|| {
            MockReply::new(
                400,
                r#"{"playerstats":{"error":"Invalid appid","success":false}}"#,
            )
        })
    });
    assert_eq!(
        c.fetch_game_detail(&portal()).await.unwrap_err(),
        ConnectorError::Unexpected("Steam respondió HTTP 400".into())
    );
}

#[tokio::test]
async fn unparseable_no_stats_body_still_counts_as_no_stats() {
    let (c, _) = connector(|endpoint| {
        (endpoint == PLAYER).then(|| MockReply::new(400, "<html>Requested app has no stats</html>"))
    });
    assert!(
        c.fetch_game_detail(&portal())
            .await
            .unwrap()
            .unlocks
            .is_empty()
    );
}

#[tokio::test]
async fn server_errors_on_schema_or_player_achievements_are_not_empty_detail() {
    for target in [SCHEMA, PLAYER] {
        let (c, _) =
            connector(move |endpoint| (endpoint == target).then(|| MockReply::new(500, "boom")));
        assert!(
            matches!(
                c.fetch_game_detail(&portal()).await.unwrap_err(),
                ConnectorError::Unexpected(_)
            ),
            "{target}"
        );
    }

    // Un arreglo en lugar del objeto tampoco es un detalle vacío válido.
    for (target, body) in [
        (SCHEMA, "[]"),
        (SCHEMA, r#"{"game":[]}"#),
        (SCHEMA, r#"{"game":{"availableGameStats":[]}}"#),
        (PLAYER, r#"{"playerstats":{"achievements":[[]]}}"#),
    ] {
        let (c, _) =
            connector(move |endpoint| (endpoint == target).then(|| MockReply::new(200, body)));
        assert_eq!(
            c.fetch_game_detail(&portal()).await.unwrap_err(),
            ConnectorError::Unexpected("Respuesta inesperada de Steam".into()),
            "{target} {body}"
        );
    }
}

#[tokio::test]
async fn global_percentages_failure_leaves_null_rarity() {
    let (c, _) = connector(|endpoint| (endpoint == GLOBAL).then(|| MockReply::new(500, "boom")));
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    assert_eq!(detail.achievements.len(), 3);
    assert!(
        detail
            .achievements
            .iter()
            .all(|achievement| achievement.global_rarity_percent.is_none())
    );
}

#[tokio::test]
async fn not_public_text_in_successful_body_is_normal_detail() {
    let (c, transport) = connector(|endpoint| {
        (endpoint == PLAYER).then(|| {
            MockReply::new(
                200,
                fixture("steam/player_achievements_text_not_public.json"),
            )
        })
    });
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    assert_eq!(detail.achievements.len(), 3);
    assert_eq!(detail.unlocks.len(), 2);
    let urls = requested_urls(&transport);
    let mut player_urls = urls.iter().filter(|url| url.contains(PLAYER));
    assert!(!player_urls.next().unwrap().contains("l="));
    assert!(player_urls.next().is_none());
}

#[tokio::test]
async fn schema_without_achievements_makes_only_one_request() {
    let (c, transport) = connector(|endpoint| {
        (endpoint == SCHEMA)
            .then(|| MockReply::new(200, fixture("steam/schema_no_achievements.json")))
    });
    c.fetch_games().await.unwrap();
    let before = transport.requests().len();
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    let urls = requested_urls(&transport);
    let detail_urls = &urls[before..];
    assert_eq!(detail_urls.len(), 1);
    assert!(detail_urls[0].contains(SCHEMA));
    assert_eq!(detail.game.title, "Portal 2");
    assert_eq!(detail.groups.len(), 1);
    assert!(detail.achievements.is_empty());
    assert!(detail.unlocks.is_empty());
}

#[tokio::test]
async fn no_stats_json_with_achievement_schema_gives_no_unlocks() {
    let (c, _) = connector(|endpoint| {
        (endpoint == PLAYER)
            .then(|| MockReply::new(400, fixture("steam/player_achievements_no_stats.json")))
    });
    let detail = c.fetch_game_detail(&portal()).await.unwrap();
    assert_eq!(detail.achievements.len(), 3);
    assert!(detail.unlocks.is_empty());
}

#[tokio::test]
async fn normalizes_legacy_steam_achievement_icon_urls() {
    let target = "https://shared.akamai.steamstatic.com/community_assets/images/apps/";
    let cases = [
        (
            "STEAMCDN_HTTPS",
            "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/9b06aa60b5d6174f11a9700e0c53d5307d595586.jpg",
            Some(format!(
                "{target}4108000/9b06aa60b5d6174f11a9700e0c53d5307d595586.jpg"
            )),
        ),
        (
            "STEAMCDN_HTTP",
            "http://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/h1.jpg",
            Some(format!("{target}4108000/h1.jpg")),
        ),
        (
            "AKAMAI_HTTPS",
            "https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/620/a1.jpg",
            Some(format!("{target}620/a1.jpg")),
        ),
        (
            "AKAMAI_HTTP",
            "http://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/620/a2.jpg",
            Some(format!("{target}620/a2.jpg")),
        ),
        (
            "CLOUDFLARE_HTTPS",
            "https://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/apps/620/c1.jpg",
            Some(format!("{target}620/c1.jpg")),
        ),
        (
            "CLOUDFLARE_HTTP",
            "http://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/apps/620/c2.jpg",
            Some(format!("{target}620/c2.jpg")),
        ),
        (
            "MEDIA_HTTPS",
            "https://media.steampowered.com/steamcommunity/public/images/apps/620/m1.jpg",
            Some(format!("{target}620/m1.jpg")),
        ),
        (
            "MEDIA_HTTP",
            "http://media.steampowered.com/steamcommunity/public/images/apps/620/m2.jpg",
            Some(format!("{target}620/m2.jpg")),
        ),
        (
            "ALREADY_SHARED",
            "https://shared.akamai.steamstatic.com/community_assets/images/apps/4108000/ya.jpg",
            Some(format!("{target}4108000/ya.jpg")),
        ),
        (
            "OTHER_HOST",
            "https://example.com/steamcommunity/public/images/apps/4108000/otro.jpg",
            Some("https://example.com/steamcommunity/public/images/apps/4108000/otro.jpg".into()),
        ),
        (
            "SPOOFED_HOST",
            "https://steamcdn-a.akamaihd.net.evil.com/steamcommunity/public/images/apps/4108000/s.jpg",
            Some(
                "https://steamcdn-a.akamaihd.net.evil.com/steamcommunity/public/images/apps/4108000/s.jpg"
                    .into(),
            ),
        ),
        (
            "OTHER_PATH",
            "https://cdn.akamai.steamstatic.com/steam/apps/620/header.jpg",
            Some("https://cdn.akamai.steamstatic.com/steam/apps/620/header.jpg".into()),
        ),
        (
            "OTHER_SCHEME",
            "ftp://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/f.jpg",
            Some(
                "ftp://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/f.jpg"
                    .into(),
            ),
        ),
        (
            "EMPTY_SUFFIX",
            "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/",
            Some("https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/".into()),
        ),
        ("BLANK", "   ", None),
    ];

    let achievements_json: Vec<serde_json::Value> = cases
        .iter()
        .map(|(name, icon, _)| {
            serde_json::json!({
                "name": name,
                "displayName": name,
                "hidden": 0,
                "icon": icon,
            })
        })
        .collect();
    let schema_body = serde_json::json!({
        "game": {
            "gameName": "Machine Party",
            "availableGameStats": {
                "achievements": achievements_json,
            }
        }
    })
    .to_string();

    let (c, _) = connector(move |endpoint| {
        (endpoint == SCHEMA).then(|| MockReply::new(200, schema_body.clone()))
    });
    let detail = c
        .fetch_game_detail(&GameKey {
            platform: Platform::Steam,
            external_id: "4108000".into(),
        })
        .await
        .unwrap();

    assert_eq!(detail.achievements.len(), cases.len());
    for ((name, _, expected), achievement) in cases.iter().zip(&detail.achievements) {
        assert_eq!(achievement.key.external_id, *name);
        assert_eq!(achievement.icon_url, *expected, "caso {name}");
    }
}
