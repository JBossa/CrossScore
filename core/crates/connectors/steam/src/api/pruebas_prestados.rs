#![allow(clippy::unwrap_used)]

use std::collections::HashMap;
use std::sync::Arc;

use logros_http::testing::{MockReply, MockTransport, fixture};

use logros_model::ConnectorError;

use super::{SteamApi, SteamOwnedGameDto, decode, private_profile};
use crate::{
    BorrowedCache, BorrowedGame, BorrowedProgress, MemorySteamBorrowedStore, SteamBorrowedStore,
};

const STEAM_ID: &str = "76561197960287930";
const CLAVE: &str = "clave-de-prueba";

fn api(status: u16, body: impl Into<String>) -> (SteamApi, MockTransport) {
    let body = body.into();
    let transport = MockTransport::new(move |_| Ok(MockReply::new(status, body.clone())));
    let http = logros_http::ApiClient::new(Arc::new(transport.clone()));
    (SteamApi::new(http, CLAVE), transport)
}

#[tokio::test]
async fn friend_ids_lee_la_lista() {
    let (api, transport) = api(200, fixture("steam/friend_list.json"));
    assert_eq!(
        api.friend_ids(STEAM_ID).await.unwrap(),
        ["76561190000000001", "76561190000000002"]
    );
    let requests = transport.requests();
    let url = requests[0].url().unwrap();
    assert_eq!(url.path(), "/ISteamUser/GetFriendList/v1/");
    assert!(
        url.query_pairs()
            .any(|(k, v)| k == "relationship" && v == "friend")
    );
    assert_eq!(requests[0].header_value("x-webapi-key"), Some(CLAVE));
    assert!(!url.as_str().contains(CLAVE));
}

#[tokio::test]
async fn friend_ids_acepta_lista_ausente_y_distingue_perfiles_privados() {
    let (sin_lista, _) = api(200, "{}");
    assert!(sin_lista.friend_ids(STEAM_ID).await.unwrap().is_empty());
    for status in [401, 403] {
        let (privada, _) = api(status, "respuesta privada");
        assert_eq!(
            privada.friend_ids(STEAM_ID).await.unwrap_err(),
            private_profile()
        );
        // El lote es accesorio: un 401/403 no se presenta como perfil privado.
        assert!(matches!(
            privada.top_achievements(STEAM_ID, &[1]).await.unwrap_err(),
            ConnectorError::Unexpected(_)
        ));
    }
}

#[tokio::test]
async fn top_achievements_cuenta_desbloqueados() {
    let (api, transport) = api(200, fixture("steam/top_achievements.json"));
    assert_eq!(
        api.top_achievements(STEAM_ID, &[359870, 4108000, 10])
            .await
            .unwrap(),
        HashMap::from([
            (
                359870,
                BorrowedProgress {
                    earned: 34,
                    total: 69
                }
            ),
            (
                4108000,
                BorrowedProgress {
                    earned: 0,
                    total: 15
                }
            ),
        ])
    );
    let requests = transport.requests();
    let url = requests[0].url().unwrap();
    assert_eq!(url.path(), "/IPlayerService/GetTopAchievementsForGames/v1/");
    let consulta: HashMap<_, _> = url.query_pairs().collect();
    assert_eq!(consulta["max_achievements"], "10000");
    assert_eq!(consulta["appids[0]"], "359870");
    assert_eq!(consulta["appids[2]"], "10");
}

#[tokio::test]
async fn top_achievements_parte_en_lotes_de_100() {
    let (api, transport) = api(200, r#"{"response":{}}"#);
    let ids: Vec<_> = (1..=250).collect();
    api.top_achievements(STEAM_ID, &ids).await.unwrap();
    let requests = transport.requests();
    assert_eq!(requests.len(), 3);
    for (i, (request, cantidad)) in requests.iter().zip([100, 100, 50]).enumerate() {
        let url = request.url().unwrap();
        let consulta: HashMap<_, _> = url.query_pairs().collect();
        assert_eq!(consulta.len(), cantidad + 2);
        assert_eq!(consulta["appids[0]"], (i * 100 + 1).to_string());
        assert_eq!(
            consulta[format!("appids[{}]", cantidad - 1).as_str()],
            (i * 100 + cantidad).to_string()
        );
    }
}

#[tokio::test]
async fn top_achievements_sin_respuesta_es_mapa_vacio() {
    let (api, transport) = api(200, r#"{"response":{}}"#);
    assert!(
        api.top_achievements(STEAM_ID, &[10])
            .await
            .unwrap()
            .is_empty()
    );
    assert!(
        api.top_achievements(STEAM_ID, &[])
            .await
            .unwrap()
            .is_empty()
    );
    assert_eq!(transport.requests().len(), 1);
}

#[test]
fn owned_dto_lee_has_community_visible_stats() {
    for (valor, esperado) in [
        ("true", Some(true)),
        ("1", Some(true)),
        ("false", Some(false)),
        ("0", Some(false)),
        ("null", None),
        ("2", None),
    ] {
        let juego: SteamOwnedGameDto =
            decode(&format!(r#"{{"has_community_visible_stats":{valor}}}"#)).unwrap();
        assert_eq!(juego.has_community_visible_stats, esperado);
    }
}

fn cache_de_prueba() -> BorrowedCache {
    BorrowedCache {
        steam_id: STEAM_ID.into(),
        scanned_at_ms: Some(123),
        games: vec![BorrowedGame {
            app_id: 359870,
            name: Some("FINAL FANTASY X/X-2 HD Remaster".into()),
            icon_hash: None,
        }],
    }
}

#[tokio::test]
async fn memory_store_guarda_y_lee() {
    let store = MemorySteamBorrowedStore::new(None);
    assert_eq!(store.load().await, None);
    let cache = cache_de_prueba();
    store.save(cache.clone()).await;
    assert_eq!(store.load().await.as_ref(), Some(&cache));
    assert_eq!(store.current(), Some(cache));
}

#[test]
fn cache_ida_y_vuelta_json() {
    let cache = cache_de_prueba();
    let json = serde_json::to_string(&cache).unwrap();
    assert_eq!(serde_json::from_str::<BorrowedCache>(&json).unwrap(), cache);
}
