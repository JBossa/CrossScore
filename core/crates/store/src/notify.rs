//! Avisos de cambio tras confirmar escrituras en la base de datos.
//!
//! El core no envía resultados en streaming (spec §6.1): informa qué temas han
//! cambiado después de confirmar la transacción (y ya liberado el cerrojo de
//! SQLite) para que las interfaces y pruebas vuelvan a consultar sin bloqueo.
//!
//! Dependencias entre lecturas y temas (útil para la fachada de la fase 5):
//! - `accounts` / `account_of` → [`ChangeTopic::Accounts`]
//! - `games` / `game_list` → [`ChangeTopic::Games`], [`ChangeTopic::Achievements`]
//! - `tier_lists` / `tier_list` → [`ChangeTopic::TierLists`], [`ChangeTopic::Games`], [`ChangeTopic::Achievements`]
//! - `game_detail` → [`ChangeTopic::Games`], [`ChangeTopic::Achievements`], [`ChangeTopic::Accounts`]
//! - `recent_unlocks` / `unlock_stats` → [`ChangeTopic::Games`], [`ChangeTopic::Achievements`]
//! - `unlock_times_since` → [`ChangeTopic::Achievements`]
//! - `sync_states` → [`ChangeTopic::SyncState`]
//! - `sync_errors` → [`ChangeTopic::SyncErrors`]
//! - `found_art` / `games_needing_art` → [`ChangeTopic::GameArt`], [`ChangeTopic::Games`]
//! - `profile_snapshots` → [`ChangeTopic::ProfileSnapshots`]
//! - `database_stats` → [`ChangeTopic::Accounts`], [`ChangeTopic::Games`],
//!   [`ChangeTopic::Achievements`], [`ChangeTopic::GameArt`]

use std::collections::{BTreeMap, BTreeSet};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, PoisonError};

use tokio::sync::broadcast;

/// Tema de datos que ha cambiado tras una escritura confirmada.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum ChangeTopic {
    Accounts,
    Games,
    Achievements,
    SyncState,
    SyncErrors,
    GameArt,
    ProfileSnapshots,
    Settings,
    TierLists,
}

/// Identificador de un listener síncrono registrado en [`crate::Store`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct ListenerId(u64);

/// Callback síncrono que recibe el conjunto de temas modificados en una escritura.
pub type ChangeCallback = Arc<dyn Fn(&BTreeSet<ChangeTopic>) + Send + Sync>;

/// Suscripción asíncrona a los avisos de cambio del almacenamiento.
#[derive(Debug)]
pub struct ChangeReceiver {
    rx: broadcast::Receiver<BTreeSet<ChangeTopic>>,
}

impl ChangeReceiver {
    /// Espera al siguiente lote de temas modificados.
    ///
    /// Si el suscriptor se quedó atrás y el canal descartó mensajes intermedios,
    /// devuelve `Some(todos los temas)` para que el consumidor recargue con seguridad.
    pub async fn recv(&mut self) -> Option<BTreeSet<ChangeTopic>> {
        match self.rx.recv().await {
            Ok(topics) => Some(topics),
            Err(broadcast::error::RecvError::Lagged(_)) => Some(all_topics()),
            Err(broadcast::error::RecvError::Closed) => None,
        }
    }

    /// Intenta leer el siguiente aviso sin bloquear.
    pub fn try_recv(&mut self) -> Option<BTreeSet<ChangeTopic>> {
        match self.rx.try_recv() {
            Ok(topics) => Some(topics),
            Err(broadcast::error::TryRecvError::Lagged(_)) => Some(all_topics()),
            Err(broadcast::error::TryRecvError::Empty | broadcast::error::TryRecvError::Closed) => {
                None
            }
        }
    }
}

fn all_topics() -> BTreeSet<ChangeTopic> {
    BTreeSet::from([
        ChangeTopic::Accounts,
        ChangeTopic::Games,
        ChangeTopic::Achievements,
        ChangeTopic::SyncState,
        ChangeTopic::SyncErrors,
        ChangeTopic::GameArt,
        ChangeTopic::ProfileSnapshots,
        ChangeTopic::Settings,
        ChangeTopic::TierLists,
    ])
}

const BROADCAST_CAPACITY: usize = 64;

/// Centro de distribución de avisos de cambio por instancia de [`crate::Store`].
pub(crate) struct ChangeHub {
    tx: broadcast::Sender<BTreeSet<ChangeTopic>>,
    next_id: AtomicU64,
    listeners: Mutex<BTreeMap<ListenerId, ChangeCallback>>,
}

impl ChangeHub {
    pub(crate) fn new() -> Self {
        let (tx, _) = broadcast::channel(BROADCAST_CAPACITY);
        Self {
            tx,
            next_id: AtomicU64::new(1),
            listeners: Mutex::new(BTreeMap::new()),
        }
    }

    pub(crate) fn subscribe(&self) -> ChangeReceiver {
        ChangeReceiver {
            rx: self.tx.subscribe(),
        }
    }

    pub(crate) fn add_listener(&self, callback: ChangeCallback) -> ListenerId {
        let id = ListenerId(self.next_id.fetch_add(1, Ordering::Relaxed));
        self.listeners
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .insert(id, callback);
        id
    }

    pub(crate) fn remove_listener(&self, id: ListenerId) -> bool {
        let removed = self
            .listeners
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .remove(&id);
        let existed = removed.is_some();
        // Soltar el Arc fuera del mutex evita interbloqueos si su Drop reentra.
        drop(removed);
        existed
    }

    /// Emite los temas a todos los suscriptores y listeners.
    ///
    /// Nunca mantiene bloqueado el cerrojo interno mientras invoca los callbacks
    /// y aísla pánicos por listener para no interrumpir la entrega al resto.
    pub(crate) fn notify(&self, topics: &[ChangeTopic]) {
        if topics.is_empty() {
            return;
        }
        let set: BTreeSet<ChangeTopic> = topics.iter().copied().collect();
        let _ = self.tx.send(set.clone());
        let callbacks: Vec<ChangeCallback> = self
            .listeners
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .values()
            .cloned()
            .collect();
        for callback in callbacks {
            let _ = catch_unwind(AssertUnwindSafe(|| callback(&set)));
        }
    }
}
