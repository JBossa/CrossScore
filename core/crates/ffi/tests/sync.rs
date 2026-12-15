//! Pruebas de integración de sincronización, cancelación, concurrencia y estado en `LogrosCore`.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use std::collections::BTreeMap;
use std::sync::{Arc, Barrier, Condvar, Mutex, OnceLock, Weak};
use std::thread;
use std::time::Duration;

use chrono::{DateTime, Utc};
use logros_app::{HttpConnectorFactory, MemorySecretStore, SecretStore as _, secret_keys};
use logros_connector_psn::PsnTokens;
use logros_ffi::{
    CancelToken, CoreConfig, CoreError, CoreListener, DataTopic, LogrosCore, Platform,
    PlatformSyncOutcome, PlatformSyncResult, SyncState,
};
use logros_http::ApiClient;
use logros_http::testing::ManualClock;
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, ConnectorError, Game,
    GameArt, GameDetail, GameKey, GameSummary, Platform as ModelPlatform, Unlock,
};
use tokio::sync::Notify;

use common::{
    FakeConnectorFactory, Gate, HoldingPsnTransport, NotifyingSecretStore,
    open_test_core_with_parts, temp_db_path,
};

fn ts(ms: i64) -> DateTime<Utc> {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn seed_ra_secrets(secrets: &MemorySecretStore) {
    secrets.put(secret_keys::RA_USERNAME, "jugador").unwrap();
    secrets.put(secret_keys::RA_API_KEY, "clave-ra").unwrap();
}

fn sample_ra_game_summary() -> GameSummary {
    GameSummary {
        merged_external_ids: Vec::new(),
        metadata: None,
        game: Game {
            key: GameKey {
                platform: ModelPlatform::RetroAchievements,
                external_id: "14402".to_owned(),
            },
            title: "Super Metroid".to_owned(),
            cover_url: Some("https://cdn.example/sm.png".to_owned()),
            icon_url: None,
            sub_platform: Some("SNES".to_owned()),
            last_played_at: Some(ts(1_700_000_000_000)),
            playtime_minutes: None,
        },
        earned: Some(1),
        total: Some(2),
        last_activity_at: Some(ts(1_700_000_500_000)),
        ra_award: None,
    }
}

fn sample_ra_game_detail(summary: &GameSummary) -> GameDetail {
    let key = summary.game.key.clone();
    let ach_key = AchievementKey {
        game: key.clone(),
        external_id: "101".to_owned(),
    };
    GameDetail {
        group_awards: Default::default(),
        metadata: None,
        game: summary.game.clone(),
        groups: vec![AchievementGroup {
            game: key,
            group_id: BASE_GROUP_ID.to_owned(),
            name: "Base".to_owned(),
            is_base: true,
        }],
        achievements: vec![Achievement {
            key: ach_key.clone(),
            group_id: BASE_GROUP_ID.to_owned(),
            name: "Morph Ball".to_owned(),
            description: "Encuentra la Morph Ball".to_owned(),
            icon_url: None,
            tier: None,
            points: Some(5),
            global_rarity_percent: Some(85.0),
            hidden: false,
            display_order: 0,
        }],
        unlocks: vec![Unlock {
            achievement: ach_key,
            unlocked_at: ts(1_700_000_500_000),
            hardcore_at: Some(ts(1_700_000_500_000)),
        }],
    }
}

#[test]
fn sync_all_through_facade_saves_games_and_reports_state() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    let summary = sample_ra_game_summary();
    let detail = sample_ra_game_detail(&summary);
    factory.ra().set_games_result(Ok(vec![summary.clone()]));
    factory.ra().set_game_detail("14402", Ok(detail));

    let entered_detail = Gate::new();
    let release_detail = Gate::new();
    factory
        .ra()
        .set_detail_gate(entered_detail.clone(), release_detail.clone());

    let clock = Arc::new(ManualClock::new(1_700_001_000_000));
    let (_dir, core, listener) = open_test_core_with_parts(secrets, factory, clock);

    let sync_core = Arc::clone(&core);
    let sync_thread = thread::spawn(move || sync_core.sync_all(CancelToken::new()));

    assert!(
        entered_detail.wait_blocking(Duration::from_secs(5)),
        "el conector debió llegar a fetch_game_detail"
    );

    // Mientras corre la sincronización, el listener debe recibir `is_syncing == true`.
    let running_state = listener
        .wait_for_sync_state(|state| state.is_syncing, Duration::from_secs(5))
        .expect("el listener debió recibir un SyncState con is_syncing == true");
    assert!(running_state.is_syncing);
    assert!(core.sync_state().unwrap().is_syncing);

    release_detail.open();

    let outcomes = sync_thread
        .join()
        .expect("el hilo de sincronización no debió entrar en pánico")
        .unwrap();
    assert_eq!(
        outcomes,
        vec![PlatformSyncOutcome {
            platform: Platform::RetroAchievements,
            result: PlatformSyncResult::Ok {
                games_updated: 1,
                skipped: 0,
            },
        }]
    );

    let games = core.game_list().unwrap();
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].game.title, "Super Metroid");

    // Esperar el estado final antes de cerrar para que el hilo de avisos no lo descarte al cerrar.
    let final_state = listener
        .wait_for_sync_state(
            |state| !state.is_syncing && !state.snapshot.running,
            Duration::from_secs(5),
        )
        .expect("el listener debió recibir un SyncState final con is_syncing == false");
    assert!(!final_state.is_syncing);
    assert!(!final_state.snapshot.running);

    let all_states = listener.received_sync_states();
    assert!(all_states.iter().any(|state| state.is_syncing));
    let last = all_states.last().expect("debió llegar al menos un estado");
    assert!(!last.is_syncing);
    assert!(!last.snapshot.running);

    core.shutdown();
}

#[test]
fn cancel_token_stops_sync_all_and_next_sync_runs() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    let summary = sample_ra_game_summary();
    let detail = sample_ra_game_detail(&summary);
    factory.ra().set_games_result(Ok(vec![summary]));
    factory.ra().set_game_detail("14402", Ok(detail));

    let entered = Gate::new();
    let wait_notify = Arc::new(Notify::new());
    factory
        .ra()
        .set_profile_notify(entered.clone(), Arc::clone(&wait_notify));

    let clock = Arc::new(ManualClock::new(1_700_002_000_000));
    let (_dir, core, listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);

    let token = CancelToken::new();
    let cancel_token = Arc::clone(&token);
    let entered_for_cancel = entered.clone();
    let cancel_thread = thread::spawn(move || {
        assert!(
            entered_for_cancel.wait_blocking(Duration::from_secs(5)),
            "la sincronización debió entrar en fetch_profile"
        );
        thread::sleep(Duration::from_millis(100));
        cancel_token.cancel();
    });

    let err = core
        .sync_all(Arc::clone(&token))
        .expect_err("cancelar el token debió devolver Err(Cancelled)");
    assert_eq!(err, CoreError::Cancelled);
    assert!(token.is_cancelled());
    cancel_thread.join().unwrap();

    let state = core.sync_state().unwrap();
    assert!(!state.is_syncing);
    assert!(!state.snapshot.running);
    assert!(
        listener
            .wait_for_sync_state(
                |s| !s.is_syncing && !s.snapshot.running,
                Duration::from_secs(5),
            )
            .is_some(),
        "el listener debió recibir el estado final tras cancelar"
    );

    // Liberamos el conector y verificamos que la siguiente sincronización termina bien.
    factory.ra().clear_profile_notify();
    let outcomes = core.sync_all(CancelToken::new()).unwrap();
    assert_eq!(
        outcomes,
        vec![PlatformSyncOutcome {
            platform: Platform::RetroAchievements,
            result: PlatformSyncResult::Ok {
                games_updated: 1,
                skipped: 0,
            },
        }]
    );

    core.shutdown();
}

#[test]
fn two_threads_calling_sync_all_both_finish() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    let entered_first = Gate::new();
    let release_first = Gate::new();
    factory
        .ra()
        .set_profile_gate(entered_first.clone(), release_first.clone());

    let clock = Arc::new(ManualClock::new(1_700_003_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);

    let core1 = Arc::clone(&core);
    let t1 = thread::spawn(move || core1.sync_all(CancelToken::new()));

    assert!(
        entered_first.wait_blocking(Duration::from_secs(5)),
        "el primer hilo debió entrar en el conector"
    );

    // Lanzamos el segundo hilo cuando el primero ya tiene el mutex del motor.
    let barrier = Arc::new(Barrier::new(2));
    let core2 = Arc::clone(&core);
    let barrier2 = Arc::clone(&barrier);
    let t2 = thread::spawn(move || {
        barrier2.wait();
        core2.sync_all(CancelToken::new())
    });
    barrier.wait();

    // Heurística: damos un margen de 200 ms para que el segundo hilo llegue al cerrojo del motor
    // y verificamos que sigue bloqueado mientras el primero no ha salido de `fetch_profile`.
    thread::sleep(Duration::from_millis(200));
    assert!(
        !t2.is_finished(),
        "el segundo hilo debe esperar serializado mientras corre la primera sincronización"
    );
    assert_eq!(factory.ra().profile_calls(), 1);
    assert_eq!(factory.ra().max_concurrent_profile_calls(), 1);

    // Soltamos la primera sincronización; ambas deben completarse sin errores ni pánico.
    release_first.open();

    let r1 = t1.join().expect("hilo 1 sin pánico").unwrap();
    let r2 = t2.join().expect("hilo 2 sin pánico").unwrap();
    assert_eq!(r1.len(), 1);
    assert_eq!(r2.len(), 1);
    assert_eq!(factory.ra().profile_calls(), 2);
    assert_eq!(factory.ra().max_concurrent_profile_calls(), 1);

    let state = core.sync_state().unwrap();
    assert!(!state.is_syncing);
    assert!(!state.snapshot.running);

    core.shutdown();
}

#[test]
fn panicking_connector_is_reported_as_unexpected_and_core_stays_usable() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    let summary = sample_ra_game_summary();
    let detail = sample_ra_game_detail(&summary);
    factory.ra().set_games_result(Ok(vec![summary]));
    factory.ra().set_game_detail("14402", Ok(detail));
    factory.ra().panic_next_profile();

    let clock = Arc::new(ManualClock::new(1_700_004_000_000));
    let (_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);

    let err = core
        .sync_all(CancelToken::new())
        .expect_err("un pánico del conector debe devolverse como CoreError::Unexpected");
    assert_eq!(err, CoreError::Unexpected);

    let state = core.sync_state().unwrap();
    assert!(!state.is_syncing);
    assert!(!state.snapshot.running);

    let outcomes = core.sync_all(CancelToken::new()).unwrap();
    assert_eq!(
        outcomes,
        vec![PlatformSyncOutcome {
            platform: Platform::RetroAchievements,
            result: PlatformSyncResult::Ok {
                games_updated: 1,
                skipped: 0,
            },
        }]
    );
    assert_eq!(core.game_list().unwrap().len(), 1);

    core.shutdown();
}

#[test]
fn cancelled_sync_during_psn_renewal_still_saves_rotated_tokens() {
    let tokens_saved = Gate::new();
    let secrets = NotifyingSecretStore::new(secret_keys::PSN_TOKENS, tokens_saved.clone());
    let expired = PsnTokens {
        access_token: "OLD-ACCESS".to_owned(),
        access_expires_at: 999_999,
        refresh_token: "OLD-REFRESH".to_owned(),
        refresh_expires_at: 99_000_000,
    };
    secrets.seed(secret_keys::PSN_TOKENS, &expired.to_json());

    let token_started = Gate::new();
    let release_token = Gate::new();
    let transport = HoldingPsnTransport::new(token_started.clone(), release_token.clone());
    let clock = Arc::new(ManualClock::new(1_000_000));
    let factory = Arc::new(HttpConnectorFactory::new(
        ApiClient::new(transport),
        Arc::clone(&clock) as _,
    ));

    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, factory, clock);

    let token = CancelToken::new();
    let sync_core = Arc::clone(&core);
    let sync_token = Arc::clone(&token);
    let sync_thread = thread::spawn(move || sync_core.sync_all(sync_token));

    assert!(
        token_started.wait_blocking(Duration::from_secs(5)),
        "PSN debió iniciar la petición de renovación /token"
    );

    // Cancelamos la sincronización mientras la respuesta de renovación sigue retenida.
    token.cancel();
    let sync_res = sync_thread.join().expect("sin pánico");
    assert_eq!(sync_res, Err(CoreError::Cancelled));

    // Aún no se han guardado los tokens nuevos porque la respuesta sigue retenida.
    let before = PsnTokens::from_json(
        &secrets
            .get(secret_keys::PSN_TOKENS)
            .unwrap()
            .expect("el secreto viejo debe seguir ahí"),
    )
    .unwrap();
    assert_eq!(before.refresh_token, "OLD-REFRESH");

    // Soltamos la respuesta HTTP de renovación y comprobamos que los tokens rotados se guardan.
    release_token.open();
    assert!(
        tokens_saved.wait_blocking(Duration::from_secs(5)),
        "los tokens rotados de PSN debieron guardarse en menos de 5 s"
    );

    let updated = PsnTokens::from_json(
        &secrets
            .get(secret_keys::PSN_TOKENS)
            .unwrap()
            .expect("deben existir los tokens rotados"),
    )
    .unwrap();
    assert_eq!(updated.access_token, "ACCESS-TOKEN-1");
    assert_eq!(updated.refresh_token, "REFRESH-TOKEN-1");

    core.shutdown();
}

#[test]
fn sync_all_returns_outcomes_in_platform_all_order() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    secrets
        .put(secret_keys::STEAM_ID, "76561198000000000")
        .unwrap();
    secrets
        .put(secret_keys::STEAM_API_KEY, "steam-key")
        .unwrap();
    secrets.put(secret_keys::PSN_TOKENS, "{}").unwrap();
    secrets.put(secret_keys::XBOX_TOKENS, "{}").unwrap();

    let factory = FakeConnectorFactory::new();
    let clock = Arc::new(ManualClock::new(1_700_005_000_000));
    let (_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);

    let outcomes = core.sync_all(CancelToken::new()).unwrap();
    let platforms: Vec<Platform> = outcomes.iter().map(|o| o.platform).collect();
    assert_eq!(
        platforms,
        vec![
            Platform::Psn,
            Platform::Steam,
            Platform::RetroAchievements,
            Platform::Xbox,
        ]
    );

    core.shutdown();
}

#[test]
fn already_cancelled_token_returns_cancelled_without_calling_connector() {
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    let clock = Arc::new(ManualClock::new(1_700_006_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);

    let token = CancelToken::new();
    token.cancel();
    assert!(token.is_cancelled());

    assert_eq!(core.sync_all(token), Err(CoreError::Cancelled));
    assert_eq!(factory.ra().profile_calls(), 0);

    core.shutdown();
}

#[test]
fn sync_art_only_through_facade_fetches_art_with_limit() {
    let secrets = Arc::new(MemorySecretStore::new());
    secrets.put(secret_keys::SGDB_API_KEY, "sgdb-key").unwrap();
    let factory = FakeConnectorFactory::new();
    factory.art().set_find_result(Ok(Some(GameArt {
        sgdb_id: Some(42),
        hero_url: Some("https://cdn.sgdb/hero.png".to_owned()),
        logo_url: None,
        portrait_url: None,
        portrait_thumb_url: None,
    })));
    let clock = Arc::new(ManualClock::new(1_700_007_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);

    for id in ["1", "2"] {
        core.save_game_summary(
            logros_ffi::Game {
                key: logros_ffi::GameKey {
                    platform: Platform::Steam,
                    external_id: id.to_owned(),
                },
                title: format!("Juego {id}"),
                cover_url: None,
                icon_url: None,
                sub_platform: None,
                last_played_at_ms: None,
                playtime_minutes: None,
            },
            None,
            Some(1_700_000_000_000),
            None,
        )
        .unwrap();
    }

    core.sync_art_only(Some(1), CancelToken::new()).unwrap();
    assert_eq!(factory.art().calls(), 1);
    assert_eq!(core.found_art().unwrap().len(), 1);

    core.shutdown();
}

fn seed_ronin_game(core: &LogrosCore) -> logros_ffi::GameKey {
    let key = logros_ffi::GameKey {
        platform: Platform::Psn,
        external_id: "1".to_owned(),
    };
    core.save_game_summary(
        logros_ffi::Game {
            key: key.clone(),
            title: "La ascensión del Ronin".to_owned(),
            cover_url: None,
            icon_url: None,
            sub_platform: None,
            last_played_at_ms: None,
            playtime_minutes: None,
        },
        None,
        Some(1_700_000_000_000),
        None,
    )
    .unwrap();
    key
}

fn seed_previous_art(core: &LogrosCore, key: &logros_ffi::GameKey) {
    core.save_art_found(
        key.clone(),
        logros_ffi::GameArt {
            sgdb_id: Some(7),
            hero_url: Some("https://cdn.sgdb/old-hero.png".to_owned()),
            logo_url: None,
            portrait_url: None,
            portrait_thumb_url: None,
        },
        1_700_000_000_000,
    )
    .unwrap();
}

#[test]
fn refresh_game_art_searches_with_given_title_and_saves() {
    let secrets = Arc::new(MemorySecretStore::new());
    secrets.put(secret_keys::SGDB_API_KEY, "sgdb-key").unwrap();
    let factory = FakeConnectorFactory::new();
    factory.art().set_find_result(Ok(Some(GameArt {
        sgdb_id: Some(42),
        hero_url: Some("https://cdn.sgdb/hero.png".to_owned()),
        logo_url: None,
        portrait_url: None,
        portrait_thumb_url: None,
    })));
    let clock = Arc::new(ManualClock::new(1_700_007_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);
    let key = seed_ronin_game(&core);

    assert_eq!(
        core.refresh_game_art(
            key.clone(),
            "Rise of the Ronin".to_owned(),
            CancelToken::new()
        ),
        Ok(true)
    );
    assert_eq!(factory.art().titles(), ["Rise of the Ronin"]);
    let found = core.found_art().unwrap();
    assert_eq!(found.len(), 1);
    assert_eq!(found[0].key, key);
    assert_eq!(
        found[0].art.hero_url.as_deref(),
        Some("https://cdn.sgdb/hero.png")
    );

    core.shutdown();
}

#[test]
fn refresh_game_art_clears_previous_art_on_network_error() {
    let secrets = Arc::new(MemorySecretStore::new());
    secrets.put(secret_keys::SGDB_API_KEY, "sgdb-key").unwrap();
    let factory = FakeConnectorFactory::new();
    factory
        .art()
        .set_find_result(Err(ConnectorError::Network("sin conexión".to_owned())));
    let clock = Arc::new(ManualClock::new(1_700_007_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(secrets, Arc::clone(&factory) as _, clock);
    let key = seed_ronin_game(&core);
    seed_previous_art(&core, &key);

    assert_eq!(
        core.refresh_game_art(key, "Rise of the Ronin".to_owned(), CancelToken::new()),
        Err(CoreError::Network)
    );
    assert!(core.found_art().unwrap().is_empty());
    assert_eq!(factory.art().titles(), ["Rise of the Ronin"]);

    factory.art().set_find_result(Ok(None));
    core.sync_art_only(None, CancelToken::new()).unwrap();
    assert_eq!(
        factory.art().titles(),
        ["Rise of the Ronin", "Rise of the Ronin"]
    );

    core.shutdown();
}

#[test]
fn refresh_game_art_without_sgdb_key_only_stores_title() {
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = FakeConnectorFactory::new();
    let clock = Arc::new(ManualClock::new(1_700_007_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, Arc::clone(&factory) as _, clock);
    let key = seed_ronin_game(&core);
    seed_previous_art(&core, &key);

    assert_eq!(
        core.refresh_game_art(key, "Rise of the Ronin".to_owned(), CancelToken::new()),
        Ok(false)
    );
    assert_eq!(factory.art().calls(), 0);
    assert!(core.found_art().unwrap().is_empty());

    secrets.put(secret_keys::SGDB_API_KEY, "sgdb-key").unwrap();
    core.sync_art_only(None, CancelToken::new()).unwrap();
    assert_eq!(factory.art().titles(), ["Rise of the Ronin"]);

    core.shutdown();
}

#[test]
fn on_sync_state_runs_on_dedicated_thread_and_allows_reentrant_query() {
    struct ReentrantSyncListener {
        core: OnceLock<Weak<LogrosCore>>,
        observed: Mutex<Option<(String, bool)>>,
        done: Condvar,
    }

    impl CoreListener for ReentrantSyncListener {
        fn on_data_changed(&self, _topics: Vec<DataTopic>) {}

        fn on_sync_state(&self, state: SyncState) {
            if !state.is_syncing {
                return;
            }
            if let Some(core) = self.core.get().and_then(Weak::upgrade) {
                let queried = core.sync_state().unwrap();
                let thread_name = thread::current()
                    .name()
                    .unwrap_or("<sin-nombre>")
                    .to_owned();
                *self.observed.lock().unwrap() = Some((thread_name, queried.is_syncing));
                self.done.notify_all();
            }
        }
    }

    let (_dir, path) = temp_db_path();
    let secrets = Arc::new(MemorySecretStore::new());
    seed_ra_secrets(&secrets);
    let factory = FakeConnectorFactory::new();
    factory.ra().set_profile_result(Ok(Account {
        platform: ModelPlatform::RetroAchievements,
        external_id: "u1".to_owned(),
        username: "jugador".to_owned(),
        avatar_url: None,
        native_stats: BTreeMap::new(),
    }));
    let entered = Gate::new();
    let release = Gate::new();
    factory
        .ra()
        .set_profile_gate(entered.clone(), release.clone());

    let listener = Arc::new(ReentrantSyncListener {
        core: OnceLock::new(),
        observed: Mutex::new(None),
        done: Condvar::new(),
    });
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        secrets,
        listener.clone(),
        factory,
        Arc::new(ManualClock::new(1_700_008_000_000)),
    )
    .unwrap();
    listener.core.set(Arc::downgrade(&core)).unwrap();

    let sync_core = Arc::clone(&core);
    let sync_thread = thread::spawn(move || sync_core.sync_all(CancelToken::new()));

    let (guard, timeout) = listener
        .done
        .wait_timeout_while(
            listener.observed.lock().unwrap(),
            Duration::from_secs(5),
            |seen| seen.is_none(),
        )
        .unwrap();
    release.open();
    sync_thread.join().unwrap().unwrap();

    assert!(
        !timeout.timed_out(),
        "on_sync_state debió invocarse sin bloqueo"
    );
    let (thread_name, queried_syncing) = guard.as_ref().unwrap();
    assert_eq!(thread_name, "logros-core-events");
    assert!(*queried_syncing);

    core.shutdown();
}
