#![allow(clippy::unwrap_used)]

use std::collections::HashMap;
use std::sync::Arc;

use logros_connector_steamgriddb::{SteamGridDbApi, SteamGridDbArtSource};
use logros_http::ApiClient;
use logros_http::testing::{MockReply, MockTransport};
use logros_model::{ArtSource, Game, GameArt, GameKey, Platform};

fn source(routes: HashMap<&'static str, String>) -> (SteamGridDbArtSource, MockTransport) {
    let transport = MockTransport::new(move |request| {
        let url = request.url().unwrap();
        let path = url.path().strip_prefix("/api/v2").unwrap_or(url.path());
        let reply = match routes.get(path) {
            Some(body) => MockReply::new(200, body),
            None => MockReply::new(404, ""),
        };
        Ok(reply.header("content-type", "application/json"))
    });
    let api = SteamGridDbApi::new(ApiClient::new(Arc::new(transport.clone())), "k");
    (SteamGridDbArtSource::new(api), transport)
}

fn paths(transport: &MockTransport) -> Vec<String> {
    transport
        .requests()
        .iter()
        .map(|request| {
            let url = request.url().unwrap();
            url.path()
                .strip_prefix("/api/v2")
                .unwrap_or(url.path())
                .into()
        })
        .collect()
}

fn list(url: &str) -> String {
    format!(r#"{{"success":true,"data":[{{"id":1,"url":"{url}"}}]}}"#)
}

fn game(platform: Platform, id: &str, title: &str) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        title: title.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn art_routes() -> HashMap<&'static str, String> {
    HashMap::from([
        ("/heroes/game/9", list("https://cdn/h.png")),
        ("/logos/game/9", list("https://cdn/l.png")),
        ("/grids/game/9", list("https://cdn/p.png")),
    ])
}

#[tokio::test]
async fn steam_uses_app_id_then_title() {
    let mut routes = art_routes();
    routes.insert(
        "/search/autocomplete/Portal%202",
        r#"{"success":true,"data":[{"id":9}]}"#.into(),
    );
    let (source, transport) = source(routes);
    let art = source
        .find(&game(Platform::Steam, "620", "Portal 2™"))
        .await
        .unwrap();
    assert_eq!(
        art,
        Some(GameArt {
            sgdb_id: Some(9),
            hero_url: Some("https://cdn/h.png".into()),
            logo_url: Some("https://cdn/l.png".into()),
            portrait_url: Some("https://cdn/p.png".into()),
            portrait_thumb_url: None,
        })
    );
    let paths = paths(&transport);
    assert_eq!(paths.first().map(String::as_str), Some("/games/steam/620"));
    assert_eq!(paths[1], "/search/autocomplete/Portal%202");
}

#[tokio::test]
async fn steam_app_id_found_skips_search() {
    let mut routes = art_routes();
    routes.insert(
        "/games/steam/620",
        r#"{"success":true,"data":{"id":9}}"#.into(),
    );
    let (source, transport) = source(routes);
    let art = source
        .find(&game(Platform::Steam, "620", "Portal 2"))
        .await
        .unwrap();
    assert_eq!(art.and_then(|art| art.sgdb_id), Some(9));
    assert!(
        paths(&transport)
            .iter()
            .all(|path| !path.starts_with("/search"))
    );
}

#[tokio::test]
async fn psn_searches_by_clean_title() {
    let mut routes = art_routes();
    routes.insert(
        "/search/autocomplete/DEAD%20OR%20ALIVE%205%20PLUS",
        r#"{"success":true,"data":[{"id":9}]}"#.into(),
    );
    let (source, transport) = source(routes);
    let art = source
        .find(&game(Platform::Psn, "NPWR1", "DEAD OR ALIVE 5 PLUS (PS4)"))
        .await
        .unwrap();
    assert_eq!(art.and_then(|art| art.sgdb_id), Some(9));
    assert_eq!(
        paths(&transport).first().map(String::as_str),
        Some("/search/autocomplete/DEAD%20OR%20ALIVE%205%20PLUS")
    );
}

#[tokio::test]
async fn blank_clean_title_is_not_found() {
    let (source, transport) = source(HashMap::new());
    assert_eq!(
        source
            .find(&game(Platform::Psn, "NPWR1", "™"))
            .await
            .unwrap(),
        None
    );
    assert!(paths(&transport).is_empty());
}

#[tokio::test]
async fn steam_with_blank_clean_title_still_tries_app_id() {
    let mut routes = art_routes();
    routes.insert(
        "/games/steam/620",
        r#"{"success":true,"data":{"id":9}}"#.into(),
    );
    let (with_art, _) = source(routes);
    let game = game(Platform::Steam, "620", "™");
    let art = with_art.find(&game).await.unwrap();
    assert_eq!(art.and_then(|art| art.sgdb_id), Some(9));

    let (without_art, transport) = source(HashMap::new());
    assert_eq!(without_art.find(&game).await.unwrap(), None);
    assert_eq!(paths(&transport), ["/games/steam/620"]);
}

#[tokio::test]
async fn no_images_is_not_found() {
    let (source, _) = source(HashMap::from([(
        "/search/autocomplete/X",
        r#"{"success":true,"data":[{"id":9}]}"#.into(),
    )]));
    assert_eq!(
        source.find(&game(Platform::Xbox, "1", "X")).await.unwrap(),
        None
    );
}

#[tokio::test]
async fn portrait_thumb_is_kept() {
    let routes = HashMap::from([
        ("/search/autocomplete/X", r#"{"success":true,"data":[{"id":9}]}"#.into()),
        (
            "/grids/game/9",
            r#"{"success":true,"data":[{"id":1,"url":"https://cdn/p.png","thumb":"https://cdn/p_t.png"}]}"#.into(),
        ),
    ]);
    let (source, _) = source(routes);
    let art = source.find(&game(Platform::Xbox, "1", "X")).await.unwrap();
    assert_eq!(
        art,
        Some(GameArt {
            sgdb_id: Some(9),
            hero_url: None,
            logo_url: None,
            portrait_url: Some("https://cdn/p.png".into()),
            portrait_thumb_url: Some("https://cdn/p_t.png".into()),
        })
    );
}

#[tokio::test]
async fn partial_art_is_kept() {
    let mut routes = art_routes();
    routes.remove("/logos/game/9");
    routes.insert(
        "/search/autocomplete/X",
        r#"{"success":true,"data":[{"id":9}]}"#.into(),
    );
    let (source, _) = source(routes);
    let art = source.find(&game(Platform::Xbox, "1", "X")).await.unwrap();
    assert_eq!(
        art,
        Some(GameArt {
            sgdb_id: Some(9),
            hero_url: Some("https://cdn/h.png".into()),
            logo_url: None,
            portrait_url: Some("https://cdn/p.png".into()),
            portrait_thumb_url: None,
        })
    );
}

#[tokio::test]
async fn unknown_game_is_null() {
    let (source, _) = source(HashMap::new());
    assert_eq!(
        source
            .find(&game(Platform::Psn, "1", "Nada"))
            .await
            .unwrap(),
        None
    );
}
