#![allow(clippy::unwrap_used)]

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use logros_connector_psn::{
    MemoryPsnTitleMapStore, MemoryPsnTokenStore, PSN_SESSION_SAVE_MESSAGE, PsnConnector,
    PsnTitleMapStore, PsnTokenStore, PsnTokens,
};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{
    BASE_GROUP_ID, ConnectorError, GameKey, Platform, PlatformConnector, Tier, Timestamp,
    TokenSaveError, UNKNOWN_UNLOCK_TIME,
};

const GAMELIST_PATH: &str = "/gamelist/v2/users/me/titles";
const TITLE_MAP_PATH: &str = "/users/me/titles/trophyTitles";

fn key(id: &str) -> GameKey {
    GameKey {
        platform: Platform::Psn,
        external_id: id.into(),
    }
}

fn astro() -> GameKey {
    key("NPWR22810_00")
}

fn valid_tokens() -> PsnTokens {
    PsnTokens {
        access_token: "ACCESS".into(),
        access_expires_at: 1_000_000 + 3_600_000,
        refresh_token: "REFRESH".into(),
        refresh_expires_at: 1_000_000 + 99_000_000,
    }
}

fn is_user_path(path: &str) -> bool {
    path.contains("/users/me/npCommunicationIds/")
}

fn query(request: &HttpRequest, name: &str) -> Option<String> {
    request
        .url()?
        .query_pairs()
        .find_map(|(key, value)| (key == name).then(|| value.into_owned()))
}

fn default_handler(req: &HttpRequest) -> MockReply {
    let url = req.url().unwrap();
    let path = url.path();
    let file = if path.ends_with(GAMELIST_PATH) {
        "played_titles.json"
    } else if path.ends_with(TITLE_MAP_PATH) {
        "title_map.json"
    } else if path.ends_with("/users/me/trophyTitles") {
        if query(req, "offset").as_deref() == Some("0") {
            "trophy_titles_1.json"
        } else {
            "trophy_titles_2.json"
        }
    } else if path.ends_with("/trophyGroups") {
        "title_groups.json"
    } else if is_user_path(path) {
        "earned_trophies.json"
    } else if path.ends_with("/trophyGroups/all/trophies") {
        "title_trophies.json"
    } else {
        return MockReply::new(404, "");
    };
    MockReply::new(200, fixture(&format!("psn/{file}"))).header("Content-Type", "application/json")
}

fn connector_with_store(
    store: Arc<dyn PsnTokenStore>,
    titles: Arc<dyn PsnTitleMapStore>,
    handler: impl Fn(&HttpRequest) -> MockReply + Send + Sync + 'static,
) -> (PsnConnector, MockTransport) {
    let transport = MockTransport::new(move |request| Ok(handler(request)));
    let connector = PsnConnector::new(
        ApiClient::new(Arc::new(transport.clone())),
        store,
        titles,
        Arc::new(ManualClock::new(1_000_000)),
    );
    (connector, transport)
}

fn connector(
    handler: impl Fn(&HttpRequest) -> MockReply + Send + Sync + 'static,
) -> (PsnConnector, MockTransport) {
    connector_with_store(
        Arc::new(MemoryPsnTokenStore::new(Some(valid_tokens()))),
        Arc::new(MemoryPsnTitleMapStore::default()),
        handler,
    )
}

#[tokio::test]
async fn paginates_titles() {
    let (c, transport) = connector(default_handler);
    let games = c.fetch_games().await.unwrap();
    let requests = transport.requests();
    let seen: Vec<_> = requests
        .iter()
        .filter(|req| {
            req.url()
                .unwrap()
                .path()
                .ends_with("/users/me/trophyTitles")
        })
        .collect();
    assert_eq!(games.len(), 2);
    assert_eq!(
        seen.iter()
            .map(|req| query(req, "offset").unwrap())
            .collect::<Vec<_>>(),
        ["0", "1"]
    );
    assert!(
        seen.iter()
            .all(|req| query(req, "limit").as_deref() == Some("800"))
    );
    let a = &games[0];
    assert_eq!(a.game.key, astro());
    assert_eq!(a.game.title, "Astro Bot");
    assert_eq!(
        a.game.cover_url.as_deref(),
        Some("https://image.api.playstation.com/astro.png")
    );
    assert_eq!(
        a.game.icon_url.as_deref(),
        Some("https://image.api.playstation.com/astro.png")
    );
    assert_eq!(a.game.sub_platform.as_deref(), Some("PS5"));
    assert_eq!(a.earned, Some(24));
    assert_eq!(a.total, Some(52));
    assert_eq!(
        a.last_activity_at,
        Some("2025-03-14T21:07:44Z".parse::<Timestamp>().unwrap())
    );
    assert_eq!(a.last_activity_at, a.game.last_played_at);
    assert_eq!(a.ra_award, None);
    assert_eq!(seen[0].header_value("Accept-Language"), Some("es-419"));
}

#[tokio::test]
async fn fetch_games_sets_psn_playtime_from_gamelist() {
    let (c, transport) = connector(default_handler);
    let games = c.fetch_games().await.unwrap();
    let minutes: HashMap<_, _> = games
        .iter()
        .map(|summary| (&summary.game.key, summary.game.playtime_minutes))
        .collect();
    assert_eq!(minutes[&astro()], Some(705));
    assert_eq!(minutes[&key("NPWR10000_00")], None);

    let requests = transport.requests();
    let gamelist = requests
        .iter()
        .find(|req| req.url().unwrap().path().ends_with(GAMELIST_PATH))
        .unwrap();
    assert_eq!(
        query(gamelist, "categories").as_deref(),
        Some("ps4_game,ps5_native_game")
    );
    assert_eq!(query(gamelist, "limit").as_deref(), Some("200"));
    assert_eq!(query(gamelist, "offset").as_deref(), Some("0"));
    assert_eq!(gamelist.header_value("Accept-Language"), None);
    assert_eq!(
        gamelist.header_value("Authorization"),
        Some("Bearer ACCESS")
    );
}

#[tokio::test]
async fn fetch_games_survives_playtime_failures() {
    for (path, status) in [(GAMELIST_PATH, 403), (TITLE_MAP_PATH, 500)] {
        let (c, transport) = connector(move |req| {
            if req.url().unwrap().path().ends_with(path) {
                MockReply::new(status, "")
            } else {
                default_handler(req)
            }
        });
        let games = c.fetch_games().await.unwrap();
        assert_eq!(games.len(), 2);
        assert!(
            games
                .iter()
                .all(|summary| summary.game.playtime_minutes.is_none())
        );
        assert!(
            transport
                .requests()
                .iter()
                .any(|req| req.url().unwrap().path().ends_with(path))
        );
    }
}

fn gamelist_paginado(req: &HttpRequest) -> MockReply {
    if query(req, "offset").as_deref() == Some("0") {
        let mut page: serde_json::Value =
            serde_json::from_str(&fixture("psn/played_titles.json")).unwrap();
        page["nextOffset"] = 4.into();
        page["totalItemCount"] = 6.into();
        MockReply::new(200, page.to_string())
    } else {
        MockReply::new(
            200,
            r#"{"titles":[{"titleId":"CUSA06666_00","playDuration":"PT2H"},{"titleId":"CUSA08888_00","playDuration":"PT3H"}],"totalItemCount":6}"#,
        )
    }
}

#[tokio::test]
async fn fetch_games_only_maps_unknown_title_ids() {
    let expected = HashMap::from([
        ("PPSA01234_00".into(), vec!["NPWR22810_00".into()]),
        ("CUSA05555_00".into(), vec!["NPWR22810_00".into()]),
        (
            "CUSA02320_00".into(),
            vec!["NPWR09799_00".into(), "NPWR10000_00".into()],
        ),
        ("CUSA07777_00".into(), vec![]),
        ("CUSA06666_00".into(), vec![]),
        ("CUSA08888_00".into(), vec![]),
    ]);
    for initial in [HashMap::new(), expected.clone()] {
        let expected_requests = if initial.is_empty() { 2 } else { 0 };
        let titles = Arc::new(MemoryPsnTitleMapStore::new(initial));
        let (c, transport) = connector_with_store(
            Arc::new(MemoryPsnTokenStore::new(Some(valid_tokens()))),
            titles.clone(),
            |req| {
                if req.url().unwrap().path().ends_with(GAMELIST_PATH) {
                    gamelist_paginado(req)
                } else {
                    default_handler(req)
                }
            },
        );
        let games = c.fetch_games().await.unwrap();
        assert_eq!(games[0].game.playtime_minutes, Some(705));
        let requests = transport.requests();
        let offsets: Vec<_> = requests
            .iter()
            .filter(|req| req.url().unwrap().path().ends_with(GAMELIST_PATH))
            .map(|req| query(req, "offset").unwrap())
            .collect();
        assert_eq!(offsets, ["0", "4"]);
        let batches: Vec<_> = requests
            .iter()
            .filter_map(|req| query(req, "npTitleIds"))
            .collect();
        assert_eq!(batches.len(), expected_requests);
        if expected_requests > 0 {
            assert!(batches.iter().all(|ids| ids.split(',').count() <= 5));
            let mut ids: Vec<_> = batches.iter().flat_map(|ids| ids.split(',')).collect();
            ids.sort_unstable();
            let mut expected_ids: Vec<_> = expected.keys().map(String::as_str).collect();
            expected_ids.sort_unstable();
            assert_eq!(ids, expected_ids);
        }
        assert_eq!(titles.load().await, expected);
    }
}

#[tokio::test]
async fn conserva_el_mapa_del_primer_lote_si_falla_el_segundo() {
    let titles = Arc::new(MemoryPsnTitleMapStore::default());
    let (c, transport) = connector_with_store(
        Arc::new(MemoryPsnTokenStore::new(Some(valid_tokens()))),
        titles.clone(),
        |req| {
            let url = req.url().unwrap();
            if url.path().ends_with(GAMELIST_PATH) {
                return gamelist_paginado(req);
            }
            if query(req, "npTitleIds").is_some_and(|ids| ids.split(',').count() < 5) {
                return MockReply::new(500, "");
            }
            default_handler(req)
        },
    );
    let games = c.fetch_games().await.unwrap();
    assert_eq!(games.len(), 2);
    assert_eq!(games[0].game.playtime_minutes, Some(705));
    assert_eq!(games[1].game.playtime_minutes, None);

    let requests = transport.requests();
    let batches: Vec<_> = requests
        .iter()
        .filter_map(|req| query(req, "npTitleIds"))
        .collect();
    assert_eq!(batches.len(), 2);
    let saved = titles.load().await;
    assert_eq!(saved.len(), 5);
    assert!(batches[0].split(',').all(|id| saved.contains_key(id)));
    assert!(!saved.contains_key(&batches[1]));
}

#[tokio::test]
async fn usa_el_mapa_conocido_y_solo_detiene_los_lotes_ante_errores_de_acceso() {
    for (status, lotes, minutos) in [(400, 2, 705), (403, 1, 630), (429, 1, 630)] {
        let titles = Arc::new(MemoryPsnTitleMapStore::new(HashMap::from([(
            "PPSA01234_00".into(),
            vec![astro().external_id],
        )])));
        let (c, transport) = connector_with_store(
            Arc::new(MemoryPsnTokenStore::new(Some(valid_tokens()))),
            titles.clone(),
            move |req| {
                if req.url().unwrap().path().ends_with(GAMELIST_PATH) {
                    return MockReply::new(
                        200,
                        r#"{"titles":[{"titleId":"PPSA01234_00","playDuration":"PT10H30M"},
                            {"titleId":"A"},{"titleId":"B"},{"titleId":"C"},{"titleId":"D"},
                            {"titleId":"E"},{"titleId":"CUSA05555_00","playDuration":"PT1H15M"}]}"#,
                    );
                }
                if query(req, "npTitleIds").as_deref() == Some("A,B,C,D,E") {
                    return MockReply::new(status, "");
                }
                default_handler(req)
            },
        );

        let games = c.fetch_games().await.unwrap();
        assert_eq!(games[0].game.playtime_minutes, Some(minutos), "{status}");
        let requests = transport.requests();
        let batches: Vec<_> = requests
            .iter()
            .filter_map(|req| query(req, "npTitleIds"))
            .collect();
        assert_eq!(batches.len(), lotes, "{status}");
        assert_eq!(titles.load().await.len(), lotes, "{status}");
    }
}

#[tokio::test]
async fn descarta_titulos_sin_id_sin_perder_las_horas_de_la_pagina() {
    let (c, _) = connector(|req| {
        if req.url().unwrap().path().ends_with(GAMELIST_PATH) {
            return MockReply::new(
                200,
                r#"{"titles":[{"playDuration":"PT5H"},{"titleId":"PPSA01234_00","playDuration":"PT2H"}]}"#,
            );
        }
        default_handler(req)
    });

    let games = c.fetch_games().await.unwrap();
    assert_eq!(games[0].game.playtime_minutes, Some(120));
}

#[tokio::test]
async fn tolera_entradas_del_mapa_sin_trofeos_y_objetos_invalidos() {
    let (c, _) = connector(|req| {
        if req.url().unwrap().path().ends_with(TITLE_MAP_PATH) {
            return MockReply::new(
                200,
                r#"{"titles":[
                    {"npTitleId":"CUSA07777_00"},
                    {"trophyTitles":[]},
                    {"npTitleId":"PPSA01234_00","trophyTitles":[{},{"npCommunicationId":"NPWR22810_00"}]}
                ]}"#,
            );
        }
        default_handler(req)
    });

    let games = c.fetch_games().await.unwrap();
    assert_eq!(games[0].game.playtime_minutes, Some(630));
}

#[tokio::test]
async fn cuenta_una_vez_un_titulo_repetido_entre_paginas() {
    let (c, _) = connector(|req| {
        if req.url().unwrap().path().ends_with(GAMELIST_PATH) {
            if query(req, "offset").as_deref() == Some("4") {
                return MockReply::new(
                    200,
                    r#"{"titles":[{"titleId":"PPSA01234_00","playDuration":"PT10H30M"}]}"#,
                );
            }
            return gamelist_paginado(req);
        }
        default_handler(req)
    });

    let games = c.fetch_games().await.unwrap();
    assert_eq!(games[0].game.playtime_minutes, Some(705));
}

#[tokio::test]
async fn multi_platform_string_kept() {
    let (c, _) = connector(default_handler);
    let games = c.fetch_games().await.unwrap();
    assert_eq!(games[1].game.sub_platform.as_deref(), Some("PS4,PS5"));
}

#[tokio::test]
async fn ps5_uses_trophy2_and_ps4_uses_trophy() {
    let (c, transport) = connector(default_handler);
    c.fetch_games().await.unwrap();
    let start = transport.requests().len();
    c.fetch_game_detail(&astro()).await.unwrap();
    c.fetch_game_detail(&key("NPWR10000_00")).await.unwrap();
    let requests = transport.requests();
    let seen = &requests[start..];
    assert_eq!(seen.len(), 6);
    assert!(
        seen[..3]
            .iter()
            .all(|req| query(req, "npServiceName").as_deref() == Some("trophy2"))
    );
    assert!(
        seen[3..]
            .iter()
            .all(|req| query(req, "npServiceName").as_deref() == Some("trophy"))
    );
    assert!(
        seen.iter()
            .all(|req| req.header_value("Accept-Language") == Some("es-419"))
    );
}

#[tokio::test]
async fn splits_base_and_dlc_groups() {
    let (c, _) = connector(default_handler);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&astro()).await.unwrap();
    assert_eq!(d.game.title, "Astro Bot");
    assert_eq!(
        d.groups
            .iter()
            .map(|g| g.group_id.as_str())
            .collect::<Vec<_>>(),
        [BASE_GROUP_ID, "001", "002"]
    );
    assert_eq!(
        d.groups.iter().map(|g| g.is_base).collect::<Vec<_>>(),
        [true, false, false]
    );
    assert_eq!(d.groups[0].name, "Juego base");
    assert_eq!(d.groups[1].name, "Pack de Desafíos");
    let mut by_group = HashMap::<_, Vec<_>>::new();
    for a in &d.achievements {
        by_group
            .entry(a.group_id.as_str())
            .or_default()
            .push(a.key.external_id.as_str());
    }
    assert_eq!(by_group[BASE_GROUP_ID], ["0", "1", "2"]);
    assert_eq!(by_group["001"], ["3"]);
    assert_eq!(by_group["002"], ["4"]);
    assert_eq!(
        d.unlocks
            .iter()
            .map(|u| u.achievement.external_id.as_str())
            .collect::<HashSet<_>>(),
        HashSet::from(["1", "3", "4"])
    );
}

#[tokio::test]
async fn maps_tiers_rarity_hidden_and_unlock_times() {
    let (c, _) = connector(default_handler);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&astro()).await.unwrap();
    let a: HashMap<_, _> = d
        .achievements
        .iter()
        .map(|a| (a.key.external_id.as_str(), a))
        .collect();
    assert_eq!(a["0"].tier, Some(Tier::Platinum));
    assert_eq!(a["1"].tier, Some(Tier::Bronze));
    assert_eq!(a["2"].tier, Some(Tier::Silver));
    assert_eq!(a["4"].tier, Some(Tier::Gold));
    assert_eq!(a["0"].points, None);
    assert_eq!(a["0"].global_rarity_percent, Some(3.2));
    assert_eq!(a["1"].global_rarity_percent, Some(85.4));
    assert_eq!(a["2"].global_rarity_percent, Some(12.0));
    assert!(a["2"].hidden);
    assert!(!a["1"].hidden);
    assert_eq!(a["2"].description, "");
    assert_eq!(a["1"].description, "Empieza");
    assert_eq!(a["1"].icon_url.as_deref(), Some("https://x/1.png"));
    assert_eq!(a["1"].display_order, 1);
    assert_eq!(a["1"].key.game, astro());
    let u: HashMap<_, _> = d
        .unlocks
        .iter()
        .map(|u| (u.achievement.external_id.as_str(), u))
        .collect();
    assert_eq!(
        u["1"].unlocked_at,
        "2025-03-01T18:22:10Z".parse::<Timestamp>().unwrap()
    );
    assert_eq!(u["1"].hardcore_at, None);
    assert_eq!(
        u["4"].unlocked_at,
        "2025-03-05T10:00:00Z".parse::<Timestamp>().unwrap()
    );
}

#[tokio::test]
async fn earned_without_date_uses_unknown_unlock_time() {
    let (c, _) = connector(default_handler);
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&astro()).await.unwrap();
    let u = d
        .unlocks
        .iter()
        .find(|u| u.achievement.external_id == "3")
        .unwrap();
    assert_eq!(u.unlocked_at, UNKNOWN_UNLOCK_TIME);
}

fn groups_reply(status: u16, body: &'static str) -> impl Fn(&HttpRequest) -> MockReply {
    move |req| {
        if req.url().unwrap().path().ends_with("/trophyGroups") {
            MockReply::new(status, body)
        } else {
            default_handler(req)
        }
    }
}

#[tokio::test]
async fn empty_or_missing_groups_fall_back_to_single_base_group() {
    let (empty, _) = connector(groups_reply(200, r#"{"trophyGroups":[]}"#));
    empty.fetch_games().await.unwrap();
    let d = empty.fetch_game_detail(&astro()).await.unwrap();
    assert_eq!(d.groups.len(), 1);
    assert_eq!(d.groups[0].group_id, BASE_GROUP_ID);
    assert!(d.groups[0].is_base);
    assert_eq!(d.achievements.len(), 5);
    assert!(d.achievements.iter().all(|a| a.group_id == BASE_GROUP_ID));
    assert_eq!(d.unlocks.len(), 3);

    let (not_found, _) = connector(groups_reply(404, ""));
    not_found.fetch_games().await.unwrap();
    assert_eq!(
        not_found
            .fetch_game_detail(&astro())
            .await
            .unwrap()
            .groups
            .len(),
        1
    );
}

#[tokio::test]
async fn groups_server_error_or_bad_body_is_unexpected_not_flattened() {
    for (status, body) in [
        (500, ""),
        (200, "no es json"),
        (200, "[]"),
        (200, r#"{"trophyGroups":[[]]}"#),
    ] {
        let (c, _) = connector(groups_reply(status, body));
        c.fetch_games().await.unwrap();
        assert!(matches!(
            c.fetch_game_detail(&astro()).await,
            Err(ConnectorError::Unexpected(_))
        ));
    }
}

#[tokio::test]
async fn failed_token_save_during_detail_is_unauthorized() {
    struct FailingStore(Mutex<PsnTokens>);
    #[async_trait]
    impl PsnTokenStore for FailingStore {
        async fn load(&self) -> Option<PsnTokens> {
            Some(self.0.lock().unwrap().clone())
        }
        async fn save(&self, _: PsnTokens) -> Result<(), TokenSaveError> {
            Err(TokenSaveError)
        }
    }

    let store = Arc::new(FailingStore(Mutex::new(valid_tokens())));
    let (c, _) = connector_with_store(
        store.clone(),
        Arc::new(MemoryPsnTitleMapStore::default()),
        |req| {
            if req.url().unwrap().path().ends_with("/token") {
                MockReply::new(200, fixture("psn/tokens.json"))
            } else {
                default_handler(req)
            }
        },
    );
    c.fetch_games().await.unwrap();
    *store.0.lock().unwrap() = PsnTokens {
        access_token: "OLD-ACCESS".into(),
        access_expires_at: 1_030_000,
        refresh_token: "OLD-REFRESH".into(),
        refresh_expires_at: 99_000_000,
    };
    let error = c.fetch_game_detail(&astro()).await.unwrap_err();
    assert_eq!(
        error,
        ConnectorError::Unauthorized(PSN_SESSION_SAVE_MESSAGE.into())
    );
    for secret in [
        "OLD-ACCESS",
        "OLD-REFRESH",
        "ACCESS-TOKEN-1",
        "REFRESH-TOKEN-1",
    ] {
        assert!(!error.to_string().contains(secret));
    }
}

#[tokio::test]
async fn groups_rate_limit_and_unauthorized_propagate() {
    let (c, _) = connector(groups_reply(429, ""));
    c.fetch_games().await.unwrap();
    assert!(matches!(
        c.fetch_game_detail(&astro()).await,
        Err(ConnectorError::RateLimited { .. })
    ));
    let (c, _) = connector(groups_reply(403, ""));
    c.fetch_games().await.unwrap();
    assert!(matches!(
        c.fetch_game_detail(&astro()).await,
        Err(ConnectorError::Unauthorized(_))
    ));
}

#[tokio::test]
async fn rate_limit_on_detail_propagates() {
    for on_user_path in [true, false] {
        let (c, _) = connector(move |req| {
            let url = req.url().unwrap();
            let path = url.path();
            if path.ends_with("/trophyGroups/all/trophies") && is_user_path(path) == on_user_path {
                MockReply::new(429, "")
            } else {
                default_handler(req)
            }
        });
        c.fetch_games().await.unwrap();
        assert!(matches!(
            c.fetch_game_detail(&astro()).await,
            Err(ConnectorError::RateLimited { .. })
        ));
    }
}

#[tokio::test]
async fn unknown_title_is_unexpected() {
    let (c, _) = connector(default_handler);
    let expected = ConnectorError::Unexpected("PSN: juego sin datos de servicio".into());
    assert_eq!(c.fetch_game_detail(&astro()).await.unwrap_err(), expected);
    c.fetch_games().await.unwrap();
    assert_eq!(
        c.fetch_game_detail(&key("NOPE")).await.unwrap_err(),
        expected
    );
}

#[tokio::test]
async fn follows_next_offset_on_trophies() {
    let (c, _) = connector(|req| {
        let url = req.url().unwrap();
        let path = url.path();
        if path.ends_with("/trophyGroups/all/trophies") && !is_user_path(path) {
            let body = if query(req, "offset").is_none() {
                r#"{"trophies":[{"trophyId":0,"trophyType":"gold","trophyName":"A","trophyGroupId":"default","trophyHidden":"true"}],"nextOffset":1,"totalItemCount":2}"#
            } else {
                r#"{"trophies":[{"trophyId":1,"trophyType":"bronze","trophyName":"B","trophyGroupId":"default"}],"totalItemCount":2}"#
            };
            MockReply::new(200, body)
        } else {
            default_handler(req)
        }
    });
    c.fetch_games().await.unwrap();
    let d = c.fetch_game_detail(&astro()).await.unwrap();
    assert!(d.achievements[0].hidden);
    assert_eq!(
        d.achievements
            .iter()
            .map(|a| a.key.external_id.as_str())
            .collect::<Vec<_>>(),
        ["0", "1"]
    );
}
