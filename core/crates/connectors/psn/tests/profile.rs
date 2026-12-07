#![allow(clippy::unwrap_used)]

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use async_trait::async_trait;
use logros_connector_psn::{
    MemoryPsnTitleMapStore, MemoryPsnTokenStore, PSN_PRIVATE_MESSAGE, PSN_SESSION_EXPIRED_MESSAGE,
    PSN_SESSION_SAVE_MESSAGE, PsnConnector, PsnTokenStore, PsnTokens,
};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{ConnectorError, Platform, PlatformConnector, TokenSaveError};
use tokio::sync::Notify;
use tokio::time::timeout;

type Log = Arc<Mutex<Vec<String>>>;

struct Store {
    tokens: MemoryPsnTokenStore,
    log: Log,
}

impl Store {
    fn new(tokens: Option<PsnTokens>) -> Arc<Self> {
        Arc::new(Self {
            tokens: MemoryPsnTokenStore::new(tokens),
            log: Log::default(),
        })
    }
}

#[async_trait]
impl PsnTokenStore for Store {
    async fn load(&self) -> Option<PsnTokens> {
        self.tokens.load().await
    }

    async fn save(&self, tokens: PsnTokens) -> Result<(), TokenSaveError> {
        self.log.lock().unwrap().push("save".into());
        self.tokens.save(tokens).await
    }
}

fn valid_tokens() -> PsnTokens {
    PsnTokens {
        access_token: "OLD-ACCESS".into(),
        access_expires_at: 1_000_000 + 3_600_000,
        refresh_token: "OLD-REFRESH".into(),
        refresh_expires_at: 1_000_000 + 99_000_000,
    }
}

fn expiring_tokens() -> PsnTokens {
    PsnTokens {
        access_expires_at: 1_030_000,
        refresh_expires_at: 99_000_000,
        ..valid_tokens()
    }
}

fn ok(req: &HttpRequest) -> MockReply {
    let url = req.url().unwrap();
    let path = url.path();
    let file = if path.ends_with("/trophySummary") {
        "trophy_summary.json"
    } else if path.ends_with("/profiles") {
        "profiles.json"
    } else if path.ends_with("/token") {
        "tokens.json"
    } else {
        return MockReply::new(404, "");
    };
    MockReply::new(200, fixture(&format!("psn/{file}"))).header("Content-Type", "application/json")
}

fn connector_with_store(store: Arc<dyn PsnTokenStore>, transport: MockTransport) -> PsnConnector {
    PsnConnector::new(
        ApiClient::new(Arc::new(transport)),
        store,
        Arc::new(MemoryPsnTitleMapStore::default()),
        Arc::new(ManualClock::new(1_000_000)),
    )
}

fn connector(
    store: Arc<Store>,
    handler: impl Fn(&HttpRequest) -> MockReply + Send + Sync + 'static,
) -> (PsnConnector, MockTransport) {
    let log = store.log.clone();
    let transport = MockTransport::new(move |req| {
        let event = if req.url().unwrap().path().ends_with("/token") {
            "refresh".into()
        } else {
            format!("api:{}", req.header_value("Authorization").unwrap())
        };
        log.lock().unwrap().push(event);
        Ok(handler(req))
    });
    (connector_with_store(store, transport.clone()), transport)
}

#[tokio::test]
async fn maps_profile_with_level_and_trophy_counts() {
    let (c, transport) = connector(Store::new(Some(valid_tokens())), ok);
    assert_eq!(c.platform(), Platform::Psn);
    assert_eq!(c.detail_pacing(), Duration::from_secs(3));
    let a = c.fetch_profile().await.unwrap();
    assert_eq!(a.platform, Platform::Psn);
    assert_eq!(a.external_id, "1234567890123456789");
    assert_eq!(a.username, "JBoss");
    assert_eq!(a.avatar_url.as_deref(), Some("https://img.example/xl.png"));
    let expected_stats = BTreeMap::from([
        ("level", "432"),
        ("levelProgress", "56"),
        ("tier", "5"),
        ("platinum", "40"),
        ("gold", "200"),
        ("silver", "600"),
        ("bronze", "2000"),
    ])
    .into_iter()
    .map(|(key, value)| (key.into(), value.into()))
    .collect::<BTreeMap<_, _>>();
    assert_eq!(a.native_stats, expected_stats);
    let seen = transport.requests();
    assert_eq!(
        seen[0].url().unwrap().path(),
        "/api/trophy/v1/users/me/trophySummary"
    );
    assert_eq!(
        seen[1].url().unwrap().path(),
        "/api/userProfile/v1/internal/users/1234567890123456789/profiles"
    );
    assert_eq!(
        seen[0].header_value("Authorization"),
        Some("Bearer OLD-ACCESS")
    );
    assert_eq!(seen[0].header_value("Accept-Language"), Some("es-419"));
}

#[tokio::test]
async fn refreshes_and_saves_before_expiry() {
    let store = Store::new(Some(expiring_tokens()));
    let (c, _) = connector(store.clone(), ok);
    c.fetch_profile().await.unwrap();
    assert_eq!(
        &*store.log.lock().unwrap(),
        &[
            "refresh",
            "save",
            "api:Bearer ACCESS-TOKEN-1",
            "api:Bearer ACCESS-TOKEN-1"
        ]
    );
    assert_eq!(store.load().await.unwrap().refresh_token, "REFRESH-TOKEN-1");
}

#[tokio::test]
async fn retries_once_on_401() {
    use std::sync::atomic::{AtomicBool, Ordering};

    let store = Store::new(Some(valid_tokens()));
    let first = AtomicBool::new(true);
    let (c, _) = connector(store.clone(), move |req| {
        if req.url().unwrap().path().ends_with("/trophySummary")
            && first.swap(false, Ordering::Relaxed)
        {
            MockReply::new(401, "")
        } else {
            ok(req)
        }
    });
    assert_eq!(c.fetch_profile().await.unwrap().username, "JBoss");
    assert_eq!(
        &store.log.lock().unwrap()[..4],
        &[
            "api:Bearer OLD-ACCESS",
            "refresh",
            "save",
            "api:Bearer ACCESS-TOKEN-1"
        ]
    );

    let store = Store::new(Some(valid_tokens()));
    let (c, _) = connector(store.clone(), |req| {
        if req.url().unwrap().path().ends_with("/token") {
            ok(req)
        } else {
            MockReply::new(401, "")
        }
    });
    assert_eq!(
        c.fetch_profile().await.unwrap_err(),
        ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into())
    );
    let log = store.log.lock().unwrap();
    assert_eq!(
        log.iter().filter(|event| event.starts_with("api:")).count(),
        2
    );
    assert_eq!(log.iter().filter(|event| *event == "refresh").count(), 1);
}

#[tokio::test]
async fn missing_tokens_is_session_expired() {
    let store = Store::new(None);
    let (c, _) = connector(store.clone(), ok);
    assert_eq!(
        c.fetch_profile().await.unwrap_err(),
        ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into())
    );
    assert!(store.log.lock().unwrap().is_empty());
}

#[tokio::test]
async fn forbidden_is_private() {
    let (c, _) = connector(Store::new(Some(valid_tokens())), |_| {
        MockReply::new(
            403,
            r#"{"error":{"referenceId":"x","code":2240526,"message":"Not permitted by access control"}}"#,
        )
    });
    assert_eq!(
        c.fetch_profile().await.unwrap_err(),
        ConnectorError::Unauthorized(PSN_PRIVATE_MESSAGE.into())
    );
}

#[tokio::test]
async fn other_errors_are_unexpected_with_status() {
    let (c, _) = connector(Store::new(Some(valid_tokens())), |_| {
        MockReply::new(500, "")
    });
    assert_eq!(
        c.fetch_profile().await.unwrap_err(),
        ConnectorError::Unexpected("PSN respondió HTTP 500".into())
    );
}

#[tokio::test]
async fn tokens_never_in_urls_or_messages() {
    let (c, transport) = connector(Store::new(Some(expiring_tokens())), ok);
    c.fetch_profile().await.unwrap();
    let secrets = [
        "OLD-ACCESS",
        "OLD-REFRESH",
        "ACCESS-TOKEN-1",
        "REFRESH-TOKEN-1",
    ];
    for request in transport.requests() {
        let url = request.url().unwrap();
        for secret in secrets {
            assert!(!url.as_str().contains(secret), "{url}");
            assert!(!format!("{request:?}").contains(secret));
        }
    }

    let (bad, _) = connector(Store::new(Some(valid_tokens())), |_| {
        MockReply::new(403, "OLD-ACCESS")
    });
    let error = bad.fetch_profile().await.unwrap_err();
    assert!(matches!(error, ConnectorError::Unauthorized(_)));
    let (bad, _) = connector(Store::new(Some(valid_tokens())), |_| {
        MockReply::new(502, "OLD-ACCESS")
    });
    let error2 = bad.fetch_profile().await.unwrap_err();
    assert!(matches!(error2, ConnectorError::Unexpected(_)));
    for secret in secrets {
        assert!(!error.to_string().contains(secret));
        assert!(!error2.to_string().contains(secret));
    }
}

fn profile_reply(status: u16) -> impl Fn(&HttpRequest) -> MockReply {
    move |req| {
        if req.url().unwrap().path().ends_with("/profiles") {
            MockReply::new(status, "")
        } else {
            ok(req)
        }
    }
}

#[tokio::test]
async fn profiles_failure_falls_back_to_account_id() {
    let (c, _) = connector(Store::new(Some(valid_tokens())), profile_reply(500));
    let a = c.fetch_profile().await.unwrap();
    assert_eq!(a.username, "1234567890123456789");
    assert_eq!(a.avatar_url, None);
    assert_eq!(a.native_stats["level"], "432");
}

#[tokio::test]
async fn profiles_unauthorized_or_rate_limited_propagate() {
    let (c, _) = connector(Store::new(Some(valid_tokens())), profile_reply(403));
    assert!(matches!(
        c.fetch_profile().await,
        Err(ConnectorError::Unauthorized(_))
    ));
    let (c, _) = connector(Store::new(Some(valid_tokens())), profile_reply(429));
    assert!(matches!(
        c.fetch_profile().await,
        Err(ConnectorError::RateLimited { .. })
    ));
}

#[tokio::test]
async fn trophy_level_and_progress_accept_numbers() {
    let (c, _) = connector(Store::new(Some(valid_tokens())), |req| {
        if req.url().unwrap().path().ends_with("/trophySummary") {
            MockReply::new(
                200,
                r#"{"accountId":"42","trophyLevel":7,"progress":"3","tier":1,"earnedTrophies":{"bronze":1}}"#,
            )
        } else {
            MockReply::new(500, "")
        }
    });
    let a = c.fetch_profile().await.unwrap();
    assert_eq!(a.native_stats["level"], "7");
    assert_eq!(a.native_stats["levelProgress"], "3");
    assert_eq!(a.native_stats["platinum"], "0");

    let (c, _) = connector(Store::new(Some(valid_tokens())), |req| {
        if req.url().unwrap().path().ends_with("/trophySummary") {
            MockReply::new(200, r#"{accountId:42}"#)
        } else {
            MockReply::new(
                200,
                r#"{onlineId:JBoss,avatars:[{size:xl,url:"https://x/a:b.png"}]}"#,
            )
        }
    });
    let a = c.fetch_profile().await.unwrap();
    assert_eq!(a.external_id, "42");
    assert_eq!(a.username, "JBoss");
    assert_eq!(a.avatar_url.as_deref(), Some("https://x/a:b.png"));
}

#[tokio::test]
async fn failed_token_save_during_profile_is_unauthorized_not_swallowed() {
    struct FailingStore;
    #[async_trait]
    impl PsnTokenStore for FailingStore {
        async fn load(&self) -> Option<PsnTokens> {
            Some(expiring_tokens())
        }
        async fn save(&self, _: PsnTokens) -> Result<(), TokenSaveError> {
            Err(TokenSaveError)
        }
    }

    let transport = MockTransport::new(|req| Ok(ok(req)));
    let c = connector_with_store(Arc::new(FailingStore), transport);
    let error = c.fetch_profile().await.unwrap_err();
    assert_eq!(
        error,
        ConnectorError::Unauthorized(PSN_SESSION_SAVE_MESSAGE.into())
    );
    assert!(!error.to_string().contains("TOKEN"));
}

#[tokio::test]
async fn invalid_grant_on_refresh_is_session_expired() {
    let (c, _) = connector(Store::new(Some(expiring_tokens())), |req| {
        if req.url().unwrap().path().ends_with("/token") {
            MockReply::new(400, r#"{"error":"invalid_grant"}"#)
        } else {
            ok(req)
        }
    });
    let expected = ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into());
    assert_eq!(c.fetch_profile().await.unwrap_err(), expected);

    let (c, _) = connector(Store::new(Some(valid_tokens())), |req| {
        if req.url().unwrap().path().ends_with("/token") {
            MockReply::new(400, r#"{"error":"invalid_grant"}"#)
        } else {
            MockReply::new(401, "")
        }
    });
    assert_eq!(c.fetch_profile().await.unwrap_err(), expected);
}

#[tokio::test]
async fn dropping_the_call_during_renew_still_saves_tokens() {
    struct PausedStore {
        tokens: MemoryPsnTokenStore,
        saving: Notify,
        resume: Notify,
        saved: Notify,
    }

    #[async_trait]
    impl PsnTokenStore for PausedStore {
        async fn load(&self) -> Option<PsnTokens> {
            self.tokens.load().await
        }
        async fn save(&self, tokens: PsnTokens) -> Result<(), TokenSaveError> {
            self.saving.notify_one();
            self.resume.notified().await;
            self.tokens.save(tokens).await?;
            self.saved.notify_one();
            Ok(())
        }
    }

    let store = Arc::new(PausedStore {
        tokens: MemoryPsnTokenStore::new(Some(PsnTokens {
            access_expires_at: 999_999,
            ..expiring_tokens()
        })),
        saving: Notify::new(),
        resume: Notify::new(),
        saved: Notify::new(),
    });
    let transport = MockTransport::new(|req| Ok(ok(req)));
    let client = ApiClient::new(Arc::new(transport.clone()));
    let c = PsnConnector::new(
        client.clone(),
        store.clone(),
        Arc::new(MemoryPsnTitleMapStore::default()),
        Arc::new(ManualClock::new(1_000_000)),
    );
    let mut call = Box::pin(c.fetch_profile());
    let deadline = Duration::from_secs(5);
    timeout(deadline, async {
        tokio::select! {
            () = store.saving.notified() => {},
            result = &mut call => panic!("profile completed before saving: {result:?}"),
        }
    })
    .await
    .unwrap();
    assert_eq!(transport.requests().len(), 1);
    assert_eq!(client.background_tasks(), 1);
    assert_eq!(store.load().await.unwrap().refresh_token, "OLD-REFRESH");
    drop(call);

    // A second caller waits for the detached save and can then reuse the new token.
    let mut follower = Box::pin(c.fetch_profile());
    tokio::select! {
        biased;
        result = &mut follower => panic!("profile completed before saving: {result:?}"),
        () = tokio::task::yield_now() => {},
    }
    assert_eq!(transport.requests().len(), 1);
    assert_eq!(client.background_tasks(), 1);
    store.resume.notify_one();
    timeout(deadline, store.saved.notified()).await.unwrap();
    timeout(deadline, client.wait_background_tasks())
        .await
        .unwrap();
    assert_eq!(client.background_tasks(), 0);
    let tokens = store.load().await.unwrap();
    assert_eq!(tokens.access_token, "ACCESS-TOKEN-1");
    assert_eq!(tokens.refresh_token, "REFRESH-TOKEN-1");
    assert_eq!(
        timeout(deadline, follower).await.unwrap().unwrap().username,
        "JBoss"
    );
    assert_eq!(transport.requests().len(), 3);
}
