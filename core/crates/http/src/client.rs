use std::fmt;
use std::future::Future;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};

use logros_model::ConnectorError;
use tokio::sync::Notify;
use tokio::task::JoinHandle;

use crate::{HttpRequest, HttpTransport, TransportError};

struct BackgroundTasks {
    active: AtomicUsize,
    drained: Notify,
}

impl BackgroundTasks {
    fn new() -> Self {
        Self {
            active: AtomicUsize::new(0),
            drained: Notify::new(),
        }
    }

    fn track(self: &Arc<Self>) -> BackgroundTaskGuard {
        self.active.fetch_add(1, Ordering::AcqRel);
        BackgroundTaskGuard {
            tasks: Arc::clone(self),
        }
    }

    fn count(&self) -> usize {
        self.active.load(Ordering::Acquire)
    }

    async fn wait_idle(&self) {
        loop {
            let notified = self.drained.notified();
            tokio::pin!(notified);
            notified.as_mut().enable();
            if self.count() == 0 {
                return;
            }
            notified.await;
        }
    }
}

struct BackgroundTaskGuard {
    tasks: Arc<BackgroundTasks>,
}

impl Drop for BackgroundTaskGuard {
    fn drop(&mut self) {
        if self.tasks.active.fetch_sub(1, Ordering::AcqRel) == 1 {
            self.tasks.drained.notify_waiters();
        }
    }
}

#[derive(Clone)]
pub struct ApiClient {
    transport: Arc<dyn HttpTransport>,
    background: Arc<BackgroundTasks>,
}

impl ApiClient {
    pub fn new(transport: Arc<dyn HttpTransport>) -> Self {
        Self {
            transport,
            background: Arc::new(BackgroundTasks::new()),
        }
    }

    /// Lanza una tarea de fondo en el runtime actual de Tokio y la contabiliza hasta su
    /// finalización (normal, por pánico o por aborto). El contador se comparte entre clones.
    pub fn spawn_background<F>(&self, fut: F) -> JoinHandle<F::Output>
    where
        F: Future + Send + 'static,
        F::Output: Send + 'static,
    {
        let guard = self.background.track();
        tokio::spawn(async move {
            let _guard = guard;
            fut.await
        })
    }

    /// Número de tareas de fondo actualmente en curso en este cliente y sus clones.
    pub fn background_tasks(&self) -> usize {
        self.background.count()
    }

    /// Espera de forma asíncrona hasta que terminen todas las tareas de fondo activas.
    pub async fn wait_background_tasks(&self) {
        self.background.wait_idle().await;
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
            tracing::warn!(
                target: "logros_http",
                "error de transporte RateLimited estado=429"
            );
            return Err(ConnectorError::RateLimited {
                retry_after_seconds,
            });
        }
        if raw.status >= 500 {
            tracing::warn!(
                target: "logros_http",
                "error de transporte Http estado={}",
                raw.status
            );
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
