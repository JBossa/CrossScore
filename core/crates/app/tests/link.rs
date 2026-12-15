#![allow(clippy::unwrap_used)]

mod common;

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use async_trait::async_trait;
use chrono::{DateTime, Utc};
use common::{BuiltCall, FakeConnectorFactory, FakeXboxAuth, Gate};
use logros_app::{
    AccountLinker, ConnectorFactory, GENERIC_LINK_ERROR_MESSAGE, LinkResult, MemorySecretStore,
    NETWORK_ERROR_MESSAGE, SAVE_ERROR_MESSAGE, SecretStore, SecretStoreError, SecretSyncSources,
    UNLINK_ERROR_MESSAGE, XboxLinkStep, secret_keys, xbox_link_url,
};
use logros_connector_psn::{
    MemoryPsnTokenStore, PSN_INVALID_NPSSO_MESSAGE, PsnTokenStore, PsnTokens,
};
use logros_connector_steam::{STEAM_NOT_FOUND_MESSAGE, STEAM_PRIVATE_MESSAGE};
use logros_connector_xbox::{
    XBOX_CODE_EXPIRED_MESSAGE, XboxDeviceCode, XboxTokens, xsts_error_message,
};
use logros_http::testing::ManualClock;
use logros_model::{
    Account, ArtSource, ConnectorError, Game, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector, Timestamp,
};
use logros_store::{Store, SyncError, SyncErrorKind};
use logros_sync::{PlatformSyncResult, SyncEngine, SyncEngineDeps, SyncRepository, SyncSources};

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn new_store() -> Arc<Store> {
    Arc::new(Store::open_in_memory().unwrap())
}

fn acc(platform: Platform, id: &str) -> Account {
    Account {
        platform,
        external_id: id.to_owned(),
        username: format!("user{id}"),
        avatar_url: None,
        native_stats: BTreeMap::new(),
    }
}

fn seed_ra(store: &Store, account: &Account) {
    store.upsert_account(account).unwrap();
    store
        .save_game_summary(
            &Game {
                key: GameKey {
                    platform: Platform::RetroAchievements,
                    external_id: "1".to_owned(),
                },
                title: "G".to_owned(),
                cover_url: None,
                icon_url: None,
                sub_platform: None,
                last_played_at: None,
                playtime_minutes: None,
            },
            None,
            Some(ts(1_000)),
            None,
        )
        .unwrap();
}

struct FixedSyncSources {
    connectors: Vec<Arc<dyn PlatformConnector>>,
}

#[async_trait]
impl SyncSources for FixedSyncSources {
    async fn connectors(&self) -> Result<Vec<Arc<dyn PlatformConnector>>, ConnectorError> {
        Ok(self.connectors.clone())
    }

    async fn art_source(&self) -> Option<Arc<dyn ArtSource>> {
        None
    }
}

/// Conector de la cuenta `account_id` que se detiene en el primer detalle hasta abrir `gate`.
struct GatedConnector {
    account_id: String,
    n: usize,
    gate: Gate,
    entered_detail: Gate,
    detail_calls: Mutex<Vec<String>>,
}

impl GatedConnector {
    fn new(account_id: &str, n: usize) -> Arc<Self> {
        Arc::new(Self {
            account_id: account_id.to_owned(),
            n,
            gate: Gate::new(),
            entered_detail: Gate::new(),
            detail_calls: Mutex::new(Vec::new()),
        })
    }

    fn game(&self, id: &str) -> Game {
        Game {
            key: GameKey {
                platform: Platform::RetroAchievements,
                external_id: id.to_owned(),
            },
            title: format!("{}-{id}", self.account_id),
            cover_url: None,
            icon_url: None,
            sub_platform: None,
            last_played_at: None,
            playtime_minutes: None,
        }
    }

    fn detail_calls(&self) -> Vec<String> {
        self.detail_calls.lock().unwrap().clone()
    }
}

#[async_trait]
impl PlatformConnector for GatedConnector {
    fn platform(&self) -> Platform {
        Platform::RetroAchievements
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        Ok(acc(Platform::RetroAchievements, &self.account_id))
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        Ok((1..=self.n)
            .map(|i| GameSummary {
                merged_external_ids: Vec::new(),
                metadata: None,
                game: self.game(&i.to_string()),
                earned: Some(0),
                total: Some(0),
                last_activity_at: Some(ts(5_000)),
                ra_award: None,
            })
            .collect())
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        self.detail_calls
            .lock()
            .unwrap()
            .push(game.external_id.clone());
        self.entered_detail.complete();
        self.gate.wait().await;
        Ok(GameDetail {
            group_awards: Default::default(),
            metadata: None,
            game: self.game(&game.external_id),
            groups: Vec::new(),
            achievements: Vec::new(),
            unlocks: Vec::new(),
        })
    }
}

/// Almacén de secretos respaldado por memoria que falla solo en una clave concreta.
struct FailKeySecretStore {
    backing: Arc<MemorySecretStore>,
    fail_put_key: Option<&'static str>,
    fail_remove_key: Option<&'static str>,
}

impl SecretStore for FailKeySecretStore {
    fn get(&self, key: &str) -> Result<Option<String>, SecretStoreError> {
        self.backing.get(key)
    }

    fn put(&self, key: &str, value: &str) -> Result<(), SecretStoreError> {
        if self.fail_put_key == Some(key) {
            return Err(SecretStoreError);
        }
        self.backing.put(key, value)
    }

    fn remove(&self, key: &str) -> Result<(), SecretStoreError> {
        if self.fail_remove_key == Some(key) {
            return Err(SecretStoreError);
        }
        self.backing.remove(key)
    }
}

fn new_engine(store: Arc<Store>, sources: Arc<dyn SyncSources>) -> Arc<SyncEngine> {
    Arc::new(SyncEngine::new(SyncEngineDeps {
        sources,
        repo: store as Arc<dyn SyncRepository>,
        clock: Arc::new(ManualClock::new(10_000)),
        art_repo: None,
        settings: None,
    }))
}

struct Env {
    secrets: Arc<MemorySecretStore>,
    store: Arc<Store>,
    engine: Arc<SyncEngine>,
    factory: Arc<FakeConnectorFactory>,
    linker: Arc<AccountLinker>,
}

fn setup() -> Env {
    let secrets = Arc::new(MemorySecretStore::new());
    let store = new_store();
    let factory = FakeConnectorFactory::new();
    let sources: Arc<dyn SyncSources> = Arc::new(SecretSyncSources {
        secrets: Arc::clone(&secrets) as Arc<dyn SecretStore>,
        factory: Arc::clone(&factory) as Arc<dyn ConnectorFactory>,
    });
    let engine = new_engine(Arc::clone(&store), sources);
    let linker = Arc::new(AccountLinker::new(
        Arc::clone(&secrets) as Arc<dyn SecretStore>,
        Arc::clone(&store),
        Arc::clone(&engine),
        Arc::clone(&factory) as Arc<dyn ConnectorFactory>,
    ));
    Env {
        secrets,
        store,
        engine,
        factory,
        linker,
    }
}

fn setup_with_secrets(
    secrets: Arc<dyn SecretStore>,
    store: Arc<Store>,
) -> (Arc<FakeConnectorFactory>, Arc<AccountLinker>) {
    let factory = FakeConnectorFactory::new();
    let sources: Arc<dyn SyncSources> = Arc::new(SecretSyncSources {
        secrets: Arc::clone(&secrets),
        factory: Arc::clone(&factory) as Arc<dyn ConnectorFactory>,
    });
    let engine = new_engine(Arc::clone(&store), sources);
    let linker = Arc::new(AccountLinker::new(
        secrets,
        store,
        engine,
        Arc::clone(&factory) as Arc<dyn ConnectorFactory>,
    ));
    (factory, linker)
}

// ---------------------------------------------------------------------------
// AccountLinkerTest (11 pruebas)
// ---------------------------------------------------------------------------

#[tokio::test]
async fn relinking_different_account_wipes_platform_data() {
    let Env {
        secrets,
        store,
        factory,
        linker,
        ..
    } = setup();
    let ra = Platform::RetroAchievements;
    seed_ra(&store, &acc(ra, "A"));
    factory.ra_connector().set_profile_result(Ok(acc(ra, "B")));

    assert_eq!(
        LinkResult::Ok,
        linker.link_retroachievements("u", "k").await
    );
    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
    assert_eq!(None, store.account_of(ra).unwrap());
    assert_eq!(
        Some("u".to_owned()),
        secrets.get(secret_keys::RA_USERNAME).unwrap()
    );
}

#[tokio::test]
async fn relinking_same_account_keeps_data() {
    let Env {
        store,
        factory,
        linker,
        ..
    } = setup();
    let ra = Platform::RetroAchievements;
    seed_ra(&store, &acc(ra, "A"));
    factory.ra_connector().set_profile_result(Ok(acc(ra, "A")));

    assert_eq!(
        LinkResult::Ok,
        linker.link_retroachievements("u", "k").await
    );
    assert_eq!(1, store.games(Some(ra), None).unwrap().len());
    assert_eq!(
        Some("A"),
        store
            .account_of(ra)
            .unwrap()
            .as_ref()
            .map(|a| a.external_id.as_str())
    );
}

#[tokio::test]
async fn failed_secret_save_rolls_back_all() {
    let ra = Platform::RetroAchievements;
    let store = new_store();
    seed_ra(&store, &acc(ra, "A"));
    let backing = Arc::new(MemorySecretStore::new());
    let failing: Arc<dyn SecretStore> = Arc::new(FailKeySecretStore {
        backing: Arc::clone(&backing),
        fail_put_key: Some(secret_keys::RA_API_KEY),
        fail_remove_key: None,
    });
    let (factory, linker) = setup_with_secrets(failing, Arc::clone(&store));
    factory.ra_connector().set_profile_result(Ok(acc(ra, "B")));

    let result = linker.link_retroachievements("u", "k").await;
    assert_eq!(LinkResult::Error(SAVE_ERROR_MESSAGE.into()), result);
    assert_eq!(None, backing.get(secret_keys::RA_USERNAME).unwrap());
    assert_eq!(None, backing.get(secret_keys::RA_API_KEY).unwrap());
    assert_eq!(1, store.games(Some(ra), None).unwrap().len());
}

#[tokio::test]
async fn unlink_removes_secrets_and_data() {
    let Env {
        secrets,
        store,
        linker,
        ..
    } = setup();
    let ra = Platform::RetroAchievements;
    seed_ra(&store, &acc(ra, "A"));
    secrets.put(secret_keys::RA_USERNAME, "u").unwrap();
    secrets.put(secret_keys::RA_API_KEY, "k").unwrap();
    secrets.put(secret_keys::PSN_TOKENS, "{}").unwrap();
    secrets.put(secret_keys::PSN_TITLE_MAP, "{}").unwrap();
    secrets.put(secret_keys::XBOX_TOKENS, "{}").unwrap();

    assert_eq!(LinkResult::Ok, linker.unlink(ra).await);
    assert_eq!(None, secrets.get(secret_keys::RA_USERNAME).unwrap());
    assert_eq!(None, secrets.get(secret_keys::RA_API_KEY).unwrap());
    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
    assert_eq!(None, store.account_of(ra).unwrap());

    // Verifica también la limpieza de claves de PSN y Xbox.
    assert_eq!(LinkResult::Ok, linker.unlink(Platform::Psn).await);
    assert_eq!(None, secrets.get(secret_keys::PSN_TOKENS).unwrap());
    assert_eq!(None, secrets.get(secret_keys::PSN_TITLE_MAP).unwrap());
    assert_eq!(LinkResult::Ok, linker.unlink(Platform::Xbox).await);
    assert_eq!(None, secrets.get(secret_keys::XBOX_TOKENS).unwrap());
}

#[tokio::test]
async fn clear_platform_failure_rolls_back_secrets_and_skips_on_linked() {
    let ra = Platform::RetroAchievements;
    let dir = tempfile::tempdir().unwrap();
    let db_path = dir.path().join("logros.db");
    let store = Arc::new(Store::open(&db_path).unwrap());
    seed_ra(&store, &acc(ra, "A"));

    // Un trigger BEFORE DELETE en SQLite hace fallar `clear_platform` de forma real
    // sin alterar `account_of`, y revierte la transacción.
    let conn = rusqlite::Connection::open(&db_path).unwrap();
    conn.execute_batch(
        "CREATE TRIGGER fail_clear BEFORE DELETE ON account \
         BEGIN SELECT RAISE(ABORT, 'db rota'); END;",
    )
    .unwrap();
    drop(conn);

    let secrets = Arc::new(MemorySecretStore::new());
    let (factory, linker) = setup_with_secrets(
        Arc::clone(&secrets) as Arc<dyn SecretStore>,
        Arc::clone(&store),
    );
    factory.ra_connector().set_profile_result(Ok(acc(ra, "B")));

    let result = linker.link_retroachievements("u", "k").await;
    assert_eq!(LinkResult::Error(SAVE_ERROR_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::RA_USERNAME).unwrap());
    assert_eq!(None, secrets.get(secret_keys::RA_API_KEY).unwrap());
}

#[tokio::test]
async fn unlink_remove_failure_still_clears_data_and_returns_error() {
    let ra = Platform::RetroAchievements;
    let store = new_store();
    seed_ra(&store, &acc(ra, "A"));
    let backing = Arc::new(MemorySecretStore::new());
    backing.put(secret_keys::RA_USERNAME, "u").unwrap();
    backing.put(secret_keys::RA_API_KEY, "k").unwrap();
    let failing: Arc<dyn SecretStore> = Arc::new(FailKeySecretStore {
        backing: Arc::clone(&backing),
        fail_put_key: None,
        fail_remove_key: Some(secret_keys::RA_USERNAME),
    });
    let (_factory, linker) = setup_with_secrets(failing, Arc::clone(&store));

    let result = linker.unlink(ra).await;
    assert_eq!(LinkResult::Error(UNLINK_ERROR_MESSAGE.into()), result);
    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
    assert_eq!(None, backing.get(secret_keys::RA_API_KEY).unwrap());
}

#[tokio::test]
async fn unlink_during_sync_stops_it_and_leaves_no_data() {
    let ra = Platform::RetroAchievements;
    let store = new_store();
    let secrets = Arc::new(MemorySecretStore::new());
    secrets.put(secret_keys::RA_USERNAME, "u").unwrap();
    secrets.put(secret_keys::RA_API_KEY, "k").unwrap();

    let connector = GatedConnector::new("A", 3);
    let sources: Arc<dyn SyncSources> = Arc::new(FixedSyncSources {
        connectors: vec![Arc::clone(&connector) as Arc<dyn PlatformConnector>],
    });
    let engine = new_engine(Arc::clone(&store), sources);
    let factory = FakeConnectorFactory::new();
    let linker = Arc::new(AccountLinker::new(
        Arc::clone(&secrets) as Arc<dyn SecretStore>,
        Arc::clone(&store),
        Arc::clone(&engine),
        factory as Arc<dyn ConnectorFactory>,
    ));

    let sync_task = tokio::spawn({
        let engine = Arc::clone(&engine);
        async move { engine.sync_all().await }
    });
    connector.entered_detail.wait().await;

    let unlink_task = tokio::spawn({
        let linker = Arc::clone(&linker);
        async move { linker.unlink(ra).await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    connector.gate.complete();

    assert_eq!(LinkResult::Ok, unlink_task.await.unwrap());
    let sync_results = sync_task.await.unwrap();
    assert_eq!(Some(&PlatformSyncResult::Stopped), sync_results.get(&ra));
    assert_eq!(vec!["1"], connector.detail_calls());
    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
    assert_eq!(None, store.account_of(ra).unwrap());
    assert_eq!(None, store.sync_state(ra).unwrap());
    assert_eq!(None, secrets.get(secret_keys::RA_USERNAME).unwrap());
}

#[tokio::test]
async fn relink_during_sync_of_old_account_keeps_no_old_rows() {
    let ra = Platform::RetroAchievements;
    let store = new_store();
    let secrets = Arc::new(MemorySecretStore::new());

    let old = GatedConnector::new("A", 3);
    let sources: Arc<dyn SyncSources> = Arc::new(FixedSyncSources {
        connectors: vec![Arc::clone(&old) as Arc<dyn PlatformConnector>],
    });
    let engine = new_engine(Arc::clone(&store), sources);
    let factory = FakeConnectorFactory::new();
    factory.ra_connector().set_profile_result(Ok(acc(ra, "B")));
    let linker = Arc::new(AccountLinker::new(
        Arc::clone(&secrets) as Arc<dyn SecretStore>,
        Arc::clone(&store),
        Arc::clone(&engine),
        factory as Arc<dyn ConnectorFactory>,
    ));

    let sync_task = tokio::spawn({
        let engine = Arc::clone(&engine);
        async move { engine.sync_all().await }
    });
    old.entered_detail.wait().await;

    let relink_task = tokio::spawn({
        let linker = Arc::clone(&linker);
        async move { linker.link_retroachievements("u", "k").await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    // Una `run_exclusive` paralela espera hasta que terminan la sincronización detenida y la vinculación.
    let parallel_task = tokio::spawn({
        let engine = Arc::clone(&engine);
        let secrets = Arc::clone(&secrets);
        let store = Arc::clone(&store);
        async move {
            engine
                .run_exclusive(|| async {
                    // Cuando entra esta `run_exclusive`, la vinculación ya guardó secretos y borró las filas viejas.
                    assert_eq!(
                        Some("u".to_owned()),
                        secrets.get(secret_keys::RA_USERNAME).unwrap()
                    );
                    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
                })
                .await;
        }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    assert!(!relink_task.is_finished());
    assert!(!parallel_task.is_finished());

    old.gate.complete();

    assert_eq!(LinkResult::Ok, relink_task.await.unwrap());
    assert_eq!(
        Some(&PlatformSyncResult::Stopped),
        sync_task.await.unwrap().get(&ra)
    );
    tokio::time::timeout(Duration::from_secs(2), parallel_task)
        .await
        .unwrap()
        .unwrap();
    assert_eq!(0, store.games(Some(ra), None).unwrap().len());
    assert_eq!(None, store.account_of(ra).unwrap());
    assert_eq!(vec!["1"], old.detail_calls());
}

#[tokio::test]
async fn relinking_clears_stale_sync_error() {
    let Env {
        store,
        factory,
        linker,
        ..
    } = setup();
    let ra = Platform::RetroAchievements;
    seed_ra(&store, &acc(ra, "A"));
    factory.ra_connector().set_profile_result(Ok(acc(ra, "A")));
    store
        .set_sync_error(
            ra,
            &SyncError {
                kind: SyncErrorKind::Unauthorized,
                message: Some("Vuelve a vincular".to_owned()),
                at: ts(1),
            },
        )
        .unwrap();

    assert_eq!(
        LinkResult::Ok,
        linker.link_retroachievements("u", "k").await
    );
    assert!(store.sync_errors().unwrap().is_empty());
    assert_eq!(1, store.games(Some(ra), None).unwrap().len());
}

#[tokio::test]
async fn unlink_clears_primary_platform_and_steam_showcase_when_matching() {
    let Env {
        store,
        linker,
        secrets,
        ..
    } = setup();
    secrets
        .put(
            secret_keys::STEAM_BORROWED,
            r#"{"steam_id":"765","scanned_at_ms":1,"games":[]}"#,
        )
        .unwrap();
    store.set_primary_platform(Some(Platform::Steam)).unwrap();
    store
        .set_steam_showcase(&["620".to_owned(), "400".to_owned()])
        .unwrap();

    // Desvincular RA no toca ni el expositor de Steam ni la plataforma principal (que es Steam).
    assert_eq!(
        LinkResult::Ok,
        linker.unlink(Platform::RetroAchievements).await
    );
    assert_eq!(Some(Platform::Steam), store.primary_platform().unwrap());
    assert!(secrets.get(secret_keys::STEAM_BORROWED).unwrap().is_some());
    assert_eq!(
        vec!["620".to_owned(), "400".to_owned()],
        store.steam_showcase_game_ids().unwrap()
    );

    // Desvincular Steam limpia ambos.
    assert_eq!(LinkResult::Ok, linker.unlink(Platform::Steam).await);
    assert_eq!(None, store.primary_platform().unwrap());
    assert_eq!(None, secrets.get(secret_keys::STEAM_BORROWED).unwrap());
    assert!(store.steam_showcase_game_ids().unwrap().is_empty());
}

#[tokio::test]
async fn relinking_different_steam_account_clears_steam_showcase() {
    let Env {
        store,
        factory,
        linker,
        ..
    } = setup();
    let steam_a = acc(Platform::Steam, "steamA");
    let steam_b = acc(Platform::Steam, "steamB");
    store.upsert_account(&steam_a).unwrap();
    store.set_steam_showcase(&["620".to_owned()]).unwrap();
    factory.set_resolve_steam_result(Ok("steamB".to_owned()));
    factory.steam_connector().set_profile_result(Ok(steam_b));

    assert_eq!(LinkResult::Ok, linker.link_steam("steamB", "k").await);
    assert!(store.steam_showcase_game_ids().unwrap().is_empty());
}

// ---------------------------------------------------------------------------
// RaLinkViewModelTest (6 pruebas)
// ---------------------------------------------------------------------------

#[tokio::test]
async fn ra_link_saves_secrets_only_when_profile_fetch_succeeds() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .ra_connector()
        .set_profile_result(Err(ConnectorError::Unauthorized(
            "Usuario o clave de RetroAchievements inválidos".to_owned(),
        )));

    let result = linker.link_retroachievements("user", "key").await;
    assert_eq!(
        LinkResult::Error("Usuario o clave de RetroAchievements inválidos".into()),
        result
    );
    assert_eq!(None, secrets.get(secret_keys::RA_USERNAME).unwrap());
    assert_eq!(None, secrets.get(secret_keys::RA_API_KEY).unwrap());
}

#[tokio::test]
async fn ra_link_success_saves_and_triggers_sync() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let result = linker.link_retroachievements("  user ", " key\n").await;
    assert_eq!(LinkResult::Ok, result);
    assert_eq!(
        Some("user".to_owned()),
        secrets.get(secret_keys::RA_USERNAME).unwrap()
    );
    assert_eq!(
        Some("key".to_owned()),
        secrets.get(secret_keys::RA_API_KEY).unwrap()
    );
    assert_eq!(
        vec![BuiltCall::RetroAchievements {
            username: "user".into(),
            api_key: "key".into(),
        }],
        factory.calls()
    );
}

#[tokio::test]
async fn ra_empty_input_fails_without_network() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let msg = LinkResult::Error("Escribe tu usuario y tu clave web de RetroAchievements".into());
    assert_eq!(msg, linker.link_retroachievements("  ", "key").await);
    assert_eq!(msg, linker.link_retroachievements("user", "").await);
    assert!(factory.calls().is_empty());
    assert_eq!(None, secrets.get(secret_keys::RA_USERNAME).unwrap());
}

#[tokio::test]
async fn ra_network_error_has_spanish_message() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .ra_connector()
        .set_profile_result(Err(ConnectorError::Network("boom".to_owned())));

    let result = linker.link_retroachievements("u", "k").await;
    assert_eq!(LinkResult::Error(NETWORK_ERROR_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::RA_API_KEY).unwrap());
}

#[tokio::test]
async fn ra_other_errors_are_generic_and_never_leak_the_key() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .ra_connector()
        .set_profile_result(Err(ConnectorError::Unexpected(
            "url con key=SECRETO".to_owned(),
        )));

    let result = linker.link_retroachievements("u", "SECRETO").await;
    assert_eq!(LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::RA_API_KEY).unwrap());
}

#[tokio::test]
async fn on_linked_sync_survives_caller_cancellation() {
    // `onLinked` lo ejecuta la interfaz al recibir `Ok`: aquí verificamos que `AccountLinker`
    // libera `run_exclusive` al devolver `Ok`, no sincroniza por su cuenta y permite lanzar
    // la sincronización en una tarea independiente que sobrevive al cierre de la pantalla.
    let Env {
        store,
        engine,
        factory,
        linker,
        ..
    } = setup();
    let ra = Platform::RetroAchievements;
    factory.ra_connector().set_profile_result(Ok(acc(ra, "1")));

    let link_task = tokio::spawn({
        let linker = Arc::clone(&linker);
        async move { linker.link_retroachievements("user", "key").await }
    });
    assert_eq!(LinkResult::Ok, link_task.await.unwrap());
    assert!(!engine.is_syncing());
    assert_eq!(None, store.account_of(ra).unwrap());

    let sync_task = tokio::spawn({
        let engine = Arc::clone(&engine);
        async move { engine.sync_all().await }
    });
    let sync_results = tokio::time::timeout(Duration::from_secs(5), sync_task)
        .await
        .unwrap()
        .unwrap();
    assert!(matches!(
        sync_results.get(&ra),
        Some(PlatformSyncResult::Ok { .. })
    ));
    assert_eq!(
        Some("1"),
        store
            .account_of(ra)
            .unwrap()
            .as_ref()
            .map(|a| a.external_id.as_str())
    );
}

// ---------------------------------------------------------------------------
// SteamLinkViewModelTest (5 pruebas)
// ---------------------------------------------------------------------------

#[tokio::test]
async fn steam_empty_fields_are_rejected() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let r1 = linker.link_steam("  ", "key").await;
    let r2 = linker.link_steam("perfil", "").await;
    assert!(matches!(r1, LinkResult::Error(_)));
    assert!(matches!(r2, LinkResult::Error(_)));
    assert!(factory.resolve_steam_calls().is_empty());
    assert_eq!(None, secrets.get(secret_keys::STEAM_ID).unwrap());
}

#[tokio::test]
async fn steam_private_game_details_blocks_link_and_saves_nothing() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory.set_resolve_steam_result(Ok("765".to_owned()));
    factory
        .steam_connector()
        .set_games_result(Err(ConnectorError::Unauthorized(
            STEAM_PRIVATE_MESSAGE.to_owned(),
        )));

    let result = linker.link_steam("perfil", "key").await;
    assert_eq!(LinkResult::Error(STEAM_PRIVATE_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::STEAM_ID).unwrap());
    assert_eq!(None, secrets.get(secret_keys::STEAM_API_KEY).unwrap());
}

#[tokio::test]
async fn steam_not_found_profile_shows_message() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory.set_resolve_steam_result(Err(ConnectorError::Unauthorized(
        STEAM_NOT_FOUND_MESSAGE.to_owned(),
    )));

    let result = linker.link_steam("nadie", "key").await;
    assert_eq!(LinkResult::Error(STEAM_NOT_FOUND_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::STEAM_ID).unwrap());
}

#[tokio::test]
async fn steam_success_saves_steam_id_and_key_and_triggers_sync() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory.set_resolve_steam_result(Ok("765".to_owned()));
    factory
        .steam_connector()
        .set_profile_result(Ok(acc(Platform::Steam, "765")));

    let result = linker.link_steam(" perfil ", " key\n").await;
    assert_eq!(LinkResult::Ok, result);
    assert_eq!(
        Some("765".to_owned()),
        secrets.get(secret_keys::STEAM_ID).unwrap()
    );
    assert_eq!(
        Some("key".to_owned()),
        secrets.get(secret_keys::STEAM_API_KEY).unwrap()
    );
    assert_eq!(
        vec![("key".to_owned(), "perfil".to_owned())],
        factory.resolve_steam_calls()
    );
    assert_eq!(
        vec![BuiltCall::Steam {
            steam_id: "765".into(),
            api_key: "key".into(),
            borrowed: false,
        }],
        factory.calls()
    );
    assert_eq!(
        vec!["fetch_profile", "fetch_games"],
        factory.steam_connector().call_log()
    );
}

#[tokio::test]
async fn steam_network_and_unexpected_errors_are_generic_and_never_leak_the_key() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory.set_resolve_steam_result(Err(ConnectorError::Network("x".to_owned())));
    let net = linker.link_steam("p", "SECRETO").await;
    assert_eq!(LinkResult::Error(NETWORK_ERROR_MESSAGE.into()), net);

    factory.set_resolve_steam_result(Ok("765".to_owned()));
    factory
        .steam_connector()
        .set_games_result(Err(ConnectorError::Unexpected("key=SECRETO".to_owned())));
    let other = linker.link_steam("p", "SECRETO").await;
    assert_eq!(LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.into()), other);
    assert_eq!(None, secrets.get(secret_keys::STEAM_API_KEY).unwrap());
}

// ---------------------------------------------------------------------------
// PsnLinkViewModelTest (7 pruebas)
// ---------------------------------------------------------------------------

fn sample_psn_tokens() -> PsnTokens {
    PsnTokens {
        access_token: "ACCESS-1".to_owned(),
        access_expires_at: 3_599,
        refresh_token: "REFRESH-1".to_owned(),
        refresh_expires_at: 5_183_999,
    }
}

#[tokio::test]
async fn psn_empty_npsso_is_rejected() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let result = linker.link_psn_with_npsso("  \"\" ").await;
    assert_eq!(LinkResult::Error("Pega tu código NPSSO".into()), result);
    assert!(factory.psn_auth_fake().npsso_calls().is_empty());
    assert_eq!(None, secrets.get(secret_keys::PSN_TOKENS).unwrap());
}

#[tokio::test]
async fn psn_invalid_npsso_saves_nothing() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .psn_auth_fake()
        .set_code_result(Err(ConnectorError::Unauthorized(
            PSN_INVALID_NPSSO_MESSAGE.to_owned(),
        )));

    let result = linker.link_psn_with_npsso("MALO").await;
    assert_eq!(LinkResult::Error(PSN_INVALID_NPSSO_MESSAGE.into()), result);
    assert_eq!(None, secrets.get(secret_keys::PSN_TOKENS).unwrap());
}

#[tokio::test]
async fn psn_npsso_link_saves_only_tokens_json() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .psn_auth_fake()
        .set_tokens_result(Ok(sample_psn_tokens()));

    let result = linker.link_psn_with_npsso(r#"{"npsso":"MI-NPSSO"}"#).await;
    assert_eq!(LinkResult::Ok, result);
    assert_eq!(
        vec!["MI-NPSSO".to_owned()],
        factory.psn_auth_fake().npsso_calls()
    );
    let saved = secrets.get(secret_keys::PSN_TOKENS).unwrap().unwrap();
    assert_eq!(
        "ACCESS-1",
        PsnTokens::from_json(&saved).unwrap().access_token
    );
    assert!(!saved.contains("MI-NPSSO"));
    assert_eq!(None, secrets.get("psn.npsso").unwrap());
}

#[tokio::test]
async fn psn_code_link_works_without_npsso() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .psn_auth_fake()
        .set_tokens_result(Ok(sample_psn_tokens()));

    let result = linker.link_psn_with_code(" CODE-WEB ").await;
    assert_eq!(LinkResult::Ok, result);
    assert!(factory.psn_auth_fake().npsso_calls().is_empty());
    assert_eq!(
        vec!["CODE-WEB".to_owned()],
        factory.psn_auth_fake().code_calls()
    );
    let saved = secrets.get(secret_keys::PSN_TOKENS).unwrap().unwrap();
    assert_eq!(
        "REFRESH-1",
        PsnTokens::from_json(&saved).unwrap().refresh_token
    );
}

#[tokio::test]
async fn psn_tokens_refreshed_during_validation_are_the_ones_saved() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .psn_auth_fake()
        .set_tokens_result(Ok(sample_psn_tokens()));
    let renewed = PsnTokens {
        access_token: "ACCESS-2".to_owned(),
        access_expires_at: 5,
        refresh_token: "REFRESH-2".to_owned(),
        refresh_expires_at: 6,
    };
    factory.set_psn_refreshed_tokens(Some(renewed.clone()));

    let result = linker.link_psn_with_code("CODE-WEB").await;
    assert_eq!(LinkResult::Ok, result);
    let saved = secrets.get(secret_keys::PSN_TOKENS).unwrap().unwrap();
    assert_eq!(renewed, PsnTokens::from_json(&saved).unwrap());
}

#[tokio::test]
async fn psn_network_and_unexpected_errors_are_generic_and_save_nothing() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .psn_connector()
        .set_profile_result(Err(ConnectorError::Network("x".to_owned())));
    let net = linker.link_psn_with_code("c").await;
    assert_eq!(LinkResult::Error(NETWORK_ERROR_MESSAGE.into()), net);

    factory
        .psn_connector()
        .set_profile_result(Err(ConnectorError::Unexpected("token=SECRETO".to_owned())));
    let other = linker.link_psn_with_code("c").await;
    assert_eq!(LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.into()), other);
    assert_eq!(None, secrets.get(secret_keys::PSN_TOKENS).unwrap());
}

#[tokio::test]
async fn psn_memory_store_starts_with_given_tokens() {
    let t = PsnTokens {
        access_token: "a".to_owned(),
        access_expires_at: 1,
        refresh_token: "r".to_owned(),
        refresh_expires_at: 2,
    };
    assert_eq!(
        Some(t.clone()),
        MemoryPsnTokenStore::new(Some(t)).load().await
    );
}

// ---------------------------------------------------------------------------
// XboxLinkViewModelTest (7 pruebas)
// ---------------------------------------------------------------------------

fn sample_xbox_device_code(user_code: &str) -> XboxDeviceCode {
    XboxDeviceCode {
        user_code: user_code.to_owned(),
        verification_uri: "https://www.microsoft.com/link".to_owned(),
        device_code: "DEV-SECRET".to_owned(),
        expires_in_seconds: 900,
        interval_seconds: 5,
    }
}

fn sample_xbox_tokens() -> XboxTokens {
    XboxTokens {
        refresh_token: "REFRESH-1".to_owned(),
        access_token: "ACCESS-1".to_owned(),
        access_expires_at: 3_599,
        user_token: Some("USER-1".to_owned()),
        xsts: Some("XSTS-1".to_owned()),
        xsts_expires_at: 9_999,
        user_hash: Some("HASH".to_owned()),
        xuid: Some("2535".to_owned()),
    }
}

#[tokio::test]
async fn xbox_start_shows_code() {
    let Env {
        factory, linker, ..
    } = setup();
    let first_auth = FakeXboxAuth::new();
    first_auth.set_device_code_result(Ok(sample_xbox_device_code("ABCD1234")));
    let second_auth = FakeXboxAuth::new();
    second_auth.set_device_code_result(Ok(sample_xbox_device_code("WXYZ9999")));
    second_auth.set_xsts_result(Ok(sample_xbox_tokens()));
    factory.push_xbox_auth(Arc::clone(&first_auth));
    factory.push_xbox_auth(Arc::clone(&second_auth));

    let step = linker.start_xbox_link().await;
    assert_eq!(
        XboxLinkStep::ShowCode {
            user_code: "ABCD1234".into(),
            uri: "https://www.microsoft.com/link".into(),
            prefilled_uri: "https://www.microsoft.com/link?otc=ABCD1234".into(),
        },
        step
    );

    // Un segundo `start_xbox_link` reemplaza el intento pendiente y usa la nueva instancia de auth.
    let second_step = linker.start_xbox_link().await;
    assert_eq!(
        XboxLinkStep::ShowCode {
            user_code: "WXYZ9999".into(),
            uri: "https://www.microsoft.com/link".into(),
            prefilled_uri: "https://www.microsoft.com/link?otc=WXYZ9999".into(),
        },
        second_step
    );
    assert_eq!(LinkResult::Ok, linker.finish_xbox_link().await);
    assert!(first_auth.await_calls().is_empty());
    assert_eq!(vec!["WXYZ9999".to_owned()], second_auth.await_calls());
}

#[test]
fn xbox_link_url_prefills_the_code() {
    // microsoft.com/link?otc=CODIGO deja el código ya escrito (así lo hace prismarine-auth), para no tener que teclearlo.
    assert_eq!(
        "https://www.microsoft.com/link?otc=ABCD1234",
        xbox_link_url("https://www.microsoft.com/link", "ABCD1234")
    );
    assert_eq!(
        "https://www.microsoft.com/link?a=1&otc=AB%2FC",
        xbox_link_url("https://www.microsoft.com/link?a=1", "AB/C")
    );
    // Si Microsoft devuelve otra página, no se inventa el parámetro y se usa tal cual.
    assert_eq!(
        "https://login.live.com/oauth20_remoteconnect.srf",
        xbox_link_url("https://login.live.com/oauth20_remoteconnect.srf", "X")
    );
    // Sin `www.`, insensible a mayúsculas y codificación de espacios como `%20`.
    assert_eq!(
        "HTTPS://MICROSOFT.COM/LINK?otc=A%20B",
        xbox_link_url("HTTPS://MICROSOFT.COM/LINK", "A B")
    );
}

#[tokio::test]
async fn xbox_finish_saves_only_xbox_tokens() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .xbox_auth_fake()
        .set_device_code_result(Ok(sample_xbox_device_code("ABCD1234")));
    factory
        .xbox_auth_fake()
        .set_xsts_result(Ok(sample_xbox_tokens()));
    factory
        .xbox_connector()
        .set_profile_result(Ok(acc(Platform::Xbox, "2535")));

    let _ = linker.start_xbox_link().await;
    assert_eq!(LinkResult::Ok, linker.finish_xbox_link().await);

    assert_eq!(vec![Some("XSTS-1".to_owned())], factory.xbox_seen_xsts());
    let saved = secrets.get(secret_keys::XBOX_TOKENS).unwrap().unwrap();
    let t = XboxTokens::from_json(&saved).unwrap();
    assert_eq!("REFRESH-1", t.refresh_token);
    assert_eq!(Some("XSTS-1".to_owned()), t.xsts);
    assert!(!saved.contains("DEV-SECRET"));
    assert_eq!(None, secrets.get(secret_keys::PSN_TOKENS).unwrap());
    // Tras `Ok`, el intento pendiente se limpia.
    assert_eq!(
        LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.into()),
        linker.finish_xbox_link().await
    );

    // Si `fetch_profile` renueva los tokens en `MemoryXboxTokenStore`, se guardan los finales.
    let mut refreshed = sample_xbox_tokens();
    refreshed.xsts = Some("XSTS-2".to_owned());
    factory.set_xbox_refreshed_tokens(Some(refreshed.clone()));
    let _ = linker.start_xbox_link().await;
    assert_eq!(LinkResult::Ok, linker.finish_xbox_link().await);
    let saved_after = secrets.get(secret_keys::XBOX_TOKENS).unwrap().unwrap();
    assert_eq!(refreshed, XboxTokens::from_json(&saved_after).unwrap());
}

#[tokio::test]
async fn xbox_expired_code_saves_nothing() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    factory
        .xbox_auth_fake()
        .set_tokens_result(Err(ConnectorError::Unauthorized(
            XBOX_CODE_EXPIRED_MESSAGE.to_owned(),
        )));

    let _ = linker.start_xbox_link().await;
    assert_eq!(
        LinkResult::Error(XBOX_CODE_EXPIRED_MESSAGE.into()),
        linker.finish_xbox_link().await
    );
    assert_eq!(None, secrets.get(secret_keys::XBOX_TOKENS).unwrap());
}

#[tokio::test]
async fn xbox_xerr_message_is_shown() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let expected = xsts_error_message(2_148_916_233);
    factory
        .xbox_auth_fake()
        .set_xsts_result(Err(ConnectorError::Unauthorized(expected.clone())));

    let _ = linker.start_xbox_link().await;
    assert_eq!(LinkResult::Error(expected), linker.finish_xbox_link().await);
    assert_eq!(None, secrets.get(secret_keys::XBOX_TOKENS).unwrap());
}

#[tokio::test]
async fn xbox_cancelled_finish_saves_nothing() {
    let Env {
        secrets,
        factory,
        linker,
        ..
    } = setup();
    let entered = Gate::new();
    let never = Gate::new();
    factory
        .xbox_auth_fake()
        .set_await_tokens_gate(entered.clone(), never);

    let _ = linker.start_xbox_link().await;
    let task = tokio::spawn({
        let linker = Arc::clone(&linker);
        async move { linker.finish_xbox_link().await }
    });
    entered.wait().await;
    assert!(!task.is_finished());
    task.abort();
    let err = task.await.unwrap_err();
    assert!(err.is_cancelled());
    assert_eq!(None, secrets.get(secret_keys::XBOX_TOKENS).unwrap());
}

#[tokio::test]
async fn xbox_finish_without_start_is_generic_error() {
    let Env { linker, .. } = setup();
    assert_eq!(
        LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.into()),
        linker.finish_xbox_link().await
    );
}
