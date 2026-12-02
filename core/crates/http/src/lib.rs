//! Cliente HTTP compartido por los conectores: respuestas, saneo de errores y ritmo de peticiones.
#![forbid(unsafe_code)]

mod client;
mod clock;
pub mod json;
mod request;
mod reqwest_transport;
mod transport;

#[cfg(feature = "testing")]
#[allow(clippy::expect_used, clippy::unwrap_used)]
pub mod testing;

pub use client::{ApiClient, ApiResponse};
pub use clock::{Clock, SystemClock};
pub use request::HttpRequest;
pub use reqwest_transport::{ReqwestTransport, USER_AGENT};
pub use transport::{HttpTransport, RawResponse, TransportError};
