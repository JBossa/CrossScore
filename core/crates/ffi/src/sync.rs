//! Operaciones de sincronización y reenvío de progreso de [`LogrosCore`].

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, mpsc};

use logros_model as model;
use logros_sync::SyncEngine;
use tokio::runtime::Handle;
use tokio::task::JoinHandle;

use crate::cancel::CancelToken;
use crate::core::LogrosCore;
use crate::error::CoreError;
use crate::listener::CoreEvent;
use crate::types::{GameKey, PlatformSyncOutcome, SyncState};

/// Lanza una tarea en el runtime que observa los tres canales `watch` del motor y encola cada
/// [`SyncState`] en el hilo dedicado de avisos (`EventDispatcher`).
///
/// Nunca llama al callback extranjero desde un worker de Tokio ni retiene el préstamo `watch::Ref`
/// más allá del clonado local.
pub(crate) fn spawn_sync_forwarder(
    handle: &Handle,
    engine: &SyncEngine,
    tx: mpsc::Sender<CoreEvent>,
) -> JoinHandle<()> {
    let mut is_syncing_rx = engine.subscribe_is_syncing();
    let mut progress_rx = engine.subscribe_progress();
    let mut snapshot_rx = engine.subscribe_run_snapshot();

    handle.spawn(async move {
        loop {
            let changed = tokio::select! {
                res = is_syncing_rx.changed() => res.is_ok(),
                res = progress_rx.changed() => res.is_ok(),
                res = snapshot_rx.changed() => res.is_ok(),
            };
            if !changed {
                break;
            }
            let state = {
                let is_syncing = *is_syncing_rx.borrow_and_update();
                let progress = (*progress_rx.borrow_and_update()).into();
                let snapshot = snapshot_rx.borrow_and_update().clone().into();
                SyncState {
                    is_syncing,
                    progress,
                    snapshot,
                }
            };
            if tx.send(CoreEvent::SyncState(state)).is_err() {
                break;
            }
        }
    })
}

#[uniffi::export]
impl LogrosCore {
    /// Instantánea actual del estado de sincronización (indicador global, progreso y corrida).
    pub fn sync_state(&self) -> Result<SyncState, CoreError> {
        self.check_open()?;
        catch_unwind(AssertUnwindSafe(|| {
            Ok(SyncState {
                is_syncing: self.engine.is_syncing(),
                progress: self.engine.progress().into(),
                snapshot: self.engine.run_snapshot().into(),
            })
        }))
        .unwrap_or(Err(CoreError::Unexpected))
    }

    /// Sincroniza todas las plataformas configuradas y devuelve el resultado en el orden de
    /// [`model::Platform::ALL`].
    pub fn sync_all(
        &self,
        cancel: Arc<CancelToken>,
    ) -> Result<Vec<PlatformSyncOutcome>, CoreError> {
        let engine = Arc::clone(&self.engine);
        let mut results = self.run_cancellable(&cancel, async move { engine.sync_all().await })?;
        let outcomes = model::Platform::ALL
            .into_iter()
            .filter_map(|platform| {
                results.remove(&platform).map(|result| PlatformSyncOutcome {
                    platform: platform.into(),
                    result: result.into(),
                })
            })
            .collect();
        Ok(outcomes)
    }

    /// Descarga solo el arte pendiente de SteamGridDB (sin volver a sincronizar plataformas).
    pub fn sync_art_only(
        &self,
        limit: Option<u32>,
        cancel: Arc<CancelToken>,
    ) -> Result<(), CoreError> {
        let engine = Arc::clone(&self.engine);
        let limit_usize = limit.map(|n| usize::try_from(n).unwrap_or(usize::MAX));
        self.run_cancellable(&cancel, async move {
            engine.sync_art_only(limit_usize).await;
        })
    }

    /// Guarda el título de búsqueda y borra el arte anterior antes de buscar en SteamGridDB.
    /// Devuelve `true` si encuentra y guarda arte nuevo.
    pub fn refresh_game_art(
        &self,
        key: GameKey,
        search_title: String,
        cancel: Arc<CancelToken>,
    ) -> Result<bool, CoreError> {
        let key = key.into();
        self.run_sync(|store| Ok(store.set_art_search_title(&key, Some(&search_title))?))?;

        let engine = Arc::clone(&self.engine);
        self.run_cancellable(&cancel, async move { engine.refresh_game_art(&key).await })?
            .map_err(Into::into)
    }
}
