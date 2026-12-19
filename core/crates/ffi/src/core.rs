//! Objeto principal [`LogrosCore`]: almacenamiento local, avisos, ajustes, sincronización,
//! vinculación y ciclo de vida.

use std::future::Future;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::{Duration, Instant};

use logros_app::{AccountLinker, ConnectorFactory, HttpConnectorFactory, SecretSyncSources};
use logros_http::{Clock, SystemClock};
use logros_model as model;
use logros_store::{GameDetailWrite, ListenerId, Store};
use logros_sync::{
    ArtRepository, SettingsWriter, SyncEngine, SyncEngineDeps, SyncRepository, SyncSources,
};
use tokio::runtime::{Builder, Handle, Runtime};
use tokio::sync::watch;
use tokio::task::JoinHandle;

use crate::cancel::CancelToken;
use crate::error::CoreError;
use crate::listener::{CoreEvent, CoreListener, DataTopic, EventDispatcher};
use crate::secrets::{FfiSecretStoreAdapter, SecretStore};
use crate::sync::spawn_sync_forwarder;
use crate::types::{
    Account, DatabaseStats, Game, GameArt, GameArtEntry, GameDetailData, GameDetailInput,
    GameGroupProgress, GameKey, GameListEntry, GameMetadata, GameWithProgress, Platform,
    PlatformSyncError, PlatformTime, ProfileSnapshot, Progress, RaGameAward, RecentUnlock,
    SyncError, SyncInterval, TierDraft, TierListImport, TierListSource, TierListSummary,
    TierListView, UnlockStatRow, UserPreferences, group_awards_from_ffi, ms_to_ts, opt_ms_to_ts,
    ts_to_ms,
};

const SHUTDOWN_DRAIN_TIMEOUT: Duration = Duration::from_secs(30);
const SHUTDOWN_POLL_INTERVAL: Duration = Duration::from_millis(50);
const RUNTIME_SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(5);

struct LifecycleState {
    closed: bool,
    active_ops: usize,
}

struct ActiveOpGuard<'a> {
    lifecycle: &'a Mutex<LifecycleState>,
}

impl Drop for ActiveOpGuard<'_> {
    fn drop(&mut self) {
        let mut state = self
            .lifecycle
            .lock()
            .unwrap_or_else(PoisonError::into_inner);
        state.active_ops = state.active_ops.saturating_sub(1);
    }
}

/// Configuración para abrir una instancia de [`LogrosCore`].
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CoreConfig {
    pub database_path: String,
}

/// Fachada principal del core expuesta a las aplicaciones nativas.
#[derive(uniffi::Object)]
pub struct LogrosCore {
    pub(crate) store: Arc<Store>,
    pub(crate) engine: Arc<SyncEngine>,
    clock: Arc<dyn Clock>,
    pub(crate) linker: Arc<AccountLinker>,
    factory: Arc<dyn ConnectorFactory>,
    pub(crate) runtime: Mutex<Option<Runtime>>,
    pub(crate) handle: Handle,
    pub(crate) closed: Arc<AtomicBool>,
    lifecycle: Mutex<LifecycleState>,
    shutdown_tx: watch::Sender<bool>,
    pub(crate) store_listener_id: Mutex<Option<ListenerId>>,
    sync_forwarder: Mutex<Option<JoinHandle<()>>>,
    pub(crate) events: EventDispatcher,
}

fn shutdown_runtime(runtime: Runtime) {
    if Handle::try_current().is_ok() {
        runtime.shutdown_background();
    } else {
        runtime.shutdown_timeout(RUNTIME_SHUTDOWN_TIMEOUT);
    }
}

fn map_join_result<T>(
    res: Result<T, tokio::task::JoinError>,
    aborted_err: CoreError,
) -> Result<T, CoreError> {
    match res {
        Ok(value) => Ok(value),
        Err(err) if err.is_panic() => Err(CoreError::Unexpected),
        Err(_) => Err(aborted_err),
    }
}

impl LogrosCore {
    /// Constructor interno para pruebas en Rust con dobles inyectados.
    pub fn with_parts(
        config: CoreConfig,
        secrets: Arc<dyn logros_app::SecretStore>,
        listener: Arc<dyn CoreListener>,
        factory: Arc<dyn ConnectorFactory>,
        clock: Arc<dyn Clock>,
    ) -> Result<Arc<Self>, CoreError> {
        catch_unwind(AssertUnwindSafe(move || {
            Self::open_with_parts(config, secrets, listener, factory, clock)
        }))
        .unwrap_or(Err(CoreError::Unexpected))
    }

    fn open_with_parts(
        config: CoreConfig,
        secrets: Arc<dyn logros_app::SecretStore>,
        listener: Arc<dyn CoreListener>,
        factory: Arc<dyn ConnectorFactory>,
        clock: Arc<dyn Clock>,
    ) -> Result<Arc<Self>, CoreError> {
        let store = Arc::new(Store::open(&config.database_path)?);
        let sources: Arc<dyn SyncSources> = Arc::new(SecretSyncSources {
            secrets: Arc::clone(&secrets),
            factory: Arc::clone(&factory),
        });
        let engine = Arc::new(SyncEngine::new(SyncEngineDeps {
            sources,
            repo: Arc::clone(&store) as Arc<dyn SyncRepository>,
            clock: Arc::clone(&clock),
            art_repo: Some(Arc::clone(&store) as Arc<dyn ArtRepository>),
            settings: Some(Arc::clone(&store) as Arc<dyn SettingsWriter>),
        }));
        let linker = Arc::new(AccountLinker::new(
            secrets,
            Arc::clone(&store),
            Arc::clone(&engine),
            Arc::clone(&factory),
        ));

        let runtime = Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("logros-core")
            .enable_all()
            .build()
            .map_err(|_| CoreError::Unexpected)?;
        let handle = runtime.handle().clone();

        let closed = Arc::new(AtomicBool::new(false));
        let events = match EventDispatcher::spawn(listener, Arc::clone(&closed)) {
            Ok(events) => events,
            Err(err) => {
                shutdown_runtime(runtime);
                return Err(err);
            }
        };

        // Nos suscribimos antes de devolver el core para no perder escrituras inmediatas.
        // El callback solo encola los temas; el listener corre en el hilo dedicado.
        let store_listener_id = events.sender().map(|tx_data| {
            store.add_listener(Arc::new(move |topics| {
                let mapped: Vec<DataTopic> = topics.iter().copied().map(DataTopic::from).collect();
                if !mapped.is_empty() {
                    let _ = tx_data.send(CoreEvent::DataChanged(mapped));
                }
            }))
        });

        let sync_forwarder = events
            .sender()
            .map(|tx_sync| spawn_sync_forwarder(&handle, &engine, tx_sync));

        let (shutdown_tx, _shutdown_rx) = watch::channel(false);

        tracing::info!(target: "logros_ffi", "core abierto");

        Ok(Arc::new(Self {
            store,
            engine,
            clock,
            linker,
            factory,
            runtime: Mutex::new(Some(runtime)),
            handle,
            closed,
            lifecycle: Mutex::new(LifecycleState {
                closed: false,
                active_ops: 0,
            }),
            shutdown_tx,
            store_listener_id: Mutex::new(store_listener_id),
            sync_forwarder: Mutex::new(sync_forwarder),
            events,
        }))
    }

    pub(crate) fn check_open(&self) -> Result<(), CoreError> {
        if self.closed.load(Ordering::Acquire) {
            return Err(CoreError::Closed);
        }
        Ok(())
    }

    fn now(&self) -> Result<model::Timestamp, CoreError> {
        ms_to_ts(self.clock.now_millis())
    }

    pub(crate) fn run_sync<T>(
        &self,
        op: impl FnOnce(&Store) -> Result<T, CoreError>,
    ) -> Result<T, CoreError> {
        self.check_open()?;
        catch_unwind(AssertUnwindSafe(|| op(&self.store))).unwrap_or(Err(CoreError::Unexpected))
    }

    /// Ejecuta un futuro cancelable en el runtime interno bloqueando el hilo actual.
    ///
    /// - Si el core está cerrado, devuelve [`CoreError::Closed`] antes de tocar el runtime.
    /// - Si el token ya está cancelado, devuelve [`CoreError::Cancelled`] sin lanzar tareas.
    /// - Si se cancela por el token, aborta la tarea, espera su finalización (para liberar
    ///   guardias del motor) y devuelve [`CoreError::Cancelled`], o `Ok(v)` si ya había terminado.
    /// - Si la corta [`Self::shutdown`], aborta la tarea, espera su finalización y devuelve
    ///   [`CoreError::Closed`], o `Ok(v)` si ya había terminado.
    /// - Si la tarea entra en pánico, devuelve [`CoreError::Unexpected`].
    pub(crate) fn run_cancellable<T: Send + 'static>(
        &self,
        cancel: &CancelToken,
        fut: impl Future<Output = T> + Send + 'static,
    ) -> Result<T, CoreError> {
        catch_unwind(AssertUnwindSafe(|| self.run_cancellable_inner(cancel, fut)))
            .unwrap_or(Err(CoreError::Unexpected))
    }

    fn run_cancellable_inner<T: Send + 'static>(
        &self,
        cancel: &CancelToken,
        fut: impl Future<Output = T> + Send + 'static,
    ) -> Result<T, CoreError> {
        if self.closed.load(Ordering::Acquire) {
            return Err(CoreError::Closed);
        }
        if Handle::try_current().is_ok() {
            return Err(CoreError::Unexpected);
        }

        let (mut task, _op_guard) = {
            let mut state = self
                .lifecycle
                .lock()
                .unwrap_or_else(PoisonError::into_inner);
            if state.closed {
                return Err(CoreError::Closed);
            }
            if cancel.is_cancelled() {
                return Err(CoreError::Cancelled);
            }
            state.active_ops = state.active_ops.saturating_add(1);
            let guard = ActiveOpGuard {
                lifecycle: &self.lifecycle,
            };
            let task = self.handle.spawn(fut);
            (task, guard)
        };

        let mut cancel_rx = cancel.subscribe();
        let mut shutdown_rx = self.shutdown_tx.subscribe();

        self.handle.block_on(async {
            tokio::select! {
                biased;
                res = &mut task => map_join_result(res, CoreError::Cancelled),
                _ = cancel_rx.wait_for(|&cancelled| cancelled) => {
                    task.abort();
                    map_join_result(task.await, CoreError::Cancelled)
                }
                _ = shutdown_rx.wait_for(|&shutting_down| shutting_down) => {
                    task.abort();
                    map_join_result(task.await, CoreError::Closed)
                }
            }
        })
    }
}

impl Drop for LogrosCore {
    fn drop(&mut self) {
        self.shutdown();
    }
}

#[uniffi::export]
impl LogrosCore {
    /// Abre la base de datos e inicia el runtime interno con la fábrica HTTP y reloj del sistema.
    #[uniffi::constructor]
    pub fn new(
        config: CoreConfig,
        secrets: Box<dyn SecretStore>,
        listener: Box<dyn CoreListener>,
    ) -> Result<Arc<Self>, CoreError> {
        catch_unwind(AssertUnwindSafe(move || {
            let factory = Arc::new(HttpConnectorFactory::system()?);
            let clock: Arc<dyn Clock> = Arc::new(SystemClock);
            let secrets: Arc<dyn logros_app::SecretStore> =
                Arc::new(FfiSecretStoreAdapter::new(secrets));
            let listener: Arc<dyn CoreListener> = Arc::from(listener);
            Self::open_with_parts(config, secrets, listener, factory, clock)
        }))
        .unwrap_or(Err(CoreError::Unexpected))
    }

    // -----------------------------------------------------------------------
    // Lecturas
    // -----------------------------------------------------------------------

    pub fn accounts(&self) -> Result<Vec<Account>, CoreError> {
        self.run_sync(|store| Ok(store.accounts()?.into_iter().map(Into::into).collect()))
    }

    pub fn account_of(&self, platform: Platform) -> Result<Option<Account>, CoreError> {
        self.run_sync(|store| Ok(store.account_of(platform.into())?.map(Into::into)))
    }

    pub fn games(
        &self,
        platform: Option<Platform>,
        limit: Option<u32>,
    ) -> Result<Vec<GameWithProgress>, CoreError> {
        self.run_sync(|store| {
            let limit_i32 = limit.map(|l| i32::try_from(l).unwrap_or(i32::MAX));
            Ok(store
                .games(platform.map(Into::into), limit_i32)?
                .into_iter()
                .map(Into::into)
                .collect())
        })
    }

    pub fn game_list(&self) -> Result<Vec<GameListEntry>, CoreError> {
        self.run_sync(|store| Ok(store.game_list()?.into_iter().map(Into::into).collect()))
    }

    pub fn game_group_progress(&self) -> Result<Vec<GameGroupProgress>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .game_group_progress()?
                .into_iter()
                .map(Into::into)
                .collect())
        })
    }

    pub fn game_detail(&self, key: GameKey) -> Result<Option<GameDetailData>, CoreError> {
        self.run_sync(|store| {
            let key: model::GameKey = key.into();
            Ok(store.game_detail(&key)?.map(Into::into))
        })
    }

    pub fn game_catalog_metadata(
        &self,
        key: GameKey,
        igdb: bool,
    ) -> Result<Option<GameMetadata>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .game_catalog_metadata(&key.into(), igdb)?
                .map(Into::into))
        })
    }

    pub fn save_igdb_metadata(
        &self,
        key: GameKey,
        metadata: GameMetadata,
    ) -> Result<(), CoreError> {
        self.run_sync(|store| Ok(store.save_igdb_metadata(&key.into(), &metadata.into())?))
    }

    pub fn recent_unlocks(&self, limit: u32) -> Result<Vec<RecentUnlock>, CoreError> {
        self.run_sync(|store| {
            let limit_i32 = i32::try_from(limit).unwrap_or(i32::MAX);
            Ok(store
                .recent_unlocks(limit_i32)?
                .into_iter()
                .map(Into::into)
                .collect())
        })
    }

    pub fn unlock_times_since(&self, since_ms: i64) -> Result<Vec<i64>, CoreError> {
        self.run_sync(|store| {
            let since = ms_to_ts(since_ms)?;
            Ok(store
                .unlock_times_since(since)?
                .into_iter()
                .map(ts_to_ms)
                .collect())
        })
    }

    pub fn sync_states(&self) -> Result<Vec<PlatformTime>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .sync_states()?
                .into_iter()
                .map(|(platform, at)| PlatformTime {
                    platform: platform.into(),
                    at_ms: ts_to_ms(at),
                })
                .collect())
        })
    }

    pub fn sync_errors(&self) -> Result<Vec<PlatformSyncError>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .sync_errors()?
                .into_iter()
                .map(|(platform, error)| PlatformSyncError {
                    platform: platform.into(),
                    error: error.into(),
                })
                .collect())
        })
    }

    pub fn database_stats(&self) -> Result<DatabaseStats, CoreError> {
        self.run_sync(|store| Ok(store.database_stats()?.into()))
    }

    pub fn unlock_stats(
        &self,
        platform: Option<Platform>,
    ) -> Result<Vec<UnlockStatRow>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .unlock_stats(platform.map(Into::into))?
                .into_iter()
                .map(Into::into)
                .collect())
        })
    }

    pub fn profile_snapshots(
        &self,
        platform: Option<Platform>,
    ) -> Result<Vec<ProfileSnapshot>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .profile_snapshots(platform.map(Into::into))?
                .into_iter()
                .map(Into::into)
                .collect())
        })
    }

    pub fn found_art(&self) -> Result<Vec<GameArtEntry>, CoreError> {
        self.run_sync(|store| {
            Ok(store
                .found_art()?
                .into_iter()
                .map(|(key, art)| GameArtEntry {
                    key: key.into(),
                    art: art.into(),
                })
                .collect())
        })
    }

    // -----------------------------------------------------------------------
    // Escrituras
    // -----------------------------------------------------------------------

    pub fn upsert_account(&self, account: Account) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let account: model::Account = account.into();
            store.upsert_account(&account)?;
            Ok(())
        })
    }

    pub fn save_game_summary(
        &self,
        game: Game,
        ra_award: Option<RaGameAward>,
        last_activity_at_ms: Option<i64>,
        counts: Option<Progress>,
    ) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let game: model::Game = game.try_into()?;
            let ra_award: Option<model::RaGameAward> =
                ra_award.map(TryInto::try_into).transpose()?;
            let last_activity_at = opt_ms_to_ts(last_activity_at_ms)?;
            let counts = counts.map(Into::into);
            store.save_game_summary(&game, ra_award.as_ref(), last_activity_at, counts)?;
            Ok(())
        })
    }

    pub fn save_game_detail(&self, input: GameDetailInput) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let game: model::Game = input.game.try_into()?;
            let groups: Vec<model::AchievementGroup> =
                input.groups.into_iter().map(Into::into).collect();
            let achievements: Vec<model::Achievement> =
                input.achievements.into_iter().map(Into::into).collect();
            let unlocks: Vec<model::Unlock> = input
                .unlocks
                .into_iter()
                .map(TryInto::try_into)
                .collect::<Result<_, _>>()?;
            let group_awards = group_awards_from_ffi(input.group_awards)?;
            let detail = GameDetailWrite {
                metadata: None,
                game: &game,
                groups: &groups,
                achievements: &achievements,
                unlocks: &unlocks,
                synced_at: ms_to_ts(input.synced_at_ms)?,
                activity_at: opt_ms_to_ts(input.activity_at_ms)?,
                summary_counts: input.summary_counts.map(Into::into),
                summary_earned: input.summary_earned,
                group_awards: &group_awards,
            };
            store.save_game_detail(&detail)?;
            Ok(())
        })
    }

    pub fn clear_platform(&self, platform: Platform) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.clear_platform(platform.into())?;
            Ok(())
        })
    }

    pub fn set_sync_state(&self, platform: Platform, at_ms: i64) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let at = ms_to_ts(at_ms)?;
            store.set_sync_state(platform.into(), at)?;
            Ok(())
        })
    }

    pub fn set_sync_error(&self, platform: Platform, error: SyncError) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let error: logros_store::SyncError = error.try_into()?;
            store.set_sync_error(platform.into(), &error)?;
            Ok(())
        })
    }

    pub fn clear_sync_error(&self, platform: Platform) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.clear_sync_error(platform.into())?;
            Ok(())
        })
    }

    pub fn save_profile_snapshot_if_changed(
        &self,
        snapshot: ProfileSnapshot,
    ) -> Result<bool, CoreError> {
        self.run_sync(|store| {
            let snapshot: logros_store::ProfileSnapshot = snapshot.try_into()?;
            Ok(store.save_profile_snapshot_if_changed(&snapshot)?)
        })
    }

    pub fn save_art_found(&self, key: GameKey, art: GameArt, at_ms: i64) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let key: model::GameKey = key.into();
            let art: model::GameArt = art.into();
            let at = ms_to_ts(at_ms)?;
            store.save_art_found(&key, &art, at)?;
            Ok(())
        })
    }

    pub fn save_art_not_found(&self, key: GameKey, at_ms: i64) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let key: model::GameKey = key.into();
            let at = ms_to_ts(at_ms)?;
            store.save_art_not_found(&key, at)?;
            Ok(())
        })
    }

    // -----------------------------------------------------------------------
    // Tier lists
    // -----------------------------------------------------------------------

    pub fn tier_lists(&self) -> Result<Vec<TierListSummary>, CoreError> {
        self.run_sync(|store| Ok(store.tier_lists()?.into_iter().map(Into::into).collect()))
    }

    pub fn tier_list(&self, id: i64) -> Result<Option<TierListView>, CoreError> {
        self.run_sync(|store| Ok(store.tier_list(id)?.map(Into::into)))
    }

    pub fn create_tier_list(&self, name: String, source: TierListSource) -> Result<i64, CoreError> {
        self.run_sync(|store| Ok(store.create_tier_list(&name, &source.into(), self.now()?)?))
    }

    pub fn update_tier_list(
        &self,
        id: i64,
        name: String,
        source: TierListSource,
    ) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.update_tier_list(id, &name, &source.into(), self.now()?)?;
            Ok(())
        })
    }

    pub fn delete_tier_list(&self, id: i64) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.delete_tier_list(id)?;
            Ok(())
        })
    }

    pub fn set_tier_list_tiers(&self, id: i64, tiers: Vec<TierDraft>) -> Result<(), CoreError> {
        self.run_sync(|store| {
            let tiers: Vec<_> = tiers.into_iter().map(Into::into).collect();
            store.set_tier_list_tiers(id, &tiers, self.now()?)?;
            Ok(())
        })
    }

    pub fn place_tier_list_game(
        &self,
        id: i64,
        key: GameKey,
        tier_id: Option<i64>,
        index: u32,
    ) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.place_tier_list_game(id, &key.into(), tier_id, index, self.now()?)?;
            Ok(())
        })
    }

    pub fn add_tier_list_game(&self, id: i64, key: GameKey) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.add_tier_list_game(id, &key.into(), self.now()?)?;
            Ok(())
        })
    }

    pub fn remove_tier_list_game(&self, id: i64, key: GameKey) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.remove_tier_list_game(id, &key.into(), self.now()?)?;
            Ok(())
        })
    }

    pub fn export_tier_list(&self, id: i64) -> Result<String, CoreError> {
        self.run_sync(|store| Ok(store.export_tier_list(id)?))
    }

    pub fn import_tier_list(&self, json: String) -> Result<TierListImport, CoreError> {
        self.run_sync(|store| Ok(store.import_tier_list(&json, self.now()?)?.into()))
    }

    // -----------------------------------------------------------------------
    // Ajustes y preferencias
    // -----------------------------------------------------------------------

    pub fn setting(&self, key: String) -> Result<Option<String>, CoreError> {
        self.run_sync(|store| Ok(store.setting(&key)?))
    }

    pub fn put_setting(&self, key: String, value: Option<String>) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.put_setting(&key, value.as_deref())?;
            Ok(())
        })
    }

    pub fn user_preferences(&self) -> Result<UserPreferences, CoreError> {
        self.run_sync(|store| Ok(store.user_preferences()?.into()))
    }

    pub fn set_sync_interval(&self, interval: SyncInterval) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.set_sync_interval(interval.into())?;
            Ok(())
        })
    }

    pub fn set_primary_platform(&self, platform: Option<Platform>) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.set_primary_platform(platform.map(Into::into))?;
            Ok(())
        })
    }

    pub fn set_steam_showcase(&self, game_ids: Vec<String>) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.set_steam_showcase(&game_ids)?;
            Ok(())
        })
    }

    pub fn clear_steam_showcase(&self) -> Result<(), CoreError> {
        self.run_sync(|store| {
            store.clear_steam_showcase()?;
            Ok(())
        })
    }

    // -----------------------------------------------------------------------
    // Ciclo de vida
    // -----------------------------------------------------------------------

    /// Marca el core como cerrado, cancela operaciones en curso, detiene los reenvíos y espera
    /// hasta 30 s a que terminen las operaciones activas y las tareas de fondo registradas en la
    /// fábrica (p. ej. renovaciones de tokens) antes de apagar el runtime.
    ///
    /// Si se invoca desde dentro de un runtime de Tokio, omite el bucle de drenaje para no
    /// bloquear un worker y delega de inmediato en `shutdown_background`.
    ///
    /// No se llama `close` porque el binding de Kotlin ya genera `AutoCloseable.close()`.
    /// Es idempotente: llamarlo más de una vez no tiene efecto.
    pub fn shutdown(&self) {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            {
                let mut state = self
                    .lifecycle
                    .lock()
                    .unwrap_or_else(PoisonError::into_inner);
                if state.closed {
                    return;
                }
                state.closed = true;
                self.closed.store(true, Ordering::Release);
            }

            let _ = self.shutdown_tx.send_replace(true);

            if let Some(forwarder) = self
                .sync_forwarder
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .take()
            {
                forwarder.abort();
            }

            if let Some(id) = self
                .store_listener_id
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .take()
            {
                self.store.remove_listener(id);
            }

            self.events.stop();

            let drain_started = Instant::now();
            if let Some(runtime) = self
                .runtime
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .take()
            {
                if Handle::try_current().is_ok() {
                    runtime.shutdown_background();
                } else {
                    let deadline = Instant::now() + SHUTDOWN_DRAIN_TIMEOUT;
                    loop {
                        let active_ops = self
                            .lifecycle
                            .lock()
                            .unwrap_or_else(PoisonError::into_inner)
                            .active_ops;
                        if active_ops == 0 && self.factory.background_tasks() == 0 {
                            break;
                        }
                        let remaining = deadline.saturating_duration_since(Instant::now());
                        if remaining.is_zero() {
                            break;
                        }
                        std::thread::sleep(remaining.min(SHUTDOWN_POLL_INTERVAL));
                    }
                    runtime.shutdown_timeout(RUNTIME_SHUTDOWN_TIMEOUT);
                }
            }
            tracing::info!(
                target: "logros_ffi",
                "core cerrado drenaje={} ms",
                drain_started.elapsed().as_millis()
            );
        }));
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::expect_used)]

    use std::sync::Arc;

    use logros_app::{HttpConnectorFactory, MemorySecretStore};
    use logros_http::SystemClock;

    use super::{CoreConfig, LogrosCore};
    use crate::cancel::CancelToken;
    use crate::listener::{CoreListener, DataTopic};
    use crate::types::SyncState;

    struct NoopListener;

    impl CoreListener for NoopListener {
        fn on_data_changed(&self, _topics: Vec<DataTopic>) {}
        fn on_sync_state(&self, _state: SyncState) {}
    }

    #[test]
    fn run_cancellable_returns_ok_when_task_completes_simultaneously_with_cancel() {
        let dir = tempfile::tempdir().unwrap();
        let db = dir.path().join("logros.db");
        let core = LogrosCore::with_parts(
            CoreConfig {
                database_path: db.to_string_lossy().into_owned(),
            },
            Arc::new(MemorySecretStore::new()),
            Arc::new(NoopListener),
            Arc::new(HttpConnectorFactory::system().unwrap()),
            Arc::new(SystemClock),
        )
        .unwrap();

        // La tarea dispara el `CancelToken` y completa en el mismo frame sin ningún `.await`
        // intermedio: `select!` sesgado (`biased;`) y la inspección de `task.await` deben
        // devolver `Ok(42)` y nunca descartar un resultado ya producido.
        for _ in 0..50 {
            let token = CancelToken::new();
            let token_in_task = Arc::clone(&token);
            let res = core.run_cancellable(&token, async move {
                token_in_task.cancel();
                42_u32
            });
            assert_eq!(res, Ok(42));
        }

        core.shutdown();
    }
}
