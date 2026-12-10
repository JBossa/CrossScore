#![allow(clippy::unwrap_used)]
//! Subsets (multiset) de RetroAchievements: fusión en el juego padre (API v1) y
//! grupos, logros, desbloqueos y premios de cada subset (API v2).

use std::sync::Arc;

use logros_connector_ra::RetroAchievementsConnector;
use logros_http::ApiClient;
use logros_http::testing::{MockReply, MockTransport};
use logros_model::{
    BASE_GROUP_ID, ConnectorError, GameDetail, GameKey, Platform, PlatformConnector, RaAwardKind,
    RaGameAward, Timestamp,
};
use serde_json::{Value, json};
use url::Url;

const USERNAME: &str = "Juanbo";
const API_KEY: &str = "secret-key";
const V1_HOST: &str = "retroachievements.org";
const V2_HOST: &str = "api.retroachievements.org";
const COMPLETION: &str = "API_GetUserCompletionProgress.php";
const RECENT: &str = "API_GetUserRecentlyPlayedGames.php";
const DETAIL: &str = "API_GetGameInfoAndUserProgress.php";

/// Respuesta `(estado, cuerpo)` para cada URL pedida.
fn routed(
    handler: impl Fn(&Url) -> (u16, String) + Send + Sync + 'static,
) -> (RetroAchievementsConnector, MockTransport) {
    let transport = MockTransport::new(move |request| {
        let (status, body) = handler(&request.url().unwrap());
        Ok(MockReply::new(status, body).header("Content-Type", "application/json"))
    });
    let connector = RetroAchievementsConnector::new(
        ApiClient::new(Arc::new(transport.clone())),
        USERNAME,
        API_KEY,
    );
    (connector, transport)
}

fn query(url: &Url, key: &str) -> Option<String> {
    url.query_pairs()
        .find(|(k, _)| k == key)
        .map(|(_, v)| v.into_owned())
}

fn last_segment(url: &Url) -> String {
    url.path_segments().unwrap().next_back().unwrap().to_owned()
}

fn ok(body: Value) -> (u16, String) {
    (200, body.to_string())
}

fn not_found() -> (u16, String) {
    (404, "{}".into())
}

fn requests_to(transport: &MockTransport, host: &str, path_suffix: &str) -> Vec<Url> {
    transport
        .requests()
        .iter()
        .map(|request| request.url().unwrap())
        .filter(|url| url.host_str() == Some(host) && url.path().ends_with(path_suffix))
        .collect()
}

fn game_key(id: &str) -> GameKey {
    GameKey {
        platform: Platform::RetroAchievements,
        external_id: id.into(),
    }
}

fn ts(raw: &str) -> Timestamp {
    raw.parse().unwrap()
}

/// Detalle v1 de un juego con logros base `ids` (el primero desbloqueado).
fn v1_detail(title: &str, ids: &[i64], parent: Option<i64>) -> Value {
    let achievements: serde_json::Map<String, Value> = ids
        .iter()
        .enumerate()
        .map(|(i, id)| {
            let earned = (i == 0).then_some("2023-01-10 10:00:00");
            (
                id.to_string(),
                json!({
                    "ID": id, "Title": format!("Base {id}"), "Points": 5,
                    "DisplayOrder": i, "NumAwarded": 1, "DateEarned": earned,
                }),
            )
        })
        .collect();
    json!({
        "ID": 1, "Title": title, "ConsoleName": "Game Boy Advance",
        "ImageIcon": "/Images/000001.png", "ImageBoxArt": "/Images/000002.png",
        "NumDistinctPlayers": 4, "ParentGameID": parent,
        "Achievements": achievements,
    })
}

/// Documento `GET /v2/games/{id}?include=achievementSets`. `included` va al revés para
/// comprobar que manda el orden de la relación.
fn v2_game(game_id: i64, sets: &[(i64, Option<&str>, i32, &str)]) -> Value {
    let refs: Vec<_> = sets
        .iter()
        .map(|(id, ..)| json!({ "type": "achievement-sets", "id": id.to_string() }))
        .collect();
    let included: Vec<_> = sets
        .iter()
        .rev()
        .map(|(id, title, published, kind)| {
            json!({
                "type": "achievement-sets",
                "id": id.to_string(),
                "attributes": {
                    "title": title,
                    "achievementsPublished": published,
                    "types": [{ "gameId": game_id, "type": kind }],
                },
            })
        })
        .chain([json!({ "type": "games", "id": "999", "attributes": {} })])
        .collect();
    json!({
        "data": {
            "type": "games",
            "id": game_id.to_string(),
            "attributes": { "title": "x" },
            "relationships": { "achievementSets": { "data": refs } },
        },
        "included": included,
    })
}

fn v2_achievement(id: i64, set_id: i64, order: i32, unlock_percentage: Value) -> Value {
    json!({
        "type": "achievements",
        "id": id.to_string(),
        "attributes": {
            "title": format!("Logro {id}"),
            "description": format!("Descripción {id}"),
            "points": 10,
            "badgeUrl": format!("https://media.retroachievements.org/Badge/{id}.png"),
            "unlockPercentage": unlock_percentage,
            "orderColumn": order,
        },
        "relationships": {
            "achievementSet": { "data": { "type": "achievement-sets", "id": set_id.to_string() } },
        },
    })
}

fn v2_player_set(
    set_id: i64,
    unlocked: i64,
    completed: Option<&str>,
    hardcore: Option<&str>,
) -> Value {
    json!({
        "type": "player-achievement-sets",
        "id": format!("p{set_id}"),
        "attributes": {
            "achievementsUnlocked": unlocked,
            "completedAt": completed,
            "completedHardcoreAt": hardcore,
        },
        "relationships": {
            "achievementSet": { "data": { "type": "achievement-sets", "id": set_id.to_string() } },
        },
    })
}

fn v2_player_achievement(achievement_id: i64, soft: Option<&str>, hard: Option<&str>) -> Value {
    json!({
        "type": "player-achievements",
        "id": format!("pa{achievement_id}"),
        "attributes": { "unlockedAt": soft, "unlockedHardcoreAt": hard },
        "relationships": {
            "achievement": { "data": { "type": "achievements", "id": achievement_id.to_string() } },
        },
    })
}

fn page(data: Vec<Value>) -> Value {
    json!({
        "data": data,
        "meta": { "page": { "currentPage": 1, "lastPage": 1, "perPage": 100 } },
        "links": { "next": null },
    })
}

fn group_ids(detail: &GameDetail) -> Vec<&str> {
    detail.groups.iter().map(|g| g.group_id.as_str()).collect()
}

fn group_achievement_ids<'a>(detail: &'a GameDetail, group: &str) -> Vec<&'a str> {
    detail
        .achievements
        .iter()
        .filter(|a| a.group_id == group)
        .map(|a| a.key.external_id.as_str())
        .collect()
}

#[tokio::test]
async fn game_without_subsets_only_requests_sets() {
    let (c, transport) =
        routed(
            |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
                (V1_HOST, DETAIL) => ok(v1_detail("Sonic", &[101, 102], None)),
                (V2_HOST, "1") => ok(v2_game(1, &[(10, None, 2, "core")])),
                _ => panic!("ruta inesperada {url}"),
            },
        );
    let detail = c.fetch_game_detail(&game_key("1")).await.unwrap();
    assert_eq!(group_ids(&detail), [BASE_GROUP_ID]);
    assert_eq!(detail.achievements.len(), 2);
    assert!(detail.group_awards.is_empty());

    let requests = transport.requests();
    assert_eq!(requests.len(), 2);
    let games = requests_to(&transport, V2_HOST, "/games/1");
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].path(), "/v2/games/1");
    assert_eq!(
        query(&games[0], "include").as_deref(),
        Some("achievementSets")
    );
    // La clave viaja en una cabecera, nunca en la URL.
    let v2 = requests
        .iter()
        .find(|r| r.url().unwrap().host_str() == Some(V2_HOST))
        .unwrap();
    assert_eq!(v2.header_value("X-API-Key"), Some(API_KEY));
    assert_eq!(v2.header_value("Accept"), Some("application/vnd.api+json"));
    assert!(!games[0].as_str().contains(API_KEY));
}

/// Kirby: Nightmare in Dream Land. Los subsets Bonus y Challenge comparten el hash del juego
/// base y el usuario no tiene desbloqueos en ellos.
#[tokio::test]
async fn bonus_and_challenge_subsets_without_unlocks_are_listed() {
    let (c, transport) =
        routed(
            |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
                (V1_HOST, DETAIL) => ok(v1_detail(
                    "Kirby: Nightmare in Dream Land",
                    &[101, 102],
                    None,
                )),
                (V2_HOST, "1") => ok(v2_game(
                    1,
                    &[
                        (10, None, 2, "core"),
                        (20, Some("  Bonus "), 3, "bonus"),
                        (30, Some(""), 1, "challenge"),
                        (40, Some("Vacío"), 0, "bonus"),
                    ],
                )),
                (V2_HOST, "achievements") => {
                    assert_eq!(query(url, "filter[gameId]").as_deref(), Some("1"));
                    assert_eq!(query(url, "include").as_deref(), Some("achievementSet"));
                    assert_eq!(query(url, "page[size]").as_deref(), Some("100"));
                    ok(page(vec![
                        v2_achievement(101, 10, 0, json!(0.5)),
                        v2_achievement(102, 10, 1, json!(0.5)),
                        v2_achievement(2002, 20, 2, json!("0.125")),
                        v2_achievement(2001, 20, 1, json!(0.25)),
                        v2_achievement(2003, 20, 2, json!(1.7)),
                        v2_achievement(3001, 30, 0, json!(null)),
                        // Repetido dentro del subset y logro de un conjunto desconocido.
                        v2_achievement(2001, 20, 9, json!(0.9)),
                        v2_achievement(5000, 50, 0, json!(0.1)),
                    ]))
                }
                (V2_HOST, "player-achievement-sets") => {
                    assert_eq!(query(url, "filter[gameId]").as_deref(), Some("1"));
                    assert_eq!(url.path(), "/v2/users/Juanbo/player-achievement-sets");
                    ok(page(vec![
                        v2_player_set(10, 1, None, None),
                        v2_player_set(20, 0, None, None),
                    ]))
                }
                _ => panic!("ruta inesperada {url}"),
            },
        );
    let detail = c.fetch_game_detail(&game_key("1")).await.unwrap();

    assert_eq!(group_ids(&detail), [BASE_GROUP_ID, "set:20", "set:30"]);
    let names: Vec<_> = detail.groups.iter().map(|g| g.name.as_str()).collect();
    assert_eq!(names, ["Logros", "Bonus", "Subset 30"]);
    assert!(
        detail.groups[1..]
            .iter()
            .all(|g| !g.is_base && g.game == game_key("1"))
    );

    assert_eq!(
        group_achievement_ids(&detail, BASE_GROUP_ID),
        ["101", "102"]
    );
    // Orden estable por `orderColumn` y sin repetir ids.
    assert_eq!(
        group_achievement_ids(&detail, "set:20"),
        ["2001", "2002", "2003"]
    );
    assert_eq!(group_achievement_ids(&detail, "set:30"), ["3001"]);

    let achievement = |id: &str| {
        detail
            .achievements
            .iter()
            .find(|a| a.key.external_id == id)
            .unwrap()
    };
    let bonus = achievement("2001");
    assert_eq!(bonus.name, "Logro 2001");
    assert_eq!(bonus.description, "Descripción 2001");
    assert_eq!(bonus.points, Some(10));
    assert_eq!(bonus.display_order, 1);
    assert_eq!(bonus.tier, None);
    assert!(!bonus.hidden);
    assert_eq!(
        bonus.icon_url.as_deref(),
        Some("https://media.retroachievements.org/Badge/2001.png")
    );
    // `unlockPercentage` es una fracción 0..1: se pasa a porcentaje y se acota a 0..100.
    assert_eq!(bonus.global_rarity_percent, Some(25.0));
    assert_eq!(achievement("2002").global_rarity_percent, Some(12.5));
    assert_eq!(achievement("2003").global_rarity_percent, Some(100.0));
    assert_eq!(achievement("3001").global_rarity_percent, None);

    // Base: rareza y desbloqueos de la API v1, sin tocar.
    assert_eq!(achievement("101").global_rarity_percent, Some(25.0));
    assert_eq!(detail.unlocks.len(), 1);
    assert!(detail.group_awards.is_empty());
    // Sin desbloqueos en los subsets: ninguna llamada a `player-achievements`.
    assert!(requests_to(&transport, V2_HOST, "/player-achievements").is_empty());
}

/// Pokémon Emerald: Specialty, Exclusive y Bonus con desbloqueos y premios.
#[tokio::test]
async fn subset_unlocks_and_awards() {
    let (c, transport) =
        routed(
            |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
                (V1_HOST, DETAIL) => ok(v1_detail("Pokémon Emerald", &[101], None)),
                (V2_HOST, "515") => ok(v2_game(
                    515,
                    &[
                        (10, None, 1, "core"),
                        (21, Some("Specialty"), 6, "specialty"),
                        (22, Some("Exclusive"), 5, "exclusive"),
                        (23, Some("Bonus"), 6, "bonus"),
                        (24, Some("Sin progreso"), 6, "bonus"),
                    ],
                )),
                (V2_HOST, "achievements") => {
                    let mut data = vec![v2_achievement(101, 10, 0, json!(0.5))];
                    for (set, base) in [(21, 2100), (22, 2200), (23, 2300), (24, 2400)] {
                        data.extend(
                            (1..=6).map(|i| v2_achievement(base + i, set, i as i32, json!(0.1))),
                        );
                    }
                    ok(page(data))
                }
                (V2_HOST, "player-achievement-sets") => ok(page(vec![
                    v2_player_set(10, 1, None, None),
                    v2_player_set(
                        21,
                        6,
                        Some("2024-03-01T00:00:00Z"),
                        Some("2024-03-02T10:00:00.000000Z"),
                    ),
                    // Exclusive: menos de 6 logros publicados → RA no otorga maestría.
                    v2_player_set(
                        22,
                        5,
                        Some("2024-04-01T00:00:00Z"),
                        Some("2024-04-01T00:00:00Z"),
                    ),
                    v2_player_set(23, 6, Some("2024-05-01T00:00:00Z"), None),
                    v2_player_set(24, 0, None, None),
                ])),
                (V2_HOST, "player-achievements") => {
                    assert_eq!(query(url, "filter[gameId]"), None);
                    let set: i64 = query(url, "filter[achievementSetId]")
                        .unwrap()
                        .parse()
                        .unwrap();
                    let data = match set {
                        21 => vec![
                            v2_player_achievement(
                                2101,
                                Some("2024-03-01T00:00:00Z"),
                                Some("2024-02-01T00:00:00Z"),
                            ),
                            v2_player_achievement(2102, Some("2024-03-01T00:00:00Z"), None),
                            // Un logro de otro subset o del base no se asigna aquí.
                            v2_player_achievement(2301, Some("2024-03-01T00:00:00Z"), None),
                            v2_player_achievement(101, Some("2024-03-01T00:00:00Z"), None),
                        ],
                        22 => vec![v2_player_achievement(
                            2201,
                            None,
                            Some("2024-04-01T00:00:00Z"),
                        )],
                        23 => vec![v2_player_achievement(
                            2301,
                            Some("2024-05-01T00:00:00Z"),
                            None,
                        )],
                        other => panic!("conjunto inesperado {other}"),
                    };
                    ok(page(data))
                }
                _ => panic!("ruta inesperada {url}"),
            },
        );
    let detail = c.fetch_game_detail(&game_key("515")).await.unwrap();
    assert_eq!(
        group_ids(&detail),
        [BASE_GROUP_ID, "set:21", "set:22", "set:23", "set:24"]
    );

    let unlock = |id: &str| {
        detail
            .unlocks
            .iter()
            .find(|u| u.achievement.external_id == id)
    };
    let first = unlock("2101").unwrap();
    assert_eq!(first.unlocked_at, ts("2024-02-01T00:00:00Z"));
    assert_eq!(first.hardcore_at, Some(ts("2024-02-01T00:00:00Z")));
    let soft = unlock("2102").unwrap();
    assert_eq!(soft.unlocked_at, ts("2024-03-01T00:00:00Z"));
    assert_eq!(soft.hardcore_at, None);
    assert_eq!(
        unlock("2201").unwrap().hardcore_at,
        Some(ts("2024-04-01T00:00:00Z"))
    );
    assert_eq!(
        unlock("2301").unwrap().unlocked_at,
        ts("2024-05-01T00:00:00Z")
    );
    // Base (v1) + 2 + 1 + 1, sin duplicar el 2301 ni robar el base 101.
    assert_eq!(detail.unlocks.len(), 5);
    assert!(
        detail
            .unlocks
            .iter()
            .all(|u| u.achievement.game == game_key("515"))
    );

    assert_eq!(
        detail.group_awards.get("set:21"),
        Some(&RaGameAward {
            kind: RaAwardKind::Mastered,
            at: ts("2024-03-02T10:00:00Z"),
        })
    );
    assert_eq!(detail.group_awards.get("set:22"), None);
    assert_eq!(
        detail.group_awards.get("set:23"),
        Some(&RaGameAward {
            kind: RaAwardKind::Completed,
            at: ts("2024-05-01T00:00:00Z"),
        })
    );
    assert_eq!(detail.group_awards.len(), 2);

    // Solo se piden desbloqueos de los subsets con progreso.
    let sets: Vec<_> = requests_to(&transport, V2_HOST, "/player-achievements")
        .iter()
        .map(|url| query(url, "filter[achievementSetId]").unwrap())
        .collect();
    assert_eq!(sets, ["21", "22", "23"]);
}

#[tokio::test]
async fn paginates_v2_resources_and_stops_on_repeated_pages() {
    let (c, transport) = routed(|url| {
        let page_number: i64 = query(url, "page[number]")
            .map(|p| p.parse().unwrap())
            .unwrap_or(0);
        match (url.host_str().unwrap(), last_segment(url).as_str()) {
            (V1_HOST, DETAIL) => ok(v1_detail("X", &[], None)),
            (V2_HOST, "7") => ok(v2_game(7, &[(70, Some("Bonus"), 6, "bonus")])),
            (V2_HOST, "achievements") => {
                let data: Vec<_> = (0..3)
                    .map(|i| v2_achievement(page_number * 10 + i, 70, i as i32, json!(0.1)))
                    .collect();
                ok(json!({
                    "data": data,
                    "meta": { "page": { "currentPage": page_number, "lastPage": 2 } },
                }))
            }
            // Sin `meta`: se sigue `links.next` hasta que falta.
            (V2_HOST, "player-achievement-sets") => ok(json!({
                "data": [v2_player_set(70, 2, None, None)],
                "links": { "next": (page_number < 3).then_some("https://api.retroachievements.org/v2/next") },
            })),
            // Servidor que ignora `page[number]`: repite la misma página para siempre.
            (V2_HOST, "player-achievements") => ok(json!({
                "data": [v2_player_achievement(10, Some("2024-01-01T00:00:00Z"), None)],
                "meta": { "page": { "currentPage": 1, "lastPage": 50 } },
            })),
            _ => panic!("ruta inesperada {url}"),
        }
    });
    let detail = c.fetch_game_detail(&game_key("7")).await.unwrap();
    assert_eq!(
        group_achievement_ids(&detail, "set:70"),
        ["10", "20", "11", "21", "12", "22"]
    );
    assert_eq!(detail.unlocks.len(), 1);

    let pages = |suffix: &str| -> Vec<String> {
        requests_to(&transport, V2_HOST, suffix)
            .iter()
            .map(|url| query(url, "page[number]").unwrap())
            .collect()
    };
    assert_eq!(pages("/achievements"), ["1", "2"]);
    // Las páginas 2 y 3 repiten el mismo conjunto: se corta en cuanto no aporta nada nuevo.
    assert_eq!(pages("/player-achievement-sets"), ["1", "2"]);
    assert_eq!(pages("/player-achievements"), ["1", "2"]);
}

#[tokio::test]
async fn v2_not_found_keeps_base_detail() {
    let (c, transport) = routed(|url| match url.host_str().unwrap() {
        V1_HOST => ok(v1_detail("X", &[101], None)),
        _ => not_found(),
    });
    let detail = c.fetch_game_detail(&game_key("1")).await.unwrap();
    assert_eq!(group_ids(&detail), [BASE_GROUP_ID]);
    assert_eq!(detail.achievements.len(), 1);
    assert_eq!(transport.requests().len(), 2);
}

#[tokio::test]
async fn v2_errors_are_mapped_without_leaking_secrets() {
    for (status, path) in [
        (401, "1"),
        (403, "1"),
        (401, "achievements"),
        (401, "player-achievement-sets"),
    ] {
        let (c, _) =
            routed(
                move |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
                    (V1_HOST, _) => ok(v1_detail("X", &[101], None)),
                    (V2_HOST, p) if p == path => (status, "{}".into()),
                    (V2_HOST, "1") => ok(v2_game(1, &[(20, Some("Bonus"), 6, "bonus")])),
                    _ => ok(page(Vec::new())),
                },
            );
        let err = c.fetch_game_detail(&game_key("1")).await.unwrap_err();
        assert!(
            matches!(err, ConnectorError::Unauthorized(_)),
            "{status} {path}: {err:?}"
        );
    }

    let transport = MockTransport::new(|request| {
        let url = request.url().unwrap();
        Ok(if url.host_str() == Some(V2_HOST) {
            MockReply::new(429, "{}").header("Retry-After", "12")
        } else {
            MockReply::new(200, v1_detail("X", &[], None).to_string())
        })
    });
    let c = RetroAchievementsConnector::new(ApiClient::new(Arc::new(transport)), USERNAME, API_KEY);
    assert_eq!(
        c.fetch_game_detail(&game_key("1")).await.unwrap_err(),
        ConnectorError::RateLimited {
            retry_after_seconds: Some(12)
        }
    );

    for body in [(500, "{}".to_owned()), (200, "no es json".to_owned())] {
        let (c, _) = routed(move |url| match url.host_str().unwrap() {
            V1_HOST => ok(v1_detail("X", &[], None)),
            _ => body.clone(),
        });
        let err = c.fetch_game_detail(&game_key("1")).await.unwrap_err();
        assert!(matches!(err, ConnectorError::Unexpected(_)));
        for rendered in [err.to_string(), format!("{err:?}"), format!("{c:?}")] {
            assert!(!rendered.contains(API_KEY), "{rendered}");
            assert!(!rendered.contains(USERNAME), "{rendered}");
        }
    }
}

fn completion(results: Vec<Value>) -> Value {
    let total = results.len();
    json!({ "Count": total, "Total": total, "Results": results })
}

fn completion_entry(
    id: i64,
    title: &str,
    awarded: i32,
    possible: i32,
    date: &str,
    award: Option<(&str, &str)>,
) -> Value {
    json!({
        "GameID": id, "Title": title, "ConsoleName": "Game Boy Advance",
        "ImageIcon": format!("/Images/{id}.png"),
        "NumAwarded": awarded, "MaxPossible": possible,
        "MostRecentAwardedDate": date,
        "HighestAwardKind": award.map(|a| a.0),
        "HighestAwardDate": award.map(|a| a.1),
    })
}

/// Pokémon Emerald con dos subsets jugados (uno solo en «jugados recientemente»).
#[tokio::test]
async fn subsets_fold_into_existing_parent_and_keep_v1_awards() {
    let (c, transport) = routed(|url| {
        let path = last_segment(url);
        match (url.host_str().unwrap(), path.as_str()) {
            (V1_HOST, COMPLETION) => ok(completion(vec![
                completion_entry(
                    28036,
                    "Pokémon Emerald [Subset - Specialty]",
                    6,
                    6,
                    "2024-06-01 00:00:00",
                    Some(("mastered", "2024-06-01 00:00:00")),
                ),
                completion_entry(
                    515,
                    "Pokémon Emerald",
                    10,
                    100,
                    "2024-01-01 00:00:00",
                    Some(("beaten-hardcore", "2024-01-01 00:00:00")),
                ),
                completion_entry(99, "Otro juego", 1, 10, "2023-01-01 00:00:00", None),
            ])),
            (V1_HOST, RECENT) if query(url, "o").as_deref() == Some("0") => ok(json!([
                {
                    "GameID": 28037, "Title": "Pokémon Emerald [Subset - Exclusive]",
                    "LastPlayed": "2024-07-01 12:00:00",
                    "NumPossibleAchievements": 5, "NumAchieved": 0,
                },
                { "GameID": 515, "Title": "Pokémon Emerald", "LastPlayed": "2024-02-01 00:00:00" },
            ])),
            (V1_HOST, RECENT) => ok(json!([])),
            (V1_HOST, DETAIL) => match query(url, "g").unwrap().as_str() {
                "28036" | "28037" => ok(v1_detail("subset", &[], Some(515))),
                "515" => ok(v1_detail("Pokémon Emerald", &[101], None)),
                other => panic!("juego inesperado {other}"),
            },
            (V2_HOST, "515") => ok(v2_game(
                515,
                &[
                    (10, None, 1, "core"),
                    (21, Some("Specialty"), 6, "specialty"),
                ],
            )),
            (V2_HOST, "achievements") => ok(page(
                (1..=6)
                    .map(|i| v2_achievement(2100 + i, 21, 0, json!(0.1)))
                    .collect(),
            )),
            // Maestría revisada: la API v2 ya no da el conjunto por completado.
            (V2_HOST, "player-achievement-sets") => {
                ok(page(vec![v2_player_set(21, 6, None, None)]))
            }
            (V2_HOST, "player-achievements") => ok(page(Vec::new())),
            _ => panic!("ruta inesperada {url}"),
        }
    });
    let games = c.fetch_games().await.unwrap();
    let ids: Vec<_> = games
        .iter()
        .map(|g| g.game.key.external_id.as_str())
        .collect();
    assert_eq!(ids, ["515", "99"]);

    let emerald = &games[0];
    assert_eq!(emerald.game.title, "Pokémon Emerald");
    assert_eq!(emerald.earned, Some(10 + 6));
    assert_eq!(emerald.total, Some(100 + 6 + 5));
    // La actividad sube a la del subset jugado más tarde.
    assert_eq!(emerald.last_activity_at, Some(ts("2024-07-01T12:00:00Z")));
    assert_eq!(emerald.game.last_played_at, emerald.last_activity_at);
    // El premio del juego es el del conjunto base, nunca el del subset.
    assert_eq!(
        emerald.ra_award,
        Some(RaGameAward {
            kind: RaAwardKind::BeatenHardcore,
            at: ts("2024-01-01T00:00:00Z"),
        })
    );
    assert_eq!(emerald.merged_external_ids, ["28036", "28037"]);
    assert!(games[1].merged_external_ids.is_empty());

    // Una consulta v1 por subset; el juego padre ya estaba en el historial.
    let details: Vec<_> = requests_to(&transport, V1_HOST, DETAIL)
        .iter()
        .map(|url| query(url, "g").unwrap())
        .collect();
    assert_eq!(details, ["28036", "28037"]);

    let detail = c.fetch_game_detail(&game_key("515")).await.unwrap();
    assert_eq!(
        detail.group_awards.get("set:21"),
        Some(&RaGameAward {
            kind: RaAwardKind::Mastered,
            at: ts("2024-06-01T00:00:00Z"),
        })
    );
    // La v2 sí informa desbloqueos en el subset: se piden solo para ese conjunto.
    let sets: Vec<_> = requests_to(&transport, V2_HOST, "/player-achievements")
        .iter()
        .map(|url| query(url, "filter[achievementSetId]").unwrap())
        .collect();
    assert_eq!(sets, ["21"]);
}

#[tokio::test]
async fn orphan_subsets_create_their_parent_once() {
    let (c, transport) = routed(|url| {
        let path = last_segment(url);
        match (url.host_str().unwrap(), path.as_str()) {
            (V1_HOST, COMPLETION) => ok(completion(vec![
                completion_entry(
                    30001,
                    "Kirby: Nightmare in Dream Land [Subset - Bonus]",
                    2,
                    10,
                    "2024-05-01 00:00:00",
                    Some(("completed", "2024-05-01 00:00:00")),
                ),
                completion_entry(
                    30002,
                    "Kirby: Nightmare in Dream Land [SUBSET - Challenge]",
                    1,
                    3,
                    "2024-04-01 00:00:00",
                    None,
                ),
            ])),
            (V1_HOST, RECENT) => ok(json!([])),
            (V1_HOST, DETAIL) => match query(url, "g").unwrap().as_str() {
                "30001" | "30002" => ok(v1_detail("subset", &[], Some(1))),
                "1" => {
                    let mut parent =
                        v1_detail("Kirby: Nightmare in Dream Land", &[101, 102, 103], None);
                    parent["NumAchievements"] = json!(3);
                    parent["NumAwardedToUser"] = json!(1);
                    parent["HighestAwardKind"] = json!(null);
                    ok(parent)
                }
                other => panic!("juego inesperado {other}"),
            },
            _ => panic!("ruta inesperada {url}"),
        }
    });
    let games = c.fetch_games().await.unwrap();
    assert_eq!(games.len(), 1);
    let kirby = &games[0];
    assert_eq!(kirby.game.key, game_key("1"));
    assert_eq!(kirby.game.title, "Kirby: Nightmare in Dream Land");
    assert_eq!(kirby.game.sub_platform.as_deref(), Some("Game Boy Advance"));
    assert_eq!(
        kirby.game.icon_url.as_deref(),
        Some("https://media.retroachievements.org/Images/000001.png")
    );
    assert_eq!(
        kirby.game.cover_url.as_deref(),
        Some("https://media.retroachievements.org/Images/000002.png")
    );
    assert_eq!(kirby.earned, Some(1 + 2 + 1));
    assert_eq!(kirby.total, Some(3 + 10 + 3));
    assert_eq!(kirby.ra_award, None);
    assert_eq!(kirby.last_activity_at, Some(ts("2024-05-01T00:00:00Z")));
    assert_eq!(kirby.game.last_played_at, kirby.last_activity_at);
    assert_eq!(kirby.merged_external_ids, ["30001", "30002"]);

    let details: Vec<_> = requests_to(&transport, V1_HOST, DETAIL)
        .iter()
        .map(|url| query(url, "g").unwrap())
        .collect();
    assert_eq!(details, ["30001", "1", "30002"]);
}

#[tokio::test]
async fn subsets_without_parent_stay_standalone() {
    let (c, _) = routed(
        |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
            (V1_HOST, COMPLETION) => ok(completion(vec![
                completion_entry(
                    40001,
                    "Juego [Subset - Bonus]",
                    1,
                    5,
                    "2024-01-01 00:00:00",
                    None,
                ),
                completion_entry(
                    40002,
                    "Juego [Subset - Roto]",
                    1,
                    5,
                    "2024-01-01 00:00:00",
                    None,
                ),
                completion_entry(
                    40003,
                    "Juego [Subset - Raro]",
                    1,
                    5,
                    "2024-01-01 00:00:00",
                    None,
                ),
            ])),
            (V1_HOST, RECENT) => ok(json!([])),
            (V1_HOST, DETAIL) => match query(url, "g").unwrap().as_str() {
                "40001" => ok(v1_detail("x", &[], None)),
                "40002" => (500, "{}".into()),
                // Se apunta a sí mismo: no es un padre válido.
                "40003" => ok(v1_detail("x", &[], Some(40003))),
                other => panic!("juego inesperado {other}"),
            },
            _ => panic!("ruta inesperada {url}"),
        },
    );
    let games = c.fetch_games().await.unwrap();
    let ids: Vec<_> = games
        .iter()
        .map(|g| g.game.key.external_id.as_str())
        .collect();
    assert_eq!(ids, ["40001", "40002", "40003"]);
    assert!(games.iter().all(|g| g.merged_external_ids.is_empty()));
}

#[tokio::test]
async fn subset_lookup_propagates_auth_errors() {
    let (c, _) = routed(
        |url| match (url.host_str().unwrap(), last_segment(url).as_str()) {
            (V1_HOST, COMPLETION) => ok(completion(vec![completion_entry(
                40001,
                "Juego [Subset - Bonus]",
                1,
                5,
                "2024-01-01 00:00:00",
                None,
            )])),
            (V1_HOST, RECENT) => ok(json!([])),
            (V1_HOST, DETAIL) => (401, "{}".into()),
            _ => panic!("ruta inesperada {url}"),
        },
    );
    assert!(matches!(
        c.fetch_games().await.unwrap_err(),
        ConnectorError::Unauthorized(_)
    ));
}
