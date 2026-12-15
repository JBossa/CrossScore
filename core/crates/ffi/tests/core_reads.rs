//! Pruebas de integración de `LogrosCore`: lecturas, escrituras, ajustes, avisos y ciclo de vida.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex, OnceLock, Weak};
use std::time::Duration;

use logros_app::{HttpConnectorFactory, MemorySecretStore};
use logros_ffi::{
    Account, Achievement, AchievementGroup, AchievementKey, CoreConfig, CoreError, CoreListener,
    DataTopic, Game, GameArt, GameDetailInput, GameKey, GroupRaAward, LogrosCore, Platform,
    ProfileSnapshot, Progress, RaAwardKind, RaGameAward, SyncError, SyncErrorKind, SyncInterval,
    SyncState, Tier, Unlock,
};
use logros_http::SystemClock;
use rusqlite::{Connection, params};

use common::{MemoryFfiSecretStore, NoopListener, copy_db_fixture, open_test_core, temp_db_path};

fn sample_game(platform: Platform, id: &str, title: &str) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.to_owned(),
        },
        title: title.to_owned(),
        cover_url: Some("https://cdn.example/cover.png".to_owned()),
        icon_url: Some("https://cdn.example/icon.png".to_owned()),
        sub_platform: Some("PS5".to_owned()),
        last_played_at_ms: Some(1_700_000_000_000),
        playtime_minutes: Some(120),
    }
}

#[test]
fn writes_through_facade_are_read_back() {
    let (_dir, core, _listener) = open_test_core();

    // 1. Cuenta
    let mut native_stats = HashMap::new();
    native_stats.insert("trophy_level".to_owned(), "42".to_owned());
    let account = Account {
        platform: Platform::Psn,
        external_id: "psn-1".to_owned(),
        username: "jugador".to_owned(),
        avatar_url: Some("https://cdn.example/avatar.png".to_owned()),
        native_stats,
    };
    core.upsert_account(account.clone()).unwrap();
    assert_eq!(core.accounts().unwrap(), vec![account.clone()]);
    assert_eq!(core.account_of(Platform::Psn).unwrap(), Some(account));
    assert_eq!(core.account_of(Platform::Steam).unwrap(), None);

    // 2. Resumen de juego (RA con premio)
    let ra_game = Game {
        key: GameKey {
            platform: Platform::RetroAchievements,
            external_id: "14402".to_owned(),
        },
        title: "Super Metroid".to_owned(),
        cover_url: None,
        icon_url: None,
        sub_platform: Some("SNES".to_owned()),
        last_played_at_ms: Some(1_700_001_000_000),
        playtime_minutes: None,
    };
    let ra_award = RaGameAward {
        kind: RaAwardKind::Mastered,
        at_ms: 1_700_001_500_000,
    };
    core.save_game_summary(
        ra_game.clone(),
        Some(ra_award.clone()),
        Some(1_700_001_500_000),
        Some(Progress {
            earned: 10,
            total: 10,
        }),
    )
    .unwrap();

    let ra_games = core
        .games(Some(Platform::RetroAchievements), Some(10))
        .unwrap();
    assert_eq!(ra_games.len(), 1);
    assert_eq!(ra_games[0].game, ra_game);
    assert_eq!(
        ra_games[0].base,
        Progress {
            earned: 10,
            total: 10
        }
    );
    assert_eq!(ra_games[0].ra_award, Some(ra_award));
    assert_eq!(ra_games[0].last_activity_at_ms, Some(1_700_001_500_000));

    // 3. Detalle completo de juego (PSN con grupos base y DLC, logros y desbloqueos)
    let psn_game = sample_game(Platform::Psn, "NPWR100", "Astro Bot");
    let group_base = AchievementGroup {
        game: psn_game.key.clone(),
        group_id: "base".to_owned(),
        name: "Juego base".to_owned(),
        is_base: true,
    };
    let grupo_dlc = AchievementGroup {
        game: psn_game.key.clone(),
        group_id: "001".to_owned(),
        name: "Expansión".to_owned(),
        is_base: false,
    };
    let ach_plat = Achievement {
        key: AchievementKey {
            game: psn_game.key.clone(),
            external_id: "0".to_owned(),
        },
        group_id: "base".to_owned(),
        name: "Platino".to_owned(),
        description: "Consigue todos los trofeos".to_owned(),
        icon_url: Some("https://cdn.example/plat.png".to_owned()),
        tier: Some(Tier::Platinum),
        points: Some(300),
        global_rarity_percent: Some(3.5),
        hidden: false,
        display_order: 0,
    };
    let ach_gold = Achievement {
        key: AchievementKey {
            game: psn_game.key.clone(),
            external_id: "1".to_owned(),
        },
        group_id: "base".to_owned(),
        name: "Oro".to_owned(),
        description: "Supera el jefe final".to_owned(),
        icon_url: None,
        tier: Some(Tier::Gold),
        points: Some(90),
        global_rarity_percent: Some(15.0),
        hidden: true,
        display_order: 1,
    };
    let logro_dlc = Achievement {
        key: AchievementKey {
            game: psn_game.key.clone(),
            external_id: "2".to_owned(),
        },
        group_id: grupo_dlc.group_id.clone(),
        name: "Explorador".to_owned(),
        description: "Completa la expansión".to_owned(),
        icon_url: None,
        tier: Some(Tier::Bronze),
        points: None,
        global_rarity_percent: None,
        hidden: false,
        display_order: 2,
    };
    let unlock_gold = Unlock {
        achievement: ach_gold.key.clone(),
        unlocked_at_ms: 1_700_002_000_000,
        hardcore_at_ms: None,
    };
    let unlock_plat = Unlock {
        achievement: ach_plat.key.clone(),
        unlocked_at_ms: 1_700_003_000_000,
        hardcore_at_ms: None,
    };
    let desbloqueo_dlc = Unlock {
        achievement: logro_dlc.key.clone(),
        unlocked_at_ms: 1_700_003_500_000,
        hardcore_at_ms: None,
    };
    core.save_game_detail(GameDetailInput {
        group_awards: Vec::new(),
        game: psn_game.clone(),
        groups: vec![group_base.clone(), grupo_dlc.clone()],
        achievements: vec![ach_plat.clone(), ach_gold.clone(), logro_dlc.clone()],
        unlocks: vec![
            unlock_gold.clone(),
            unlock_plat.clone(),
            desbloqueo_dlc.clone(),
        ],
        synced_at_ms: 1_700_004_000_000,
        activity_at_ms: Some(1_700_003_500_000),
        summary_counts: Some(Progress {
            earned: 2,
            total: 2,
        }),
        summary_earned: Some(2),
    })
    .unwrap();

    let detail = core.game_detail(psn_game.key.clone()).unwrap().unwrap();
    assert_eq!(detail.game, psn_game);
    assert_eq!(detail.account_name.as_deref(), Some("jugador"));
    assert!(detail.has_detail);
    assert_eq!(detail.groups, vec![group_base, grupo_dlc]);
    assert_eq!(detail.achievements, vec![ach_plat, ach_gold, logro_dlc]);
    assert_eq!(detail.unlocks.len(), 3);
    assert!(detail.unlocks.contains(&unlock_gold));
    assert!(detail.unlocks.contains(&unlock_plat));
    assert!(detail.unlocks.contains(&desbloqueo_dlc));
    // `summary` refleja lo guardado por `save_game_summary` (no `save_game_detail`).
    assert_eq!(detail.summary, None);

    let ra_detail = core.game_detail(ra_game.key.clone()).unwrap().unwrap();
    assert!(!ra_detail.has_detail);
    assert_eq!(
        ra_detail.summary,
        Some(Progress {
            earned: 10,
            total: 10
        })
    );

    let list = core.game_list().unwrap();
    assert_eq!(list.len(), 2);
    let fila_psn = list
        .iter()
        .find(|fila| fila.game.key == psn_game.key)
        .unwrap();
    assert_eq!(
        fila_psn.last_base_unlock_at_ms,
        Some(unlock_plat.unlocked_at_ms)
    );
    assert_eq!(
        fila_psn.last_unlock_at_ms,
        Some(desbloqueo_dlc.unlocked_at_ms)
    );
    let fila_ra = list
        .iter()
        .find(|fila| fila.game.key == ra_game.key)
        .unwrap();
    assert_eq!(fila_ra.last_unlock_at_ms, None);

    let recent = core.recent_unlocks(5).unwrap();
    assert_eq!(recent.len(), 3);
    assert_eq!(recent[0].name, "Explorador");
    assert_eq!(recent[0].key, desbloqueo_dlc.achievement);
    assert_eq!(recent[0].at_ms, desbloqueo_dlc.unlocked_at_ms);

    let times = core.unlock_times_since(1_700_001_999_999).unwrap();
    assert_eq!(
        times,
        vec![1_700_002_000_000, 1_700_003_000_000, 1_700_003_500_000]
    );

    let unlock_stats = core.unlock_stats(Some(Platform::Psn)).unwrap();
    assert_eq!(unlock_stats.len(), 3);

    // 4. Estado y error de sincronización
    core.set_sync_state(Platform::Psn, 1_700_005_000_000)
        .unwrap();
    let sync_states = core.sync_states().unwrap();
    assert_eq!(sync_states.len(), 1);
    assert_eq!(sync_states[0].platform, Platform::Psn);
    assert_eq!(sync_states[0].at_ms, 1_700_005_000_000);

    let sync_error = SyncError {
        kind: SyncErrorKind::Unauthorized,
        message: Some("Sesión vencida".to_owned()),
        at_ms: 1_700_006_000_000,
    };
    core.set_sync_error(Platform::Steam, sync_error.clone())
        .unwrap();
    let errors = core.sync_errors().unwrap();
    assert_eq!(errors.len(), 1);
    assert_eq!(errors[0].platform, Platform::Steam);
    assert_eq!(errors[0].error, sync_error);

    core.clear_sync_error(Platform::Steam).unwrap();
    assert!(core.sync_errors().unwrap().is_empty());

    // 5. Arte del juego
    let art = GameArt {
        sgdb_id: Some(9876),
        hero_url: Some("https://cdn.sgdb/hero.png".to_owned()),
        logo_url: Some("https://cdn.sgdb/logo.png".to_owned()),
        portrait_url: Some("https://cdn.sgdb/portrait.png".to_owned()),
        portrait_thumb_url: Some("https://cdn.sgdb/thumb.png".to_owned()),
    };
    core.save_art_found(psn_game.key.clone(), art.clone(), 1_700_007_000_000)
        .unwrap();
    let found_art = core.found_art().unwrap();
    assert_eq!(found_art.len(), 1);
    assert_eq!(found_art[0].key, psn_game.key);
    assert_eq!(found_art[0].art, art);

    let stats = core.database_stats().unwrap();
    assert_eq!(stats.accounts, 1);
    assert_eq!(stats.games_total, 2);
    assert_eq!(stats.games_with_detail, 1);
    assert_eq!(stats.games_with_art, 1);
    assert_eq!(stats.achievements_total, 3);
    assert_eq!(stats.unlocks_total, 3);
    assert_eq!(stats.unlocks_undated, 0);

    core.save_art_not_found(psn_game.key.clone(), 1_700_008_000_000)
        .unwrap();
    assert!(core.found_art().unwrap().is_empty());

    // 6. Instantánea de perfil
    let snapshot = ProfileSnapshot {
        platform: Platform::Psn,
        at_ms: 1_700_009_000_000,
        games_count: 1,
        completed_count: 1,
        unlocks_count: 2,
        mean_completion: Some(100.0),
        native_level: Some(42),
        native_points: Some(390),
    };
    assert!(
        core.save_profile_snapshot_if_changed(snapshot.clone())
            .unwrap()
    );
    assert!(
        !core
            .save_profile_snapshot_if_changed(snapshot.clone())
            .unwrap()
    );
    assert_eq!(
        core.profile_snapshots(Some(Platform::Psn)).unwrap(),
        vec![snapshot]
    );

    // 7. Ajustes y preferencias
    core.put_setting("custom.key".to_owned(), Some("valor".to_owned()))
        .unwrap();
    assert_eq!(
        core.setting("custom.key".to_owned()).unwrap().as_deref(),
        Some("valor")
    );
    core.put_setting("custom.key".to_owned(), None).unwrap();
    assert_eq!(core.setting("custom.key".to_owned()).unwrap(), None);

    core.set_sync_interval(SyncInterval::Hours6).unwrap();
    core.set_primary_platform(Some(Platform::Psn)).unwrap();
    core.set_steam_showcase(vec!["620".to_owned(), "400".to_owned()])
        .unwrap();
    let prefs = core.user_preferences().unwrap();
    assert_eq!(prefs.sync_interval, SyncInterval::Hours6);
    assert_eq!(prefs.primary_platform, Some(Platform::Psn));
    assert_eq!(
        prefs.steam_showcase_game_ids,
        vec!["620".to_owned(), "400".to_owned()]
    );

    core.clear_steam_showcase().unwrap();
    assert!(
        core.user_preferences()
            .unwrap()
            .steam_showcase_game_ids
            .is_empty()
    );

    // 8. Limpieza de plataforma
    core.clear_platform(Platform::Psn).unwrap();
    assert_eq!(core.account_of(Platform::Psn).unwrap(), None);
    assert!(core.games(Some(Platform::Psn), None).unwrap().is_empty());

    core.shutdown();
}

#[test]
fn listener_receives_topics_after_write() {
    let (_dir, core, listener) = open_test_core();

    core.upsert_account(Account {
        platform: Platform::Steam,
        external_id: "76561198000000001".to_owned(),
        username: "gordon".to_owned(),
        avatar_url: None,
        native_stats: HashMap::new(),
    })
    .unwrap();

    let received = listener
        .wait_for_topic(DataTopic::Accounts, Duration::from_secs(2))
        .expect("el listener debió recibir DataTopic::Accounts en menos de 2 s");
    assert_eq!(received, vec![DataTopic::Accounts]);

    core.shutdown();
}

#[test]
fn listener_can_query_core_from_callback() {
    struct ReentrantListener {
        core: OnceLock<Weak<LogrosCore>>,
        seen: Mutex<Option<Vec<Account>>>,
        done: Condvar,
    }

    impl CoreListener for ReentrantListener {
        fn on_data_changed(&self, topics: Vec<DataTopic>) {
            if !topics.contains(&DataTopic::Accounts) {
                return;
            }
            if let Some(core) = self.core.get().and_then(Weak::upgrade) {
                let accounts = core.accounts().unwrap();
                *self.seen.lock().unwrap() = Some(accounts);
                self.done.notify_all();
            }
        }

        fn on_sync_state(&self, _state: SyncState) {}
    }

    let (_dir, path) = temp_db_path();
    let listener = Arc::new(ReentrantListener {
        core: OnceLock::new(),
        seen: Mutex::new(None),
        done: Condvar::new(),
    });
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Arc::new(MemorySecretStore::new()),
        listener.clone(),
        Arc::new(HttpConnectorFactory::system().unwrap()),
        Arc::new(SystemClock),
    )
    .unwrap();
    listener.core.set(Arc::downgrade(&core)).unwrap();

    core.upsert_account(Account {
        platform: Platform::Xbox,
        external_id: "xuid-1".to_owned(),
        username: "spartan".to_owned(),
        avatar_url: None,
        native_stats: HashMap::new(),
    })
    .unwrap();

    let (guard, timeout) = listener
        .done
        .wait_timeout_while(
            listener.seen.lock().unwrap(),
            Duration::from_secs(5),
            |seen| seen.is_none(),
        )
        .unwrap();
    assert!(
        !timeout.timed_out(),
        "la consulta reentrante desde on_data_changed se bloqueó"
    );
    let accounts = guard.as_ref().unwrap();
    assert_eq!(accounts.len(), 1);
    assert_eq!(accounts[0].username, "spartan");

    core.shutdown();
}

#[test]
fn opening_existing_v6_database_keeps_rows() {
    let (_dir, path) = copy_db_fixture(6);

    {
        let conn = Connection::open(&path).unwrap();
        // Los fixtures de esquema de SQLDelight traen `user_version = 0`; una BD v6 real tiene 6.
        conn.execute_batch("PRAGMA user_version = 6;").unwrap();
        conn.execute(
            "INSERT INTO account(platform, external_id, username, avatar_url, native_stats) \
             VALUES (?1, ?2, ?3, ?4, ?5)",
            params![
                "STEAM",
                "76561198000000042",
                "chell",
                Option::<String>::None,
                "{}"
            ],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO game(platform, external_id, title, last_activity_at, summary_earned, summary_total) \
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params!["STEAM", "620", "Portal 2", 1_700_000_000_000_i64, 30, 51],
        )
        .unwrap();
    }

    let core = LogrosCore::new(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Box::new(MemoryFfiSecretStore::default()),
        Box::new(NoopListener),
    )
    .unwrap();

    let accounts = core.accounts().unwrap();
    assert_eq!(accounts.len(), 1);
    assert_eq!(accounts[0].platform, Platform::Steam);
    assert_eq!(accounts[0].external_id, "76561198000000042");
    assert_eq!(accounts[0].username, "chell");

    let games = core.game_list().unwrap();
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].game.key.platform, Platform::Steam);
    assert_eq!(games[0].game.key.external_id, "620");
    assert_eq!(games[0].game.title, "Portal 2");
    assert_eq!(
        games[0].base,
        Progress {
            earned: 30,
            total: 51
        }
    );

    core.shutdown();
}

#[test]
fn future_schema_version_is_a_typed_error() {
    let (_dir, path) = temp_db_path();
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch("PRAGMA user_version = 99;").unwrap();
    }

    let err = LogrosCore::new(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Box::new(MemoryFfiSecretStore::default()),
        Box::new(NoopListener),
    )
    .err()
    .expect("debió fallar al abrir una BD con esquema futuro");

    assert_eq!(err, CoreError::UnsupportedDatabaseVersion { found: 99 });
}

#[test]
fn calls_after_shutdown_fail_with_closed() {
    let (_dir, core, _listener) = open_test_core();

    // `shutdown` es idempotente: se puede llamar dos veces sin error ni pánico.
    core.shutdown();
    core.shutdown();

    assert_eq!(core.accounts(), Err(CoreError::Closed));
    assert_eq!(core.account_of(Platform::Psn), Err(CoreError::Closed));
    assert_eq!(core.games(None, None), Err(CoreError::Closed));
    assert_eq!(core.game_list(), Err(CoreError::Closed));
    assert_eq!(
        core.game_detail(GameKey {
            platform: Platform::Psn,
            external_id: "1".to_owned(),
        }),
        Err(CoreError::Closed)
    );
    assert_eq!(core.recent_unlocks(5), Err(CoreError::Closed));
    assert_eq!(core.unlock_times_since(0), Err(CoreError::Closed));
    assert_eq!(core.sync_states(), Err(CoreError::Closed));
    assert_eq!(core.sync_errors(), Err(CoreError::Closed));
    assert_eq!(core.database_stats(), Err(CoreError::Closed));
    assert_eq!(core.unlock_stats(None), Err(CoreError::Closed));
    assert_eq!(core.profile_snapshots(None), Err(CoreError::Closed));
    assert_eq!(core.found_art(), Err(CoreError::Closed));
    assert_eq!(core.user_preferences(), Err(CoreError::Closed));
    assert_eq!(core.setting("k".to_owned()), Err(CoreError::Closed));
    assert_eq!(
        core.put_setting("k".to_owned(), Some("v".to_owned())),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.set_sync_interval(SyncInterval::Manual),
        Err(CoreError::Closed)
    );
    assert_eq!(core.set_primary_platform(None), Err(CoreError::Closed));
    assert_eq!(core.set_steam_showcase(vec![]), Err(CoreError::Closed));
    assert_eq!(core.clear_steam_showcase(), Err(CoreError::Closed));
    assert_eq!(core.clear_platform(Platform::Psn), Err(CoreError::Closed));
    assert_eq!(
        core.set_sync_state(Platform::Psn, 0),
        Err(CoreError::Closed)
    );
    assert_eq!(core.clear_sync_error(Platform::Psn), Err(CoreError::Closed));
    assert_eq!(
        core.save_art_not_found(
            GameKey {
                platform: Platform::Psn,
                external_id: "1".to_owned(),
            },
            0,
        ),
        Err(CoreError::Closed)
    );
}

#[test]
fn error_conversions_never_leak_internal_text() {
    use logros_ffi::SecretStoreError;
    use logros_model::ConnectorError;
    use logros_store::StoreError;

    let net = CoreError::from(ConnectorError::Network("https://api?key=SECRET".to_owned()));
    assert_eq!(net, CoreError::Network);
    assert!(!net.to_string().contains("SECRET"));

    let unexp = CoreError::from(ConnectorError::Unexpected("token=SECRET".to_owned()));
    assert_eq!(unexp, CoreError::Unexpected);
    assert!(!unexp.to_string().contains("SECRET"));

    let storage = CoreError::from(StoreError::InvalidTimestamp(999_999));
    assert_eq!(storage, CoreError::Storage);
    assert!(!storage.to_string().contains("999"));

    let unsupported = CoreError::from(StoreError::UnsupportedSchemaVersion {
        found: 99,
        supported: 6,
    });
    assert_eq!(
        unsupported,
        CoreError::UnsupportedDatabaseVersion { found: 99 }
    );

    let secret_err = SecretStoreError::from(uniffi::UnexpectedUniFFICallbackError {
        reason: "key=SECRET".to_owned(),
    });
    assert_eq!(secret_err, SecretStoreError::Failed);
    assert!(!secret_err.to_string().contains("SECRET"));
}

#[test]
fn out_of_range_timestamp_returns_unexpected() {
    let (_dir, core, _listener) = open_test_core();

    assert_eq!(
        core.set_sync_state(Platform::Psn, i64::MAX),
        Err(CoreError::Unexpected)
    );
    assert_eq!(
        core.set_sync_state(Platform::Psn, i64::MIN),
        Err(CoreError::Unexpected)
    );

    core.shutdown();
}

#[test]
fn listener_runs_on_dedicated_thread() {
    struct ThreadNameListener {
        thread_name: Mutex<Option<String>>,
        done: Condvar,
    }

    impl CoreListener for ThreadNameListener {
        fn on_data_changed(&self, topics: Vec<DataTopic>) {
            if !topics.contains(&DataTopic::Accounts) {
                return;
            }
            let name = std::thread::current()
                .name()
                .unwrap_or("<sin-nombre>")
                .to_owned();
            *self.thread_name.lock().unwrap() = Some(name);
            self.done.notify_all();
        }

        fn on_sync_state(&self, _state: SyncState) {}
    }

    let (_dir, path) = temp_db_path();
    let listener = Arc::new(ThreadNameListener {
        thread_name: Mutex::new(None),
        done: Condvar::new(),
    });
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Arc::new(MemorySecretStore::new()),
        listener.clone(),
        Arc::new(HttpConnectorFactory::system().unwrap()),
        Arc::new(SystemClock),
    )
    .unwrap();

    core.upsert_account(Account {
        platform: Platform::Psn,
        external_id: "psn-thread".to_owned(),
        username: "hilo".to_owned(),
        avatar_url: None,
        native_stats: HashMap::new(),
    })
    .unwrap();

    let (guard, timeout) = listener
        .done
        .wait_timeout_while(
            listener.thread_name.lock().unwrap(),
            Duration::from_secs(2),
            |name| name.is_none(),
        )
        .unwrap();
    assert!(
        !timeout.timed_out(),
        "el listener debió ejecutarse en menos de 2 s"
    );
    let name = guard.as_ref().unwrap();
    assert_ne!(
        name, "logros-core",
        "el listener no debe correr en un worker del runtime Tokio"
    );
    assert_eq!(name, "logros-core-events");

    core.shutdown();
}

/// Registra al salir de un callback si el hilo terminó sin pánico.
struct CallbackOutcomeGuard<'a> {
    ok: &'a Mutex<Option<bool>>,
    done: &'a Condvar,
}

impl Drop for CallbackOutcomeGuard<'_> {
    fn drop(&mut self) {
        *self.ok.lock().unwrap() = Some(!std::thread::panicking());
        self.done.notify_all();
    }
}

#[test]
fn shutdown_from_inside_listener_callback_does_not_panic() {
    struct ShutdownListener {
        core: OnceLock<Weak<LogrosCore>>,
        ok: Mutex<Option<bool>>,
        done: Condvar,
    }

    impl CoreListener for ShutdownListener {
        fn on_data_changed(&self, topics: Vec<DataTopic>) {
            if !topics.contains(&DataTopic::Accounts) {
                return;
            }
            let _guard = CallbackOutcomeGuard {
                ok: &self.ok,
                done: &self.done,
            };
            if let Some(core) = self.core.get().and_then(Weak::upgrade) {
                core.shutdown();
            }
        }

        fn on_sync_state(&self, _state: SyncState) {}
    }

    let (_dir, path) = temp_db_path();
    let listener = Arc::new(ShutdownListener {
        core: OnceLock::new(),
        ok: Mutex::new(None),
        done: Condvar::new(),
    });
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Arc::new(MemorySecretStore::new()),
        listener.clone(),
        Arc::new(HttpConnectorFactory::system().unwrap()),
        Arc::new(SystemClock),
    )
    .unwrap();
    listener.core.set(Arc::downgrade(&core)).unwrap();

    core.upsert_account(Account {
        platform: Platform::Steam,
        external_id: "steam-shutdown".to_owned(),
        username: "cierre".to_owned(),
        avatar_url: None,
        native_stats: HashMap::new(),
    })
    .unwrap();

    let (guard, timeout) = listener
        .done
        .wait_timeout_while(listener.ok.lock().unwrap(), Duration::from_secs(5), |ok| {
            ok.is_none()
        })
        .unwrap();
    assert!(
        !timeout.timed_out(),
        "shutdown desde on_data_changed se bloqueó"
    );
    assert_eq!(
        *guard,
        Some(true),
        "shutdown desde on_data_changed entró en pánico"
    );
    assert_eq!(core.accounts(), Err(CoreError::Closed));
}

#[test]
fn dropping_last_core_reference_inside_callback_does_not_panic() {
    struct DroppingListener {
        core: Mutex<Option<Arc<LogrosCore>>>,
        ready_to_drop: Mutex<bool>,
        ready_cv: Condvar,
        ok: Mutex<Option<bool>>,
        done: Condvar,
    }

    impl CoreListener for DroppingListener {
        fn on_data_changed(&self, topics: Vec<DataTopic>) {
            if !topics.contains(&DataTopic::Accounts) {
                return;
            }
            let _guard = CallbackOutcomeGuard {
                ok: &self.ok,
                done: &self.done,
            };
            let _ready = self
                .ready_cv
                .wait_while(self.ready_to_drop.lock().unwrap(), |ready| !*ready)
                .unwrap();
            let core = self.core.lock().unwrap().take().unwrap();
            assert_eq!(
                Arc::strong_count(&core),
                1,
                "el callback debe soltar la última referencia fuerte al core"
            );
            drop(core);
        }

        fn on_sync_state(&self, _state: SyncState) {}
    }

    let (_dir, path) = temp_db_path();
    let listener = Arc::new(DroppingListener {
        core: Mutex::new(None),
        ready_to_drop: Mutex::new(false),
        ready_cv: Condvar::new(),
        ok: Mutex::new(None),
        done: Condvar::new(),
    });
    let core = LogrosCore::with_parts(
        CoreConfig {
            database_path: path.to_string_lossy().into_owned(),
        },
        Arc::new(MemorySecretStore::new()),
        listener.clone(),
        Arc::new(HttpConnectorFactory::system().unwrap()),
        Arc::new(SystemClock),
    )
    .unwrap();
    let weak = Arc::downgrade(&core);
    *listener.core.lock().unwrap() = Some(Arc::clone(&core));

    core.upsert_account(Account {
        platform: Platform::Xbox,
        external_id: "xbox-drop".to_owned(),
        username: "ultimo".to_owned(),
        avatar_url: None,
        native_stats: HashMap::new(),
    })
    .unwrap();

    drop(core);
    *listener.ready_to_drop.lock().unwrap() = true;
    listener.ready_cv.notify_all();

    let (guard, timeout) = listener
        .done
        .wait_timeout_while(listener.ok.lock().unwrap(), Duration::from_secs(5), |ok| {
            ok.is_none()
        })
        .unwrap();
    assert!(
        !timeout.timed_out(),
        "soltar la última referencia en on_data_changed se bloqueó"
    );
    assert_eq!(
        *guard,
        Some(true),
        "soltar la última referencia en on_data_changed entró en pánico"
    );
    assert!(
        weak.upgrade().is_none(),
        "el core debió liberarse sin fugas"
    );
}

#[test]
fn shutdown_and_drop_inside_tokio_runtime_do_not_panic() {
    let (_dir1, core1, _listener1) = open_test_core();
    let (_dir2, core2, _listener2) = open_test_core();
    let rt = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .unwrap();

    rt.block_on(async move {
        core1.shutdown();
        assert_eq!(core1.accounts(), Err(CoreError::Closed));
        drop(core2);
    });
}

#[test]
fn ra_subset_group_awards_round_trip_through_facade() {
    let (_dir, core, _listener) = open_test_core();
    let key = GameKey {
        platform: Platform::RetroAchievements,
        external_id: "515".to_owned(),
    };
    let game = Game {
        key: key.clone(),
        title: "Pokémon Emerald".to_owned(),
        cover_url: None,
        icon_url: None,
        sub_platform: Some("Game Boy Advance".to_owned()),
        last_played_at_ms: None,
        playtime_minutes: None,
    };
    let beaten = RaGameAward {
        kind: RaAwardKind::BeatenHardcore,
        at_ms: 1_700_000_000_000,
    };
    let mastered = RaGameAward {
        kind: RaAwardKind::Mastered,
        at_ms: 1_700_000_500_000,
    };
    core.save_game_summary(game.clone(), Some(beaten.clone()), None, None)
        .unwrap();
    let group = |id: &str, is_base: bool| AchievementGroup {
        game: key.clone(),
        group_id: id.to_owned(),
        name: id.to_owned(),
        is_base,
    };
    let achievement = |id: &str, group_id: &str| Achievement {
        key: AchievementKey {
            game: key.clone(),
            external_id: id.to_owned(),
        },
        group_id: group_id.to_owned(),
        name: id.to_owned(),
        description: String::new(),
        icon_url: None,
        tier: None,
        points: Some(5),
        global_rarity_percent: None,
        hidden: false,
        display_order: 0,
    };
    let subset_award = GroupRaAward {
        group_id: "set:21".to_owned(),
        award: mastered.clone(),
    };
    core.save_game_detail(GameDetailInput {
        game,
        groups: vec![
            group("base", true),
            group("set:21", false),
            group("set:22", false),
        ],
        achievements: vec![
            achievement("1", "base"),
            achievement("2", "set:21"),
            achievement("3", "set:22"),
        ],
        unlocks: Vec::new(),
        synced_at_ms: 1_700_001_000_000,
        activity_at_ms: None,
        summary_counts: None,
        summary_earned: None,
        group_awards: vec![subset_award.clone()],
    })
    .unwrap();

    let detail = core.game_detail(key.clone()).unwrap().unwrap();
    assert_eq!(detail.ra_award, Some(beaten.clone()));
    assert_eq!(detail.group_awards, vec![subset_award]);

    let entry = core.game_list().unwrap().remove(0);
    assert_eq!(entry.ra_award, Some(beaten.clone()));
    assert_eq!(entry.subset_ra_awards, vec![mastered.clone()]);

    let groups: Vec<_> = core
        .game_group_progress()
        .unwrap()
        .into_iter()
        .map(|g| (g.group_id, g.ra_award))
        .collect();
    assert_eq!(
        groups,
        vec![
            ("base".to_owned(), Some(beaten)),
            ("set:21".to_owned(), Some(mastered)),
            ("set:22".to_owned(), None),
        ]
    );
}
