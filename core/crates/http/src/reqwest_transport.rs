use std::time::Duration;

use async_trait::async_trait;
use logros_model::ConnectorError;
use reqwest::header::CONTENT_TYPE;
use reqwest::redirect::Policy;
use reqwest::{Client, Method};
use url::Url;

use crate::{HttpRequest, HttpTransport, RawResponse, TransportError};

/// Agente de usuario predeterminado del transporte HTTP de CrossScore.
pub const USER_AGENT: &str = concat!("CrossScore/", env!("CARGO_PKG_VERSION"));
const MAX_REDIRECT_HOPS: usize = 10;

pub struct ReqwestTransport {
    follows_redirects: Client,
    no_redirects: Client,
}

impl ReqwestTransport {
    pub fn new() -> Result<Self, ConnectorError> {
        fn build(policy: Policy) -> Result<Client, ConnectorError> {
            Client::builder()
                .redirect(policy)
                .user_agent(USER_AGENT)
                .timeout(Duration::from_secs(30))
                .connect_timeout(Duration::from_secs(15))
                .build()
                .map_err(|_| {
                    ConnectorError::Unexpected("Error inesperado al crear el cliente HTTP".into())
                })
        }

        let redirect_limit = Policy::limited(MAX_REDIRECT_HOPS);
        Ok(Self {
            follows_redirects: build(Policy::custom(move |attempt| {
                let previous = attempt.previous();
                let hops = previous.len();
                match previous.last() {
                    Some(from) if allows_redirect(from, attempt.url(), hops) => attempt.follow(),
                    _ if hops > MAX_REDIRECT_HOPS => redirect_limit.redirect(attempt),
                    _ => attempt.stop(),
                }
            }))?,
            no_redirects: build(Policy::none())?,
        })
    }
}

fn allows_redirect(from: &Url, to: &Url, hops: usize) -> bool {
    hops <= MAX_REDIRECT_HOPS && !(from.scheme() == "https" && to.scheme() == "http")
}

#[async_trait]
impl HttpTransport for ReqwestTransport {
    async fn send(&self, req: &HttpRequest) -> Result<RawResponse, TransportError> {
        let client = if req.follows_redirects() {
            &self.follows_redirects
        } else {
            &self.no_redirects
        };
        let url = req.url().ok_or(TransportError::Other)?;
        let method =
            Method::from_bytes(req.method().as_bytes()).map_err(|_| TransportError::Other)?;
        let mut request = client.request(method, url);
        for (name, value) in req.headers() {
            request = request.header(name.as_str(), value.as_str());
        }
        if let Some(form) = req.form() {
            request = request.form(form);
        } else if let Some(json) = req.json_body() {
            if req.header_value(CONTENT_TYPE.as_str()).is_none() {
                request = request.header(CONTENT_TYPE, "application/json");
            }
            request = request.body(json.to_owned());
        }

        let response = request
            .send()
            .await
            .map_err(|err| transport_error(err, None))?;
        let status = response.status().as_u16();
        let headers = response
            .headers()
            .iter()
            .map(|(name, value)| {
                (
                    name.as_str().to_owned(),
                    String::from_utf8_lossy(value.as_bytes()).into_owned(),
                )
            })
            .collect();
        let body = response
            .text()
            .await
            .map_err(|err| transport_error(err, Some(status)))?;
        Ok(RawResponse {
            status,
            headers,
            body,
        })
    }
}

fn transport_error(error: reqwest::Error, known_status: Option<u16>) -> TransportError {
    let kind = if error.is_timeout() {
        TransportError::Timeout
    } else if error.is_connect() {
        TransportError::Connect
    } else if error.is_request() || error.is_body() || error.is_decode() {
        TransportError::Io
    } else {
        TransportError::Other
    };
    let status = known_status.or_else(|| error.status().map(|s| s.as_u16()));
    match status {
        Some(status) => tracing::warn!(
            target: "logros_http",
            "error de transporte {} estado={status}",
            kind.as_str()
        ),
        None => tracing::warn!(
            target: "logros_http",
            "error de transporte {} estado=-",
            kind.as_str()
        ),
    }
    kind
}

#[cfg(test)]
mod tests {
    use super::allows_redirect;
    use url::Url;

    #[test]
    fn rejects_https_to_http_downgrades() {
        let https = Url::parse("https://example.test/").unwrap();
        let http = Url::parse("http://example.test/").unwrap();

        assert!(!allows_redirect(&https, &http, 1));
        assert!(allows_redirect(&https, &https, 1));
        assert!(allows_redirect(&http, &https, 1));
        assert!(allows_redirect(&http, &http, 1));
    }

    #[test]
    fn allows_at_most_ten_redirect_hops() {
        let from = Url::parse("https://example.test/").unwrap();
        let to = Url::parse("https://other.example.test/").unwrap();

        assert!(allows_redirect(&from, &to, 10));
        assert!(!allows_redirect(&from, &to, 11));
    }
}
