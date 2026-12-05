#![allow(clippy::unwrap_used)]

use std::collections::HashSet;
use std::sync::Arc;

use logros_connector_xbox::{MemoryXboxTokenStore, XboxConnector, XboxTokens};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{
    BASE_GROUP_ID, ConnectorError, GameDetail, GameKey, Platform, PlatformConnector,
    UNKNOWN_UNLOCK_TIME,
};
use serde_json::json;

const FORZA: &str = "2030093255";
const DANTE: &str = "1161889999";

fn connector(
    handler: impl Fn(&HttpRequest) -> MockReply + Send + Sync + 'static,
) -> (XboxConnector, MockTransport) {
    let transport = MockTransport::new(move |req| Ok(handler(req)));
    let tokens = XboxTokens {
        refresh_token: "R".into(),
        access_token: "A".into(),
        access_expires_at: 4_600_000,
        user_token: Some("U".into()),
        xsts: Some("X".into()),
        xsts_expires_at: 51_000_000,
        user_hash: Some("UHS".into()),
        xuid: Some("2533274800000000".into()),
    };
    let connector = XboxConnector::new(
        ApiClient::new(Arc::new(transport.clone())),
        Arc::new(MemoryXboxTokenStore::new(Some(tokens))),
        Arc::new(ManualClock::new(1_000_000)),
    );
    (connector, transport)
}

fn title_history(req: &HttpRequest) -> bool {
    req.url().unwrap().path().contains("titlehistory")
}

fn routes(req: &HttpRequest) -> MockReply {
    let url = req.url().unwrap().to_string();
    let path = if url.contains("titlehistory") {
        "xbox/title_history.json"
    } else if url.contains("titleachievements") {
        "xbox/achievements_360_all.json"
    } else if url.contains("titleId=1161889999") {
        "xbox/achievements_360_earned.json"
    } else if url.contains("continuationToken=3") {
        "xbox/achievements_modern_2.json"
    } else if url.contains("achievements?titleId=2030093255")
        && req.header_value("x-xbl-contract-version") == Some("2")
    {
        "xbox/achievements_modern.json"
    } else {
        return MockReply::new(404, "");
    };
    MockReply::new(200, fixture(path))
}

fn game(id: &str) -> GameKey {
    GameKey {
        platform: Platform::Xbox,
        external_id: id.into(),
    }
}

fn achievement_ids(detail: &GameDetail) -> Vec<&str> {
    detail
        .achievements
        .iter()
        .map(|a| a.key.external_id.as_str())
        .collect()
}

fn unlocked_ids(detail: &GameDetail) -> HashSet<&str> {
    detail
        .unlocks
        .iter()
        .map(|u| u.achievement.external_id.as_str())
        .collect()
}

#[tokio::test]
async fn only_games_with_achievements() {
    let (c, _) = connector(routes);
    let games = c.fetch_games().await.unwrap();
    assert_eq!(
        games
            .iter()
            .map(|s| s.game.key.external_id.as_str())
            .collect::<Vec<_>>(),
        [FORZA, "568218779", DANTE]
    );
    assert!(games.iter().all(|s| s.game.key.platform == Platform::Xbox));
}

#[tokio::test]
async fn maps_summary_with_devices_and_counts() {
    let (c, seen) = connector(routes);
    let games = c.fetch_games().await.unwrap();
    let find = |id| games.iter().find(|s| s.game.key.external_id == id).unwrap();
    let forza = find(FORZA);
    assert_eq!(forza.game.title, "Forza Horizon 5");
    assert_eq!(
        forza.game.sub_platform.as_deref(),
        Some("PC, Xbox One, Xbox Series X|S")
    );
    assert_eq!(forza.earned, Some(0));
    assert_eq!(forza.total, Some(164));
    assert_eq!(
        forza.last_activity_at,
        Some("2026-07-09T03:23:58.7464639Z".parse().unwrap())
    );
    assert_eq!(forza.game.last_played_at, forza.last_activity_at);
    assert_eq!(forza.game.cover_url, forza.game.icon_url);
    assert!(forza.game.cover_url.as_deref().unwrap().starts_with("http"));
    let media = forza.metadata.as_ref().unwrap();
    assert!(media.cover_url.as_deref().unwrap().starts_with("https://"));
    assert!(media.hero_url.as_deref().unwrap().starts_with("https://"));
    assert!(!media.screenshots.is_empty());
    assert!(
        media
            .screenshots
            .iter()
            .all(|url| url.starts_with("https://"))
    );
    assert_eq!(
        media
            .screenshots
            .iter()
            .collect::<std::collections::HashSet<_>>()
            .len(),
        media.screenshots.len()
    );
    let re5 = find("568218779");
    assert_eq!(re5.earned, Some(4));
    assert_eq!(re5.total, None);
    let dante = find(DANTE);
    assert_eq!(dante.earned, Some(20));
    assert_eq!(dante.total, Some(54));
    assert_eq!(
        dante.game.sub_platform.as_deref(),
        Some("Xbox 360, Xbox One, Xbox Series X|S")
    );
    let [req]: [HttpRequest; 1] = seen.requests().try_into().unwrap();
    assert_eq!(req.header_value("x-xbl-contract-version"), Some("2"));
    assert_eq!(req.header_value("x-xbl-client-name"), Some("XboxApp"));
    assert_eq!(req.header_value("x-xbl-client-type"), Some("UWA"));
    assert_eq!(
        req.header_value("x-xbl-client-version"),
        Some("39.39.22001.0")
    );
    assert_eq!(req.header_value("Accept-Language"), Some("es-CO"));
    assert!(req.url().unwrap().as_str().contains("maxItems=1000"));
}

#[tokio::test]
async fn modern_detail_with_gamerscore_hidden_and_unlocks() {
    let (c, _) = connector(routes);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(FORZA)).await.unwrap();
    assert_eq!(d.groups.len(), 1);
    assert_eq!(d.groups[0].group_id, BASE_GROUP_ID);
    assert_eq!(d.groups[0].name, "Logros");
    assert!(d.groups[0].is_base);
    assert_eq!(achievement_ids(&d), ["1", "2", "3", "4"]);
    let a1 = &d.achievements[0];
    assert_eq!(a1.name, "Manos de hierro");
    assert_eq!(a1.description, "Funde un lingote de hierro.");
    assert_eq!(a1.points, Some(15));
    assert_eq!(a1.tier, None);
    assert_eq!(a1.global_rarity_percent, None);
    assert!(
        a1.icon_url
            .as_deref()
            .unwrap()
            .starts_with("https://images-eds-ssl.xboxlive.com/")
    );
    assert!(!a1.hidden);
    assert!(d.achievements[1].hidden);
    assert_eq!(
        d.achievements
            .iter()
            .map(|a| a.display_order)
            .collect::<Vec<_>>(),
        [0, 1, 2, 3]
    );
    assert_eq!(
        d.unlocks
            .iter()
            .find(|u| u.achievement.external_id == "1")
            .unwrap()
            .unlocked_at,
        "2025-03-01T18:22:10.123Z"
            .parse::<logros_model::Timestamp>()
            .unwrap()
    );
    assert!(!d.unlocks.iter().any(|u| u.achievement.external_id == "2"));
}

#[tokio::test]
async fn zero_date_uses_unknown_unlock_time() {
    let (c, _) = connector(routes);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(FORZA)).await.unwrap();
    assert_eq!(
        d.unlocks
            .iter()
            .find(|u| u.achievement.external_id == "3")
            .unwrap()
            .unlocked_at,
        UNKNOWN_UNLOCK_TIME
    );
}

#[tokio::test]
async fn follows_continuation_token() {
    let (c, seen) = connector(routes);
    c.fetch_games().await.unwrap();
    c.fetch_game_detail(&game(FORZA)).await.unwrap();
    let requests = seen.requests();
    let requests = &requests[1..];
    assert_eq!(requests.len(), 2);
    assert!(
        requests[1]
            .url()
            .unwrap()
            .as_str()
            .contains("continuationToken=3")
    );
}

#[tokio::test]
async fn repeated_continuation_stops() {
    let (c, seen) = connector(|req| {
        if title_history(req) {
            routes(req)
        } else {
            MockReply::new(200, fixture("xbox/achievements_modern.json"))
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(FORZA)).await.unwrap();
    assert_eq!(seen.requests()[1..].len(), 2);
    assert_eq!(achievement_ids(&d), ["1", "2", "3"]);
}

fn page360(ids: &[i32], token: Option<&str>) -> MockReply {
    let items: Vec<_> = ids
        .iter()
        .map(|id| {
            json!({
                "id": id, "name": format!("Logro {id}"), "gamerscore": 5,
                "isSecret": false, "timeUnlocked": "2023-07-29T02:10:55.5700000Z"
            })
        })
        .collect();
    MockReply::new(200, json!({"achievements": items, "pagingInfo": {"continuationToken": token, "totalRecords": 4}}).to_string())
}

#[tokio::test]
async fn xbox360_lists_follow_paging_with_max_items() {
    let (c, seen) = connector(|req| {
        if title_history(req) {
            return routes(req);
        }
        let url = req.url().unwrap();
        match (
            url.path().ends_with("/titleachievements"),
            url.as_str().contains("continuationToken"),
        ) {
            (true, false) => page360(&[1, 2], Some("a+b/=")),
            (true, true) => page360(&[8, 9], None),
            (false, false) => page360(&[1], Some("E2")),
            (false, true) => page360(&[8], None),
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(DANTE)).await.unwrap();
    assert_eq!(achievement_ids(&d), ["1", "2", "8", "9"]);
    assert_eq!(unlocked_ids(&d), HashSet::from(["1", "8"]));
    let urls: Vec<_> = seen.requests()[1..]
        .iter()
        .map(|req| req.url().unwrap().to_string())
        .collect();
    assert_eq!(urls.len(), 4);
    assert!(
        urls.iter().all(|url| url.contains("maxItems=1000")),
        "{urls:?}"
    );
    assert!(
        urls[1].contains("continuationToken=a%2Bb%2F%3D"),
        "{}",
        urls[1]
    );
    assert!(urls[3].contains("continuationToken=E2"), "{}", urls[3]);
}

#[tokio::test]
async fn xbox360_repeated_token_stops_without_duplicates() {
    let (c, seen) = connector(|req| {
        if title_history(req) {
            routes(req)
        } else {
            page360(&[1, 2], Some("siempre"))
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(DANTE)).await.unwrap();
    assert_eq!(seen.requests()[1..].len(), 4);
    assert_eq!(achievement_ids(&d), ["1", "2"]);
    assert_eq!(d.unlocks.len(), 2);
}

#[tokio::test]
async fn xbox360_detail_joins_all_and_earned() {
    let (c, seen) = connector(routes);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(DANTE)).await.unwrap();
    assert_eq!(achievement_ids(&d), ["1", "2", "8", "9"]);
    let requests = seen.requests();
    let requests = &requests[1..];
    assert!(
        requests
            .iter()
            .all(|req| req.header_value("x-xbl-contract-version") == Some("1"))
    );
    assert_eq!(requests.len(), 2);
    assert_eq!(d.achievements[0].icon_url, None);
    assert_eq!(d.achievements[0].points, Some(5));
    assert_eq!(d.achievements[0].name, "Slaughter at Acre");
    assert_eq!(unlocked_ids(&d), HashSet::from(["1", "2"]));
    assert_eq!(
        d.unlocks
            .iter()
            .find(|u| u.achievement.external_id == "2")
            .unwrap()
            .unlocked_at,
        "2023-07-29T02:10:55.57Z"
            .parse::<logros_model::Timestamp>()
            .unwrap()
    );
    assert_eq!(d.unlocks.len(), 2);
    assert_eq!(
        d.achievements
            .iter()
            .map(|a| a.display_order)
            .collect::<Vec<_>>(),
        [0, 1, 2, 3]
    );
}

#[tokio::test]
async fn unknown_title_is_unexpected() {
    let (c, _) = connector(routes);
    c.fetch_games().await.unwrap();
    assert_eq!(
        c.fetch_game_detail(&game("42")).await.unwrap_err(),
        ConnectorError::Unexpected("Xbox: juego sin datos".into())
    );
}

#[tokio::test]
async fn rate_limit_propagates() {
    let (c, _) = connector(|req| {
        if title_history(req) {
            routes(req)
        } else {
            MockReply::new(429, "")
        }
    });
    c.fetch_games().await.unwrap();
    assert!(matches!(
        c.fetch_game_detail(&game(FORZA)).await,
        Err(ConnectorError::RateLimited { .. })
    ));
}

#[tokio::test]
async fn server_error_is_not_empty_detail() {
    let (c, _) = connector(|req| {
        if title_history(req) {
            routes(req)
        } else {
            MockReply::new(500, "boom")
        }
    });
    c.fetch_games().await.unwrap();
    for id in [FORZA, DANTE] {
        assert!(matches!(
            c.fetch_game_detail(&game(id)).await,
            Err(ConnectorError::Unexpected(_))
        ));
    }
}

#[tokio::test]
async fn malformed_detail_is_unexpected() {
    let (c, _) = connector(|req| {
        if title_history(req) {
            routes(req)
        } else {
            MockReply::new(200, "no es json")
        }
    });
    c.fetch_games().await.unwrap();
    assert!(matches!(
        c.fetch_game_detail(&game(FORZA)).await,
        Err(ConnectorError::Unexpected(_))
    ));
}
