use std::fmt;
use std::sync::Arc;

use logros_model::ConnectorError;

use crate::{HttpRequest, HttpTransport, TransportError};

#[derive(Clone)]
pub struct ApiClient {
    transport: Arc<dyn HttpTransport>,
}

impl ApiClient {
    pub fn new(transport: Arc<dyn HttpTransport>) -> Self {
        Self { transport }
    }

    pub async fn send(
        &self,
        service: &str,
        req: HttpRequest,
    ) -> Result<ApiResponse, ConnectorError> {
        let unexpected =
            || ConnectorError::Unexpected(format!("Error inesperado al llamar a {service}"));
        if req.parsed_url().is_none() {
            return Err(unexpected());
        }
        let raw = self.transport.send(&req).await.map_err(|error| {
            let cause = match error {
                TransportError::Timeout => "Timeout",
                TransportError::Connect => "Connect",
                TransportError::Io => "Io",
                TransportError::Other => return unexpected(),
            };
            ConnectorError::Network(cause.into())
        })?;

        let header = |name: &str| {
            raw.headers
                .iter()
                .find(|(key, _)| key == name)
                .map(|(_, value)| value.as_str())
        };
        let retry_after_seconds = header("retry-after").and_then(|value| value.trim().parse().ok());
        if raw.status == 429 {
            return Err(ConnectorError::RateLimited {
                retry_after_seconds,
            });
        }

        Ok(ApiResponse {
            status: raw.status,
            body: raw.body,
            retry_after_seconds,
            location: header("location").map(str::to_owned),
            x_err: header("x-err").map(str::to_owned),
            set_cookies: raw
                .headers
                .into_iter()
                .filter_map(|(key, value)| (key == "set-cookie").then_some(value))
                .collect(),
        })
    }
}

#[derive(PartialEq)]
pub struct ApiResponse {
    pub status: u16,
    pub body: String,
    pub retry_after_seconds: Option<u64>,
    pub location: Option<String>,
    pub set_cookies: Vec<String>,
    pub x_err: Option<String>,
}

impl fmt::Debug for ApiResponse {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let location = if self.location.is_some() {
            "present"
        } else {
            "absent"
        };
        write!(
            f,
            "ApiResponse(status={}, body=<{} chars>, location={location}, retryAfterSeconds=",
            self.status,
            self.body.encode_utf16().count(),
        )?;
        match self.retry_after_seconds {
            Some(seconds) => write!(f, "{seconds})"),
            None => f.write_str("null)"),
        }
    }
}
