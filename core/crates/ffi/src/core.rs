//! Objeto principal [`LogrosCore`]: almacenamiento local, avisos, ajustes y ciclo de vida.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use logros_app::{ConnectorFactory, HttpConnectorFactory};
use logros_http::{Clock, SystemClock};
use logros_model as model;
use logros_store::{GameDetailWrite, ListenerId, Store};
use tokio::runtime::{Builder, Handle, Runtime};

use crate::error::CoreError;
use crate::listener::{CoreEvent, CoreListener, DataTopic, EventDispatcher};
use crate::secrets::{FfiSecretStoreAdapter, SecretStore};
use crate::types::{
    Account, DatabaseStats, Game, GameArt, GameArtEntry, GameDetailData, GameDetailInput, GameKey,
    GameListEntry, GameWithProgress, Platform, PlatformSyncError, PlatformTime, ProfileSnapshot,
    Progress, RaGameAward, RecentUnlock, SyncError, SyncInterval, UnlockStatRow, UserPreferences,
    ms_to_ts, opt_ms_to_ts, ts_to_ms,
};

/// Configuración para abrir una instancia de [`LogrosCore`].
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CoreConfig {
    pub database_path: String,
}

/// Fachada principal del core expuesta a las aplicaciones nativas.
#[derive(uniffi::Object)]
pub struct LogrosCore {
    pub(crate) store: Arc<Store>,
    #[expect(
        dead_code,
        reason = "Se usará en la Task 4 para sincronización y vinculación"
    )]
    pub(crate) secrets: Arc<dyn logros_app::SecretStore>,
    #[expect(
        dead_code,
        reason = "Se usará en la Task 4 para sincronización y vinculación"
    )]
    pub(crate) factory: Arc<dyn ConnectorFactory>,
    #[expect(
        dead_code,
        reason = "Se usará en la Task 4 para sincronización y vinculación"
    )]
    pub(crate) clock: Arc<dyn Clock>,
    pub(crate) runtime: Mutex<Option<Runtime>>,
    #[expect(
        dead_code,
        reason = "Se usará en la Task 4 para lanzar operaciones cancelables en el runtime"
    )]
    pub(crate) handle: Handle,
    pub(crate) closed: Arc<AtomicBool>,
    pub(crate) store_listener_id: Mutex<Option<ListenerId>>,
    pub(crate) events: EventDispatcher,
}

fn shutdown_runtime(runtime: Runtime) {
    if Handle::try_current().is_ok() {
        runtime.shutdown_background();
    } else {
        runtime.shutdown_timeout(Duration::from_secs(5));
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

        Ok(Arc::new(Self {
            store,
            secrets,
            factory,
            clock,
            runtime: Mutex::new(Some(runtime)),
            handle,
            closed,
            store_listener_id: Mutex::new(store_listener_id),
            events,
        }))
    }

    fn check_open(&self) -> Result<(), CoreError> {
        if self.closed.load(Ordering::Acquire) {
            return Err(CoreError::Closed);
        }
        Ok(())
    }

    fn run_sync<T>(&self, op: impl FnOnce(&Store) -> Result<T, CoreError>) -> Result<T, CoreError> {
        self.check_open()?;
        catch_unwind(AssertUnwindSafe(|| op(&self.store))).unwrap_or(Err(CoreError::Unexpected))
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

    pub fn game_detail(&self, key: GameKey) -> Result<Option<GameDetailData>, CoreError> {
        self.run_sync(|store| {
            let key: model::GameKey = key.into();
            Ok(store.game_detail(&key)?.map(Into::into))
        })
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
            let detail = GameDetailWrite {
                game: &game,
                groups: &groups,
                achievements: &achievements,
                unlocks: &unlocks,
                synced_at: ms_to_ts(input.synced_at_ms)?,
                activity_at: opt_ms_to_ts(input.activity_at_ms)?,
                summary_counts: input.summary_counts.map(Into::into),
                summary_earned: input.summary_earned,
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

    /// Marca el core como cerrado, detiene el hilo dedicado de avisos y apaga el runtime.
    ///
    /// No se llama `close` porque el binding de Kotlin ya genera `AutoCloseable.close()`.
    /// Es idempotente: llamarlo más de una vez no tiene efecto.
    pub fn shutdown(&self) {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            if self.closed.swap(true, Ordering::AcqRel) {
                return;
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
            if let Some(runtime) = self
                .runtime
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .take()
            {
                shutdown_runtime(runtime);
            }
        }));
    }
}
