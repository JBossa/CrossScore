#![allow(clippy::unwrap_used)]

use std::sync::Arc;
use std::time::Duration;

use logros_connector_steam::{
    STEAM_INVALID_KEY_MESSAGE, STEAM_NOT_FOUND_MESSAGE, STEAM_PRIVATE_MESSAGE, SteamConnector,
    resolve_steam_id,
};
use logros_http::ApiClient;
use logros_http::testing::{MockReply, MockTransport, fixture};
use logros_model::{ConnectorError, Platform, PlatformConnector};

const API_KEY: &str = "SECRETKEY123";
const STEAM_ID: &str = "76561197960287930";
const RESOLVE: &str = "ResolveVanityURL";
const SUMMARIES: &str = "GetPlayerSummaries";
const BADGES: &str = "GetBadges";
const ITEMS: &str = "GetProfileItemsEquipped";
const RECENT: &str = "GetRecentlyPlayedGames";

fn client(
    override_reply: impl Fn(&str) -> Option<MockReply> + Send + Sync + 'static,
) -> (ApiClient, MockTransport) {
    let transport = MockTransport::new(move |request| {
        let url = request.url().unwrap();
        let endpoint = url.path_segments().unwrap().nth(1).unwrap();
        let reply = override_reply(endpoint).unwrap_or_else(|| {
            let file = match endpoint {
                RESOLVE => "steam/resolve_vanity_ok.json",
                SUMMARIES => "steam/player_summaries.json",
                BADGES => "steam/badges.json",
                ITEMS => "steam/profile_items.json",
                RECENT => "steam/recently_played.json",
                _ => panic!("ruta inesperada: {endpoint}"),
            };
            MockReply::new(200, fixture(file))
        });
        Ok(reply.header("Content-Type", "application/json"))
    });
    (ApiClient::new(Arc::new(transport.clone())), transport)
}

fn connector(http: ApiClient) -> SteamConnector {
    SteamConnector::new(http, STEAM_ID, API_KEY)
}

#[tokio::test]
async fn resolves_all_input_forms() {
    let (http, transport) = client(|_| None);
    let vanity_forms = [
        "https://steamcommunity.com/id/gabelogannewell/",
        "steamcommunity.com/id/gabelogannewell?x=1",
        "gabelogannewell",
    ];
    for input in vanity_forms {
        assert_eq!(
            resolve_steam_id(&http, API_KEY, input).await.unwrap(),
            STEAM_ID
        );
    }
    let requests = transport.requests();
    let urls: Vec<_> = requests
        .iter()
        .map(|request| request.url().unwrap().to_string())
        .collect();
    assert_eq!(
        urls.iter().filter(|url| url.contains(RESOLVE)).count(),
        vanity_forms.len()
    );
    assert!(
        urls.iter()
            .all(|url| url.contains("vanityurl=gabelogannewell"))
    );

    let id_forms = [
        format!("https://www.steamcommunity.com/profiles/{STEAM_ID}/"),
        format!("http://steamcommunity.com/profiles/{STEAM_ID}?a=b"),
        STEAM_ID.to_owned(),
    ];
    for input in id_forms {
        assert_eq!(
            resolve_steam_id(&http, API_KEY, &input).await.unwrap(),
            STEAM_ID
        );
    }
    assert_eq!(transport.requests().len(), requests.len());
}

#[tokio::test]
async fn unknown_vanity_is_not_found() {
    let (http, _) = client(|endpoint| {
        (endpoint == RESOLVE)
            .then(|| MockReply::new(200, fixture("steam/resolve_vanity_nomatch.json")))
    });
    assert_eq!(
        resolve_steam_id(&http, API_KEY, "nadie").await.unwrap_err(),
        ConnectorError::Unauthorized(STEAM_NOT_FOUND_MESSAGE.into())
    );
}

#[tokio::test]
async fn api_key_travels_in_header_not_url() {
    let (http, transport) = client(|_| None);
    resolve_steam_id(&http, API_KEY, "gabelogannewell")
        .await
        .unwrap();
    connector(http).fetch_profile().await.unwrap();
    let requests = transport.requests();
    assert!(requests.len() >= 4);
    assert!(
        requests
            .iter()
            .all(|request| !request.url().unwrap().as_str().contains(API_KEY))
    );
    assert!(
        requests
            .iter()
            .all(|request| request.header_value("x-webapi-key") == Some(API_KEY))
    );
}

#[tokio::test]
async fn maps_profile_with_level_and_background() {
    let c = connector(client(|_| None).0);
    assert_eq!(c.platform(), Platform::Steam);
    assert_eq!(c.detail_pacing(), Duration::from_millis(200));
    let account = c.fetch_profile().await.unwrap();
    assert_eq!(account.platform, Platform::Steam);
    assert_eq!(account.external_id, STEAM_ID);
    assert_eq!(account.username, "Rabscuttle");
    assert_eq!(
        account.avatar_url.as_deref(),
        Some("https://avatars.steamstatic.com/c5d56249ee5d28a07db4ac9f7f60af961fab5426_full.jpg")
    );
    assert_eq!(account.native_stats["level"], "42");
    assert_eq!(account.native_stats["xp"], "12345");
    assert_eq!(account.native_stats["xpNeeded"], "155");
    assert_eq!(account.native_stats["badgeCount"], "3");
    let base = "https://shared.cloudflare.steamstatic.com/community_assets/images/";
    assert_eq!(
        account.native_stats["backgroundImage"],
        format!("{base}items/1263950/abc.jpg")
    );
    assert_eq!(
        account.native_stats["backgroundWebm"],
        format!("{base}items/1263950/abc.webm")
    );
    assert_eq!(
        account.native_stats["backgroundMp4"],
        format!("{base}items/1263950/abc.mp4")
    );
}

#[tokio::test]
async fn accepts_a_numeric_persona_name() {
    let (http, _) = client(|endpoint| {
        (endpoint == SUMMARIES).then(|| {
            MockReply::new(
                200,
                r#"{"response":{"players":[{"communityvisibilitystate":3,"personaname":123}]}}"#,
            )
        })
    });
    let account = connector(http).fetch_profile().await.unwrap();
    assert_eq!(account.username, "123");
}

#[tokio::test]
async fn accepts_an_unquoted_persona_name() {
    let (http, _) = client(|endpoint| {
        (endpoint == SUMMARIES).then(|| {
            MockReply::new(
                200,
                r#"{"response":{"players":[{"communityvisibilitystate":3,"personaname":Rabscuttle}]}}"#,
            )
        })
    });
    let account = connector(http).fetch_profile().await.unwrap();
    assert_eq!(account.username, "Rabscuttle");
}

#[tokio::test]
async fn private_profile_is_unauthorized_with_guide() {
    let (http, _) = client(|endpoint| {
        (endpoint == SUMMARIES)
            .then(|| MockReply::new(200, fixture("steam/player_summaries_private.json")))
    });
    assert_eq!(
        connector(http).fetch_profile().await.unwrap_err(),
        ConnectorError::Unauthorized(STEAM_PRIVATE_MESSAGE.into())
    );
}

#[tokio::test]
async fn invalid_key_is403() {
    let (http, _) = client(|_| Some(MockReply::new(403, "<html>Forbidden</html>")));
    let expected = ConnectorError::Unauthorized(STEAM_INVALID_KEY_MESSAGE.into());
    let err = connector(http.clone()).fetch_profile().await.unwrap_err();
    assert_eq!(err, expected);
    assert!(!err.to_string().contains(API_KEY));
    assert_eq!(
        resolve_steam_id(&http, API_KEY, "vanity")
            .await
            .unwrap_err(),
        expected
    );
}

#[tokio::test]
async fn badges_failure_does_not_fail_profile() {
    let (http, _) = client(|endpoint| (endpoint == BADGES).then(|| MockReply::new(500, "boom")));
    let account = connector(http).fetch_profile().await.unwrap();
    assert!(!account.native_stats.contains_key("level"));
    assert_eq!(account.username, "Rabscuttle");
    assert!(account.native_stats.contains_key("backgroundImage"));
}

#[tokio::test]
async fn profile_sums_recent_playtime() {
    let account = connector(client(|_| None).0).fetch_profile().await.unwrap();
    assert_eq!(account.native_stats["playtime2WeeksMinutes"], "150");
}

#[tokio::test]
async fn profile_without_recent_games_has_no_key() {
    let (http, _) = client(|endpoint| {
        (endpoint == RECENT).then(|| MockReply::new(200, r#"{"response":{"total_count":0}}"#))
    });
    let account = connector(http).fetch_profile().await.unwrap();
    assert!(!account.native_stats.contains_key("playtime2WeeksMinutes"));
}

#[tokio::test]
async fn recent_playtime_failure_still_returns_profile() {
    let (http, _) = client(|endpoint| (endpoint == RECENT).then(|| MockReply::new(500, "boom")));
    let account = connector(http).fetch_profile().await.unwrap();
    assert!(!account.native_stats.contains_key("playtime2WeeksMinutes"));
    assert_eq!(account.username, "Rabscuttle");
}

#[test]
fn debug_hides_secrets() {
    let debug = format!("{:?}", connector(client(|_| None).0));
    assert!(debug.contains("SteamConnector"));
    assert!(!debug.contains(API_KEY));
    assert!(!debug.contains(STEAM_ID));
}
