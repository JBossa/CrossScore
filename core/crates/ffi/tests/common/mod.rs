//! Utilidades y dobles compartidos por las pruebas de integración de `logros-ffi`.
#![allow(clippy::unwrap_used, clippy::expect_used, dead_code)]

use std::path::{Path, PathBuf};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use logros_app::{HttpConnectorFactory, MemorySecretStore};
use logros_ffi::{
    CoreConfig, CoreListener, DataTopic, LogrosCore, SecretStore, SecretStoreError, SyncState,
};
use logros_http::SystemClock;
use tempfile::TempDir;

/// Adaptador de [`MemorySecretStore`] para el callback `SecretStore` exportado por UniFFI.
#[derive(Default)]
pub struct MemoryFfiSecretStore {
    inner: MemorySecretStore,
}

impl SecretStore for MemoryFfiSecretStore {
    fn get(&self, key: String) -> Result<Option<String>, SecretStoreError> {
        logros_app::SecretStore::get(&self.inner, &key).map_err(|_| SecretStoreError::Failed)
    }

    fn put(&self, key: String, value: String) -> Result<(), SecretStoreError> {
        logros_app::SecretStore::put(&self.inner, &key, &value)
            .map_err(|_| SecretStoreError::Failed)
    }

    fn remove(&self, key: String) -> Result<(), SecretStoreError> {
        logros_app::SecretStore::remove(&self.inner, &key).map_err(|_| SecretStoreError::Failed)
    }
}

/// Listener de pruebas que registra los avisos recibidos y permite esperarlos con tiempo límite.
#[derive(Default)]
pub struct RecordingListener {
    topics: Mutex<Vec<Vec<DataTopic>>>,
    sync_states: Mutex<Vec<SyncState>>,
    notify: Condvar,
}

impl RecordingListener {
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }

    /// Espera hasta que llegue algún lote que contenga `expected` o venza `timeout`.
    pub fn wait_for_topic(&self, expected: DataTopic, timeout: Duration) -> Option<Vec<DataTopic>> {
        let deadline = Instant::now() + timeout;
        let mut guard = self.topics.lock().unwrap();
        loop {
            if let Some(batch) = guard.iter().find(|batch| batch.contains(&expected)) {
                return Some(batch.clone());
            }
            let remaining = deadline.saturating_duration_since(Instant::now());
            if remaining.is_zero() {
                return None;
            }
            let (next_guard, wait) = self.notify.wait_timeout(guard, remaining).unwrap();
            guard = next_guard;
            if wait.timed_out() {
                return guard
                    .iter()
                    .find(|batch| batch.contains(&expected))
                    .cloned();
            }
        }
    }

    pub fn received_topics(&self) -> Vec<Vec<DataTopic>> {
        self.topics.lock().unwrap().clone()
    }

    pub fn received_sync_states(&self) -> Vec<SyncState> {
        self.sync_states.lock().unwrap().clone()
    }
}

impl CoreListener for RecordingListener {
    fn on_data_changed(&self, topics: Vec<DataTopic>) {
        self.topics.lock().unwrap().push(topics);
        self.notify.notify_all();
    }

    fn on_sync_state(&self, state: SyncState) {
        self.sync_states.lock().unwrap().push(state);
        self.notify.notify_all();
    }
}

/// Listener vacío para pruebas que no inspeccionan notificaciones.
#[derive(Default)]
pub struct NoopListener;

impl CoreListener for NoopListener {
    fn on_data_changed(&self, _topics: Vec<DataTopic>) {}

    fn on_sync_state(&self, _state: SyncState) {}
}

/// Crea una ruta temporal para una base de datos SQLite.
pub fn temp_db_path() -> (TempDir, PathBuf) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    (dir, path)
}

/// Copia el fixture `core/fixtures/db/<version>.db` a una carpeta temporal.
pub fn copy_db_fixture(version: u32) -> (TempDir, PathBuf) {
    let (dir, path) = temp_db_path();
    let source = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures/db")
        .join(format!("{version}.db"));
    std::fs::copy(source, &path).unwrap();
    (dir, path)
}

/// Abre un [`LogrosCore`] con `with_parts` sobre una BD temporal y un [`MemorySecretStore`].
pub fn open_test_core() -> (TempDir, Arc<LogrosCore>, Arc<RecordingListener>) {
    let (dir, path) = temp_db_path();
    let listener = RecordingListener::new();
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = Arc::new(HttpConnectorFactory::system().unwrap());
    let clock = Arc::new(SystemClock);
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        secrets,
        listener.clone(),
        factory,
        clock,
    )
    .unwrap();
    (dir, core, listener)
}
