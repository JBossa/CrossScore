#![allow(clippy::unwrap_used)]

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use async_trait::async_trait;
use logros_connector_xbox::{
    MemoryXboxTokenStore, XBOX_PRIVATE_MESSAGE as PRIVATE_MESSAGE, XBOX_SESSION_EXPIRED_MESSAGE,
    XBOX_SESSION_SAVE_MESSAGE as SESSION_SAVE_MESSAGE, XboxConnector, XboxTokenStore, XboxTokens,
};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{ConnectorError, Platform, PlatformConnector, TokenSaveError};
use tokio::sync::Notify;
use tokio::time::timeout;

const NOW: i64 = 1_000_000;
const EXPIRING: i64 = 1_030_000;
const XUID: &str = "2533274800000000";
const OLD_API: &str = "api:XBL3.0 x=OLD-UHS;OLD-XSTS";
const GOOD_API: &str = "api:XBL3.0 x=1234567890123456789;XSTS-SECRETO";
const SECRETS: [&str; 10] = [
    "OLD-ACCESS",
    "OLD-REFRESH",
    "OLD-XSTS",
    "OLD-USER",
    "OLD-UHS",
    "ACCESS-SECRETO",
    "REFRESH-SECRETO",
    "XSTS-SECRETO",
    "USER-TOKEN-SECRETO",
    "1234567890123456789",
];

fn valid() -> XboxTokens {
    XboxTokens {
        refresh_token: "OLD-REFRESH".into(),
        access_token: "OLD-ACCESS".into(),
        access_expires_at: NOW + 3_600_000,
        user_token: Some("OLD-USER".into()),
        xsts: Some("OLD-XSTS".into()),
        xsts_expires_at: NOW + 50_000_000,
        user_hash: Some("OLD-UHS".into()),
        xuid: Some(XUID.into()),
    }
}

fn expiring_xsts() -> XboxTokens {
    XboxTokens {
        xsts_expires_at: EXPIRING,
        ..valid()
    }
}

fn expiring_chain() -> XboxTokens {
    XboxTokens {
        access_expires_at: EXPIRING,
        ..expiring_xsts()
    }
}

struct Store {
    tokens: MemoryXboxTokenStore,
    log: Mutex<Vec<String>>,
    fail_save: bool,
}

impl Store {
    fn new(tokens: Option<XboxTokens>) -> Self {
        Self {
            tokens: MemoryXboxTokenStore::new(tokens),
            log: Mutex::default(),
            fail_save: false,
        }
    }

    fn failing() -> Arc<Self> {
        Arc::new(Self {
            fail_save: true,
            ..Self::new(Some(expiring_xsts()))
        })
    }

    fn log(&self) -> Vec<String> {
        self.log.lock().unwrap().clone()
    }
}

#[async_trait]
impl XboxTokenStore for Store {
    async fn load(&self) -> Option<XboxTokens> {
        self.tokens.load().await
    }

    async fn save(&self, tokens: XboxTokens) -> Result<(), TokenSaveError> {
        self.log.lock().unwrap().push("save".into());
        if self.fail_save {
            return Err(TokenSaveError);
        }
        self.tokens.save(tokens).await
    }
}

fn connector_with_store(store: Arc<dyn XboxTokenStore>, transport: MockTransport) -> XboxConnector {
    XboxConnector::new(
        ApiClient::new(Arc::new(transport)),
        store,
        Arc::new(ManualClock::new(NOW)),
    )
}

fn connector(
    store: Arc<Store>,
    handler: impl Fn(&HttpRequest) -> MockReply + Send + Sync + 'static,
) -> (XboxConnector, MockTransport) {
    let log_store = store.clone();
    let transport = MockTransport::new(move |req| {
        let event = match req.url().unwrap().host_str().unwrap() {
            "login.live.com" => "refresh".into(),
            "user.auth.xboxlive.com" => "user".into(),
            "xsts.auth.xboxlive.com" => "xsts".into(),
            _ => format!("api:{}", req.header_value("Authorization").unwrap()),
        };
        log_store.log.lock().unwrap().push(event);
        Ok(handler(req))
    });
    (connector_with_store(store, transport.clone()), transport)
}

fn ok(req: &HttpRequest) -> MockReply {
    let path = match req.url().unwrap().host_str().unwrap() {
        "login.live.com" => "xbox/token.json",
        "user.auth.xboxlive.com" => "xbox/user_token.json",
        "xsts.auth.xboxlive.com" => "xbox/xsts.json",
        "profile.xboxlive.com" => "xbox/profile.json",
        _ => return MockReply::new(404, ""),
    };
    MockReply::new(200, fixture(path))
}

fn is_profile(req: &HttpRequest) -> bool {
    req.url().unwrap().host_str() == Some("profile.xboxlive.com")
}

fn is_user_auth(req: &HttpRequest) -> bool {
    req.url().unwrap().host_str() == Some("user.auth.xboxlive.com")
}

fn first_profile_unauthorized() -> impl Fn(&HttpRequest) -> MockReply {
    let first = AtomicBool::new(true);
    move |req| {
        if is_profile(req) && first.swap(false, Ordering::Relaxed) {
            MockReply::new(401, "")
        } else {
            ok(req)
        }
    }
}

fn expired() -> ConnectorError {
    ConnectorError::Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE.into())
}

#[tokio::test]
async fn maps_profile_with_gamerscore() {
    let (c, seen) = connector(Arc::new(Store::new(Some(valid()))), ok);
    assert_eq!(c.platform(), Platform::Xbox);
    assert_eq!(c.detail_pacing(), Duration::from_millis(1500));
    let a = c.fetch_profile().await.unwrap();
    assert_eq!(a.platform, Platform::Xbox);
    assert_eq!(a.external_id, XUID);
    assert_eq!(a.username, "Jugador");
    assert_eq!(
        a.avatar_url.as_deref(),
        Some("https://images-eds-ssl.xboxlive.com/image?url=avatar-de-prueba")
    );
    assert_eq!(
        a.native_stats,
        BTreeMap::from([("gamerscore".into(), "12345".into())])
    );
    let [req]: [HttpRequest; 1] = seen.requests().try_into().unwrap();
    let url = req.url().unwrap();
    assert_eq!(url.host_str(), Some("profile.xboxlive.com"));
    assert_eq!(url.path(), "/users/xuid(2533274800000000)/profile/settings");
    assert_eq!(
        url.query_pairs().find(|(k, _)| k == "settings").unwrap().1,
        "Gamertag,GameDisplayPicRaw,Gamerscore"
    );
    assert_eq!(
        req.header_value("Authorization"),
        Some("XBL3.0 x=OLD-UHS;OLD-XSTS")
    );
    assert_eq!(req.header_value("x-xbl-contract-version"), Some("3"));
    assert_eq!(req.header_value("Accept-Language"), Some("es-CO"));
}

#[tokio::test]
async fn tolerates_missing_settings() {
    for body in [
        r#"{"profileUsers":[{"id":"7","settings":[{"id":"Gamertag","value":"Solo"}],"extra":1}]}"#,
        r#"{profileUsers:[{id:7,settings:[{id:"Gamertag",value:Solo}],extra:1}]}"#,
    ] {
        let (c, _) = connector(Arc::new(Store::new(Some(valid()))), move |_| {
            MockReply::new(200, body)
        });
        let a = c.fetch_profile().await.unwrap();
        assert_eq!(a.username, "Solo");
        assert_eq!(a.avatar_url, None);
        assert!(a.native_stats.is_empty());
    }
}

#[tokio::test]
async fn expired_xsts_renews_chain_and_saves_before_call() {
    let store = Arc::new(Store::new(Some(expiring_xsts())));
    let (c, _) = connector(store.clone(), ok);
    c.fetch_profile().await.unwrap();
    assert_eq!(store.log(), ["user", "xsts", "save", GOOD_API]);
    let tokens = store.load().await.unwrap();
    assert_eq!(tokens.xsts.as_deref(), Some("XSTS-SECRETO"));
    assert_eq!(tokens.refresh_token, "OLD-REFRESH");
}

#[tokio::test]
async fn missing_xsts_renews_chain() {
    let store = Arc::new(Store::new(Some(XboxTokens {
        user_token: None,
        xsts: None,
        xsts_expires_at: 0,
        user_hash: None,
        xuid: None,
        ..valid()
    })));
    let (c, _) = connector(store.clone(), ok);
    assert_eq!(c.fetch_profile().await.unwrap().username, "Jugador");
    assert_eq!(store.log(), ["user", "xsts", "save", GOOD_API]);
}

#[tokio::test]
async fn expired_access_refreshes_then_xsts() {
    let store = Arc::new(Store::new(Some(expiring_chain())));
    let (c, _) = connector(store.clone(), ok);
    c.fetch_profile().await.unwrap();
    assert_eq!(
        store.log(),
        ["refresh", "save", "user", "xsts", "save", GOOD_API]
    );
    let tokens = store.load().await.unwrap();
    assert_eq!(tokens.access_token, "ACCESS-SECRETO");
    assert_eq!(tokens.refresh_token, "REFRESH-SECRETO");
}

#[tokio::test]
async fn retries_once_on_401() {
    let store = Arc::new(Store::new(Some(valid())));
    let (c, _) = connector(store.clone(), first_profile_unauthorized());
    assert_eq!(c.fetch_profile().await.unwrap().username, "Jugador");
    assert_eq!(store.log(), [OLD_API, "user", "xsts", "save", GOOD_API]);

    let store = Arc::new(Store::new(Some(valid())));
    let (c, _) = connector(store.clone(), |req| {
        if is_profile(req) {
            MockReply::new(401, "")
        } else {
            ok(req)
        }
    });
    assert_eq!(c.fetch_profile().await.unwrap_err(), expired());
    assert_eq!(
        store
            .log()
            .iter()
            .filter(|event| event.starts_with("api:"))
            .count(),
        2
    );
    assert_eq!(
        store.log().iter().filter(|event| *event == "xsts").count(),
        1
    );
}

#[tokio::test]
async fn retry_on_401_refreshes_access_when_expired() {
    let store = Arc::new(Store::new(Some(XboxTokens {
        access_expires_at: EXPIRING,
        ..valid()
    })));
    let (c, _) = connector(store.clone(), first_profile_unauthorized());
    c.fetch_profile().await.unwrap();
    assert_eq!(
        store.log(),
        [OLD_API, "refresh", "save", "user", "xsts", "save", GOOD_API]
    );
}

#[tokio::test]
async fn rejected_user_token_refreshes_access_once_and_redoes_chain() {
    let store = Arc::new(Store::new(Some(expiring_xsts())));
    let first = AtomicBool::new(true);
    let (c, _) = connector(store.clone(), move |req| {
        if is_user_auth(req) && first.swap(false, Ordering::Relaxed) {
            MockReply::new(400, "")
        } else {
            ok(req)
        }
    });
    assert_eq!(c.fetch_profile().await.unwrap().username, "Jugador");
    assert_eq!(
        store.log(),
        ["user", "refresh", "save", "user", "xsts", "save", GOOD_API]
    );
    let tokens = store.load().await.unwrap();
    assert_eq!(tokens.access_token, "ACCESS-SECRETO");
    assert_eq!(tokens.xsts.as_deref(), Some("XSTS-SECRETO"));
}

#[tokio::test]
async fn user_token_rejected_again_after_refresh_is_session_expired() {
    for status in [400, 401, 403] {
        let store = Arc::new(Store::new(Some(expiring_xsts())));
        let (c, _) = connector(store.clone(), move |req| {
            if is_user_auth(req) {
                MockReply::new(status, "")
            } else {
                ok(req)
            }
        });
        assert_eq!(c.fetch_profile().await.unwrap_err(), expired());
        assert_eq!(store.log(), ["user", "refresh", "save", "user"], "{status}");
    }
    let store = Arc::new(Store::new(Some(expiring_chain())));
    let (c, _) = connector(store.clone(), |req| {
        if is_user_auth(req) {
            MockReply::new(400, "")
        } else {
            ok(req)
        }
    });
    assert!(matches!(
        c.fetch_profile().await,
        Err(ConnectorError::Unauthorized(_))
    ));
    assert_eq!(store.log(), ["refresh", "save", "user"]);
}

#[tokio::test]
async fn revoked_refresh_is_session_expired() {
    let store = Arc::new(Store::new(Some(expiring_chain())));
    let (c, _) = connector(store.clone(), |req| {
        if req.url().unwrap().host_str() == Some("login.live.com") {
            MockReply::new(400, r#"{"error":"invalid_grant"}"#)
        } else {
            ok(req)
        }
    });
    assert_eq!(c.fetch_profile().await.unwrap_err(), expired());
    assert!(!store.log().iter().any(|event| event.starts_with("api:")));
}

#[tokio::test]
async fn missing_or_unreadable_tokens_is_session_expired() {
    let store = Arc::new(Store::new(None));
    let (c, _) = connector(store.clone(), ok);
    assert_eq!(c.fetch_profile().await.unwrap_err(), expired());
    assert!(store.log().is_empty());

    struct UnreadableStore;

    #[async_trait]
    impl XboxTokenStore for UnreadableStore {
        async fn load(&self) -> Option<XboxTokens> {
            XboxTokens::from_json("OLD-REFRESH")
        }
        async fn save(&self, _: XboxTokens) -> Result<(), TokenSaveError> {
            Ok(())
        }
    }

    let transport = MockTransport::new(|_| Ok(MockReply::new(200, "")));
    let c = connector_with_store(Arc::new(UnreadableStore), transport);
    assert_eq!(c.fetch_profile().await.unwrap_err(), expired());
}

#[tokio::test]
async fn save_failure_is_unauthorized_not_swallowed() {
    let store = Store::failing();
    let (c, _) = connector(store.clone(), ok);
    let error = c.fetch_profile().await.unwrap_err();
    assert_eq!(
        error,
        ConnectorError::Unauthorized(SESSION_SAVE_MESSAGE.into())
    );
    assert_eq!(error.to_string(), SESSION_SAVE_MESSAGE);
    assert!(!store.log().iter().any(|event| event.starts_with("api:")));
}

#[tokio::test]
async fn dropping_the_call_during_renew_still_saves_tokens() {
    struct PausedStore {
        tokens: MemoryXboxTokenStore,
        saving: Notify,
        resume: Notify,
        saved: Notify,
    }

    #[async_trait]
    impl XboxTokenStore for PausedStore {
        async fn load(&self) -> Option<XboxTokens> {
            self.tokens.load().await
        }
        async fn save(&self, tokens: XboxTokens) -> Result<(), TokenSaveError> {
            self.saving.notify_one();
            self.resume.notified().await;
            self.tokens.save(tokens).await?;
            self.saved.notify_one();
            Ok(())
        }
    }

    let store = Arc::new(PausedStore {
        tokens: MemoryXboxTokenStore::new(Some(expiring_xsts())),
        saving: Notify::new(),
        resume: Notify::new(),
        saved: Notify::new(),
    });
    let transport = MockTransport::new(|req| Ok(ok(req)));
    let client = ApiClient::new(Arc::new(transport.clone()));
    let c = XboxConnector::new(
        client.clone(),
        store.clone(),
        Arc::new(ManualClock::new(NOW)),
    );
    let deadline = Duration::from_secs(5);
    let mut call = Box::pin(c.fetch_profile());
    timeout(deadline, async {
        tokio::select! {
            () = store.saving.notified() => {},
            result = &mut call => panic!("profile completed before saving: {result:?}"),
        }
    })
    .await
    .unwrap();
    assert_eq!(transport.requests().len(), 2);
    assert_eq!(client.background_tasks(), 1);
    assert_eq!(
        store.load().await.unwrap().xsts.as_deref(),
        Some("OLD-XSTS")
    );
    drop(call);

    let mut follower = Box::pin(c.fetch_profile());
    tokio::select! {
        biased;
        result = &mut follower => panic!("profile completed before saving: {result:?}"),
        () = tokio::task::yield_now() => {},
    }
    assert_eq!(transport.requests().len(), 2);
    assert_eq!(client.background_tasks(), 1);
    store.resume.notify_one();
    timeout(deadline, store.saved.notified()).await.unwrap();
    timeout(deadline, client.wait_background_tasks())
        .await
        .unwrap();
    assert_eq!(client.background_tasks(), 0);
    assert_eq!(
        store.load().await.unwrap().xsts.as_deref(),
        Some("XSTS-SECRETO")
    );
    assert_eq!(
        timeout(deadline, follower).await.unwrap().unwrap().username,
        "Jugador"
    );
    assert_eq!(transport.requests().len(), 3);
    assert_eq!(
        transport.requests()[2].header_value("Authorization"),
        GOOD_API.strip_prefix("api:")
    );
}

#[tokio::test]
async fn forbidden_is_private() {
    let (c, _) = connector(Arc::new(Store::new(Some(valid()))), |_| {
        MockReply::new(403, r#"{"code":1,"description":"x"}"#)
    });
    let error = c.fetch_profile().await.unwrap_err();
    assert_eq!(error, ConnectorError::Unauthorized(PRIVATE_MESSAGE.into()));
    assert_eq!(error.to_string(), PRIVATE_MESSAGE);
}

#[tokio::test]
async fn rate_limited_and_other_errors() {
    let (c, _) = connector(Arc::new(Store::new(Some(valid()))), |_| {
        MockReply::new(429, "")
    });
    assert!(matches!(
        c.fetch_profile().await,
        Err(ConnectorError::RateLimited { .. })
    ));
    let (c, _) = connector(Arc::new(Store::new(Some(valid()))), |_| {
        MockReply::new(500, "")
    });
    assert_eq!(
        c.fetch_profile().await.unwrap_err(),
        ConnectorError::Unexpected("Xbox respondió HTTP 500".into())
    );
}

#[tokio::test]
async fn tokens_never_in_urls_or_messages() {
    let (c, seen) = connector(Arc::new(Store::new(Some(expiring_chain()))), ok);
    c.fetch_profile().await.unwrap();
    for req in seen.requests() {
        let url = req.url().unwrap();
        for secret in SECRETS {
            assert!(!url.as_str().contains(secret), "{url}");
        }
    }

    let (bad, _) = connector(Arc::new(Store::new(Some(valid()))), |_| {
        MockReply::new(403, "OLD-XSTS")
    });
    let (bad2, _) = connector(Arc::new(Store::new(Some(valid()))), |_| {
        MockReply::new(502, "OLD-XSTS")
    });
    let (bad3, _) = connector(Store::failing(), ok);
    let e = bad.fetch_profile().await.unwrap_err();
    let e2 = bad2.fetch_profile().await.unwrap_err();
    let e3 = bad3.fetch_profile().await.unwrap_err();
    assert!(matches!(e, ConnectorError::Unauthorized(_)));
    assert!(matches!(e2, ConnectorError::Unexpected(_)));
    assert!(matches!(e3, ConnectorError::Unauthorized(_)));
    for error in [e, e2, e3] {
        for secret in SECRETS {
            assert!(!error.to_string().contains(secret));
            assert!(!format!("{error:?}").contains(secret));
        }
    }
}

#[test]
fn debug_hides_secrets() {
    let (c, _) = connector(Arc::new(Store::new(Some(valid()))), ok);
    let debug = format!("{c:?}");
    assert!(debug.contains("XboxConnector"));
    for secret in SECRETS {
        assert!(!debug.contains(secret));
    }
}
