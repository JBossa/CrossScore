#![allow(clippy::unwrap_used, dead_code)]

use std::collections::{BTreeMap, VecDeque};
use std::io;
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use async_trait::async_trait;
use chrono::{DateTime, TimeDelta, Utc};
use logros_http::Clock;
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameArt, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector, Timestamp,
};
use logros_store::{
    ART_RETRY_FAILED, ART_RETRY_NOT_FOUND, DetailState, GameDetailWrite, GameListEntry,
    GameSummaryRow, ProfileSnapshot, Store, StoreError, SyncError,
};
use logros_sync::{
    ArtRepository, SettingsWriter, SyncEngine, SyncEngineDeps, SyncRepository, SyncSources,
};
use tokio::sync::watch;

pub fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

pub fn new_store() -> Store {
    Store::open_in_memory().unwrap()
}

pub fn game(platform: Platform, id: &str) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.to_owned(),
        },
        title: format!("Game {id}"),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

pub fn summaries(platform: Platform, n: usize, activity: Option<Timestamp>) -> Vec<GameSummary> {
    (1..=n)
        .map(|i| GameSummary {
            merged_external_ids: Vec::new(),
            metadata: None,
            game: game(platform, &i.to_string()),
            earned: Some(0),
            total: Some(0),
            last_activity_at: activity,
            ra_award: None,
        })
        .collect()
}

pub fn default_summaries(platform: Platform, n: usize) -> Vec<GameSummary> {
    summaries(platform, n, Some(ts(5_000_000)))
}

/// Equivale a `CompletableDeferred<Unit>` en Kotlin: una vez abierto, toda espera
/// actual o futura vuelve de inmediato.
#[derive(Clone)]
pub struct Gate {
    tx: watch::Sender<bool>,
}

impl Gate {
    pub fn new() -> Self {
        let (tx, _rx) = watch::channel(false);
        Self { tx }
    }

    pub fn complete(&self) {
        self.tx.send_replace(true);
    }

    pub async fn wait(&self) {
        let mut rx = self.tx.subscribe();
        let _ = rx.wait_for(|&open| open).await;
    }
}

pub struct FakeClock {
    now_ms: AtomicI64,
    sleeps: Mutex<Vec<Duration>>,
    sleep_entered: Gate,
    sleep_gate: Mutex<Option<Gate>>,
}

impl FakeClock {
    pub fn new(now_ms: i64) -> Arc<Self> {
        Arc::new(Self {
            now_ms: AtomicI64::new(now_ms),
            sleeps: Mutex::new(Vec::new()),
            sleep_entered: Gate::new(),
            sleep_gate: Mutex::new(None),
        })
    }

    pub fn fixed() -> Arc<Self> {
        Self::new(10_000_000)
    }

    pub fn set_millis(&self, now_ms: i64) {
        self.now_ms.store(now_ms, Ordering::SeqCst);
    }

    pub fn sleeps(&self) -> Vec<Duration> {
        self.sleeps.lock().unwrap().clone()
    }

    pub fn set_sleep_gate(&self, gate: Gate) {
        *self.sleep_gate.lock().unwrap() = Some(gate);
    }

    pub fn sleep_entered(&self) -> &Gate {
        &self.sleep_entered
    }
}

#[async_trait]
impl Clock for FakeClock {
    fn now_millis(&self) -> i64 {
        self.now_ms.load(Ordering::SeqCst)
    }

    async fn sleep(&self, d: Duration) {
        self.sleeps.lock().unwrap().push(d);
        self.sleep_entered.complete();
        let gate = self.sleep_gate.lock().unwrap().clone();
        if let Some(gate) = gate {
            gate.wait().await;
        }
    }
}

pub struct StaticSources {
    connectors: Vec<Arc<dyn PlatformConnector>>,
    art_source: Option<Arc<dyn ArtSource>>,
    connector_calls: AtomicUsize,
}

impl StaticSources {
    pub fn new(connectors: Vec<Arc<dyn PlatformConnector>>) -> Arc<Self> {
        Self::with_art_source(connectors, None)
    }

    pub fn with_art_source(
        connectors: Vec<Arc<dyn PlatformConnector>>,
        art_source: Option<Arc<dyn ArtSource>>,
    ) -> Arc<Self> {
        Arc::new(Self {
            connectors,
            art_source,
            connector_calls: AtomicUsize::new(0),
        })
    }

    pub fn connector_calls(&self) -> usize {
        self.connector_calls.load(Ordering::SeqCst)
    }
}

#[async_trait]
impl SyncSources for StaticSources {
    async fn connectors(&self) -> Result<Vec<Arc<dyn PlatformConnector>>, ConnectorError> {
        self.connector_calls.fetch_add(1, Ordering::SeqCst);
        Ok(self.connectors.clone())
    }

    async fn art_source(&self) -> Option<Arc<dyn ArtSource>> {
        self.art_source.clone()
    }
}

type ArtSaveFaultFn = Box<dyn Fn(&GameKey) -> bool + Send + Sync>;

struct FakeArtRepoState {
    pending: Vec<GameKey>,
    games: BTreeMap<GameKey, Game>,
    asked: Option<(Timestamp, Duration, i32)>,
    found: BTreeMap<GameKey, GameArt>,
    fetched_without_art: BTreeMap<GameKey, Timestamp>,
    not_found: Vec<GameKey>,
    failed: Vec<GameKey>,
    fail_save: Option<ArtSaveFaultFn>,
}

impl FakeArtRepoState {
    fn pending_game(
        &self,
        key: &GameKey,
        now: Timestamp,
        retry_not_found_after: Duration,
    ) -> Option<Game> {
        let delta = TimeDelta::from_std(retry_not_found_after).unwrap();
        if self.found.contains_key(key)
            || self
                .fetched_without_art
                .get(key)
                .is_some_and(|&at| at.timestamp_millis() != 0 && at >= now - delta)
        {
            return None;
        }
        self.games.get(key).cloned()
    }
}

/// Repositorio de arte en memoria equivalente a `FakeArtRepo` de `SyncEngineArtTest.kt`.
pub struct FakeArtRepo {
    state: Mutex<FakeArtRepoState>,
}

impl FakeArtRepo {
    pub fn new(pending: Vec<Game>) -> Arc<Self> {
        Arc::new(Self {
            state: Mutex::new(FakeArtRepoState {
                games: pending
                    .iter()
                    .map(|game| (game.key.clone(), game.clone()))
                    .collect(),
                pending: pending.into_iter().map(|game| game.key).collect(),
                asked: None,
                found: BTreeMap::new(),
                fetched_without_art: BTreeMap::new(),
                not_found: Vec::new(),
                failed: Vec::new(),
                fail_save: None,
            }),
        })
    }

    pub fn insert_game(&self, game: Game) {
        self.state
            .lock()
            .unwrap()
            .games
            .insert(game.key.clone(), game);
    }

    pub fn set_fail_on_save(&self, fail: bool) {
        self.state.lock().unwrap().fail_save = if fail { Some(Box::new(|_| true)) } else { None };
    }

    pub fn set_fail_on_save_when(&self, f: impl Fn(&GameKey) -> bool + Send + Sync + 'static) {
        self.state.lock().unwrap().fail_save = Some(Box::new(f));
    }

    pub fn asked(&self) -> Option<(Timestamp, Duration, i32)> {
        self.state.lock().unwrap().asked
    }

    pub fn found(&self) -> BTreeMap<GameKey, GameArt> {
        self.state.lock().unwrap().found.clone()
    }

    pub fn not_found(&self) -> Vec<GameKey> {
        self.state.lock().unwrap().not_found.clone()
    }

    pub fn failed(&self) -> Vec<GameKey> {
        self.state.lock().unwrap().failed.clone()
    }
}

impl ArtRepository for FakeArtRepo {
    fn game_for_art(&self, key: &GameKey) -> Result<Option<Game>, StoreError> {
        Ok(self.state.lock().unwrap().games.get(key).cloned())
    }

    fn game_needing_art(
        &self,
        key: &GameKey,
        now: Timestamp,
        retry_not_found_after: Duration,
    ) -> Result<Option<Game>, StoreError> {
        let s = self.state.lock().unwrap();
        if !s.pending.contains(key) {
            return Ok(None);
        }
        Ok(s.pending_game(key, now, retry_not_found_after))
    }

    fn games_needing_art(
        &self,
        now: Timestamp,
        retry_not_found_after: Duration,
        limit: i32,
    ) -> Result<Vec<Game>, StoreError> {
        let mut s = self.state.lock().unwrap();
        s.asked = Some((now, retry_not_found_after, limit));
        let take_n = usize::try_from(limit).unwrap_or(0);
        Ok(s.pending
            .iter()
            .filter_map(|key| s.pending_game(key, now, retry_not_found_after))
            .take(take_n)
            .collect())
    }

    fn save_art_found(
        &self,
        key: &GameKey,
        art: &GameArt,
        _at: Timestamp,
    ) -> Result<(), StoreError> {
        let mut s = self.state.lock().unwrap();
        if s.fail_save.as_ref().is_some_and(|f| f(key)) {
            return Err(StoreError::Io(io::Error::other("save_art_found")));
        }
        s.fetched_without_art.remove(key);
        s.found.insert(key.clone(), art.clone());
        Ok(())
    }

    fn save_art_not_found(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        let mut s = self.state.lock().unwrap();
        if s.fail_save.as_ref().is_some_and(|f| f(key)) {
            return Err(StoreError::Io(io::Error::other("save_art_not_found")));
        }
        s.found.remove(key);
        s.fetched_without_art.insert(key.clone(), at);
        s.not_found.push(key.clone());
        Ok(())
    }

    fn save_art_failed(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        let mut s = self.state.lock().unwrap();
        if s.fail_save.as_ref().is_some_and(|f| f(key)) {
            return Err(StoreError::Io(io::Error::other("save_art_failed")));
        }
        let delta = TimeDelta::from_std(ART_RETRY_NOT_FOUND - ART_RETRY_FAILED).unwrap();
        s.found.remove(key);
        s.fetched_without_art.insert(key.clone(), at - delta);
        s.failed.push(key.clone());
        Ok(())
    }
}

/// Ajustes en memoria que implementan [`SettingsWriter`] (equivalente a `InMemorySettingsStore`).
pub struct FakeSettings {
    values: Mutex<BTreeMap<String, String>>,
}

impl FakeSettings {
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            values: Mutex::new(BTreeMap::new()),
        })
    }

    pub fn get(&self, key: &str) -> Option<String> {
        self.values.lock().unwrap().get(key).cloned()
    }
}

impl SettingsWriter for FakeSettings {
    fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError> {
        let mut map = self.values.lock().unwrap();
        match value {
            Some(v) => {
                map.insert(key.to_owned(), v.to_owned());
            }
            None => {
                map.remove(key);
            }
        }
        Ok(())
    }
}

type DetailFailureFn = Box<dyn Fn(&str) -> Option<ConnectorError> + Send + Sync>;

struct FakeConnectorState {
    games: Vec<GameSummary>,
    profile_error: Option<ConnectorError>,
    games_failures: VecDeque<ConnectorError>,
    detail_failure: Option<DetailFailureFn>,
    detail_calls: Vec<String>,
    gate: Option<Gate>,
    in_flight: usize,
    max_in_flight: usize,
}

pub struct FakeConnector {
    platform: Platform,
    detail_pacing: Duration,
    state: Mutex<FakeConnectorState>,
    entered_detail: Gate,
}

impl FakeConnector {
    pub fn new(platform: Platform, games: Vec<GameSummary>) -> Arc<Self> {
        Arc::new(Self {
            platform,
            detail_pacing: Duration::ZERO,
            state: Mutex::new(FakeConnectorState {
                games,
                profile_error: None,
                games_failures: VecDeque::new(),
                detail_failure: None,
                detail_calls: Vec::new(),
                gate: None,
                in_flight: 0,
                max_in_flight: 0,
            }),
            entered_detail: Gate::new(),
        })
    }

    pub fn with_pacing(
        platform: Platform,
        games: Vec<GameSummary>,
        detail_pacing: Duration,
    ) -> Arc<Self> {
        Arc::new(Self {
            platform,
            detail_pacing,
            state: Mutex::new(FakeConnectorState {
                games,
                profile_error: None,
                games_failures: VecDeque::new(),
                detail_failure: None,
                detail_calls: Vec::new(),
                gate: None,
                in_flight: 0,
                max_in_flight: 0,
            }),
            entered_detail: Gate::new(),
        })
    }

    pub fn set_profile_error(&self, err: Option<ConnectorError>) {
        self.state.lock().unwrap().profile_error = err;
    }

    pub fn set_games_failures(&self, errors: Vec<ConnectorError>) {
        self.state.lock().unwrap().games_failures = errors.into();
    }

    pub fn set_detail_failure(
        &self,
        f: impl Fn(&str) -> Option<ConnectorError> + Send + Sync + 'static,
    ) {
        self.state.lock().unwrap().detail_failure = Some(Box::new(f));
    }

    pub fn clear_detail_failure(&self) {
        self.state.lock().unwrap().detail_failure = None;
    }

    pub fn set_games(&self, games: Vec<GameSummary>) {
        self.state.lock().unwrap().games = games;
    }

    pub fn update_games(&self, f: impl FnOnce(&mut Vec<GameSummary>)) {
        f(&mut self.state.lock().unwrap().games);
    }

    pub fn set_gate(&self, gate: Option<Gate>) {
        self.state.lock().unwrap().gate = gate;
    }

    pub fn entered_detail(&self) -> &Gate {
        &self.entered_detail
    }

    pub fn detail_calls(&self) -> Vec<String> {
        self.state.lock().unwrap().detail_calls.clone()
    }

    pub fn clear_detail_calls(&self) {
        self.state.lock().unwrap().detail_calls.clear();
    }

    pub fn max_in_flight(&self) -> usize {
        self.state.lock().unwrap().max_in_flight
    }
}

struct InFlightGuard<'a>(&'a Mutex<FakeConnectorState>);

impl Drop for InFlightGuard<'_> {
    fn drop(&mut self) {
        let mut s = self.0.lock().unwrap();
        s.in_flight = s.in_flight.saturating_sub(1);
    }
}

#[async_trait]
impl PlatformConnector for FakeConnector {
    fn platform(&self) -> Platform {
        self.platform
    }

    fn detail_pacing(&self) -> Duration {
        self.detail_pacing
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        if let Some(err) = self.state.lock().unwrap().profile_error.clone() {
            return Err(err);
        }
        Ok(Account {
            platform: self.platform,
            external_id: "u".to_owned(),
            username: "user".to_owned(),
            avatar_url: None,
            native_stats: BTreeMap::new(),
        })
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let mut s = self.state.lock().unwrap();
        if let Some(err) = s.games_failures.pop_front() {
            return Err(err);
        }
        Ok(s.games.clone())
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let gate = {
            let mut s = self.state.lock().unwrap();
            s.detail_calls.push(game.external_id.clone());
            s.in_flight += 1;
            if s.in_flight > s.max_in_flight {
                s.max_in_flight = s.in_flight;
            }
            s.gate.clone()
        };
        let _in_flight = InFlightGuard(&self.state);
        self.entered_detail.complete();
        if let Some(gate) = gate {
            gate.wait().await;
        }
        let s = self.state.lock().unwrap();
        if let Some(ref failure) = s.detail_failure
            && let Some(err) = failure(&game.external_id)
        {
            return Err(err);
        }
        let mut g = s
            .games
            .iter()
            .find(|summary| summary.game.key == *game)
            .unwrap()
            .game
            .clone();
        // El detalle trae la carátula (box art) que el resumen no tiene.
        g.cover_url = Some(format!("box/{}", game.external_id));
        Ok(GameDetail {
            group_awards: Default::default(),
            metadata: None,
            game: g,
            groups: Vec::new(),
            achievements: Vec::new(),
            unlocks: Vec::new(),
        })
    }
}

type DetailStoreFaultFn = Box<dyn Fn(&GameKey) -> Option<String> + Send + Sync>;

/// Envoltorio de [`Store`] con fallos inyectables para simular errores no-`ConnectorError`.
pub struct FaultyStore {
    inner: Store,
    fail_upsert_account: Mutex<Option<String>>,
    fail_save_game_detail: Mutex<Option<DetailStoreFaultFn>>,
    fail_set_sync_error: AtomicBool,
}

impl FaultyStore {
    pub fn new(inner: Store) -> Arc<Self> {
        Arc::new(Self {
            inner,
            fail_upsert_account: Mutex::new(None),
            fail_save_game_detail: Mutex::new(None),
            fail_set_sync_error: AtomicBool::new(false),
        })
    }

    pub fn inner(&self) -> &Store {
        &self.inner
    }

    pub fn fail_upsert_account_with(&self, message: impl Into<String>) {
        *self.fail_upsert_account.lock().unwrap() = Some(message.into());
    }

    pub fn fail_save_game_detail_when(
        &self,
        f: impl Fn(&GameKey) -> Option<String> + Send + Sync + 'static,
    ) {
        *self.fail_save_game_detail.lock().unwrap() = Some(Box::new(f));
    }

    pub fn fail_set_sync_error(&self, fail: bool) {
        self.fail_set_sync_error.store(fail, Ordering::SeqCst);
    }
}

impl SyncRepository for FaultyStore {
    fn upsert_account(&self, account: &Account) -> Result<(), StoreError> {
        if let Some(msg) = self.fail_upsert_account.lock().unwrap().clone() {
            return Err(StoreError::Io(io::Error::other(msg)));
        }
        self.inner.upsert_account(account)
    }

    fn detail_states(
        &self,
        platform: Platform,
    ) -> Result<BTreeMap<GameKey, DetailState>, StoreError> {
        self.inner.detail_states(platform)
    }

    fn save_game_summaries(&self, items: &[GameSummaryRow]) -> Result<(), StoreError> {
        self.inner.save_game_summaries(items)
    }

    fn save_game_detail(&self, detail: &GameDetailWrite<'_>) -> Result<(), StoreError> {
        if let Some(ref f) = *self.fail_save_game_detail.lock().unwrap()
            && let Some(msg) = f(&detail.game.key)
        {
            return Err(StoreError::Io(io::Error::other(msg)));
        }
        self.inner.save_game_detail(detail)
    }

    fn set_sync_state(
        &self,
        platform: Platform,
        last_success_at: Timestamp,
    ) -> Result<(), StoreError> {
        self.inner.set_sync_state(platform, last_success_at)
    }

    fn set_sync_error(&self, platform: Platform, error: &SyncError) -> Result<(), StoreError> {
        if self.fail_set_sync_error.load(Ordering::SeqCst) {
            return Err(StoreError::Io(io::Error::other("db")));
        }
        self.inner.set_sync_error(platform, error)
    }

    fn clear_sync_error(&self, platform: Platform) -> Result<(), StoreError> {
        self.inner.clear_sync_error(platform)
    }

    fn game_list(&self) -> Result<Vec<GameListEntry>, StoreError> {
        self.inner.game_list()
    }

    fn save_profile_snapshot_if_changed(
        &self,
        snapshot: &ProfileSnapshot,
    ) -> Result<bool, StoreError> {
        self.inner.save_profile_snapshot_if_changed(snapshot)
    }
}

pub fn make_engine(
    repo: Arc<dyn SyncRepository>,
    connectors: Vec<Arc<dyn PlatformConnector>>,
    clock: Arc<dyn Clock>,
) -> Arc<SyncEngine> {
    Arc::new(SyncEngine::new(SyncEngineDeps {
        sources: StaticSources::new(connectors),
        repo,
        clock,
        art_repo: None,
        settings: None,
    }))
}
