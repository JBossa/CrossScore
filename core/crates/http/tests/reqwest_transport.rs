#![allow(clippy::unwrap_used)]

use std::sync::Arc;

use logros_http::{ApiClient, HttpRequest, ReqwestTransport};
use logros_model::ConnectorError;
use tokio::io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpListener;
use tokio::task::JoinHandle;

fn client() -> ApiClient {
    ApiClient::new(Arc::new(ReqwestTransport::new().unwrap()))
}

async fn serve_once(response: &'static str) -> (String, JoinHandle<(String, String)>) {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}/", listener.local_addr().unwrap());
    let server = tokio::spawn(async move {
        let (stream, _) = listener.accept().await.unwrap();
        let mut stream = BufReader::new(stream);
        let mut head = String::new();
        stream.read_line(&mut head).await.unwrap();

        let mut content_length = 0;
        loop {
            let mut line = String::new();
            assert_ne!(stream.read_line(&mut line).await.unwrap(), 0);
            if line == "\r\n" {
                break;
            }
            if let Some((name, value)) = line.split_once(':')
                && name.eq_ignore_ascii_case("content-length")
            {
                content_length = value.trim().parse().unwrap();
            }
            head.push_str(&line);
        }
        let mut body = vec![0; content_length];
        stream.read_exact(&mut body).await.unwrap();
        stream
            .get_mut()
            .write_all(response.as_bytes())
            .await
            .unwrap();
        (head, String::from_utf8(body).unwrap())
    });
    (url, server)
}

#[tokio::test]
async fn does_not_follow_redirects_when_asked() {
    let (url, server) = serve_once(
        "HTTP/1.1 302 Found\r\nLocation: app://redirect?code=abc\r\nContent-Length: 0\r\n\r\n",
    )
    .await;
    let r = client()
        .send("Servicio", HttpRequest::get(&url).no_redirects())
        .await
        .unwrap();
    server.await.unwrap();

    assert_eq!(r.status, 302);
    assert_eq!(r.location.as_deref(), Some("app://redirect?code=abc"));
}

#[tokio::test]
async fn keeps_every_set_cookie() {
    let (url, server) = serve_once(concat!(
        "HTTP/1.1 200 OK\r\nSet-Cookie: a=1; Path=/\r\nSet-Cookie: b=2\r\n",
        "X-Err: 42\r\nRetry-After: 6\r\nContent-Length: 0\r\n\r\n"
    ))
    .await;
    let r = client()
        .send("Servicio", HttpRequest::get(&url))
        .await
        .unwrap();
    server.await.unwrap();

    assert_eq!(r.set_cookies, ["a=1; Path=/", "b=2"]);
    assert_eq!(r.x_err.as_deref(), Some("42"));
    assert_eq!(r.retry_after_seconds, Some(6));
}

#[tokio::test]
async fn reads_retry_after_from_real_429() {
    let (url, server) =
        serve_once("HTTP/1.1 429 Too Many Requests\r\nRetry-After: 7\r\nContent-Length: 0\r\n\r\n")
            .await;
    let e = client()
        .send("Servicio", HttpRequest::get(&url))
        .await
        .unwrap_err();
    server.await.unwrap();

    assert_eq!(
        e,
        ConnectorError::RateLimited {
            retry_after_seconds: Some(7),
        }
    );
}

#[tokio::test]
async fn connection_refused_is_sanitized_network() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    drop(listener);
    let e = client()
        .send(
            "Servicio",
            HttpRequest::get(&format!("http://{addr}/?key=SECRETO")),
        )
        .await
        .unwrap_err();
    assert_eq!(e, ConnectorError::Network("Connect".into()));
    assert!(!format!("{e:?}").contains("SECRETO"));
}

#[tokio::test]
async fn sends_post_form_and_json_with_their_content_types() {
    const RESPONSE: &str = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok";
    let (url, server) = serve_once(RESPONSE).await;
    let c = client();
    let req = HttpRequest::post_form(&url, &[("a", "x +"), ("a", "y")])
        .query("mode", "form")
        .header("X-Sample", "value");
    let r = c.send("Servicio", req).await.unwrap();
    let (head, body) = server.await.unwrap();
    assert_eq!(r.body, "ok");
    assert!(head.starts_with("POST /?mode=form HTTP/1.1\r\n"));
    let headers = head.to_ascii_lowercase();
    assert!(headers.contains("content-type: application/x-www-form-urlencoded\r\n"));
    assert!(headers.contains("x-sample: value\r\n"));
    assert_eq!(body, "a=x+%2B&a=y");

    let (url, server) = serve_once(RESPONSE).await;
    let json = r#"{"a":3}"#;
    c.send("Servicio", HttpRequest::post_json(&url, json.into()))
        .await
        .unwrap();
    let (head, body) = server.await.unwrap();
    assert!(head.starts_with("POST / HTTP/1.1\r\n"));
    assert!(
        head.to_ascii_lowercase()
            .contains("content-type: application/json\r\n")
    );
    assert_eq!(body, json);
}

#[tokio::test]
async fn sends_user_agent_with_either_redirect_setting() {
    let client = client();
    for follow_redirects in [true, false] {
        let (url, server) = serve_once("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n").await;
        let request = HttpRequest::get(&url);
        let request = if follow_redirects {
            request
        } else {
            request.no_redirects()
        };
        client.send("Servicio", request).await.unwrap();
        let (head, _) = server.await.unwrap();
        let user_agent = head
            .lines()
            .filter_map(|line| line.split_once(':'))
            .find(|(name, _)| name.eq_ignore_ascii_case("user-agent"))
            .map(|(_, value)| value.trim());
        assert_eq!(
            user_agent,
            Some(concat!("CrossScore/", env!("CARGO_PKG_VERSION")))
        );
    }
}

#[tokio::test]
#[ignore]
async fn real_tls_handshake() {
    let response = client()
        .send(
            "RetroAchievements",
            HttpRequest::get("https://retroachievements.org/robots.txt"),
        )
        .await
        .unwrap();
    assert!(response.status < 400, "HTTP {}", response.status);
}
