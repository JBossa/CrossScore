#![allow(clippy::unwrap_used)]

use std::collections::HashSet;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};

use logros_connector_xbox::{MemoryXboxTokenStore, XboxConnector, XboxTokens};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{
    BASE_GROUP_ID, ConnectorError, GameDetail, GameKey, Platform, PlatformConnector,
    UNKNOWN_UNLOCK_TIME,
};
use serde_json::{Value, json};

const FORZA: &str = "2030093255";
const RESIDENT_EVIL: &str = "568218779";
const MUGEN: &str = "1887264486";
const DANTE: &str = "1161889999";
const XUID: &str = "2533274800000000";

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
        xuid: Some(XUID.into()),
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

fn solicitud_de_minutos(req: &HttpRequest) -> bool {
    let url = req.url().unwrap();
    url.host_str() == Some("userstats.xboxlive.com") && url.path() == "/batch"
}

fn solicitudes_de_logros(transport: &MockTransport) -> Vec<HttpRequest> {
    transport
        .requests()
        .into_iter()
        .filter(|req| req.url().unwrap().host_str() == Some("achievements.xboxlive.com"))
        .collect()
}

fn routes(req: &HttpRequest) -> MockReply {
    let url = req.url().unwrap().to_string();
    let path = if url.contains("titlehistory") {
        "xbox/title_history.json"
    } else if solicitud_de_minutos(req) {
        "xbox/minutes_played.json"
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
        [FORZA, RESIDENT_EVIL, DANTE]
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
    assert!(
        forza
            .game
            .cover_url
            .as_deref()
            .unwrap()
            .starts_with("https://")
    );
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
    let re5 = find(RESIDENT_EVIL);
    assert_eq!(re5.earned, Some(4));
    assert_eq!(re5.total, None);
    let dante = find(DANTE);
    assert_eq!(dante.earned, Some(20));
    assert_eq!(dante.total, Some(54));
    assert_eq!(
        dante.game.sub_platform.as_deref(),
        Some("Xbox 360, Xbox One, Xbox Series X|S")
    );
    let solicitudes: Vec<_> = seen.requests().into_iter().filter(title_history).collect();
    let [req]: [HttpRequest; 1] = solicitudes.try_into().unwrap();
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

fn titulo_moderno(id: &str) -> Value {
    json!({
        "titleId": id,
        "type": "Game",
        "devices": ["XboxOne"],
        "achievement": { "sourceVersion": 2, "totalAchievements": 1 }
    })
}

#[tokio::test]
async fn fetch_games_sets_xbox_minutes_played() {
    let (c, _) = connector(|req| {
        if title_history(req) {
            let mut historial: Value =
                serde_json::from_str(&fixture("xbox/title_history.json")).unwrap();
            let titulos = historial["titles"].as_array_mut().unwrap();
            // Habilitar los logros de Mugen para comprobar su estadística vacía.
            let mugen = titulos
                .iter_mut()
                .find(|titulo| titulo["titleId"] == MUGEN)
                .unwrap();
            mugen["achievement"] = titulo_moderno(MUGEN)["achievement"].clone();
            titulos.push(titulo_moderno("42"));
            MockReply::new(200, historial.to_string())
        } else {
            routes(req)
        }
    });
    let juegos = c.fetch_games().await.unwrap();
    let minutos = |id| {
        juegos
            .iter()
            .find(|s| s.game.key.external_id == id)
            .unwrap()
            .game
            .playtime_minutes
    };
    assert_eq!(minutos(RESIDENT_EVIL), Some(8));
    assert_eq!(minutos(FORZA), Some(34));
    assert_eq!(minutos("42"), None);
    assert_eq!(minutos(MUGEN), None);
}

#[tokio::test]
async fn fetch_games_never_requests_360_minutes() {
    let (c, seen) = connector(routes);
    c.fetch_games().await.unwrap();
    let solicitudes: Vec<_> = seen
        .requests()
        .into_iter()
        .filter(solicitud_de_minutos)
        .collect();
    let [solicitud] = solicitudes.as_slice() else {
        panic!("se esperaba una petición de minutos");
    };
    assert_eq!(solicitud.method(), "POST");
    assert_eq!(solicitud.header_value("x-xbl-contract-version"), Some("2"));
    let cuerpo: Value = serde_json::from_str(solicitud.json_body().unwrap()).unwrap();
    assert_eq!(cuerpo["arrangebyfield"], "xuid");
    assert_eq!(cuerpo["xuids"], json!([XUID]));
    assert_eq!(cuerpo["groups"], json!([]));
    let ids: HashSet<_> = cuerpo["stats"]
        .as_array()
        .unwrap()
        .iter()
        .map(|stat| {
            assert_eq!(stat["name"], "MinutesPlayed");
            stat["titleId"].as_str().unwrap()
        })
        .collect();
    assert_eq!(ids, HashSet::from([FORZA, RESIDENT_EVIL]));
}

#[tokio::test]
async fn fetch_games_batches_minutes_by_100() {
    let lotes = AtomicUsize::new(0);
    let (c, seen) = connector(move |req| {
        if title_history(req) {
            let titulos: Vec<_> = (1..=230)
                .map(|id| titulo_moderno(&id.to_string()))
                .collect();
            return MockReply::new(200, json!({ "titles": titulos }).to_string());
        }
        if lotes.fetch_add(1, Ordering::Relaxed) == 1 {
            return MockReply::new(500, "");
        }
        let cuerpo: Value = serde_json::from_str(req.json_body().unwrap()).unwrap();
        let stats: Vec<_> = cuerpo["stats"]
            .as_array()
            .unwrap()
            .iter()
            .map(
                |stat| json!({ "titleid": stat["titleId"], "name": "MinutesPlayed", "value": "1" }),
            )
            .collect();
        MockReply::new(
            200,
            json!({ "statlistscollection": [{ "stats": stats }] }).to_string(),
        )
    });
    let juegos = c.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 230);
    let cuerpos: Vec<Value> = seen
        .requests()
        .iter()
        .filter(|req| solicitud_de_minutos(req))
        .map(|req| serde_json::from_str(req.json_body().unwrap()).unwrap())
        .collect();
    let stats: Vec<_> = cuerpos
        .iter()
        .map(|cuerpo| cuerpo["stats"].as_array().unwrap())
        .collect();
    assert_eq!(
        stats.iter().map(|lote| lote.len()).collect::<Vec<_>>(),
        [100, 100, 30]
    );
    let ids_fallidos: HashSet<_> = stats[1]
        .iter()
        .map(|stat| stat["titleId"].as_str().unwrap())
        .collect();
    for resumen in juegos {
        let id = resumen.game.key.external_id.as_str();
        assert_eq!(
            resumen.game.playtime_minutes,
            (!ids_fallidos.contains(id)).then_some(1),
            "juego {id}"
        );
    }
}

#[tokio::test]
async fn fetch_games_survives_userstats_failure() {
    let (c, seen) = connector(|req| {
        if solicitud_de_minutos(req) {
            MockReply::new(500, "")
        } else {
            routes(req)
        }
    });
    let juegos = c.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 3);
    assert!(juegos.iter().all(|s| s.game.playtime_minutes.is_none()));
    assert_eq!(
        seen.requests()
            .iter()
            .filter(|req| solicitud_de_minutos(req))
            .count(),
        1
    );
}

#[tokio::test]
async fn fetch_games_ignora_estadisticas_invalidas() {
    let (c, _) = connector(|req| {
        if !solicitud_de_minutos(req) {
            return routes(req);
        }
        MockReply::new(
            200,
            json!({
                "statlistscollection": [
                    { "stats": [
                        null,
                        { "titleid": [], "value": "10" },
                        { "titleid": RESIDENT_EVIL, "value": "-1" },
                        { "titleid": RESIDENT_EVIL, "value": "sin dato" },
                        { "titleid": RESIDENT_EVIL },
                        { "titleid": FORZA, "value": "0" }
                    ] },
                    { "stats": null }
                ]
            })
            .to_string(),
        )
    });
    let juegos = c.fetch_games().await.unwrap();
    let minutos = |id| {
        juegos
            .iter()
            .find(|s| s.game.key.external_id == id)
            .unwrap()
            .game
            .playtime_minutes
    };
    assert_eq!(minutos(FORZA), Some(0));
    assert_eq!(minutos(RESIDENT_EVIL), None);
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
    let requests = solicitudes_de_logros(&seen);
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
        if title_history(req) || solicitud_de_minutos(req) {
            routes(req)
        } else {
            MockReply::new(200, fixture("xbox/achievements_modern.json"))
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(FORZA)).await.unwrap();
    assert_eq!(solicitudes_de_logros(&seen).len(), 2);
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
        if title_history(req) || solicitud_de_minutos(req) {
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
    let urls: Vec<_> = solicitudes_de_logros(&seen)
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
        if title_history(req) || solicitud_de_minutos(req) {
            routes(req)
        } else {
            page360(&[1, 2], Some("siempre"))
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(DANTE)).await.unwrap();
    assert_eq!(solicitudes_de_logros(&seen).len(), 4);
    assert_eq!(achievement_ids(&d), ["1", "2"]);
    assert_eq!(d.unlocks.len(), 2);
}

#[tokio::test]
async fn xbox360_detail_joins_all_and_earned() {
    let (c, seen) = connector(routes);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&game(DANTE)).await.unwrap();
    assert_eq!(achievement_ids(&d), ["1", "2", "8", "9"]);
    let requests = solicitudes_de_logros(&seen);
    assert!(
        requests
            .iter()
            .all(|req| req.header_value("x-xbl-contract-version") == Some("1"))
    );
    assert_eq!(requests.len(), 2);
    assert_eq!(
        d.achievements
            .iter()
            .map(|a| a.icon_url.as_deref())
            .collect::<Vec<_>>(),
        [
            Some("https://image-ssl.xboxlive.com/global/t.454108cf/ach/0/1"),
            Some("https://image-ssl.xboxlive.com/global/t.454108cf/ach/0/2"),
            Some("https://image-ssl.xboxlive.com/global/t.454108cf/ach/0/8"),
            Some("https://image-ssl.xboxlive.com/global/t.454108cf/ach/0/9"),
        ]
    );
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
async fn xbox360_icon_urls_format_hex_and_handle_fallbacks() {
    const ASURA: &str = "1128466455";
    let (c, _) = connector(|req| {
        if title_history(req) {
            return MockReply::new(
                200,
                json!({
                    "titles": [{
                        "titleId": ASURA,
                        "name": "ASURA'S WRATH",
                        "type": "Game",
                        "devices": ["Xbox360", "XboxOne", "XboxSeries"],
                        "displayImage": "http://store-images.s-microsoft.com/image/apps.12003.asura",
                        "achievement": {
                            "currentAchievements": 2,
                            "totalAchievements": 4,
                            "totalGamerscore": 1000,
                            "sourceVersion": 1
                        }
                    }]
                })
                .to_string(),
            );
        }
        let url = req.url().unwrap();
        if url.path().ends_with("/titleachievements") {
            MockReply::new(
                200,
                json!({
                    "achievements": [
                        { "id": 1, "titleId": 1128466455, "name": "Like a Fish", "gamerscore": 15, "imageId": 32, "isSecret": false },
                        { "id": 2, "name": "Sin titleId en logro", "gamerscore": 15, "imageId": "42", "isSecret": false },
                        { "id": 3, "titleId": 1128466455, "name": "Imagen en ganados", "gamerscore": 20, "imageId": 0, "isSecret": true },
                        { "id": 4, "titleId": 1128466455, "name": "Sin imagen", "gamerscore": 10, "imageId": 0, "isSecret": false }
                    ]
                })
                .to_string(),
            )
        } else {
            MockReply::new(
                200,
                json!({
                    "achievements": [
                        { "id": 1, "titleId": 1128466455, "imageId": 32, "timeUnlocked": "2023-06-01T22:43:00.0000000Z" },
                        { "id": 3, "titleId": 1128466455, "imageId": 58, "timeUnlocked": "2023-06-01T22:38:00.0000000Z" }
                    ]
                })
                .to_string(),
            )
        }
    });

    let games = c.fetch_games().await.unwrap();
    assert_eq!(
        games[0].game.cover_url.as_deref(),
        Some("https://store-images.s-microsoft.com/image/apps.12003.asura")
    );
    let detail = c.fetch_game_detail(&game(ASURA)).await.unwrap();
    assert_eq!(
        detail
            .achievements
            .iter()
            .map(|a| a.icon_url.as_deref())
            .collect::<Vec<_>>(),
        [
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/20"),
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/2a"),
            Some("https://image-ssl.xboxlive.com/global/t.43430817/ach/0/3a"),
            None,
        ]
    );
}

#[tokio::test]
async fn normalizes_xbox_game_and_modern_achievement_image_urls() {
    let (c, _) = connector(|req| {
        if title_history(req) {
            MockReply::new(
                200,
                json!({
                    "titles": [
                        {
                            "titleId": "1195776867",
                            "name": "Modern Combat 5",
                            "type": "Game",
                            "devices": ["XboxOne"],
                            "displayImage": "http://images-eds.xboxlive.com/image?url=cover-mc5",
                            "images": [
                                { "url": "http://images-eds.xboxlive.com/image?url=box-mc5", "type": "BoxArt" },
                                { "url": "http://image.xboxlive.com/global/t.47461b63/hero", "type": "SuperHeroArt" },
                                { "url": "http://store-images.microsoft.com/image/apps.shot1", "type": "Screenshot" }
                            ],
                            "achievement": { "sourceVersion": 2, "totalAchievements": 1 }
                        },
                        {
                            "titleId": "1195776868",
                            "name": "Solo metadata",
                            "type": "Game",
                            "devices": ["PC"],
                            "displayImage": "   ",
                            "images": [
                                { "url": "http://images-eds.xboxlive.com/image?url=poster-fallback", "type": "Poster" }
                            ],
                            "achievement": { "sourceVersion": 2, "totalAchievements": 1 }
                        }
                    ]
                })
                .to_string(),
            )
        } else if solicitud_de_minutos(req) {
            MockReply::new(200, json!({ "statlistscollection": [] }).to_string())
        } else {
            MockReply::new(
                200,
                json!({
                    "achievements": [{
                        "id": "1",
                        "name": "Logro",
                        "progressState": "NotStarted",
                        "mediaAssets": [{
                            "type": "Icon",
                            "url": "http://images-eds.xboxlive.com/image?url=ach-icon"
                        }]
                    }]
                })
                .to_string(),
            )
        }
    });

    let games = c.fetch_games().await.unwrap();
    let mc5 = games
        .iter()
        .find(|s| s.game.key.external_id == "1195776867")
        .unwrap();
    assert_eq!(
        mc5.game.cover_url.as_deref(),
        Some("https://images-eds-ssl.xboxlive.com/image?url=cover-mc5")
    );
    assert_eq!(mc5.game.icon_url, mc5.game.cover_url);
    let media = mc5.metadata.as_ref().unwrap();
    assert_eq!(
        media.cover_url.as_deref(),
        Some("https://images-eds-ssl.xboxlive.com/image?url=box-mc5")
    );
    assert_eq!(
        media.hero_url.as_deref(),
        Some("https://image-ssl.xboxlive.com/global/t.47461b63/hero")
    );
    assert_eq!(
        media.screenshots,
        vec!["https://store-images.microsoft.com/image/apps.shot1"]
    );

    let fallback = games
        .iter()
        .find(|s| s.game.key.external_id == "1195776868")
        .unwrap();
    assert_eq!(
        fallback.game.cover_url.as_deref(),
        Some("https://images-eds-ssl.xboxlive.com/image?url=poster-fallback")
    );

    let detail = c.fetch_game_detail(&game("1195776867")).await.unwrap();
    assert_eq!(
        detail.achievements[0].icon_url.as_deref(),
        Some("https://images-eds-ssl.xboxlive.com/image?url=ach-icon")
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
        if title_history(req) || solicitud_de_minutos(req) {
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
        if title_history(req) || solicitud_de_minutos(req) {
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
        if title_history(req) || solicitud_de_minutos(req) {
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
