#![allow(clippy::unwrap_used)]

mod common;

use std::collections::HashMap;
use std::sync::Arc;

use common::{BuiltCall, FailingSecretStore, FakeConnectorFactory};
use logros_app::{
    ConnectorFactory, HttpConnectorFactory, MemorySecretStore, SecretPsnTitleMap, SecretPsnTokens,
    SecretSteamBorrowed, SecretStore, SecretSyncSources, SecretXboxTokens, secret_keys,
};
use logros_connector_psn::{
    PSN_SESSION_EXPIRED_MESSAGE, PsnTitleMapStore, PsnTokenStore, PsnTokens,
};
use logros_connector_steam::{BorrowedCache, BorrowedGame, SteamBorrowedStore};
use logros_connector_xbox::{XboxTokenStore, XboxTokens};
use logros_http::testing::{ManualClock, MockReply, MockTransport};
use logros_http::{ApiClient, TransportError};
use logros_model::{ConnectorError, Platform};
use logros_sync::SyncSources;

#[tokio::test]
async fn secret_psn_title_map_round_trips() {
    let secrets = Arc::new(MemorySecretStore::new());
    let store = SecretPsnTitleMap(secrets.clone());
    assert!(store.load().await.is_empty());
    let map = HashMap::from([
        ("PPSA01234_00".into(), vec!["NPWR22810_00".into()]),
        ("CUSA07777_00".into(), vec![]),
    ]);
    store.save(map.clone()).await;
    assert_eq!(SecretPsnTitleMap(secrets.clone()).load().await, map);
    secrets
        .put(secret_keys::PSN_TITLE_MAP, "json corrupto")
        .unwrap();
    assert!(store.load().await.is_empty());
}

#[tokio::test]
async fn secret_steam_borrowed_ida_y_vuelta() {
    let secretos = Arc::new(MemorySecretStore::new());
    let almacen = SecretSteamBorrowed(secretos.clone());
    assert_eq!(almacen.load().await, None);
    let cache = BorrowedCache {
        steam_id: "76561198000000000".into(),
        scanned_at_ms: Some(123),
        games: vec![BorrowedGame {
            app_id: 359870,
            name: Some("FINAL FANTASY X/X-2 HD Remaster".into()),
            icon_hash: None,
        }],
    };
    almacen.save(cache.clone()).await;
    let json = secretos.get("steam.borrowed").unwrap().unwrap();
    assert_eq!(serde_json::from_str::<BorrowedCache>(&json).unwrap(), cache);
    assert_eq!(SecretSteamBorrowed(secretos).load().await, Some(cache));
}

#[tokio::test]
async fn secret_steam_borrowed_ilegible_es_none() {
    let secretos = Arc::new(MemorySecretStore::new());
    secretos
        .put(secret_keys::STEAM_BORROWED, "json corrupto")
        .unwrap();
    assert_eq!(SecretSteamBorrowed(secretos).load().await, None);
    assert_eq!(
        SecretSteamBorrowed(FailingSecretStore::failing_get())
            .load()
            .await,
        None
    );
}

fn with_ra(secrets: &MemorySecretStore) {
    secrets.put(secret_keys::RA_USERNAME, "user").unwrap();
    secrets.put(secret_keys::RA_API_KEY, "key").unwrap();
}

fn with_steam(secrets: &MemorySecretStore, id: &str, key: &str) {
    secrets.put(secret_keys::STEAM_ID, id).unwrap();
    secrets.put(secret_keys::STEAM_API_KEY, key).unwrap();
}

fn sources_with_fake(
    secrets: Arc<dyn SecretStore>,
) -> (SecretSyncSources, Arc<FakeConnectorFactory>) {
    let factory = FakeConnectorFactory::new();
    let sources = SecretSyncSources {
        secrets,
        factory: Arc::clone(&factory) as Arc<dyn ConnectorFactory>,
    };
    (sources, factory)
}

#[tokio::test]
async fn connectors_from_secrets_builds_both_when_linked() {
    let only_ra = Arc::new(MemorySecretStore::default());
    with_ra(&only_ra);
    let (sources, factory) = sources_with_fake(only_ra);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(
        vec![BuiltCall::RetroAchievements {
            username: "user".into(),
            api_key: "key".into(),
        }],
        factory.calls()
    );

    let both = Arc::new(MemorySecretStore::default());
    with_ra(&both);
    with_steam(&both, "76561198000000000", "skey");
    let (sources, factory) = sources_with_fake(both);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements, Platform::Steam],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(2, connectors.len());
    assert_eq!(
        vec![
            BuiltCall::RetroAchievements {
                username: "user".into(),
                api_key: "key".into(),
            },
            BuiltCall::Steam {
                steam_id: "76561198000000000".into(),
                api_key: "skey".into(),
                borrowed: true,
            },
        ],
        factory.calls()
    );

    let blank_steam = Arc::new(MemorySecretStore::default());
    with_ra(&blank_steam);
    with_steam(&blank_steam, "76561198000000000", "");
    let (sources, factory) = sources_with_fake(blank_steam);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(1, factory.calls().len());
}

#[tokio::test]
async fn fuentes_http_guardan_el_recorrido_entre_conectores() {
    let secretos = Arc::new(MemorySecretStore::new());
    let steam_id = "76561198000000000";
    with_steam(&secretos, steam_id, "clave");
    let transporte = MockTransport::new(|peticion| {
        let url = peticion.url().unwrap();
        let respuesta = match url.path_segments().unwrap().nth(1).unwrap() {
            "GetOwnedGames" => r#"{"response":{"game_count":0}}"#,
            "GetRecentlyPlayedGames" => r#"{"response":{"total_count":0}}"#,
            "GetFriendList" => r#"{"friendslist":{"friends":[]}}"#,
            ruta => panic!("ruta inesperada: {ruta}"),
        };
        Ok(MockReply::new(200, respuesta))
    });
    let fuentes = SecretSyncSources {
        secrets: secretos.clone(),
        factory: Arc::new(HttpConnectorFactory::new(
            ApiClient::new(Arc::new(transporte.clone())),
            Arc::new(ManualClock::new(123)),
        )),
    };
    for _ in 0..2 {
        let conectores = fuentes.connectors().await.unwrap();
        assert!(conectores[0].fetch_games().await.unwrap().is_empty());
    }
    assert_eq!(
        SecretSteamBorrowed(secretos).load().await,
        Some(BorrowedCache {
            steam_id: steam_id.into(),
            scanned_at_ms: Some(123),
            games: Vec::new(),
        })
    );
    assert_eq!(
        transporte
            .requests()
            .iter()
            .filter(|peticion| peticion.url().unwrap().path().contains("GetFriendList"))
            .count(),
        1
    );
}

#[tokio::test]
async fn connectors_from_secrets_adds_xbox() {
    let ok = Arc::new(MemorySecretStore::default());
    with_ra(&ok);
    ok.put(secret_keys::XBOX_TOKENS, "{no json").unwrap();
    let (sources, factory) = sources_with_fake(ok);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements, Platform::Xbox],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(
        vec![
            BuiltCall::RetroAchievements {
                username: "user".into(),
                api_key: "key".into(),
            },
            BuiltCall::Xbox,
        ],
        factory.calls()
    );
    assert_eq!(None, factory.xbox_stores()[0].load().await);

    let blank = Arc::new(MemorySecretStore::default());
    with_ra(&blank);
    blank.put(secret_keys::XBOX_TOKENS, "  ").unwrap();
    let (sources, _) = sources_with_fake(blank);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
}

#[tokio::test]
async fn connectors_from_secrets_adds_psn_when_tokens_readable() {
    let expected = PsnTokens {
        access_token: "a".into(),
        access_expires_at: 1,
        refresh_token: "r".into(),
        refresh_expires_at: 2,
    };
    let ok = Arc::new(MemorySecretStore::default());
    with_ra(&ok);
    ok.put(secret_keys::PSN_TOKENS, &expected.to_json())
        .unwrap();
    let (sources, factory) = sources_with_fake(ok);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements, Platform::Psn],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(Some(expected), factory.psn_stores()[0].load().await);

    // Secreto de PSN ilegible: entra igualmente y el conector real devuelve Unauthorized(sesión vencida).
    let bad = Arc::new(MemorySecretStore::default());
    with_ra(&bad);
    bad.put(secret_keys::PSN_TOKENS, "{no json").unwrap();
    let (sources, factory) = sources_with_fake(Arc::clone(&bad) as Arc<dyn SecretStore>);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements, Platform::Psn],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
    assert_eq!(None, factory.psn_stores()[0].load().await);

    let transport = Arc::new(MockTransport::new(|_| Err(TransportError::Other)));
    let real_factory = Arc::new(HttpConnectorFactory::new(
        ApiClient::new(Arc::clone(&transport) as Arc<dyn logros_http::HttpTransport>),
        Arc::new(ManualClock::new(0)),
    ));
    let real_sources = SecretSyncSources {
        secrets: bad,
        factory: real_factory,
    };
    let real_connectors = real_sources.connectors().await.unwrap();
    let psn = real_connectors
        .iter()
        .find(|c| c.platform() == Platform::Psn)
        .unwrap();
    let err = psn.fetch_profile().await.unwrap_err();
    assert_eq!(
        ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into()),
        err
    );
    assert!(transport.requests().is_empty());

    let blank = Arc::new(MemorySecretStore::default());
    with_ra(&blank);
    blank.put(secret_keys::PSN_TOKENS, "  ").unwrap();
    let (sources, _) = sources_with_fake(blank);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![Platform::RetroAchievements],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
}

#[tokio::test]
async fn art_source_only_with_key() {
    let none = Arc::new(MemorySecretStore::default());
    let (sources, factory) = sources_with_fake(none);
    assert!(sources.art_source().await.is_none());
    assert!(factory.calls().is_empty());

    let blank = Arc::new(MemorySecretStore::default());
    blank.put(secret_keys::SGDB_API_KEY, "  ").unwrap();
    let (sources, factory) = sources_with_fake(blank);
    assert!(sources.art_source().await.is_none());
    assert!(factory.calls().is_empty());

    let with_key = Arc::new(MemorySecretStore::default());
    with_key.put(secret_keys::SGDB_API_KEY, "k").unwrap();
    let (sources, factory) = sources_with_fake(with_key);
    assert!(sources.art_source().await.is_some());
    assert_eq!(
        vec![BuiltCall::SteamGridDb {
            api_key: "k".into(),
        }],
        factory.calls()
    );
}

#[tokio::test]
async fn secret_read_failure_is_unexpected_without_text() {
    let failing = FailingSecretStore::failing_get();
    let (sources, factory) = sources_with_fake(failing);
    let err = match sources.connectors().await {
        Err(err) => err,
        Ok(_) => panic!("se esperaba un error al leer secretos"),
    };
    assert_eq!(ConnectorError::Unexpected("SecretStoreError".into()), err);
    assert!(sources.art_source().await.is_none());
    assert!(factory.calls().is_empty());
}

#[tokio::test]
async fn connectors_order_is_ra_steam_psn_xbox() {
    let secrets = Arc::new(MemorySecretStore::default());
    with_ra(&secrets);
    with_steam(&secrets, "76561198000000000", "skey");
    secrets.put(secret_keys::PSN_TOKENS, "x").unwrap();
    secrets.put(secret_keys::XBOX_TOKENS, "y").unwrap();
    let (sources, _) = sources_with_fake(secrets);
    let connectors = sources.connectors().await.unwrap();
    assert_eq!(
        vec![
            Platform::RetroAchievements,
            Platform::Steam,
            Platform::Psn,
            Platform::Xbox,
        ],
        connectors.iter().map(|c| c.platform()).collect::<Vec<_>>()
    );
}

#[tokio::test]
async fn secret_token_stores_round_trip_and_handle_errors() {
    let secrets = Arc::new(MemorySecretStore::default());
    let psn_store = SecretPsnTokens(Arc::clone(&secrets) as Arc<dyn SecretStore>);
    let xbox_store = SecretXboxTokens(Arc::clone(&secrets) as Arc<dyn SecretStore>);

    assert_eq!(None, psn_store.load().await);
    assert_eq!(None, xbox_store.load().await);

    let psn_tokens = PsnTokens {
        access_token: "a".into(),
        access_expires_at: 10,
        refresh_token: "r".into(),
        refresh_expires_at: 20,
    };
    psn_store.save(psn_tokens.clone()).await.unwrap();
    assert_eq!(Some(psn_tokens), psn_store.load().await);

    let xbox_tokens = XboxTokens {
        refresh_token: "r".into(),
        access_token: "a".into(),
        access_expires_at: 10,
        user_token: Some("u".into()),
        xsts: Some("x".into()),
        xsts_expires_at: 20,
        user_hash: Some("h".into()),
        xuid: Some("123".into()),
    };
    xbox_store.save(xbox_tokens.clone()).await.unwrap();
    assert_eq!(Some(xbox_tokens), xbox_store.load().await);

    secrets.remove(secret_keys::PSN_TOKENS).unwrap();
    assert_eq!(None, psn_store.load().await);

    let failing_get = FailingSecretStore::failing_get();
    assert_eq!(
        None,
        SecretPsnTokens(Arc::clone(&failing_get) as Arc<dyn SecretStore>)
            .load()
            .await
    );
    assert_eq!(None, SecretXboxTokens(failing_get).load().await);

    let failing_put = FailingSecretStore::failing_put();
    assert!(
        SecretPsnTokens(Arc::clone(&failing_put) as Arc<dyn SecretStore>)
            .save(PsnTokens {
                access_token: "a".into(),
                access_expires_at: 1,
                refresh_token: "r".into(),
                refresh_expires_at: 2,
            })
            .await
            .is_err()
    );
    assert!(
        SecretXboxTokens(failing_put)
            .save(XboxTokens {
                refresh_token: "r".into(),
                access_token: "a".into(),
                access_expires_at: 1,
                user_token: None,
                xsts: None,
                xsts_expires_at: 2,
                user_hash: None,
                xuid: None,
            })
            .await
            .is_err()
    );
}

#[tokio::test]
async fn http_factory_creates_fresh_xbox_auth_per_call_and_system_builds() {
    assert!(HttpConnectorFactory::system().is_ok());

    // Dos llamadas a `xbox_auth()` no deben compartir la cookie de dispositivo.
    let transport = Arc::new(MockTransport::new(|req| {
        if req.url().unwrap().as_str().contains("oauth20_connect.srf") {
            Ok(MockReply::new(
                200,
                r#"{"user_code":"ABCD","device_code":"dev","verification_uri":"https://www.microsoft.com/link","expires_in":10,"interval":1}"#,
            )
            .header("Set-Cookie", "session=primera; Path=/"))
        } else {
            Ok(MockReply::new(
                200,
                r#"{"access_token":"at","expires_in":3600,"refresh_token":"rt"}"#,
            ))
        }
    }));
    let factory = HttpConnectorFactory::new(
        ApiClient::new(Arc::clone(&transport) as Arc<dyn logros_http::HttpTransport>),
        Arc::new(ManualClock::new(0)),
    );

    let first = factory.xbox_auth();
    let second = factory.xbox_auth();
    let code = first.start_device_code().await.unwrap();
    let _ = first.await_tokens(&code).await.unwrap();
    let _ = second.await_tokens(&code).await.unwrap();

    let requests = transport.requests();
    let token_requests: Vec<_> = requests
        .iter()
        .filter(|r| r.url().unwrap().as_str().contains("oauth20_token.srf"))
        .collect();
    assert_eq!(2, token_requests.len());
    assert_eq!(
        Some("session=primera"),
        token_requests[0].header_value("Cookie")
    );
    assert_eq!(None, token_requests[1].header_value("Cookie"));
}
