#![allow(clippy::unwrap_used)]

use std::error::Error;
use std::sync::Arc;

use logros_connector_steamgriddb::{SgdbImage, SteamGridDbApi};
use logros_http::testing::{MockReply, MockTransport};
use logros_http::{ApiClient, HttpRequest, TransportError};
use logros_model::ConnectorError;

fn api(body: &'static str) -> SteamGridDbApi {
    mock_api("k", 200, body).0
}

fn mock_api(key: &str, status: u16, body: &'static str) -> (SteamGridDbApi, MockTransport) {
    let transport = MockTransport::new(move |_| {
        Ok(MockReply::new(status, body).header("content-type", "application/json"))
    });
    (
        SteamGridDbApi::new(ApiClient::new(Arc::new(transport.clone())), key),
        transport,
    )
}

fn path(request: &HttpRequest) -> String {
    request.url().unwrap().path().into()
}

fn query(request: &HttpRequest, key: &str) -> Option<String> {
    request
        .url()
        .unwrap()
        .query_pairs()
        .find(|(name, _)| name == key)
        .map(|(_, value)| value.into_owned())
}

fn image(url: &str, thumb_url: Option<&str>) -> SgdbImage {
    SgdbImage {
        url: url.into(),
        thumb_url: thumb_url.map(str::to_owned),
    }
}

#[tokio::test]
async fn sends_bearer_key_and_parses_steam_game() {
    let (api, transport) = mock_api(
        "k",
        200,
        r#"{"success":true,"data":{"id":5254,"name":"Portal 2"}}"#,
    );
    assert_eq!(api.game_id_for_steam_app("620").await.unwrap(), Some(5254));
    let requests = transport.requests();
    assert_eq!(requests.len(), 1);
    assert_eq!(requests[0].header_value("Authorization"), Some("Bearer k"));
    assert_eq!(path(&requests[0]), "/api/v2/games/steam/620");

    let quoted_success = mock_api("k", 200, r#"{"success":"true","data":{"id":5254}}"#).0;
    assert_eq!(
        quoted_success.game_id_for_steam_app("620").await.unwrap(),
        Some(5254)
    );
}

#[tokio::test]
async fn search_encodes_term_and_takes_first() {
    let (api, transport) = mock_api(
        "k",
        200,
        r#"{"success":true,"data":[{"id":11,"name":"A"},{"id":12,"name":"B"}]}"#,
    );
    assert_eq!(
        api.search_game_id("Metro 2033 Redux").await.unwrap(),
        Some(11)
    );
    let requests = transport.requests();
    assert_eq!(requests.len(), 1);
    assert_eq!(
        path(&requests[0]),
        "/api/v2/search/autocomplete/Metro%202033%20Redux"
    );
}

#[tokio::test]
async fn portrait_asks_portrait_filters_and_keeps_thumb() {
    let (api, transport) = mock_api(
        "k",
        200,
        r#"{"success":true,"data":[{"id":1,"url":"https://cdn/x.png","thumb":"https://cdn/x_t.png"},{"id":2,"url":"https://cdn/y.png"}]}"#,
    );
    assert_eq!(
        api.portrait(5254).await.unwrap(),
        Some(image("https://cdn/x.png", Some("https://cdn/x_t.png")))
    );
    let requests = transport.requests();
    assert_eq!(requests.len(), 1);
    let request = &requests[0];
    assert_eq!(path(request), "/api/v2/grids/game/5254");
    assert_eq!(
        query(request, "dimensions").as_deref(),
        Some("600x900,342x482,660x930")
    );
    assert_eq!(query(request, "types").as_deref(), Some("static"));
    assert_eq!(query(request, "nsfw").as_deref(), Some("false"));
    assert_eq!(query(request, "humor").as_deref(), Some("false"));
    assert_eq!(query(request, "epilepsy").as_deref(), Some("false"));
}

#[tokio::test]
async fn hero_and_logo_use_their_endpoints() {
    let (api, transport) = mock_api(
        "k",
        200,
        r#"{"success":true,"data":[{"id":1,"url":"https://cdn/h.png"}]}"#,
    );
    assert_eq!(
        api.hero_url(7).await.unwrap().as_deref(),
        Some("https://cdn/h.png")
    );
    assert_eq!(
        api.logo_url(7).await.unwrap().as_deref(),
        Some("https://cdn/h.png")
    );
    let requests = transport.requests();
    assert_eq!(
        requests.iter().map(path).collect::<Vec<_>>(),
        ["/api/v2/heroes/game/7", "/api/v2/logos/game/7"]
    );
    assert_eq!(
        query(&requests[0], "dimensions").as_deref(),
        Some("1920x620")
    );
    assert_eq!(query(&requests[0], "styles"), None);
    assert_eq!(query(&requests[1], "dimensions"), None);
    assert_eq!(
        query(&requests[1], "styles").as_deref(),
        Some("official,white")
    );
    assert_eq!(query(&requests[1], "types").as_deref(), Some("static"));
}

#[tokio::test]
async fn empty_list_and_not_found_are_null() {
    assert_eq!(
        api(r#"{"success":true,"data":[]}"#)
            .portrait(1)
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        api(r#"{"success":true,"data":[{"id":1,"thumb":"https://cdn/t.png"}]}"#)
            .portrait(1)
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        api(r#"{"success":true,"data":[{"id":1,"url":"https://cdn/x.png"}]}"#)
            .portrait(1)
            .await
            .unwrap(),
        Some(image("https://cdn/x.png", None))
    );
    assert_eq!(
        api(r#"{"success":false,"errors":["x"]}"#)
            .game_id_for_steam_app("1")
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        mock_api("k", 404, r#"{"success":false}"#)
            .0
            .game_id_for_steam_app("1")
            .await
            .unwrap(),
        None
    );
    assert_eq!(mock_api("k", 404, "").0.hero_url(1).await.unwrap(), None);
}

#[tokio::test]
async fn unauthorized_and_rate_limited_throw() {
    assert!(matches!(
        mock_api("k", 401, "{}").0.logo_url(1).await,
        Err(ConnectorError::Unauthorized(_))
    ));
    assert!(matches!(
        mock_api("k", 403, "{}").0.logo_url(1).await,
        Err(ConnectorError::Unauthorized(_))
    ));
    assert!(matches!(
        mock_api("k", 429, "{}").0.logo_url(1).await,
        Err(ConnectorError::RateLimited { .. })
    ));
}

#[tokio::test]
async fn key_never_appears_in_errors_or_to_string() {
    let key = "secreta123";
    let (api, transport) = mock_api(key, 401, "{}");
    assert!(!api.to_string().contains(key));
    let error = api.hero_url(1).await.unwrap_err();
    assert!(matches!(error, ConnectorError::Unauthorized(_)));
    assert!(!error.to_string().contains(key));
    assert!(
        !transport.requests()[0]
            .url()
            .unwrap()
            .as_str()
            .contains(key)
    );

    let error = mock_api(key, 200, "no es json")
        .0
        .hero_url(1)
        .await
        .unwrap_err();
    assert!(matches!(error, ConnectorError::Unexpected(_)));
    assert!(!error.to_string().contains(key));

    // El transporte Rust entrega la categoría de IOException ya saneada.
    let failing = MockTransport::new(|_| Err(TransportError::Io));
    let error = SteamGridDbApi::new(ApiClient::new(Arc::new(failing)), key)
        .hero_url(1)
        .await
        .unwrap_err();
    assert!(matches!(error, ConnectorError::Network(_)));
    assert!(!error.to_string().contains(key));
    assert!(
        !error
            .source()
            .map(ToString::to_string)
            .unwrap_or_default()
            .contains(key)
    );
}

#[tokio::test]
async fn search_encodes_reserved_and_non_ascii_characters() {
    let (api, transport) = mock_api("k", 200, r#"{"success":true,"data":[{"id":1}]}"#);
    api.search_game_id("Fate/Stay Night").await.unwrap();
    api.search_game_id("Pokémon #1?").await.unwrap();
    api.search_game_id("A%2Fb:@!$&'()*+,;=-._~").await.unwrap();
    let requests = transport.requests();
    assert_eq!(
        path(&requests[0]),
        "/api/v2/search/autocomplete/Fate%2FStay%20Night"
    );
    assert_eq!(
        path(&requests[1]),
        "/api/v2/search/autocomplete/Pok%C3%A9mon%20%231%3F"
    );
    assert_eq!(
        path(&requests[2]),
        "/api/v2/search/autocomplete/A%252Fb:@!$&'()*+,;=-._~"
    );
}

#[tokio::test]
async fn null_or_empty_data_is_null_not_error() {
    assert_eq!(
        api(r#"{"success":true,"data":null}"#)
            .game_id_for_steam_app("1")
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        api(r#"{"success":true,"data":[]}"#)
            .game_id_for_steam_app("1")
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        api(r#"{"success":true,"data":null}"#)
            .search_game_id("x")
            .await
            .unwrap(),
        None
    );
    assert_eq!(
        api(r#"{"success":true,"data":null}"#)
            .hero_url(1)
            .await
            .unwrap(),
        None
    );
}

#[tokio::test]
async fn wrong_typed_data_is_unexpected_not_null() {
    let bodies = [
        r#"{"success":true,"data":5}"#,
        r#"{"success":true,"data":"x"}"#,
        r#"{"success":true,"data":[{"id":"abc"}]}"#,
        r#"{"success":true,"data":[{"id":"5"}]}"#,
        r#"{"success":true,"data":[{"url":5}]}"#,
        r#"{"success":true,"data":[5]}"#,
        r#"{"success":true,"data":{"id":1}}"#,
        r#"{"success":true,"data":[{"id":1,"name":5}]}"#,
        r#"{"success":true,"data":[{"id":1,"thumb":5}]}"#,
    ];
    for body in bodies {
        let api = api(body);
        assert!(
            matches!(
                api.search_game_id("x").await,
                Err(ConnectorError::Unexpected(_))
            ),
            "{body}"
        );
        assert!(
            matches!(api.hero_url(1).await, Err(ConnectorError::Unexpected(_))),
            "{body}"
        );
        assert!(
            matches!(api.portrait(1).await, Err(ConnectorError::Unexpected(_))),
            "{body}"
        );
    }
    assert!(matches!(
        api(r#"{"success":true,"data":[{"id":1}]}"#)
            .game_id_for_steam_app("1")
            .await,
        Err(ConnectorError::Unexpected(_))
    ));
    assert!(matches!(
        api(r#"{"success":true,"data":{"id":"abc"}}"#)
            .game_id_for_steam_app("1")
            .await,
        Err(ConnectorError::Unexpected(_))
    ));
    assert_eq!(
        api(r#"{"success":false,"data":5}"#)
            .search_game_id("x")
            .await
            .unwrap(),
        None
    );
}

#[tokio::test]
async fn malformed_later_item_does_not_break_taking_the_first() {
    let body = r#"{"success":true,"data":[{"id":1,"name":"X","url":"https://cdn/x.png","thumb":"https://cdn/t.png"},{"id":"abc","url":5,"thumb":7,"name":8},7,null]}"#;
    let api = api(body);
    assert_eq!(
        api.hero_url(1).await.unwrap().as_deref(),
        Some("https://cdn/x.png")
    );
    assert_eq!(
        api.logo_url(1).await.unwrap().as_deref(),
        Some("https://cdn/x.png")
    );
    assert_eq!(
        api.portrait(1).await.unwrap(),
        Some(image("https://cdn/x.png", Some("https://cdn/t.png")))
    );
    assert_eq!(api.search_game_id("Otro").await.unwrap(), Some(1));
    assert_eq!(api.search_game_id("X").await.unwrap(), Some(1));
}

#[tokio::test]
async fn search_prefers_the_exact_name() {
    let body = r#"{"success":true,"data":[{"id":11,"name":"Metro: Last Light"},{"id":12,"name":"Metro 2033 Redux"}]}"#;
    assert_eq!(
        api(body).search_game_id("Metro 2033 Redux").await.unwrap(),
        Some(12)
    );
}

#[tokio::test]
async fn search_without_exact_name_takes_the_first() {
    let body = r#"{"success":true,"data":[{"id":11,"name":"Metro: Last Light"},{"id":12,"name":"Metro Exodus"}]}"#;
    assert_eq!(
        api(body).search_game_id("Metro 2033").await.unwrap(),
        Some(11)
    );
}

#[tokio::test]
async fn search_name_match_is_normalized() {
    let pokemon = r#"{"success":true,"data":[{"id":1,"name":"Pokemon Ranger"},{"id":2,"name":"Pokémon: Mystery  Dungeon!"}]}"#;
    assert_eq!(
        api(pokemon)
            .search_game_id("pokemon mystery dungeon")
            .await
            .unwrap(),
        Some(2)
    );
    let ratchet =
        r#"{"success":true,"data":[{"id":1,"name":"Ratchet"},{"id":2,"name":"Ratchet & Clank"}]}"#;
    assert_eq!(
        api(ratchet)
            .search_game_id("Ratchet and Clank")
            .await
            .unwrap(),
        Some(2)
    );
    let fate = r#"{"success":true,"data":[{"id":1,"name":"Fate/Extra"},{"id":2,"name":"Fate/stay night"}]}"#;
    assert_eq!(
        api(fate).search_game_id("Fate Stay Night").await.unwrap(),
        Some(2)
    );
}

#[tokio::test]
async fn exact_name_without_id_is_skipped() {
    let body = r#"{"success":true,"data":[{"id":11,"name":"Otro"},{"name":"Metro 2033"},{"id":13,"name":"Metro 2033"}]}"#;
    assert_eq!(
        api(body).search_game_id("Metro 2033").await.unwrap(),
        Some(13)
    );
}

#[test]
fn debug_hides_secrets() {
    let key = "secreta123";
    let transport = MockTransport::new(|_| Ok(MockReply::new(404, "")));
    let api = SteamGridDbApi::with_base_url(
        ApiClient::new(Arc::new(transport)),
        key,
        "https://sgdb.example/api/v2/",
    );
    assert_eq!(
        format!("{api:?}"),
        "SteamGridDbApi(baseUrl=https://sgdb.example/api/v2/)"
    );
    assert!(!format!("{api:#?}").contains(key));
}
