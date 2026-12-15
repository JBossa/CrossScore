//! Motor de sincronización de plataformas: concurrencia, reintentos, paradas exclusivas y progreso.

use std::collections::BTreeMap;
use std::future::Future;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::{Duration, Instant};

use chrono::{DateTime, Utc};
use logros_http::Clock;
use logros_metrics::{is_completed, mean_completion};
use logros_model::{
    Account, ConnectorError, GameKey, GameSummary, Platform, PlatformConnector, Progress, Timestamp,
};
use logros_store::{
    ART_RETRY_NOT_FOUND, ArtStatus, DetailState, GameDetailWrite, GameSummaryRow, ProfileSnapshot,
    SyncError, SyncErrorKind,
};
use tokio::sync::{Mutex, MutexGuard, watch};

use crate::ports::{ArtRepository, SettingsWriter, SyncRepository, SyncSources};
use crate::progress::{
    ArtRunProgress, PlatformRunProgress, PlatformSyncResult, SyncPhase, SyncProgress,
    SyncRunSnapshot,
};

const MAX_RETRIES: u32 = 3;
const NETWORK_RETRIES: u32 = 2;
const MAX_WAIT: Duration = Duration::from_secs(60);
const ART_LIMIT: i32 = 40;
const ART_PACING: Duration = Duration::from_millis(250);
const ART_MAX_FAILURES_IN_A_ROW: u32 = 3;

/// Dependencias inyectadas en [`SyncEngine::new`].
pub struct SyncEngineDeps {
    pub sources: Arc<dyn SyncSources>,
    pub repo: Arc<dyn SyncRepository>,
    pub clock: Arc<dyn Clock>,
    pub art_repo: Option<Arc<dyn ArtRepository>>,
    pub settings: Option<Arc<dyn SettingsWriter>>,
}

/// Motor compartido por proceso: las llamadas concurrentes a [`SyncEngine::sync_all`]
/// se serializan con un mutex y comparten el progreso observable.
pub struct SyncEngine {
    sources: Arc<dyn SyncSources>,
    repo: Arc<dyn SyncRepository>,
    clock: Arc<dyn Clock>,
    art_repo: Option<Arc<dyn ArtRepository>>,
    settings: Option<Arc<dyn SettingsWriter>>,
    lock: Mutex<()>,
    progress: watch::Sender<SyncProgress>,
    run_snapshot: watch::Sender<SyncRunSnapshot>,
    is_syncing: watch::Sender<bool>,
    /// Peticiones de [`SyncEngine::run_exclusive`] pendientes o en curso; mientras sea > 0, la sincronización se detiene.
    exclusive_requests: AtomicUsize,
}

struct SyncOneOk {
    games: usize,
    games_updated: i32,
    skipped: i32,
}

enum RetryError {
    Stopped,
    Connector(ConnectorError),
}

enum SyncOneError {
    Stopped,
    Connector(ConnectorError),
    Store,
}

impl From<RetryError> for SyncOneError {
    fn from(err: RetryError) -> Self {
        match err {
            RetryError::Stopped => Self::Stopped,
            RetryError::Connector(err) => Self::Connector(err),
        }
    }
}

/// Guardia RAII para [`SyncEngine::sync_all`] y [`SyncEngine::sync_art_only`]: al soltar el futuro
/// (terminación normal o cancelación) restablece `progress`, `run_snapshot` e `is_syncing` antes
/// de liberar el mutex.
struct SyncSessionGuard<'a> {
    engine: &'a SyncEngine,
    lock: Option<MutexGuard<'a, ()>>,
}

impl Drop for SyncSessionGuard<'_> {
    fn drop(&mut self) {
        self.engine.progress.send_replace(SyncProgress::default());
        self.engine.run_snapshot.send_modify(|snap| {
            snap.running = false;
            snap.active_platform = None;
            snap.art.active = false;
        });
        self.engine.is_syncing.send_replace(false);
        drop(self.lock.take());
    }
}

/// Guardia RAII para [`SyncEngine::run_exclusive`]: decrementa `exclusive_requests` antes de liberar el mutex,
/// incluso si el futuro se cancela (drop) o el bloque desenrolla.
struct RunExclusiveGuard<'a> {
    counter: &'a AtomicUsize,
    lock: Option<MutexGuard<'a, ()>>,
}

impl Drop for RunExclusiveGuard<'_> {
    fn drop(&mut self) {
        self.counter.fetch_sub(1, Ordering::AcqRel);
        drop(self.lock.take());
    }
}

impl SyncEngine {
    pub fn new(deps: SyncEngineDeps) -> Self {
        let (progress, _) = watch::channel(SyncProgress::default());
        let (run_snapshot, _) = watch::channel(SyncRunSnapshot::default());
        let (is_syncing, _) = watch::channel(false);
        Self {
            sources: deps.sources,
            repo: deps.repo,
            clock: deps.clock,
            art_repo: deps.art_repo,
            settings: deps.settings,
            lock: Mutex::new(()),
            progress,
            run_snapshot,
            is_syncing,
            exclusive_requests: AtomicUsize::new(0),
        }
    }

    /// `true` desde que se toma el mutex hasta que termina [`SyncEngine::sync_all`] o
    /// [`SyncEngine::sync_art_only`].
    pub fn is_syncing(&self) -> bool {
        *self.is_syncing.borrow()
    }

    pub fn progress(&self) -> SyncProgress {
        *self.progress.borrow()
    }

    pub fn run_snapshot(&self) -> SyncRunSnapshot {
        self.run_snapshot.borrow().clone()
    }

    pub fn subscribe_is_syncing(&self) -> watch::Receiver<bool> {
        self.is_syncing.subscribe()
    }

    pub fn subscribe_progress(&self) -> watch::Receiver<SyncProgress> {
        self.progress.subscribe()
    }

    pub fn subscribe_run_snapshot(&self) -> watch::Receiver<SyncRunSnapshot> {
        self.run_snapshot.subscribe()
    }

    /// Ejecuta `f` sin ninguna sincronización en curso (mismo mutex que [`SyncEngine::sync_all`]).
    /// Si hay una, le pide que se detenga entre juegos, entre plataformas y antes y después de cada
    /// espera de reintento; la plataforma detenida no escribe nada más y se reporta como
    /// [`PlatformSyncResult::Stopped`].
    pub async fn run_exclusive<T, F, Fut>(&self, f: F) -> T
    where
        F: FnOnce() -> Fut,
        Fut: Future<Output = T>,
    {
        self.exclusive_requests.fetch_add(1, Ordering::AcqRel);
        let mut guard = RunExclusiveGuard {
            counter: &self.exclusive_requests,
            lock: None,
        };
        guard.lock = Some(self.lock.lock().await);
        f().await
    }

    async fn begin_session(&self) -> SyncSessionGuard<'_> {
        let lock_guard = self.lock.lock().await;
        self.is_syncing.send_replace(true);
        self.run_snapshot.send_modify(|snap| {
            snap.running = true;
            snap.active_platform = None;
            snap.art = ArtRunProgress::default();
        });
        SyncSessionGuard {
            engine: self,
            lock: Some(lock_guard),
        }
    }

    /// Sincroniza todas las plataformas configuradas: cada conector se aísla y reporta su resultado.
    pub async fn sync_all(&self) -> BTreeMap<Platform, PlatformSyncResult> {
        let _session = self.begin_session().await;
        self.sync_all_locked().await
    }

    /// Descarga solo el arte pendiente de SteamGridDB sin volver a sincronizar las plataformas.
    /// Con `limit = None` procesa toda la biblioteca pendiente (equivalente a `i32::MAX`), en lugar
    /// del lote de 40 de [`SyncEngine::sync_all`].
    pub async fn sync_art_only(&self, limit: Option<usize>) {
        let _session = self.begin_session().await;
        let limit = limit
            .and_then(|n| i32::try_from(n).ok())
            .unwrap_or(i32::MAX);
        self.sync_art(limit).await;
    }

    /// Actualiza el arte de un juego con el título de búsqueda guardado.
    /// Devuelve `true` cuando encuentra y guarda el arte, y `false` si no lo encuentra,
    /// falta el juego o la búsqueda no está configurada. La operación es independiente
    /// de las sesiones de sincronización y conserva el estado de arte si falla la fuente.
    pub async fn refresh_game_art(&self, key: &GameKey) -> Result<bool, ConnectorError> {
        let Some(repo) = self.art_repo.as_deref() else {
            return Ok(false);
        };
        let Some(source) = self.sources.art_source().await else {
            return Ok(false);
        };
        let Some(game) = repo.game_for_art(key).map_err(|_| {
            ConnectorError::Unexpected("No se pudo leer el juego para buscar su arte".to_owned())
        })?
        else {
            return Ok(false);
        };

        let found = match source.find(&game).await {
            Ok(found) => found,
            Err(error) => {
                if matches!(error, ConnectorError::Unauthorized(_)) {
                    self.set_art_status(ArtStatus::InvalidKey);
                }
                return Err(error);
            }
        };

        let now = self.now();
        let is_found = found.is_some();
        let saved = match found {
            Some(art) => repo.save_art_found(key, &art, now),
            None => repo.save_art_not_found(key, now),
        };
        saved.map_err(|_| {
            ConnectorError::Unexpected("No se pudo guardar el resultado de arte".to_owned())
        })?;
        self.set_art_status(ArtStatus::Ok);
        Ok(is_found)
    }

    fn set_art_status(&self, status: ArtStatus) {
        if let Some(settings) = &self.settings {
            let _ = settings.put_setting(ArtStatus::SETTING_KEY, Some(status.as_str()));
        }
    }

    fn stop_requested(&self) -> bool {
        self.exclusive_requests.load(Ordering::Acquire) > 0
    }

    fn check_stop(&self) -> Result<(), RetryError> {
        if self.stop_requested() {
            Err(RetryError::Stopped)
        } else {
            Ok(())
        }
    }

    fn now(&self) -> Timestamp {
        DateTime::<Utc>::from_timestamp_millis(self.clock.now_millis())
            .unwrap_or(DateTime::<Utc>::UNIX_EPOCH)
    }

    fn update_platform_run(
        &self,
        platform: Platform,
        active: bool,
        update: impl FnOnce(&mut PlatformRunProgress),
    ) {
        self.run_snapshot.send_modify(|snap| {
            if let Some(entry) = snap.platforms.iter_mut().find(|e| e.platform == platform) {
                update(entry);
            } else {
                let mut entry = PlatformRunProgress::pending(platform);
                update(&mut entry);
                snap.platforms.push(entry);
            }
            if active {
                snap.active_platform = Some(platform);
            }
        });
    }

    async fn sync_all_locked(&self) -> BTreeMap<Platform, PlatformSyncResult> {
        let mut results = BTreeMap::new();
        let Ok(list) = self.sources.connectors().await else {
            return results;
        };

        let mut initial_platforms = Vec::with_capacity(list.len());
        for c in &list {
            let platform = c.platform();
            if let Some(existing) = initial_platforms
                .iter_mut()
                .find(|entry: &&mut PlatformRunProgress| entry.platform == platform)
            {
                *existing = PlatformRunProgress::pending(platform);
            } else {
                initial_platforms.push(PlatformRunProgress::pending(platform));
            }
        }
        self.run_snapshot.send_replace(SyncRunSnapshot {
            running: true,
            active_platform: None,
            platforms: initial_platforms,
            art: ArtRunProgress::default(),
        });

        for c in &list {
            let platform = c.platform();
            if self.stop_requested() {
                results.insert(platform, PlatformSyncResult::Stopped);
                self.update_platform_run(platform, false, |entry| {
                    entry.phase = SyncPhase::Stopped;
                    entry.error = None;
                });
                continue;
            }
            self.run_snapshot.send_modify(|snap| {
                snap.active_platform = Some(platform);
            });
            let started = Instant::now();
            tracing::info!(target: "logros_sync", "sync {platform} inicio");
            let outcome = match self.sync_one(c.as_ref()).await {
                Ok(ok) => Ok(ok),
                Err(SyncOneError::Stopped) => {
                    // No se guarda nada más de esta plataforma (ni estado ni error).
                    results.insert(platform, PlatformSyncResult::Stopped);
                    self.update_platform_run(platform, false, |entry| {
                        entry.phase = SyncPhase::Stopped;
                        entry.error = None;
                    });
                    continue;
                }
                Err(SyncOneError::Connector(err)) => Err(err),
                Err(SyncOneError::Store) => {
                    Err(ConnectorError::Unexpected("StoreError".to_owned()))
                }
            };
            let result = match outcome {
                Ok(SyncOneOk {
                    games,
                    games_updated,
                    skipped,
                }) => {
                    tracing::info!(
                        target: "logros_sync",
                        "sync {platform} fin juegos={games} actualizados={games_updated} omitidos={skipped} en {} ms",
                        started.elapsed().as_millis()
                    );
                    self.update_platform_run(platform, false, |entry| {
                        entry.phase = SyncPhase::Done;
                        entry.games_updated = games_updated;
                        entry.skipped = skipped;
                        entry.error = None;
                    });
                    PlatformSyncResult::Ok {
                        games_updated,
                        skipped,
                    }
                }
                Err(err) => {
                    if self.stop_requested() {
                        // Falló mientras se cambiaba la cuenta: no se guarda un error de la cuenta vieja.
                        results.insert(platform, PlatformSyncResult::Stopped);
                        self.update_platform_run(platform, false, |entry| {
                            entry.phase = SyncPhase::Stopped;
                            entry.error = None;
                        });
                        continue;
                    }
                    tracing::warn!(
                        target: "logros_sync",
                        "sync {platform} error {}",
                        connector_error_kind(&err)
                    );
                    let err_for_snap = err.clone();
                    self.update_platform_run(platform, false, |entry| {
                        entry.phase = SyncPhase::Failed;
                        entry.error = Some(err_for_snap);
                    });
                    PlatformSyncResult::Failed(err)
                }
            };
            self.persist_outcome(platform, &result);
            results.insert(platform, result);
        }

        self.run_snapshot.send_modify(|snap| {
            snap.active_platform = None;
        });
        self.sync_art(ART_LIMIT).await;
        results
    }

    /// Busca el arte de los juegos pendientes, en serie. Un fallo inesperado de un juego lo marca
    /// como fallido (se reintenta a los `ART_RETRY_FAILED`, 1 día) y sigue con el siguiente: un juego
    /// «envenenado» no bloquea a los demás. `ART_MAX_FAILURES_IN_A_ROW` fallos seguidos cortan la
    /// fase sin marcar el último. `Network`, `RateLimited`, parada exclusiva o error del repositorio
    /// cortan la fase sin marcar; `Unauthorized` la corta y guarda [`ArtStatus::InvalidKey`].
    /// Nunca afecta a los resultados de las plataformas.
    async fn sync_art(&self, limit: i32) {
        let Some(repo) = self.art_repo.as_deref() else {
            return;
        };
        if self.stop_requested() {
            return;
        }
        let Some(source) = self.sources.art_source().await else {
            return;
        };
        let Ok(games) = repo.games_needing_art(self.now(), ART_RETRY_NOT_FOUND, limit) else {
            return;
        };

        let started = Instant::now();
        let mut any_ok = false;
        let mut invalid_key = false;
        let mut failures_in_a_row: u32 = 0;
        let mut found_count: usize = 0;
        let mut not_found_count: usize = 0;

        let total = i32::try_from(games.len()).unwrap_or(i32::MAX);
        self.progress.send_replace(SyncProgress {
            platform: None,
            done: 0,
            total,
        });
        self.run_snapshot.send_modify(|snap| {
            snap.art = ArtRunProgress {
                active: true,
                done: 0,
                total,
            };
        });

        for (index, queued) in games.iter().enumerate() {
            if self.stop_requested() {
                break;
            }
            let Ok(game) = repo.game_needing_art(&queued.key, self.now(), ART_RETRY_NOT_FOUND)
            else {
                break;
            };
            if let Some(game) = &game {
                match source.find(game).await {
                    Ok(found) => {
                        failures_in_a_row = 0;
                        let now = self.now();
                        let is_found = found.is_some();
                        let saved = match found {
                            Some(art) => repo.save_art_found(&game.key, &art, now),
                            None => repo.save_art_not_found(&game.key, now),
                        };
                        if saved.is_err() {
                            break;
                        }
                        if is_found {
                            found_count += 1;
                        } else {
                            not_found_count += 1;
                        }
                        any_ok = true;
                    }
                    Err(ConnectorError::Unauthorized(_)) => {
                        invalid_key = true;
                        break;
                    }
                    Err(ConnectorError::Network(_) | ConnectorError::RateLimited { .. }) => {
                        break;
                    }
                    Err(ConnectorError::Unexpected(_)) => {
                        failures_in_a_row += 1;
                        if failures_in_a_row >= ART_MAX_FAILURES_IN_A_ROW {
                            break;
                        }
                        if repo.save_art_failed(&game.key, self.now()).is_err() {
                            break;
                        }
                    }
                }
            }
            let done = i32::try_from(index.saturating_add(1)).unwrap_or(i32::MAX);
            self.progress.send_replace(SyncProgress {
                platform: None,
                done,
                total,
            });
            self.run_snapshot.send_modify(|snap| {
                snap.art = ArtRunProgress {
                    active: true,
                    done,
                    total,
                };
            });
            if game.is_some() {
                self.clock.sleep(ART_PACING).await;
            }
        }

        self.run_snapshot.send_modify(|snap| {
            snap.art.active = false;
        });

        if invalid_key {
            self.set_art_status(ArtStatus::InvalidKey);
        } else if any_ok {
            self.set_art_status(ArtStatus::Ok);
        }
        tracing::info!(
            target: "logros_sync",
            "arte fin encontrados={found_count} sin_arte={not_found_count} en {} ms",
            started.elapsed().as_millis()
        );
    }

    fn persist_outcome(&self, platform: Platform, result: &PlatformSyncResult) {
        // Un fallo al persistir el estado no debe detener a las demás plataformas.
        match result {
            PlatformSyncResult::Ok { .. } => {
                let _ = self.repo.clear_sync_error(platform);
            }
            PlatformSyncResult::Stopped => {}
            PlatformSyncResult::Failed(err) => {
                let (kind, message) = match err {
                    ConnectorError::Unauthorized(msg) => {
                        (SyncErrorKind::Unauthorized, Some(msg.clone()))
                    }
                    ConnectorError::Network(_) => (SyncErrorKind::Network, None),
                    ConnectorError::RateLimited { .. } => (SyncErrorKind::RateLimited, None),
                    ConnectorError::Unexpected(_) => (SyncErrorKind::Unexpected, None),
                };
                let sync_error = SyncError {
                    kind,
                    message,
                    at: self.now(),
                };
                let _ = self.repo.set_sync_error(platform, &sync_error);
            }
        }
    }

    async fn sync_one(&self, connector: &dyn PlatformConnector) -> Result<SyncOneOk, SyncOneError> {
        let platform = connector.platform();
        self.update_platform_run(platform, true, |entry| {
            entry.phase = SyncPhase::Profile;
        });
        let profile = self.with_retry(|| connector.fetch_profile()).await?;
        self.check_stop()?;
        self.repo
            .upsert_account(&profile)
            .map_err(|_| SyncOneError::Store)?;

        self.update_platform_run(platform, true, |entry| {
            entry.phase = SyncPhase::Games;
        });
        let summaries = self.with_retry(|| connector.fetch_games()).await?;
        let games = summaries.len();
        self.check_stop()?;

        let states = self
            .repo
            .detail_states(platform)
            .map_err(|_| SyncOneError::Store)?;
        let mut pending = Vec::new();
        let mut rows = Vec::with_capacity(summaries.len());
        for summary in summaries {
            let state = states.get(&summary.game.key);
            let summary_counts = counts(&summary);
            let need = needs_detail(&summary, state, summary_counts)
                || (connector.detail_includes_metadata() && state.is_some_and(|s| !s.has_metadata));
            rows.push(GameSummaryRow {
                game: summary.game.clone(),
                metadata: summary.metadata.clone(),
                ra_award: summary.ra_award.clone(),
                last_activity_at: summary.last_activity_at,
                counts: summary_counts,
                merged_external_ids: summary.merged_external_ids.clone(),
            });
            if need {
                pending.push(summary);
            }
        }
        self.repo
            .save_game_summaries(&rows)
            .map_err(|_| SyncOneError::Store)?;

        let total = i32::try_from(pending.len()).unwrap_or(i32::MAX);
        self.progress.send_replace(SyncProgress {
            platform: Some(platform),
            done: 0,
            total,
        });
        self.update_platform_run(platform, true, |entry| {
            entry.phase = SyncPhase::Details;
            entry.done = 0;
            entry.total = total;
            entry.games_updated = 0;
            entry.skipped = 0;
        });

        let mut done: i32 = 0;
        let mut updated: i32 = 0;
        let mut skipped: i32 = 0;
        let detail_pacing = connector.detail_pacing();

        for (index, summary) in pending.iter().enumerate() {
            self.check_stop()?;
            if index > 0 && !detail_pacing.is_zero() {
                self.clock.sleep(detail_pacing).await;
                self.check_stop()?;
            }
            match self
                .with_retry(|| connector.fetch_game_detail(&summary.game.key))
                .await
            {
                Ok(detail) => {
                    let write = GameDetailWrite {
                        game: &detail.game,
                        metadata: detail.metadata.as_ref(),
                        groups: &detail.groups,
                        achievements: &detail.achievements,
                        unlocks: &detail.unlocks,
                        synced_at: self.now(),
                        activity_at: summary.last_activity_at,
                        summary_counts: counts(summary),
                        summary_earned: summary.earned,
                        group_awards: &detail.group_awards,
                    };
                    if self.repo.save_game_detail(&write).is_ok() {
                        updated = updated.saturating_add(1);
                    } else {
                        skipped = skipped.saturating_add(1);
                    }
                }
                Err(RetryError::Stopped) => return Err(SyncOneError::Stopped),
                Err(RetryError::Connector(ConnectorError::Unexpected(_))) => {
                    // Un juego «envenenado» no bloquea la plataforma: se omite y se reintenta la próxima vez
                    // (queda sin detail_synced_at o con contadores/actividad viejos).
                    skipped = skipped.saturating_add(1);
                }
                Err(RetryError::Connector(err)) => {
                    // Unauthorized, Network o RateLimited agotado: el problema no es de este juego.
                    return Err(SyncOneError::Connector(err));
                }
            }
            done = done.saturating_add(1);
            self.progress.send_replace(SyncProgress {
                platform: Some(platform),
                done,
                total,
            });
            self.update_platform_run(platform, true, |entry| {
                entry.phase = SyncPhase::Details;
                entry.done = done;
                entry.total = total;
                entry.games_updated = updated;
                entry.skipped = skipped;
            });
        }

        self.check_stop()?;
        let synced_at = self.now();
        self.repo
            .set_sync_state(platform, synced_at)
            .map_err(|_| SyncOneError::Store)?;
        self.record_profile_snapshot_safely(&profile, synced_at);
        Ok(SyncOneOk {
            games,
            games_updated: updated,
            skipped,
        })
    }

    fn record_profile_snapshot_safely(&self, profile: &Account, at: Timestamp) {
        // Registrar la instantánea no debe invalidar una sincronización exitosa.
        let Ok(all_games) = self.repo.game_list() else {
            return;
        };
        let games: Vec<_> = all_games
            .into_iter()
            .filter(|entry| entry.game.key.platform == profile.platform)
            .collect();
        let native_level = match profile.platform {
            Platform::Psn | Platform::Steam => profile
                .native_stats
                .get("level")
                .and_then(|v| v.parse::<i32>().ok()),
            Platform::RetroAchievements | Platform::Xbox => None,
        };
        let native_points = match profile.platform {
            Platform::Psn => None,
            Platform::Steam => profile
                .native_stats
                .get("xp")
                .and_then(|v| v.parse::<i32>().ok()),
            Platform::RetroAchievements => profile
                .native_stats
                .get("TotalPoints")
                .and_then(|v| v.parse::<i32>().ok()),
            Platform::Xbox => profile
                .native_stats
                .get("gamerscore")
                .and_then(|v| v.parse::<i32>().ok()),
        };
        let games_count = i32::try_from(games.len()).unwrap_or(i32::MAX);
        let completed_count = i32::try_from(
            games
                .iter()
                .filter(|entry| {
                    is_completed(
                        entry.base,
                        entry.platinum_at.is_some(),
                        entry.ra_award.as_ref().map(|award| award.kind),
                    )
                })
                .count(),
        )
        .unwrap_or(i32::MAX);
        let unlocks_count = games.iter().fold(0_i32, |acc, entry| {
            acc.saturating_add(entry.base.earned.saturating_add(entry.dlc.earned))
        });
        let bases: Vec<Progress> = games.iter().map(|entry| entry.base).collect();
        let snapshot = ProfileSnapshot {
            platform: profile.platform,
            at,
            games_count,
            completed_count,
            unlocks_count,
            mean_completion: mean_completion(&bases),
            native_level,
            native_points,
        };
        let _ = self.repo.save_profile_snapshot_if_changed(&snapshot);
    }

    /// `RateLimited`: hasta `MAX_RETRIES` reintentos respetando `Retry-After` (tope `MAX_WAIT`) o 2 s, 4 s, 8 s.
    /// `Network`: hasta `NETWORK_RETRIES` reintentos tras 2 s y 4 s. Cada tipo lleva su propia cuenta.
    async fn with_retry<T, F, Fut>(&self, mut block: F) -> Result<T, RetryError>
    where
        F: FnMut() -> Fut,
        Fut: Future<Output = Result<T, ConnectorError>>,
    {
        let mut attempt: u32 = 1;
        let mut network_attempt: u32 = 1;
        loop {
            match block().await {
                Ok(value) => return Ok(value),
                Err(
                    err @ ConnectorError::RateLimited {
                        retry_after_seconds,
                    },
                ) => {
                    if attempt > MAX_RETRIES {
                        return Err(RetryError::Connector(err));
                    }
                    let wait = match retry_after_seconds {
                        Some(secs) => Duration::from_secs(secs).min(MAX_WAIT),
                        None => Duration::from_secs(1_u64 << attempt).min(MAX_WAIT),
                    };
                    self.check_stop()?;
                    self.clock.sleep(wait).await;
                    self.check_stop()?;
                    attempt += 1;
                }
                Err(err @ ConnectorError::Network(_)) => {
                    if network_attempt > NETWORK_RETRIES {
                        return Err(RetryError::Connector(err));
                    }
                    self.check_stop()?;
                    self.clock
                        .sleep(Duration::from_secs(1_u64 << network_attempt))
                        .await;
                    self.check_stop()?;
                    network_attempt += 1;
                }
                Err(err) => return Err(RetryError::Connector(err)),
            }
        }
    }
}

fn connector_error_kind(err: &ConnectorError) -> &'static str {
    match err {
        ConnectorError::Unauthorized(_) => "Unauthorized",
        ConnectorError::RateLimited { .. } => "RateLimited",
        ConnectorError::Network(_) => "Network",
        ConnectorError::Unexpected(_) => "Unexpected",
    }
}

fn counts(summary: &GameSummary) -> Option<Progress> {
    match (summary.earned, summary.total) {
        (Some(earned), Some(total)) => Some(Progress::new(earned, total)),
        _ => None,
    }
}

/// Se compara con lo registrado en el último guardado de DETALLE (R3), no con el último resumen.
/// Con total desconocido (Xbox, R7) basta un cambio de `earned` para pedir el detalle.
fn needs_detail(
    summary: &GameSummary,
    state: Option<&DetailState>,
    summary_counts: Option<Progress>,
) -> bool {
    let Some(state) = state else {
        return true;
    };
    if state.synced_at.is_none() {
        return true;
    }
    // La BD guarda milisegundos y Xbox envía fechas más finas: sin igualar la precisión, la misma
    // actividad parecería siempre posterior y cada sincronización volvería a pedir todo el detalle.
    if let Some(act) = summary.last_activity_at
        && state
            .activity_at
            .is_none_or(|prev| act.timestamp_millis() > prev.timestamp_millis())
    {
        return true;
    }
    if let Some(counts) = summary_counts
        && state.counts != Some(counts)
    {
        return true;
    }
    summary.earned.is_some() && summary.total.is_none() && summary.earned != state.earned
}
