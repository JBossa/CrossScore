#![allow(clippy::unwrap_used)]

use std::sync::Arc;

use logros_connector_steam::{
    BORROWED_RESCAN_MS, BorrowedCache, BorrowedGame, MemorySteamBorrowedStore, SteamConnector,
};
use logros_http::ApiClient;
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_model::{GameKey, GameSummary, PlatformConnector};

const STEAM_ID: &str = "76561197960287930";
const PRIMER_AMIGO: &str = "76561190000000001";
const SEGUNDO_AMIGO: &str = "76561190000000002";
const AHORA: i64 = 1_800_000_000_000;
const PROPIOS: &str = "GetOwnedGames";
const RECIENTES: &str = "GetRecentlyPlayedGames";
const AMIGOS: &str = "GetFriendList";
const LOGROS: &str = "GetTopAchievementsForGames";
const ESQUEMA: &str = "GetSchemaForGame";
const SIN_RECIENTES: &str = r#"{"response":{"total_count":0}}"#;

fn conector(
    alternativa: impl Fn(&str, Option<&str>) -> Option<MockReply> + Send + Sync + 'static,
) -> (SteamConnector, MockTransport) {
    let transporte = MockTransport::new(move |peticion| {
        let url = peticion.url().unwrap();
        let endpoint = url.path_segments().unwrap().nth(1).unwrap();
        let cuenta = url
            .query_pairs()
            .find_map(|(clave, valor)| (clave == "steamid").then_some(valor));
        Ok(alternativa(endpoint, cuenta.as_deref()).unwrap_or_else(|| {
            let archivo = match (endpoint, cuenta.as_deref()) {
                (PROPIOS, Some(STEAM_ID)) => "steam/owned_games.json",
                (PROPIOS, Some(PRIMER_AMIGO | SEGUNDO_AMIGO)) => "steam/friend_owned_games.json",
                (RECIENTES, Some(STEAM_ID)) => "steam/recently_played_borrowed.json",
                (AMIGOS, Some(STEAM_ID)) => "steam/friend_list.json",
                (LOGROS, Some(STEAM_ID)) => "steam/top_achievements.json",
                (ESQUEMA, _) => "steam/schema_no_achievements.json",
                _ => panic!("ruta inesperada: {endpoint}"),
            };
            MockReply::new(200, fixture(archivo))
        }))
    });
    let http = ApiClient::new(Arc::new(transporte.clone()));
    (
        SteamConnector::new(http, STEAM_ID, "clave-de-prueba"),
        transporte,
    )
}

fn con_almacen(
    conector: SteamConnector,
    inicial: Option<BorrowedCache>,
) -> (SteamConnector, Arc<MemorySteamBorrowedStore>) {
    let almacen = Arc::new(MemorySteamBorrowedStore::new(inicial));
    let conector = conector.with_borrowed(almacen.clone(), Arc::new(ManualClock::new(AHORA)));
    (conector, almacen)
}

fn cache(anterior: i64) -> BorrowedCache {
    BorrowedCache {
        steam_id: STEAM_ID.into(),
        scanned_at_ms: Some(anterior),
        games: vec![BorrowedGame {
            app_id: 359870,
            name: Some("FINAL FANTASY X/X-2 HD Remaster".into()),
            icon_hash: Some("def".into()),
        }],
    }
}

fn cantidad(transporte: &MockTransport, endpoint: &str) -> usize {
    transporte
        .requests()
        .iter()
        .filter(|peticion| {
            peticion.url().unwrap().path_segments().unwrap().nth(1) == Some(endpoint)
        })
        .count()
}

fn juego<'a>(juegos: &'a [GameSummary], id: &str) -> &'a GameSummary {
    let mut coincidencias = juegos
        .iter()
        .filter(|juego| juego.game.key.external_id == id);
    let juego = coincidencias.next().unwrap();
    assert!(coincidencias.next().is_none());
    juego
}

#[tokio::test]
async fn sin_almacen_suma_recientes_no_propios() {
    let (conector, transporte) = conector(|_, _| None);
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 3);
    juego(&juegos, "620");
    juego(&juegos, "440");
    let reciente = juego(&juegos, "4108000");
    assert_eq!(reciente.game.title, "Machine Party");
    assert_eq!(reciente.game.playtime_minutes, Some(127));
    assert_eq!(reciente.game.last_played_at, None);
    assert_eq!(reciente.earned, None);
    assert_eq!(reciente.total, None);
    assert_eq!(
        reciente.game.icon_url.as_deref(),
        Some("https://shared.akamai.steamstatic.com/community_assets/images/apps/4108000/abc.jpg")
    );
    assert_eq!(
        reciente.game.cover_url.as_deref(),
        Some("https://cdn.cloudflare.steamstatic.com/steam/apps/4108000/library_600x900.jpg")
    );
    assert_eq!(cantidad(&transporte, AMIGOS), 0);
    assert_eq!(cantidad(&transporte, LOGROS), 0);
}

#[tokio::test]
async fn recorre_amigos_y_suma_prestados_con_logros() {
    let (conector, transporte) = conector(|_, _| None);
    let (conector, almacen) = con_almacen(conector, None);
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 4);
    juego(&juegos, "620");
    juego(&juegos, "440");
    let prestado = juego(&juegos, "359870");
    assert_eq!(prestado.game.title, "FINAL FANTASY X/X-2 HD Remaster");
    assert_eq!((prestado.earned, prestado.total), (Some(34), Some(69)));
    let reciente = juego(&juegos, "4108000");
    assert_eq!(reciente.game.playtime_minutes, Some(127));
    assert_eq!((reciente.earned, reciente.total), (Some(0), Some(15)));
    let solicitudes = transporte.requests();
    let lote = solicitudes
        .iter()
        .find(|peticion| peticion.url().unwrap().path().contains(LOGROS))
        .unwrap()
        .url()
        .unwrap();
    let mut ids: Vec<_> = lote
        .query_pairs()
        .filter_map(|(clave, valor)| clave.starts_with("appids[").then(|| valor.into_owned()))
        .collect();
    ids.sort_unstable();
    assert_eq!(ids, ["359870", "4108000"]);
    let cache = almacen.current().unwrap();
    assert_eq!(cache.steam_id, STEAM_ID);
    assert_eq!(cache.scanned_at_ms, Some(AHORA));
    let mut ids: Vec<_> = cache.games.iter().map(|juego| juego.app_id).collect();
    ids.sort_unstable();
    assert_eq!(ids, [359870, 4108000]);
    let detalle = conector
        .fetch_game_detail(&GameKey {
            platform: conector.platform(),
            external_id: "359870".into(),
        })
        .await
        .unwrap();
    assert_eq!(detalle.game.title, prestado.game.title);
}

#[tokio::test]
async fn no_repite_el_recorrido_antes_de_24_h() {
    let (conector, transporte) = conector(|_, _| None);
    let anterior = AHORA - 3_600_000;
    let (conector, almacen) = con_almacen(conector, Some(cache(anterior)));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "359870").earned, Some(34));
    assert_eq!(cantidad(&transporte, AMIGOS), 0);
    assert_eq!(cantidad(&transporte, LOGROS), 1);
    assert_eq!(almacen.current().unwrap().scanned_at_ms, Some(anterior));
}

#[tokio::test]
async fn repite_el_recorrido_a_las_24_h() {
    let (conector, transporte) = conector(|_, _| None);
    let (conector, almacen) = con_almacen(conector, Some(cache(AHORA - BORROWED_RESCAN_MS)));
    conector.fetch_games().await.unwrap();
    assert_eq!(cantidad(&transporte, AMIGOS), 1);
    assert_eq!(almacen.current().unwrap().scanned_at_ms, Some(AHORA));
}

#[tokio::test]
async fn amigo_privado_se_salta() {
    let (conector, transporte) = conector(|endpoint, cuenta| {
        (endpoint == PROPIOS && cuenta == Some(PRIMER_AMIGO))
            .then(|| MockReply::new(200, fixture("steam/owned_games_private.json")))
    });
    let (conector, _) = con_almacen(conector, None);
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "359870").earned, Some(34));
    assert_eq!(cantidad(&transporte, PROPIOS), 3);
}

#[tokio::test]
async fn fallo_de_lista_de_amigos_no_rompe_steam() {
    let (conector, _) =
        conector(|endpoint, _| (endpoint == AMIGOS).then(|| MockReply::new(500, "")));
    let (conector, almacen) = con_almacen(conector, None);
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 3);
    juego(&juegos, "620");
    juego(&juegos, "440");
    // Sin lista de amigos se siguen consultando los recientes no propios.
    assert_eq!(juego(&juegos, "4108000").total, Some(15));
    let guardada = almacen.current().unwrap();
    assert_eq!(guardada.scanned_at_ms, None);
    assert_eq!(guardada.games.len(), 1);
}

#[tokio::test]
async fn fallo_de_lista_de_amigos_conserva_la_cache_previa() {
    let (conector, _) =
        conector(|endpoint, _| (endpoint == AMIGOS).then(|| MockReply::new(500, "")));
    let inicial = cache(AHORA - BORROWED_RESCAN_MS);
    let (conector, almacen) = con_almacen(conector, Some(inicial.clone()));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 4);
    // Los prestados ya conocidos se siguen actualizando aunque falle la lista de amigos.
    assert_eq!(juego(&juegos, "359870").earned, Some(34));
    assert_eq!(juego(&juegos, "4108000").total, Some(15));
    let guardada = almacen.current().unwrap();
    assert_eq!(guardada.scanned_at_ms, inicial.scanned_at_ms);
    assert_eq!(guardada.games.len(), 2);
}

#[tokio::test]
async fn fallo_del_lote_conserva_la_cache() {
    let (conector, _) =
        conector(|endpoint, _| (endpoint == LOGROS).then(|| MockReply::new(500, "")));
    let inicial = cache(AHORA - BORROWED_RESCAN_MS);
    let (conector, almacen) = con_almacen(conector, Some(inicial.clone()));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 4);
    assert_eq!(juego(&juegos, "359870").earned, None);
    assert_eq!(juego(&juegos, "4108000").game.playtime_minutes, Some(127));
    assert_eq!(almacen.current(), Some(inicial));
}

#[tokio::test]
async fn juego_comprado_sale_una_vez() {
    let (conector, _) = conector(|_, _| None);
    let mut inicial = cache(AHORA);
    inicial.games.push(BorrowedGame {
        app_id: 620,
        name: None,
        icon_hash: None,
    });
    let (conector, almacen) = con_almacen(conector, Some(inicial));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "620").earned, None);
    assert!(
        almacen
            .current()
            .unwrap()
            .games
            .iter()
            .all(|juego| juego.app_id != 620)
    );
}

#[tokio::test]
async fn cache_de_otra_cuenta_se_ignora() {
    let (conector, transporte) = conector(|_, _| None);
    let inicial = BorrowedCache {
        steam_id: "76561190000000003".into(),
        scanned_at_ms: Some(AHORA),
        games: vec![BorrowedGame {
            app_id: 777777,
            name: None,
            icon_hash: None,
        }],
    };
    let (conector, almacen) = con_almacen(conector, Some(inicial));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(cantidad(&transporte, AMIGOS), 1);
    assert!(
        juegos
            .iter()
            .all(|juego| juego.game.key.external_id != "777777")
    );
    assert_eq!(almacen.current().unwrap().steam_id, STEAM_ID);
}

#[tokio::test]
async fn conserva_un_prestado_sin_logros_si_ya_estaba_en_cache() {
    let (conector, _) =
        conector(|endpoint, _| (endpoint == RECIENTES).then(|| MockReply::new(200, SIN_RECIENTES)));
    let mut inicial = cache(AHORA);
    inicial.games.push(BorrowedGame {
        app_id: 4108000,
        name: Some("Machine Party".into()),
        icon_hash: None,
    });
    let (conector, almacen) = con_almacen(conector, Some(inicial.clone()));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "4108000").earned, Some(0));
    assert_eq!(almacen.current(), Some(inicial));
}

#[tokio::test]
async fn excluye_un_candidato_nuevo_sin_logros_ni_juego_reciente() {
    let (conector, _) =
        conector(|endpoint, _| (endpoint == RECIENTES).then(|| MockReply::new(200, SIN_RECIENTES)));
    let (conector, _) = con_almacen(conector, None);
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juegos.len(), 3);
    assert_eq!(juego(&juegos, "359870").earned, Some(34));
}

#[tokio::test]
async fn un_403_de_recientes_o_del_lote_no_rompe_steam() {
    for ruta in [RECIENTES, LOGROS] {
        let (conector, _) =
            conector(move |endpoint, _| (endpoint == ruta).then(|| MockReply::new(403, "")));
        let (conector, _) = con_almacen(conector, Some(cache(AHORA)));
        let juegos = conector.fetch_games().await.unwrap();
        juego(&juegos, "620");
        juego(&juegos, "359870");
    }
}

#[tokio::test]
async fn el_dia_del_recorrido_tambien_consulta_la_cache() {
    // La caché tiene un juego que ya no está en ninguna biblioteca de amigo.
    let (conector, transporte) = conector(|endpoint, _| {
        (endpoint == LOGROS).then(|| {
            MockReply::new(
                200,
                r#"{"response":{"games":[{"appid":77,"total_achievements":3,"achievements":[{"name":"A"}]}]}}"#,
            )
        })
    });
    let mut inicial = cache(AHORA - BORROWED_RESCAN_MS);
    inicial.games = vec![BorrowedGame {
        app_id: 77,
        name: Some("Juego antiguo".into()),
        icon_hash: None,
    }];
    let (conector, almacen) = con_almacen(conector, Some(inicial));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "77").earned, Some(1));
    let pedidos: Vec<String> = transporte
        .requests()
        .iter()
        .filter(|peticion| peticion.url().unwrap().path_segments().unwrap().nth(1) == Some(LOGROS))
        .flat_map(|peticion| {
            peticion
                .url()
                .unwrap()
                .query_pairs()
                .filter(|(clave, _)| clave.starts_with("appids["))
                .map(|(_, valor)| valor.into_owned())
                .collect::<Vec<_>>()
        })
        .collect();
    assert!(pedidos.contains(&"77".to_owned()));
    assert!(
        almacen
            .current()
            .unwrap()
            .games
            .iter()
            .any(|juego| juego.app_id == 77)
    );
}

#[tokio::test]
async fn un_amigo_con_fallo_de_red_deja_pendiente_el_recorrido() {
    let (conector, _) = conector(|endpoint, cuenta| {
        (endpoint == PROPIOS && cuenta == Some(PRIMER_AMIGO)).then(|| MockReply::new(429, ""))
    });
    let inicial = cache(AHORA - BORROWED_RESCAN_MS);
    let (conector, almacen) = con_almacen(conector, Some(inicial.clone()));
    let juegos = conector.fetch_games().await.unwrap();
    juego(&juegos, "359870");
    assert_eq!(
        almacen.current().unwrap().scanned_at_ms,
        inicial.scanned_at_ms
    );
}

#[tokio::test]
async fn comprado_sin_jugar_con_logros_sigue_en_la_lista() {
    // 730 está en la biblioteca propia con 0 minutos, pero tiene logros desbloqueados.
    let (conector, _) = conector(|endpoint, _| {
        (endpoint == LOGROS).then(|| {
            MockReply::new(
                200,
                r#"{"response":{"games":[{"appid":730,"total_achievements":1,"achievements":[{"name":"A"}]}]}}"#,
            )
        })
    });
    let mut inicial = cache(AHORA);
    inicial.games = vec![BorrowedGame {
        app_id: 730,
        name: Some("Counter-Strike 2".into()),
        icon_hash: None,
    }];
    let (conector, _) = con_almacen(conector, Some(inicial));
    let juegos = conector.fetch_games().await.unwrap();
    assert_eq!(juego(&juegos, "730").earned, Some(1));
}
