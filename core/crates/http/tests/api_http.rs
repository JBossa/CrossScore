#![allow(clippy::unwrap_used)]

use std::error::Error;
use std::sync::Arc;
use std::time::Duration;

use logros_http::json::{decode_or_unexpected, lenient_f64, lenient_i64};
use logros_http::testing::{ManualClock, MockReply, MockTransport};
use logros_http::{ApiClient, ApiResponse, Clock, HttpRequest, RawResponse, TransportError};
use logros_model::{ConnectorError, TokenSaveError};
use serde::Deserialize;

fn client(
    reply: impl Fn(&HttpRequest) -> Result<MockReply, TransportError> + Send + Sync + 'static,
) -> ApiClient {
    ApiClient::new(Arc::new(MockTransport::new(reply)))
}

#[derive(Debug, Deserialize, PartialEq)]
struct Sample {
    a: i32,
}

#[tokio::test]
async fn io_exception_is_network_without_secrets() {
    let c = client(|_| Err(TransportError::Io));
    let e = c
        .send("Servicio", HttpRequest::get("https://x?key=SECRETO"))
        .await
        .unwrap_err();
    assert_eq!(e, ConnectorError::Network("Io".into()));
    assert!(!format!("{e} {e:?}").contains("SECRETO"));
    assert!(e.source().is_none());
}

#[tokio::test]
async fn status429_reads_retry_after() {
    let c = client(|_| Ok(MockReply::new(429, "").header("Retry-After", "12")));
    let e = c
        .send("Servicio", HttpRequest::get("https://x"))
        .await
        .unwrap_err();
    assert_eq!(
        e,
        ConnectorError::RateLimited {
            retry_after_seconds: Some(12),
        }
    );
}

#[tokio::test]
async fn other_statuses_are_returned() {
    let c = client(|_| Ok(MockReply::new(403, "x")));
    assert_eq!(
        c.send("Servicio", HttpRequest::get("https://x"))
            .await
            .unwrap(),
        ApiResponse {
            status: 403,
            body: "x".into(),
            retry_after_seconds: None,
            location: None,
            set_cookies: vec![],
            x_err: None,
        }
    );
}

#[tokio::test]
async fn unexpected_exception_does_not_leak_message() {
    let c = client(|_| Err(TransportError::Other));
    let e = c
        .send("Servicio", HttpRequest::get("https://x?key=SECRETO"))
        .await
        .unwrap_err();
    assert_eq!(
        e,
        ConnectorError::Unexpected("Error inesperado al llamar a Servicio".into())
    );
    assert_eq!(e.to_string(), "Error inesperado al llamar a Servicio");
    assert!(!format!("{e:?}").contains("SECRETO"));
}

#[test]
fn decode_failure_does_not_leak_body() {
    let e = decode_or_unexpected::<Sample>("Servicio", "{\"a\": SECRETO").unwrap_err();
    assert_eq!(
        e,
        ConnectorError::Unexpected("Respuesta inesperada de Servicio".into())
    );
    assert_eq!(e.to_string(), "Respuesta inesperada de Servicio");
    assert!(!format!("{e:?}").contains("SECRETO"));
}

#[test]
fn decode_success() {
    assert_eq!(
        decode_or_unexpected::<Sample>("Servicio", r#"{"a":3}"#).unwrap(),
        Sample { a: 3 }
    );
}

#[test]
fn api_response_to_string_hides_body_and_location() {
    let r = ApiResponse {
        status: 200,
        body: "token-SECRETO".into(),
        retry_after_seconds: None,
        location: Some("app://redirect?code=SECRETO".into()),
        set_cookies: vec!["cookie=SECRETO".into()],
        x_err: None,
    };
    assert_eq!(
        format!("{r:?}"),
        "ApiResponse(status=200, body=<13 chars>, location=present, retryAfterSeconds=null)"
    );
    let r = ApiResponse {
        body: "á🎮".into(),
        location: None,
        retry_after_seconds: Some(7),
        ..r
    };
    assert_eq!(
        format!("{r:?}"),
        "ApiResponse(status=200, body=<3 chars>, location=absent, retryAfterSeconds=7)"
    );
}

#[test]
fn network_keeps_only_the_cause_class_name() {
    let e = ConnectorError::Network("Io".into());
    assert_eq!(e.to_string(), "network (Io)");
    assert_eq!(format!("{e:?}"), "Network(\"Io\")");
    assert!(e.source().is_none());
}

#[test]
fn debug_hides_secrets() {
    let req = HttpRequest::post_form(
        "https://user:SECRETO@h/p?key=SECRETO#SECRETO",
        &[("token", "SECRETO")],
    )
    .header("x-webapi-key", "SECRETO")
    .query("other", "SECRETO");
    let s = format!("{req:?}");
    assert!(s.contains("POST") && s.contains("\"h\"") && s.contains("\"/p\""));
    assert!(!s.contains("SECRETO"));

    let raw = RawResponse {
        status: 200,
        headers: vec![("set-cookie".into(), "a=SECRETO".into())],
        body: "SECRETO".into(),
    };
    assert!(!format!("{raw:?}").contains("SECRETO"));
}

#[test]
fn lenient_numbers() {
    #[derive(Deserialize)]
    struct Numbers {
        #[serde(deserialize_with = "lenient_i64")]
        n: Option<i64>,
        #[serde(deserialize_with = "lenient_f64")]
        f: Option<f64>,
    }

    for json in [r#"{"n":" 12 ","f":" 1.5 "}"#, r#"{"n":12,"f":1.5}"#] {
        let numbers: Numbers = serde_json::from_str(json).unwrap();
        assert_eq!(numbers.n, Some(12));
        assert_eq!(numbers.f, Some(1.5));
    }
    for json in [
        r#"{"n":"x","f":"x"}"#,
        r#"{"n":null,"f":null}"#,
        r#"{"n":1.5,"f":true}"#,
        r#"{"n":{},"f":[]}"#,
    ] {
        let numbers: Numbers = serde_json::from_str(json).unwrap();
        assert_eq!(numbers.n, None);
        assert_eq!(numbers.f, None);
    }
}

#[tokio::test]
async fn invalid_url_is_unexpected_without_reaching_transport() {
    let transport = MockTransport::new(|_| panic!("no debe enviarse la petición"));
    let c = ApiClient::new(Arc::new(transport.clone()));
    let e = c
        .send("Servicio", HttpRequest::get("://SECRETO"))
        .await
        .unwrap_err();
    assert_eq!(e.to_string(), "Error inesperado al llamar a Servicio");
    assert!(transport.requests().is_empty());
}

#[tokio::test]
async fn timeout_is_sanitized_and_request_is_recorded() {
    let transport = MockTransport::new(|_| Err(TransportError::Timeout));
    let c = ApiClient::new(Arc::new(transport.clone()));
    let e = c
        .send(
            "Servicio",
            HttpRequest::get("https://x/?q=one")
                .query("q", "two +")
                .header("X-Key", "value"),
        )
        .await
        .unwrap_err();
    assert_eq!(e, ConnectorError::Network("Timeout".into()));
    let requests = transport.requests();
    assert_eq!(requests.len(), 1);
    let req = &requests[0];
    assert_eq!(req.method(), "GET");
    assert!(req.follows_redirects());
    assert_eq!(req.header_value("x-kEy"), Some("value"));
    assert_eq!(req.url().unwrap().query(), Some("q=one&q=two+%2B"));
}

#[tokio::test]
async fn manual_clock_records_sleep_and_advances() {
    let clock = ManualClock::new(100);
    let first = Duration::from_millis(12);
    let second = Duration::from_secs(1);
    clock.sleep(first).await;
    assert_eq!(clock.now_millis(), 112);
    clock.set(30);
    clock.sleep(second).await;
    assert_eq!(clock.now_millis(), 1_030);
    assert_eq!(clock.sleeps(), [first, second]);
}

#[test]
fn displays_connector_messages_verbatim() {
    assert_eq!(
        ConnectorError::Unauthorized("caducado".into()).to_string(),
        "caducado"
    );
    assert_eq!(TokenSaveError.to_string(), "token save failed");
}

#[tokio::test]
async fn spawn_background_tracks_completion_across_clones() {
    let c = client(|_| Ok(MockReply::new(200, "")));
    let cloned = c.clone();
    assert_eq!(c.background_tasks(), 0);
    assert_eq!(cloned.background_tasks(), 0);

    let release = Arc::new(tokio::sync::Notify::new());
    let wait_release = Arc::clone(&release);
    let handle = cloned.spawn_background(async move {
        wait_release.notified().await;
        42_u32
    });

    // El contador sube de inmediato antes de hacer polling, compartido con todos los clones.
    assert_eq!(c.background_tasks(), 1);
    assert_eq!(cloned.background_tasks(), 1);

    release.notify_one();
    assert_eq!(handle.await.unwrap(), 42);
    c.wait_background_tasks().await;
    assert_eq!(c.background_tasks(), 0);
    assert_eq!(cloned.background_tasks(), 0);
}

#[tokio::test]
async fn spawn_background_decrements_on_panic_and_abort() {
    let c = client(|_| Ok(MockReply::new(200, "")));

    let panicking = c.spawn_background(async {
        panic!("fallo simulado en tarea de fondo");
    });
    assert!(panicking.await.unwrap_err().is_panic());
    assert_eq!(c.background_tasks(), 0);

    let stuck = c.spawn_background(async {
        std::future::pending::<()>().await;
    });
    assert_eq!(c.background_tasks(), 1);
    stuck.abort();
    assert!(stuck.await.unwrap_err().is_cancelled());
    assert_eq!(c.background_tasks(), 0);
}
