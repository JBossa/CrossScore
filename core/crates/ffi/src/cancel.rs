//! Token de cancelación cooperativo expuesto a las apps para detener operaciones largas.

use std::sync::Arc;

use tokio::sync::watch;

/// Permite cancelar una operación bloqueante de [`crate::LogrosCore`] desde otro hilo.
#[derive(Debug, uniffi::Object)]
pub struct CancelToken {
    tx: watch::Sender<bool>,
}

impl CancelToken {
    pub(crate) fn subscribe(&self) -> watch::Receiver<bool> {
        self.tx.subscribe()
    }
}

#[uniffi::export]
impl CancelToken {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        let (tx, _rx) = watch::channel(false);
        Arc::new(Self { tx })
    }

    /// Marca el token como cancelado. Es idempotente.
    pub fn cancel(&self) {
        self.tx.send_if_modified(|cancelled| {
            if *cancelled {
                false
            } else {
                *cancelled = true;
                true
            }
        });
    }

    /// Indica si ya se solicitó la cancelación.
    pub fn is_cancelled(&self) -> bool {
        *self.tx.borrow()
    }
}
