#![allow(clippy::unwrap_used)]

use std::sync::Arc;
use std::time::Duration;

use logros_connector_ra::{RA_UNAUTHORIZED_MESSAGE, RetroAchievementsConnector};
use logros_http::testing::{MockReply, MockTransport, fixture};
use logros_http::{ApiClient, TransportError};
use logros_model::{
    AchievementKey, BASE_GROUP_ID, ConnectorError, GameDetail, GameKey, Platform,
    PlatformConnector, RaAwardKind, Timestamp,
};
use serde_json::json;

const USERNAME: &str = "Juanbo";
const API_KEY: &str = "secret-key";
const PROFILE: &str = "API_GetUserProfile.php";
const COMPLETION: &str = "API_GetUserCompletionProgress.php";
const RECENT: &str = "API_GetUserRecentlyPlayedGames.php";
const DETAIL: &str = "API_GetGameInfoAndUserProgress.php";
const EMPTY_COMPLETION: &str = r#"{"Count":0,"Total":0,"Results":[]}"#;

fn connector(
    status: u16,
    body: impl Fn(&str, Option<&str>) -> String + Send + Sync + 'static,
) -> (RetroAchievementsConnector, MockTransport) {
    let transport = MockTransport::new(move |request| {
        let url = request.url().unwrap();
        // Sin subsets: la API v2 no conoce el juego (las pruebas de subsets están en `subsets.rs`).
        if url.host_str() == Some("api.retroachievements.org") {
            return Ok(MockReply::new(404, "{}"));
        }
        let path = url.path_segments().unwrap().next_back().unwrap();
        let offset = url.query_pairs().find(|(key, _)| key == "o");
        Ok(
            MockReply::new(status, body(path, offset.as_ref().map(|(_, v)| v.as_ref())))
                .header("Content-Type", "application/json"),
        )
    });
    (connector_with_transport(transport.clone()), transport)
}

fn connector_with_transport(transport: MockTransport) -> RetroAchievementsConnector {
    RetroAchievementsConnector::new(ApiClient::new(Arc::new(transport)), USERNAME, API_KEY)
}

fn static_reply(status: u16, body: &'static str) -> RetroAchievementsConnector {
    connector(status, move |_, _| body.into()).0
}

fn fixture_connector() -> (RetroAchievementsConnector, MockTransport) {
    connector(200, |path, offset| match (path, offset) {
        (PROFILE, _) => fixture("ra/profile.json"),
        (COMPLETION, None | Some("0")) => fixture("ra/completion_progress_1.json"),
        (COMPLETION, _) => fixture("ra/completion_progress_2.json"),
        (RECENT, None | Some("0")) => fixture("ra/recently_played.json"),
        (RECENT, _) => "[]".into(),
        (DETAIL, _) => fixture("ra/game_progress.json"),
        _ => panic!("ruta inesperada {path}"),
    })
}

fn requested_urls(transport: &MockTransport, endpoint: &str) -> Vec<String> {
    transport
        .requests()
        .iter()
        .filter_map(|request| {
            let url = request.url().unwrap();
            url.path().ends_with(endpoint).then(|| url.to_string())
        })
        .collect()
}

fn game_key(id: &str) -> GameKey {
    GameKey {
        platform: Platform::RetroAchievements,
        external_id: id.into(),
    }
}

fn timestamp(raw: &str) -> Option<Timestamp> {
    Some(raw.parse().unwrap())
}

#[tokio::test]
async fn maps_profile() {
    let (c, transport) = fixture_connector();
    assert_eq!(c.platform(), Platform::RetroAchievements);
    assert_eq!(c.detail_pacing(), Duration::ZERO);
    let account = c.fetch_profile().await.unwrap();
    assert_eq!(account.platform, Platform::RetroAchievements);
    assert_eq!(account.username, "Juanbo");
    assert_eq!(account.external_id, "00003EMFWR7XB8SDPEHB3K56ZQ");
    assert_eq!(
        account.avatar_url.as_deref(),
        Some("https://media.retroachievements.org/UserPic/Juanbo.png")
    );
    assert_eq!(account.native_stats["TotalPoints"], "12345");
    assert_eq!(account.native_stats["TotalSoftcorePoints"], "678");
    let requests = transport.requests();
    assert_eq!(requests.len(), 1);
    assert_eq!(requests[0].method(), "GET");
    assert_eq!(
        requests[0].url().unwrap().as_str(),
        "https://retroachievements.org/API/API_GetUserProfile.php?u=Juanbo&y=secret-key"
    );
}

#[tokio::test]
async fn ra_profile_uses_ulid_as_external_id() {
    let account = fixture_connector().0.fetch_profile().await.unwrap();
    assert_eq!(account.external_id, "00003EMFWR7XB8SDPEHB3K56ZQ");
}

#[tokio::test]
async fn profile_without_ulid_falls_back_to_username() {
    let account = static_reply(200, r#"{"User":"Juanbo","TotalPoints":1}"#)
        .fetch_profile()
        .await
        .unwrap();
    assert_eq!(account.external_id, "Juanbo");
}

#[tokio::test]
async fn empty_profile_is_unauthorized() {
    let err = static_reply(200, "{}").fetch_profile().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Unauthorized(_)));
}

#[tokio::test]
async fn unknown_user_is404_with_empty_array_and_maps_to_unauthorized() {
    let err = static_reply(404, "[]").fetch_profile().await.unwrap_err();
    assert_eq!(
        err,
        ConnectorError::Unauthorized(RA_UNAUTHORIZED_MESSAGE.into())
    );
    assert_eq!(
        err.to_string(),
        "Usuario o clave de RetroAchievements inválidos"
    );
}

#[tokio::test]
async fn empty_array_or_blank_profile_body_is_unauthorized() {
    for (status, body) in [(200, "[]"), (200, ""), (404, "")] {
        let err = static_reply(status, body)
            .fetch_profile()
            .await
            .unwrap_err();
        assert!(matches!(err, ConnectorError::Unauthorized(_)));
    }
}

#[tokio::test]
async fn not_found_on_other_endpoints_stays_unexpected() {
    let err = static_reply(404, "[]").fetch_games().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Unexpected(_)));
}

#[tokio::test]
async fn paginates_completion_progress() {
    let (c, transport) = fixture_connector();
    let games = c.fetch_games().await.unwrap();
    let ids: Vec<_> = games
        .iter()
        .take(3)
        .map(|g| g.game.key.external_id.as_str())
        .collect();
    assert_eq!(ids, ["1", "2", "3"]);
    let completion = requested_urls(&transport, COMPLETION);
    assert_eq!(completion.len(), 2);
    assert!(completion.iter().all(|url| url.contains("c=500")));
    assert!(completion[1].contains("o=2"));
    let sonic = &games[0];
    assert_eq!(sonic.earned, Some(12));
    assert_eq!(sonic.total, Some(12));
    assert_eq!(sonic.game.sub_platform.as_deref(), Some("Mega Drive"));
    assert_eq!(
        sonic.game.icon_url.as_deref(),
        Some("https://media.retroachievements.org/Images/085573.png")
    );
    assert_eq!(sonic.last_activity_at, timestamp("2024-01-15T18:23:12Z"));
    assert_eq!(sonic.last_activity_at, sonic.game.last_played_at);
    assert_eq!(games[2].ra_award, None);
    assert_eq!(games[2].last_activity_at, None);
    assert_eq!(games[2].total, Some(0));
}

#[tokio::test]
async fn includes_played_games_with_zero_unlocks() {
    let games = fixture_connector().0.fetch_games().await.unwrap();
    assert_eq!(games.len(), 4);
    let mut matches = games.iter().filter(|g| g.game.key.external_id == "7788");
    let nfs = matches.next().unwrap();
    assert!(matches.next().is_none());
    assert_eq!(
        nfs.game.title,
        "Need for Speed: Most Wanted - Black Edition"
    );
    assert_eq!(nfs.game.sub_platform.as_deref(), Some("PlayStation 2"));
    assert_eq!(
        nfs.game.icon_url.as_deref(),
        Some("https://media.retroachievements.org/Images/115876.png")
    );
    assert_eq!(nfs.earned, Some(0));
    assert_eq!(nfs.total, Some(131));
    assert_eq!(nfs.last_activity_at, timestamp("2025-05-27T18:35:11Z"));
    assert_eq!(nfs.last_activity_at, nfs.game.last_played_at);
    assert_eq!(nfs.ra_award, None);
}

#[tokio::test]
async fn last_played_raises_activity_of_games_with_progress() {
    let games = fixture_connector().0.fetch_games().await.unwrap();
    let mut matches = games.iter().filter(|g| g.game.key.external_id == "2");
    let mario = matches.next().unwrap();
    assert!(matches.next().is_none());
    assert_eq!(mario.last_activity_at, timestamp("2023-06-02T20:00:00Z"));
    assert_eq!(mario.last_activity_at, mario.game.last_played_at);
    assert_eq!(mario.earned, Some(10));
    assert_eq!(mario.total, Some(50));
    assert_eq!(
        mario.ra_award.as_ref().map(|a| a.kind),
        Some(RaAwardKind::BeatenHardcore)
    );
}

#[tokio::test]
async fn paginates_recently_played() {
    let full_page: Vec<_> = (1..=50)
        .map(|i| {
            json!({
                "GameID": 1000 + i,
                "Title": format!("G{i}"),
                "ConsoleName": "NES",
                "LastPlayed": "2024-01-01 00:00:00",
                "NumPossibleAchievements": 5,
                "NumAchieved": 0,
            })
        })
        .collect();
    let full_page = serde_json::to_string(&full_page).unwrap();
    let (c, transport) = connector(200, move |path, offset| match (path, offset) {
        (COMPLETION, _) => EMPTY_COMPLETION.into(),
        (RECENT, None | Some("0")) => full_page.clone(),
        (RECENT, Some("50")) => {
            r#"[{"GameID":2000,"Title":"Último","LastPlayed":"2020-01-01 00:00:00"}]"#.into()
        }
        (RECENT, _) => "[]".into(),
        _ => panic!("ruta inesperada {path}"),
    });
    let games = c.fetch_games().await.unwrap();
    assert_eq!(games.len(), 51);
    let recent = requested_urls(&transport, RECENT);
    assert_eq!(recent.len(), 2);
    assert!(recent.iter().all(|url| url.contains("c=50")));
    assert!(recent[1].contains("o=50"));
}

#[tokio::test]
async fn recently_played_stops_when_pages_repeat() {
    let full_page: Vec<_> = (1..=50)
        .map(|i| json!({ "GameID": i, "Title": format!("G{i}") }))
        .collect();
    let full_page = serde_json::to_string(&full_page).unwrap();
    let (c, transport) = connector(200, move |path, offset| match (path, offset) {
        (COMPLETION, _) => EMPTY_COMPLETION.into(),
        (RECENT, None | Some("0" | "50")) => full_page.clone(),
        _ => panic!("ruta u offset inesperado: {path} {offset:?}"),
    });
    assert_eq!(c.fetch_games().await.unwrap().len(), 50);
    assert_eq!(requested_urls(&transport, RECENT).len(), 2);
}

#[tokio::test]
async fn maps_award_kinds() {
    let games = fixture_connector().0.fetch_games().await.unwrap();
    let sonic_award = games[0].ra_award.as_ref().unwrap();
    assert_eq!(sonic_award.kind, RaAwardKind::Mastered);
    assert_eq!(Some(sonic_award.at), timestamp("2024-01-15T18:23:12Z"));
    assert_eq!(
        games[1].ra_award.as_ref().map(|a| a.kind),
        Some(RaAwardKind::BeatenHardcore)
    );

    let results: Vec<_> = ["beaten-softcore", "completed", "otro"]
        .into_iter()
        .enumerate()
        .map(|(id, kind)| {
            json!({
                "GameID": id,
                "Title": kind,
                "HighestAwardKind": kind,
                "HighestAwardDate": "2024-01-15T18:23:12Z",
            })
        })
        .collect();
    let completion = json!({ "Count": 3, "Total": 3, "Results": results }).to_string();
    let (c, _) = connector(200, move |path, _| match path {
        COMPLETION => completion.clone(),
        RECENT => "[]".into(),
        _ => panic!("ruta inesperada {path}"),
    });
    let games = c.fetch_games().await.unwrap();
    assert_eq!(
        games[0].ra_award.as_ref().map(|a| a.kind),
        Some(RaAwardKind::BeatenSoftcore)
    );
    assert_eq!(
        games[1].ra_award.as_ref().map(|a| a.kind),
        Some(RaAwardKind::Completed)
    );
    assert_eq!(games[2].ra_award, None);
}

async fn detail() -> GameDetail {
    fixture_connector()
        .0
        .fetch_game_detail(&game_key("1"))
        .await
        .unwrap()
}

#[tokio::test]
async fn unlock_uses_earliest_of_softcore_and_hardcore() {
    let d = detail().await;
    let unlock = d
        .unlocks
        .iter()
        .find(|u| u.achievement.external_id == "101")
        .unwrap();
    assert_eq!(Some(unlock.unlocked_at), timestamp("2023-01-10T10:00:00Z"));
    assert_eq!(unlock.hardcore_at, timestamp("2023-01-15T18:23:12Z"));
    let soft = d
        .unlocks
        .iter()
        .find(|u| u.achievement.external_id == "102")
        .unwrap();
    assert_eq!(soft.hardcore_at, None);
    assert_eq!(d.unlocks.len(), 2);
}

#[tokio::test]
async fn rarity_from_distinct_players() {
    let d = detail().await;
    let achievement = d
        .achievements
        .iter()
        .find(|a| a.key.external_id == "101")
        .unwrap();
    assert_eq!(achievement.global_rarity_percent, Some(12.5));
}

#[tokio::test]
async fn maps_catalog_fields_and_preserves_release_precision() {
    let connector = static_reply(
        200,
        r#"{
        "ID": 1, "Title": "Sonic", "Developer": "Sonic Team", "Publisher": "Sega",
        "Genre": "Platform", "Released": "1991-06-23", "ReleasedAtGranularity": "year",
        "ImageTitle": "/Images/000012.png", "ImageIngame": "/Images/000013.png",
        "UserTotalPlaytime": 7320, "Achievements": {}
    }"#,
    );
    let detail = connector.fetch_game_detail(&game_key("1")).await.unwrap();
    assert_eq!(detail.game.playtime_minutes, Some(122));
    let data = detail.metadata.unwrap();
    assert_eq!(data.release_date.as_deref(), Some("1991"));
    assert_eq!(data.developers, ["Sonic Team"]);
    assert_eq!(data.publishers, ["Sega"]);
    assert_eq!(data.genres, ["Platform"]);
    assert_eq!(
        data.screenshots,
        [
            "https://media.retroachievements.org/Images/000013.png",
            "https://media.retroachievements.org/Images/000012.png"
        ]
    );
}

#[tokio::test]
async fn maps_game_detail() {
    let (c, transport) = fixture_connector();
    let d = c.fetch_game_detail(&game_key("1")).await.unwrap();
    let groups: Vec<_> = d.groups.iter().map(|g| g.group_id.as_str()).collect();
    assert_eq!(groups, [BASE_GROUP_ID]);
    assert!(d.groups[0].is_base);
    assert_eq!(d.game.title, "Sonic the Hedgehog");
    assert_eq!(
        d.game.cover_url.as_deref(),
        Some("https://media.retroachievements.org/Images/000001.png")
    );
    let a = d
        .achievements
        .iter()
        .find(|a| a.key.external_id == "101")
        .unwrap();
    assert_eq!(
        a.key,
        AchievementKey {
            game: game_key("1"),
            external_id: "101".into()
        }
    );
    assert_eq!(
        a.icon_url.as_deref(),
        Some("https://media.retroachievements.org/Badge/250336.png")
    );
    assert_eq!(a.points, Some(5));
    assert_eq!(a.tier, None);
    assert!(!a.hidden);
    assert_eq!(a.group_id, BASE_GROUP_ID);
    let order: Vec<_> = d.achievements.iter().map(|a| a.display_order).collect();
    assert_eq!(order, [1, 2, 3]);
    assert_eq!(
        requested_urls(&transport, DETAIL),
        [
            "https://retroachievements.org/API/API_GetGameInfoAndUserProgress.php?u=Juanbo&y=secret-key&g=1&a=1"
        ]
    );

    let unordered = static_reply(
        200,
        r#"{"Title":"X","Achievements":{
            "3":{"ID":3,"Title":"a","DisplayOrder":2},
            "2":{"ID":2,"Title":"b","DisplayOrder":1},
            "1":{"ID":1,"Title":"c","DisplayOrder":2}
        }}"#,
    )
    .fetch_game_detail(&game_key("1"))
    .await
    .unwrap();
    let ordered_ids: Vec<_> = unordered
        .achievements
        .iter()
        .map(|a| a.key.external_id.as_str())
        .collect();
    assert_eq!(ordered_ids, ["2", "3", "1"]);
}

#[tokio::test]
async fn zero_distinct_players_gives_null_rarity() {
    let c = static_reply(
        200,
        r#"{"ID":1,"Title":"X","ConsoleName":"Y","NumDistinctPlayers":0,"Achievements":{"1":{"ID":1,"Title":"a","Description":"d","Points":1,"BadgeName":"1","NumAwarded":0,"DisplayOrder":1}}}"#,
    );
    let d = c.fetch_game_detail(&game_key("1")).await.unwrap();
    assert_eq!(d.achievements.len(), 1);
    assert_eq!(d.achievements[0].global_rarity_percent, None);
}

#[tokio::test]
async fn unauthorized_on401() {
    let err = static_reply(401, "{}").fetch_games().await.unwrap_err();
    assert_eq!(
        err,
        ConnectorError::Unauthorized(RA_UNAUTHORIZED_MESSAGE.into())
    );
    assert_eq!(
        err.to_string(),
        "Usuario o clave de RetroAchievements inválidos"
    );
    let err = static_reply(403, "{}").fetch_profile().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Unauthorized(_)));
}

#[tokio::test]
async fn rate_limited_on429_reads_retry_after() {
    let c = connector_with_transport(MockTransport::new(|_| {
        Ok(MockReply::new(429, "{}").header("Retry-After", "30"))
    }));
    let err = c.fetch_games().await.unwrap_err();
    assert_eq!(
        err,
        ConnectorError::RateLimited {
            retry_after_seconds: Some(30)
        }
    );
}

#[tokio::test]
async fn unexpected_error_does_not_leak_key() {
    let err = static_reply(500, "{}").fetch_profile().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Unexpected(_)));
    assert!(!err.to_string().contains(API_KEY));
    for body in [
        "no es json",
        "[]",
        r#"{"Results":[[1,"Juego",null,null,0,0,null,null,null]]}"#,
    ] {
        let bad = static_reply(200, body).fetch_games().await.unwrap_err();
        assert_eq!(
            bad,
            ConnectorError::Unexpected("Respuesta inesperada de RetroAchievements".into()),
        );
        assert!(!bad.to_string().contains(API_KEY));
    }
}

#[tokio::test]
async fn io_failure_maps_to_network() {
    let c = connector_with_transport(MockTransport::new(|_| Err(TransportError::Io)));
    let err = c.fetch_profile().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Network(_)));
}

#[tokio::test]
async fn network_error_cause_chain_contains_no_secrets() {
    let c = connector_with_transport(MockTransport::new(|_| Err(TransportError::Timeout)));
    let err = c.fetch_profile().await.unwrap_err();
    assert!(matches!(err, ConnectorError::Network(_)));
    for rendered in [err.to_string(), format!("{err:?}")] {
        assert!(!rendered.contains(API_KEY), "{rendered}");
        assert!(!rendered.contains(USERNAME), "{rendered}");
    }
}

#[tokio::test]
async fn game_with_empty_achievements_array_returns_empty_detail() {
    let (c, _) = connector(200, |_, _| fixture("ra/game_progress_no_achievements.json"));
    let d = c.fetch_game_detail(&game_key("7")).await.unwrap();
    assert!(d.achievements.is_empty());
    assert!(d.unlocks.is_empty());
    let groups: Vec<_> = d.groups.iter().map(|g| g.group_id.as_str()).collect();
    assert_eq!(groups, [BASE_GROUP_ID]);
}

#[test]
fn debug_hides_secrets() {
    let debug = format!("{:?}", fixture_connector().0);
    assert!(!debug.contains(API_KEY));
}
