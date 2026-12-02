#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::sync::{Arc, Mutex};
use std::time::Duration;

use logros_connector_xbox::{
    MemoryXboxTokenStore, XBOX_CLIENT_ID, XBOX_CODE_DECLINED_MESSAGE, XBOX_CODE_EXPIRED_MESSAGE,
    XBOX_SCOPE, XBOX_SESSION_EXPIRED_MESSAGE, XboxAuth, XboxDeviceCode, XboxTokenStore, XboxTokens,
    xsts_error_message,
};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest, TransportError};
use logros_model::ConnectorError;
use serde_json::{Value, json};

const NOW_MS: i64 = 1_000_000;
const KOTLIN_TOKENS: &str = r#"{"refreshToken":"r","accessToken":"a","accessExpiresAt":1,"userToken":null,"xsts":null,"xstsExpiresAt":0,"userHash":null,"xuid":null}"#;

fn code() -> XboxDeviceCode {
    XboxDeviceCode {
        user_code: "ABCD1234".into(),
        verification_uri: "https://www.microsoft.com/link".into(),
        device_code: "DEVICE-CODE-SECRETO".into(),
        expires_in_seconds: 900,
        interval_seconds: 5,
    }
}

fn tokens() -> XboxTokens {
    XboxTokens {
        refresh_token: "REFRESH-SECRETO".into(),
        access_token: "ACCESS-SECRETO".into(),
        access_expires_at: NOW_MS + 3_600_000,
        user_token: None,
        xsts: None,
        xsts_expires_at: 0,
        user_hash: None,
        xuid: None,
    }
}

fn fixture_reply(name: &str) -> MockReply {
    MockReply::new(200, fixture(&format!("xbox/{name}")))
}

fn pending() -> MockReply {
    MockReply::new(
        400,
        r#"{"error":"authorization_pending","error_description":"x"}"#,
    )
}

fn auth(
    handler: impl Fn(&HttpRequest) -> Result<MockReply, TransportError> + Send + Sync + 'static,
) -> (XboxAuth, MockTransport, Arc<ManualClock>) {
    let transport = MockTransport::new(handler);
    let client = ApiClient::new(Arc::new(transport.clone()));
    let clock = Arc::new(ManualClock::new(NOW_MS));
    (XboxAuth::new(client, clock.clone()), transport, clock)
}

fn auth_with_replies<const N: usize>(
    replies: [Result<MockReply, TransportError>; N],
) -> (XboxAuth, MockTransport, Arc<ManualClock>) {
    let replies = Mutex::new(replies.into_iter());
    auth(move |_| replies.lock().unwrap().next().expect("petición inesperada"))
}

fn form_value<'a>(request: &'a HttpRequest, key: &str) -> Option<&'a str> {
    request
        .form()
        .unwrap()
        .iter()
        .find(|(name, _)| name == key)
        .map(|(_, value)| value.as_str())
}

#[tokio::test]
async fn device_code_request_fields() {
    let (auth, transport, _) = auth(|_| {
        Ok(fixture_reply("device_code.json").header("Set-Cookie", "MSPRequ=abc; path=/; HttpOnly"))
    });
    let actual = auth.start_device_code().await.unwrap();
    assert_eq!(actual.user_code, "ABCD1234");
    assert_eq!(actual.verification_uri, "https://www.microsoft.com/link");
    assert_eq!(actual.device_code, "DEVICE-CODE-SECRETO");
    assert_eq!(actual.expires_in_seconds, 900);
    assert_eq!(actual.interval_seconds, 5);

    let requests = transport.requests();
    let [request] = requests.as_slice() else {
        panic!("se esperaba una petición");
    };
    let url = request.url().unwrap();
    assert_eq!(request.method(), "POST");
    assert_eq!(url.host_str(), Some("login.live.com"));
    assert_eq!(url.path(), "/oauth20_connect.srf");
    assert_eq!(form_value(request, "client_id"), Some(XBOX_CLIENT_ID));
    assert_eq!(form_value(request, "scope"), Some(XBOX_SCOPE));
    assert_eq!(form_value(request, "response_type"), Some("device_code"));
}

#[tokio::test]
async fn polls_until_authorized_respecting_interval() {
    let (auth, transport, clock) = auth_with_replies([
        Ok(fixture_reply("device_code.json")
            .header("Set-Cookie", "MSPRequ=abc; path=/; HttpOnly")
            .header("Set-Cookie", "uaid=u1; path=/")),
        Ok(pending()),
        Ok(pending()),
        Ok(fixture_reply("token.json")),
    ]);
    let code = auth.start_device_code().await.unwrap();
    let tokens = auth.await_tokens(&code).await.unwrap();
    let requests = transport.requests();
    assert_eq!(requests.len() - 1, 3);
    assert_eq!(clock.sleeps(), [Duration::from_secs(5); 2]);
    assert_eq!(tokens.refresh_token, "REFRESH-SECRETO");
    assert_eq!(tokens.access_token, "ACCESS-SECRETO");
    assert_eq!(tokens.access_expires_at, NOW_MS + 86_400_000 + 10_000);
    assert!(tokens.xsts.is_none());

    let poll = requests.last().unwrap();
    let url = poll.url().unwrap();
    assert_eq!(url.path(), "/oauth20_token.srf");
    assert_eq!(url.query(), Some("client_id=000000004c12ae6f"));
    assert_eq!(poll.header_value("Cookie"), Some("MSPRequ=abc; uaid=u1"));
    assert_eq!(form_value(poll, "client_id"), Some(XBOX_CLIENT_ID));
    assert_eq!(form_value(poll, "device_code"), Some("DEVICE-CODE-SECRETO"));
    assert_eq!(
        form_value(poll, "grant_type"),
        Some("urn:ietf:params:oauth:grant-type:device_code")
    );
}

#[tokio::test]
async fn slow_down_adds_five_seconds() {
    let (auth, _, clock) = auth_with_replies([
        Ok(MockReply::new(400, r#"{"error":"slow_down"}"#)),
        Ok(pending()),
        Ok(fixture_reply("token.json")),
    ]);
    auth.await_tokens(&code()).await.unwrap();
    assert_eq!(clock.sleeps(), [Duration::from_secs(10); 2]);
}

#[tokio::test]
async fn expired_code_is_unauthorized() {
    let (polling, _, clock) = auth(|_| Ok(pending()));
    let short_code = XboxDeviceCode {
        expires_in_seconds: 12,
        ..code()
    };
    let expired = ConnectorError::Unauthorized(XBOX_CODE_EXPIRED_MESSAGE.into());
    assert_eq!(
        polling.await_tokens(&short_code).await.unwrap_err(),
        expired
    );
    assert!(!clock.sleeps().is_empty());

    let (server_expired, _, _) = auth(|_| Ok(MockReply::new(400, r#"{"error":"expired_token"}"#)));
    assert_eq!(
        server_expired.await_tokens(&code()).await.unwrap_err(),
        expired
    );
}

#[tokio::test]
async fn declined_is_unauthorized() {
    for error in ["authorization_declined", "access_denied"] {
        let (auth, _, _) =
            auth(move |_| Ok(MockReply::new(400, json!({"error": error}).to_string())));
        assert_eq!(
            auth.await_tokens(&code()).await.unwrap_err(),
            ConnectorError::Unauthorized(XBOX_CODE_DECLINED_MESSAGE.into())
        );
    }
}

#[tokio::test]
async fn poll_tolerates_transient_network_and_rate_limit() {
    let (auth, transport, clock) = auth_with_replies([
        Err(TransportError::Io),
        Ok(MockReply::new(429, "").header("Retry-After", "30")),
        Ok(MockReply::new(429, "")),
        Ok(pending()),
        Ok(fixture_reply("token.json")),
    ]);
    let tokens = auth.await_tokens(&code()).await.unwrap();
    assert_eq!(transport.requests().len(), 5);
    assert_eq!(tokens.access_token, "ACCESS-SECRETO");
    assert_eq!(clock.sleeps(), [5, 30, 5, 5].map(Duration::from_secs));
}

#[tokio::test]
async fn persistent_network_failure_until_deadline_is_network() {
    let (auth, _, clock) = auth(|_| Err(TransportError::Io));
    let short_code = XboxDeviceCode {
        expires_in_seconds: 12,
        ..code()
    };
    let error = auth.await_tokens(&short_code).await.unwrap_err();
    assert!(matches!(error, ConnectorError::Network(_)));
    assert_eq!(clock.sleeps(), [Duration::from_secs(5); 3]);
}

#[tokio::test]
async fn unknown_poll_error_is_unexpected_without_body_echo() {
    for body in [
        r#"{"error":"weird","error_description":"SECRETO-DEL-CUERPO"}"#,
        r#"{"error":"DEVICE-CODE-SECRETO"}"#,
    ] {
        let (auth, _, _) = auth(move |_| Ok(MockReply::new(400, body)));
        let error = auth.await_tokens(&code()).await.unwrap_err();
        assert!(matches!(error, ConnectorError::Unexpected(_)));
        assert!(!error.to_string().contains("SECRETO"));
        assert!(!format!("{error:?}").contains("SECRETO"));
    }
}

#[tokio::test]
async fn refresh_request_and_rotation() {
    let (auth, transport, _) = auth(|_| Ok(fixture_reply("token.json")));
    let original = XboxTokens {
        user_token: Some("U".into()),
        xsts: Some("X".into()),
        xsts_expires_at: 5,
        user_hash: Some("h".into()),
        xuid: Some("1".into()),
        ..tokens()
    };
    let refreshed = auth.refresh_access(&original).await.unwrap();
    let requests = transport.requests();
    let [request] = requests.as_slice() else {
        panic!("se esperaba una petición");
    };
    assert_eq!(form_value(request, "client_id"), Some(XBOX_CLIENT_ID));
    assert_eq!(form_value(request, "grant_type"), Some("refresh_token"));
    assert_eq!(
        form_value(request, "refresh_token"),
        Some("REFRESH-SECRETO")
    );
    assert_eq!(form_value(request, "scope"), Some(XBOX_SCOPE));
    assert_eq!(request.url().unwrap().path(), "/oauth20_token.srf");
    assert!(request.url().unwrap().query().is_none());
    assert_eq!(refreshed.refresh_token, "REFRESH-SECRETO");
    assert_eq!(refreshed.access_expires_at, NOW_MS + 86_400_000);
    assert_eq!(refreshed.xsts.as_deref(), Some("X"));
    assert_eq!(refreshed.xuid.as_deref(), Some("1"));
}

#[tokio::test]
async fn refresh_keeps_old_refresh_token_when_none_returned() {
    let (auth, _, _) = auth(|_| {
        Ok(MockReply::new(
            200,
            r#"{"token_type":"bearer","expires_in":3600,"access_token":"NUEVO"}"#,
        ))
    });
    let refreshed = auth.refresh_access(&tokens()).await.unwrap();
    assert_eq!(refreshed.refresh_token, "REFRESH-SECRETO");
    assert_eq!(refreshed.access_token, "NUEVO");
}

#[tokio::test]
async fn refresh_failure_is_session_expired() {
    for status in [400, 401] {
        let (auth, _, _) =
            auth(move |_| Ok(MockReply::new(status, r#"{"error":"invalid_grant"}"#)));
        assert_eq!(
            auth.refresh_access(&tokens()).await.unwrap_err(),
            ConnectorError::Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE.into())
        );
    }
}

#[tokio::test]
async fn xsts_chain_uses_t_prefix_and_stores_claims() {
    let (auth, transport, _) = auth(|request| {
        let url = request.url().unwrap();
        match url.host_str() {
            Some("user.auth.xboxlive.com") => Ok(fixture_reply("user_token.json")),
            Some("xsts.auth.xboxlive.com") => Ok(fixture_reply("xsts.json")),
            _ => panic!("host inesperado"),
        }
    });
    let authorized = auth.authorize_xsts(&tokens()).await.unwrap();
    assert_eq!(authorized.user_token.as_deref(), Some("USER-TOKEN-SECRETO"));
    assert_eq!(authorized.xsts.as_deref(), Some("XSTS-SECRETO"));
    assert_eq!(authorized.user_hash.as_deref(), Some("1234567890123456789"));
    assert_eq!(authorized.xuid.as_deref(), Some("2533274800000000"));
    // 2026-11-23T12:43:43.4420645Z en milisegundos desde la época.
    assert_eq!(authorized.xsts_expires_at, 1_795_437_823_442);
    assert_eq!(authorized.refresh_token, "REFRESH-SECRETO");

    let requests = transport.requests();
    let [user_request, xsts_request] = requests.as_slice() else {
        panic!("se esperaban dos peticiones");
    };
    assert_eq!(user_request.method(), "POST");
    assert_eq!(user_request.url().unwrap().path(), "/user/authenticate");
    assert_eq!(
        user_request.header_value("x-xbl-contract-version"),
        Some("1")
    );
    let user_body: Value = serde_json::from_str(user_request.json_body().unwrap()).unwrap();
    assert_eq!(user_body["RelyingParty"], "http://auth.xboxlive.com");
    assert_eq!(user_body["TokenType"], "JWT");
    let properties = &user_body["Properties"];
    assert_eq!(properties["AuthMethod"], "RPS");
    assert_eq!(properties["SiteName"], "user.auth.xboxlive.com");
    assert_eq!(properties["RpsTicket"], "t=ACCESS-SECRETO");

    assert_eq!(xsts_request.url().unwrap().path(), "/xsts/authorize");
    let xsts_body: Value = serde_json::from_str(xsts_request.json_body().unwrap()).unwrap();
    assert_eq!(xsts_body["RelyingParty"], "http://xboxlive.com");
    let properties = &xsts_body["Properties"];
    assert_eq!(properties["SandboxId"], "RETAIL");
    assert_eq!(properties["UserTokens"], json!(["USER-TOKEN-SECRETO"]));
}

#[tokio::test]
async fn xbox_live_request_bodies_match_kotlin() {
    let (auth, transport, _) = auth_with_replies([
        Ok(fixture_reply("user_token.json")),
        Ok(fixture_reply("xsts.json")),
    ]);
    auth.authorize_xsts(&tokens()).await.unwrap();

    let requests = transport.requests();
    let [user_request, xsts_request] = requests.as_slice() else {
        panic!("se esperaban dos peticiones");
    };
    assert_eq!(
        [user_request.json_body(), xsts_request.json_body()],
        [
            Some(
                r#"{"RelyingParty":"http://auth.xboxlive.com","TokenType":"JWT","Properties":{"AuthMethod":"RPS","SiteName":"user.auth.xboxlive.com","RpsTicket":"t=ACCESS-SECRETO"}}"#
            ),
            Some(
                r#"{"RelyingParty":"http://xboxlive.com","TokenType":"JWT","Properties":{"UserTokens":["USER-TOKEN-SECRETO"],"SandboxId":"RETAIL"}}"#
            ),
        ]
    );
}

#[tokio::test]
async fn xsts_error_maps_to_spanish_message() {
    let failing = |code: i64, via_header| {
        auth(move |request| {
            let url = request.url().unwrap();
            if url.host_str().unwrap().starts_with("user") {
                Ok(fixture_reply("user_token.json"))
            } else if via_header {
                Ok(MockReply::new(401, "").header("x-err", code.to_string()))
            } else {
                let body = fixture("xbox/xsts_error_2148916233.json");
                Ok(MockReply::new(
                    401,
                    body.replace("2148916233", &code.to_string()),
                ))
            }
        })
        .0
    };
    for (code, via_header, message) in [
        (
            2148916233,
            false,
            "Esta cuenta Microsoft no tiene perfil de Xbox. Créalo en xbox.com e inténtalo de nuevo.",
        ),
        (
            2148916238,
            true,
            "Las cuentas de menores deben estar en una familia de Microsoft para usar Xbox Live.",
        ),
        (
            12345,
            false,
            "No se pudo iniciar sesión en Xbox Live (código 12345).",
        ),
    ] {
        assert_eq!(
            failing(code, via_header)
                .authorize_xsts(&tokens())
                .await
                .unwrap_err(),
            ConnectorError::Unauthorized(message.into())
        );
    }
}

#[test]
fn xsts_messages_for_known_codes() {
    assert_eq!(
        xsts_error_message(2148916235),
        "Xbox Live no está disponible en tu país o región."
    );
    let age = "Microsoft pide verificar tu edad o tu cuenta tiene un límite de uso. Revísalo en account.microsoft.com.";
    assert_eq!(xsts_error_message(2148916236), age);
    assert_eq!(xsts_error_message(2148916237), age);
}

#[tokio::test]
async fn no_secrets_in_to_string_or_messages() {
    let code = code();
    let tokens = tokens();
    let with_xsts = XboxTokens {
        user_token: Some("U".into()),
        xsts: Some("X".into()),
        ..tokens.clone()
    };
    for text in [code.to_string(), tokens.to_string(), with_xsts.to_string()] {
        for secret in [
            "DEVICE-CODE-SECRETO",
            "REFRESH-SECRETO",
            "ACCESS-SECRETO",
            "USER-TOKEN",
            "XSTS-SECRETO",
        ] {
            assert!(!text.contains(secret));
        }
    }
    assert!(code.to_string().contains("ABCD1234"));
    let (auth, _, _) = auth(|_| {
        Ok(MockReply::new(
            400,
            r#"{"error":"invalid_grant","refresh_token":"REFRESH-SECRETO"}"#,
        ))
    });
    let error = auth.refresh_access(&tokens).await.unwrap_err();
    assert!(matches!(error, ConnectorError::Unauthorized(_)));
    assert!(!error.to_string().contains("SECRETO"));
}

#[tokio::test]
async fn user_token_bad_request_is_session_expired() {
    let (auth, _, _) = auth(|_| Ok(MockReply::new(400, "")));
    assert_eq!(
        auth.authorize_xsts(&tokens()).await.unwrap_err(),
        ConnectorError::Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE.into())
    );
}

#[tokio::test]
async fn device_code_interval_is_at_least_one_second() {
    let (auth, _, clock) = auth_with_replies([
        Ok(pending()),
        Ok(pending()),
        Ok(fixture_reply("token.json")),
    ]);
    let code = XboxDeviceCode {
        interval_seconds: 0,
        ..code()
    };
    auth.await_tokens(&code).await.unwrap();
    assert_eq!(clock.sleeps(), [Duration::from_secs(1); 2]);
}

#[tokio::test]
async fn tokens_json_round_trip() {
    let tokens = XboxTokens {
        user_token: Some("U".into()),
        xsts: Some("X".into()),
        xsts_expires_at: 9,
        user_hash: Some("h".into()),
        xuid: Some("1".into()),
        ..tokens()
    };
    assert_eq!(
        XboxTokens::from_json(&tokens.to_json()).as_ref(),
        Some(&tokens)
    );
    assert!(XboxTokens::from_json("no es json").is_none());
    let store = MemoryXboxTokenStore::new(None);
    assert!(store.load().await.is_none());
    store.save(tokens).await.unwrap();
    assert!(store.load().await.is_some());
}

fn kotlin_tokens() -> XboxTokens {
    XboxTokens {
        refresh_token: "r".into(),
        access_token: "a".into(),
        access_expires_at: 1,
        user_token: None,
        xsts: None,
        xsts_expires_at: 0,
        user_hash: None,
        xuid: None,
    }
}

#[test]
fn reads_tokens_saved_by_kotlin() {
    assert_eq!(XboxTokens::from_json(KOTLIN_TOKENS), Some(kotlin_tokens()));
    assert!(XboxTokens::from_json(r#"["r","a",1,null,null,0,null,null]"#).is_none());
    assert!(XboxTokens::from_json(&KOTLIN_TOKENS.replace(",\"xuid\":null", "")).is_none());
}

#[test]
fn to_json_matches_kotlin() {
    assert_eq!(kotlin_tokens().to_json(), KOTLIN_TOKENS);
}

#[tokio::test]
async fn debug_hides_secrets() {
    let (auth, transport, _) = auth_with_replies([
        Ok(fixture_reply("device_code.json")
            .header("Set-Cookie", "MSPRequ=COOKIE-SECRETO; path=/; HttpOnly")),
        Ok(fixture_reply("token.json")),
        Ok(fixture_reply("user_token.json")),
        Ok(fixture_reply("xsts.json")),
    ]);
    let code = auth.start_device_code().await.unwrap();
    let auth_debug = format!("{auth:?}");
    let tokens = auth.await_tokens(&code).await.unwrap();
    let tokens = auth.authorize_xsts(&tokens).await.unwrap();

    assert_eq!(format!("{tokens:?}"), "XboxTokens(***)");
    assert_eq!(tokens.to_string(), "XboxTokens(***)");
    let code_display = "XboxDeviceCode(userCode=ABCD1234, verificationUri=https://www.microsoft.com/link, deviceCode=***)";
    assert_eq!(format!("{code:?}"), code_display);
    assert_eq!(code.to_string(), code_display);
    assert!(!auth_debug.contains("SECRETO"));
    let requests = transport.requests();
    assert_eq!(
        requests[1].header_value("Cookie"),
        Some("MSPRequ=COOKIE-SECRETO")
    );
    for request in requests {
        assert!(!request.url().unwrap().as_str().contains("SECRETO"));
        assert!(!format!("{request:?}").contains("SECRETO"));
    }
}
