#![allow(clippy::unwrap_used)]

use std::sync::Arc;

use logros_connector_psn::{
    PSN_BASIC_AUTH, PSN_CLIENT_ID, PSN_INVALID_NPSSO_MESSAGE, PSN_REDIRECT_URI, PSN_SCOPE,
    PSN_SESSION_EXPIRED_MESSAGE, PsnAuth, PsnTokens, clean_npsso, psn_code_from_redirect,
};
use logros_http::testing::{ManualClock, MockReply, MockTransport, fixture};
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;

const KOTLIN_TOKENS: &str =
    r#"{"accessToken":"a","accessExpiresAt":1,"refreshToken":"r","refreshExpiresAt":2}"#;

fn auth(reply: impl Fn() -> MockReply + Send + Sync + 'static) -> (PsnAuth, MockTransport) {
    let transport = MockTransport::new(move |_| Ok(reply()));
    let auth = PsnAuth::new(
        ApiClient::new(Arc::new(transport.clone())),
        Arc::new(ManualClock::new(1_000_000)),
    );
    (auth, transport)
}

fn form_value<'a>(request: &'a HttpRequest, name: &str) -> Option<&'a str> {
    request
        .form()?
        .iter()
        .find_map(|(key, value)| (key == name).then_some(value.as_str()))
}

#[test]
fn clean_npsso_accepts_raw_quoted_and_json() {
    assert_eq!(clean_npsso("abc"), "abc");
    assert_eq!(clean_npsso(" \"abc\" "), "abc");
    assert_eq!(clean_npsso(r#"{"npsso":"abc"}"#), "abc");
    assert_eq!(clean_npsso("  {\n \"npsso\" : \"abc\"\n}  "), "abc");
}

#[tokio::test]
async fn code_from_npsso_reads_location_without_following_redirect() {
    let (auth, transport) = auth(|| {
        MockReply::new(302, "").header(
            "Location",
            "com.scee.psxandroid.scecompcall://redirect/?code=v3.XYZ&cid=1",
        )
    });
    assert_eq!(auth.code_from_npsso("MI-NPSSO").await.unwrap(), "v3.XYZ");
    let requests = transport.requests();
    let [request] = requests.as_slice() else {
        panic!("expected one request")
    };
    let url = request.url().unwrap();
    assert_eq!(request.method(), "GET");
    assert_eq!(url.host_str(), Some("ca.account.sony.com"));
    assert_eq!(url.path(), "/api/authz/v3/oauth/authorize");
    assert_eq!(request.header_value("Cookie"), Some("npsso=MI-NPSSO"));
    assert!(!request.follows_redirects());
    assert!(!url.as_str().contains("MI-NPSSO"));
    let params: std::collections::HashMap<_, _> = url.query_pairs().collect();
    assert_eq!(params["access_type"], "offline");
    assert_eq!(params["client_id"], PSN_CLIENT_ID);
    assert_eq!(params["redirect_uri"], PSN_REDIRECT_URI);
    assert_eq!(params["response_type"], "code");
    assert_eq!(params["scope"], PSN_SCOPE);
    assert_eq!(
        url.as_str(),
        concat!(
            "https://ca.account.sony.com/api/authz/v3/oauth/authorize?access_type=offline",
            "&client_id=09515159-7237-4370-9b40-3806e67c0891",
            "&redirect_uri=com.scee.psxandroid.scecompcall%3A%2F%2Fredirect",
            "&response_type=code&scope=psn%3Amobile.v2.core%20psn%3Aclientapp",
        )
    );
}

#[tokio::test]
async fn invalid_npsso_is_unauthorized() {
    let (no_code, _) = auth(|| {
        MockReply::new(302, "").header("Location", "https://my.account.sony.com/error?x=1")
    });
    let error = no_code.code_from_npsso("SECRETO-NPSSO").await.unwrap_err();
    assert_eq!(
        error,
        ConnectorError::Unauthorized(PSN_INVALID_NPSSO_MESSAGE.into())
    );
    assert!(!error.to_string().contains("SECRETO-NPSSO"));
    let (ok, _) = auth(|| MockReply::new(200, "<html/>"));
    assert_eq!(
        ok.code_from_npsso("SECRETO-NPSSO").await.unwrap_err(),
        error
    );
}

#[tokio::test]
async fn tokens_from_code_posts_form_with_basic_auth() {
    let (client, transport) = auth(|| {
        MockReply::new(200, fixture("psn/tokens.json")).header("Content-Type", "application/json")
    });
    let tokens = client.tokens_from_code("v3.XYZ").await.unwrap();
    let requests = transport.requests();
    let [request] = requests.as_slice() else {
        panic!("expected one request")
    };
    assert_eq!(request.method(), "POST");
    let url = request.url().unwrap();
    assert_eq!(url.path(), "/api/authz/v3/oauth/token");
    assert!(url.query().is_none());
    assert_eq!(request.header_value("Authorization"), Some(PSN_BASIC_AUTH));
    assert_eq!(form_value(request, "code"), Some("v3.XYZ"));
    assert_eq!(form_value(request, "redirect_uri"), Some(PSN_REDIRECT_URI));
    assert_eq!(
        form_value(request, "grant_type"),
        Some("authorization_code")
    );
    assert_eq!(form_value(request, "token_format"), Some("jwt"));
    assert_eq!(tokens.access_token, "ACCESS-TOKEN-1");
    assert_eq!(tokens.access_expires_at, 1_000_000 + 3599 * 1000);
    assert_eq!(tokens.refresh_token, "REFRESH-TOKEN-1");
    assert_eq!(tokens.refresh_expires_at, 1_000_000 + 5_183_999 * 1000);

    let (client, _) = auth(|| {
        let body = fixture("psn/tokens.json").replace(":3599", ":\"3599\"");
        MockReply::new(200, body.replace(":5183999", ":5183999e0"))
    });
    assert_eq!(client.tokens_from_code("v3.XYZ").await.unwrap(), tokens);
}

#[tokio::test]
async fn refresh_posts_refresh_grant() {
    let (auth, transport) = auth(|| MockReply::new(200, fixture("psn/tokens.json")));
    auth.refresh("R-OLD").await.unwrap();
    let requests = transport.requests();
    let [request] = requests.as_slice() else {
        panic!("expected one request")
    };
    assert_eq!(form_value(request, "refresh_token"), Some("R-OLD"));
    assert_eq!(form_value(request, "grant_type"), Some("refresh_token"));
    assert_eq!(form_value(request, "token_format"), Some("jwt"));
    assert_eq!(form_value(request, "scope"), Some(PSN_SCOPE));
}

#[tokio::test]
async fn refresh_failure_is_session_expired() {
    for status in [400, 401] {
        let (auth, _) = auth(move || MockReply::new(status, fixture("psn/token_error.json")));
        assert_eq!(
            auth.refresh("R-SECRETO").await.unwrap_err(),
            ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into()),
        );
    }
}

#[tokio::test]
async fn unreadable_token_response_is_unexpected_without_detail() {
    for body in [
        r#"{"access_token":"SECRETO""#,
        r#"["SECRETO",1,"REFRESH",2]"#,
    ] {
        let (auth, _) = auth(move || MockReply::new(200, body));
        let error = auth.tokens_from_code("c").await.unwrap_err();
        assert!(matches!(error, ConnectorError::Unexpected(_)));
        assert!(!error.to_string().contains("SECRETO"));
    }
}

fn tokens(access_token: &str, refresh_token: &str) -> PsnTokens {
    PsnTokens {
        access_token: access_token.into(),
        access_expires_at: 1,
        refresh_token: refresh_token.into(),
        refresh_expires_at: 2,
    }
}

#[test]
fn tokens_to_string_hides_secrets() {
    assert_eq!(tokens("ACC", "REF").to_string(), "PsnTokens(***)");
}

#[test]
fn tokens_json_round_trip() {
    let tokens = tokens("ACC", "REF");
    assert_eq!(
        PsnTokens::from_json(&tokens.to_json()).as_ref(),
        Some(&tokens)
    );
    assert_eq!(PsnTokens::from_json("basura"), None);
    assert_eq!(PsnTokens::from_json(r#"{"accessToken":1}"#), None);
    assert_eq!(PsnTokens::from_json(r#"["ACC",1,"REF",2]"#), None);
    assert_eq!(
        PsnTokens::from_json(
            r#"{"accessToken":"ACC","accessExpiresAt":"1","refreshToken":"REF","refreshExpiresAt":2}"#
        ),
        Some(tokens),
    );
}

#[test]
fn redirect_parsing() {
    let redirect = "com.scee.psxandroid.scecompcall://redirect/";
    assert_eq!(
        psn_code_from_redirect(&format!("{redirect}?code=v3.XYZ&cid=1")).as_deref(),
        Some("v3.XYZ")
    );
    assert_eq!(
        psn_code_from_redirect(&format!("{redirect}?error=access_denied")),
        None
    );
    assert_eq!(psn_code_from_redirect(&format!("{redirect}?code=")), None);
    assert_eq!(psn_code_from_redirect("basura"), None);
}

#[test]
fn reads_tokens_saved_by_kotlin() {
    let t = PsnTokens::from_json(KOTLIN_TOKENS).unwrap();
    assert_eq!(
        (
            t.access_token.as_str(),
            t.access_expires_at,
            t.refresh_token.as_str(),
            t.refresh_expires_at
        ),
        ("a", 1, "r", 2)
    );
}

#[test]
fn to_json_matches_kotlin() {
    assert_eq!(tokens("a", "r").to_json(), KOTLIN_TOKENS);
}
