//! Transporte, reloj y fixtures para las pruebas de los conectores.

use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use async_trait::async_trait;

use crate::{Clock, HttpRequest, HttpTransport, RawResponse, TransportError};

type ReplyFn = dyn Fn(&HttpRequest) -> Result<MockReply, TransportError> + Send + Sync;

#[derive(Clone)]
pub struct MockTransport {
    reply: Arc<ReplyFn>,
    requests: Arc<Mutex<Vec<HttpRequest>>>,
}

impl MockTransport {
    pub fn new(
        f: impl Fn(&HttpRequest) -> Result<MockReply, TransportError> + Send + Sync + 'static,
    ) -> Self {
        Self {
            reply: Arc::new(f),
            requests: Arc::new(Mutex::new(Vec::new())),
        }
    }

    pub fn requests(&self) -> Vec<HttpRequest> {
        self.requests
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }
}

#[async_trait]
impl HttpTransport for MockTransport {
    async fn send(&self, req: &HttpRequest) -> Result<RawResponse, TransportError> {
        self.requests
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .push(req.clone());
        (self.reply)(req).map(|reply| reply.0)
    }
}

pub struct MockReply(RawResponse);

impl MockReply {
    pub fn new(status: u16, body: impl Into<String>) -> Self {
        Self(RawResponse {
            status,
            headers: Vec::new(),
            body: body.into(),
        })
    }

    pub fn header(mut self, key: impl AsRef<str>, value: impl Into<String>) -> Self {
        self.0
            .headers
            .push((key.as_ref().to_ascii_lowercase(), value.into()));
        self
    }
}

struct ManualTime {
    now_millis: i64,
    sleeps: Vec<Duration>,
}

pub struct ManualClock(Mutex<ManualTime>);

impl ManualClock {
    pub fn new(start_ms: i64) -> Self {
        Self(Mutex::new(ManualTime {
            now_millis: start_ms,
            sleeps: Vec::new(),
        }))
    }

    pub fn sleeps(&self) -> Vec<Duration> {
        self.0
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .sleeps
            .clone()
    }

    pub fn set(&self, ms: i64) {
        self.0
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .now_millis = ms;
    }
}

#[async_trait]
impl Clock for ManualClock {
    fn now_millis(&self) -> i64 {
        self.0
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .now_millis
    }

    async fn sleep(&self, d: Duration) {
        let mut time = self.0.lock().unwrap_or_else(PoisonError::into_inner);
        time.sleeps.push(d);
        let millis = i128::from(time.now_millis) + d.as_millis() as i128;
        time.now_millis = i64::try_from(millis).unwrap_or(i64::MAX);
    }
}

pub fn fixture(rel: &str) -> String {
    let path = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures")
        .join(rel);
    std::fs::read_to_string(path).expect("no se pudo leer el fixture")
}
