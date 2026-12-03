use std::fmt;

use async_trait::async_trait;

use crate::HttpRequest;

pub struct RawResponse {
    pub status: u16,
    /// Nombres en minúsculas, con una entrada por cada valor.
    pub headers: Vec<(String, String)>,
    pub body: String,
}

impl fmt::Debug for RawResponse {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RawResponse")
            .field("status", &self.status)
            .finish_non_exhaustive()
    }
}

#[derive(Debug, Clone, PartialEq)]
pub enum TransportError {
    Timeout,
    Connect,
    Io,
    Other,
}

impl TransportError {
    pub const fn as_str(&self) -> &'static str {
        match self {
            Self::Timeout => "Timeout",
            Self::Connect => "Connect",
            Self::Io => "Io",
            Self::Other => "Other",
        }
    }
}

#[async_trait]
pub trait HttpTransport: Send + Sync {
    async fn send(&self, req: &HttpRequest) -> Result<RawResponse, TransportError>;
}
