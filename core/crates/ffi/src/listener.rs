//! Avisos reactivos desde el core hacia las interfaces de plataforma.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError, mpsc};
use std::thread;

use logros_store::ChangeTopic;

use crate::error::CoreError;
use crate::types::SyncState;

/// Tema de datos que ha cambiado tras una escritura confirmada en el almacenamiento.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum DataTopic {
    Accounts,
    Games,
    Achievements,
    SyncState,
    SyncErrors,
    GameArt,
    ProfileSnapshots,
    Settings,
}

impl From<ChangeTopic> for DataTopic {
    fn from(topic: ChangeTopic) -> Self {
        match topic {
            ChangeTopic::Accounts => Self::Accounts,
            ChangeTopic::Games => Self::Games,
            ChangeTopic::Achievements => Self::Achievements,
            ChangeTopic::SyncState => Self::SyncState,
            ChangeTopic::SyncErrors => Self::SyncErrors,
            ChangeTopic::GameArt => Self::GameArt,
            ChangeTopic::ProfileSnapshots => Self::ProfileSnapshots,
            ChangeTopic::Settings => Self::Settings,
        }
    }
}

/// Callback de plataforma para recibir avisos de cambio de datos y de estado de sincronización.
#[uniffi::export(callback_interface)]
pub trait CoreListener: Send + Sync {
    fn on_data_changed(&self, topics: Vec<DataTopic>);
    fn on_sync_state(&self, state: SyncState);
}

/// Evento interno entregado en orden por el hilo dedicado de avisos.
pub(crate) enum CoreEvent {
    DataChanged(Vec<DataTopic>),
    #[expect(
        dead_code,
        reason = "Lo usará la Task 4 para reenviar el estado de sincronización"
    )]
    SyncState(SyncState),
    Stop,
}

/// Despachador de avisos al [`CoreListener`] en un hilo dedicado del sistema (`logros-core-events`).
///
/// Al no ejecutarse en un worker de Tokio, el listener puede invocar cualquier método del core
/// (incluidos `shutdown` o llamadas que usen `block_on`) y soltar la última referencia al core
/// sin bloquear el runtime ni entrar en pánico.
pub(crate) struct EventDispatcher {
    tx: Mutex<Option<mpsc::Sender<CoreEvent>>>,
    thread: Mutex<Option<thread::JoinHandle<()>>>,
}

impl EventDispatcher {
    pub(crate) fn spawn(
        listener: Arc<dyn CoreListener>,
        closed: Arc<AtomicBool>,
    ) -> Result<Self, CoreError> {
        let (tx, rx) = mpsc::channel::<CoreEvent>();
        let handle = thread::Builder::new()
            .name("logros-core-events".to_owned())
            .spawn(move || {
                loop {
                    if closed.load(Ordering::Acquire) {
                        break;
                    }
                    let Ok(event) = rx.recv() else {
                        break;
                    };
                    if closed.load(Ordering::Acquire) {
                        break;
                    }
                    match event {
                        CoreEvent::DataChanged(topics) => {
                            let _ = catch_unwind(AssertUnwindSafe(|| {
                                listener.on_data_changed(topics);
                            }));
                        }
                        CoreEvent::SyncState(state) => {
                            let _ = catch_unwind(AssertUnwindSafe(|| {
                                listener.on_sync_state(state);
                            }));
                        }
                        CoreEvent::Stop => break,
                    }
                }
            })
            .map_err(|_| CoreError::Unexpected)?;

        Ok(Self {
            tx: Mutex::new(Some(tx)),
            thread: Mutex::new(Some(handle)),
        })
    }

    pub(crate) fn sender(&self) -> Option<mpsc::Sender<CoreEvent>> {
        self.tx
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    pub(crate) fn stop(&self) {
        if let Some(tx) = self
            .tx
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .take()
        {
            let _ = tx.send(CoreEvent::Stop);
        }
        if let Some(handle) = self
            .thread
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .take()
            && handle.thread().id() != thread::current().id()
        {
            let _ = handle.join();
        }
    }
}
