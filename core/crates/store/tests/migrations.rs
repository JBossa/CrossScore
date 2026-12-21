#![allow(clippy::unwrap_used)]
//! Apertura versionada del archivo SQLite, migraciones desde los snapshots de
//! SQLDelight y avisos de cambio (port de `DesktopDriverTest.kt` y pruebas propias).

use std::collections::BTreeSet;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

use chrono::{DateTime, Utc};
use logros_model::{Account, Game, GameKey, Platform, Timestamp};
use logros_store::{
    ChangeTopic, ProfileSnapshot, SCHEMA_VERSION, Store, StoreError, SyncError, SyncErrorKind,
};
use rusqlite::Connection;
use tempfile::TempDir;

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn db_file() -> (TempDir, PathBuf) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    (dir, path)
}

/// Copia el snapshot `<version>.db` de SQLDelight a un archivo temporal.
fn snapshot(version: u32) -> (TempDir, PathBuf) {
    let (dir, path) = db_file();
    let source = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures/db")
        .join(format!("{version}.db"));
    std::fs::copy(source, &path).unwrap();
    (dir, path)
}

fn count(path: &Path, sql: &str) -> i64 {
    Connection::open(path)
        .unwrap()
        .query_row(sql, [], |r| r.get(0))
        .unwrap()
}

fn user_version(path: &Path) -> i64 {
    count(path, "PRAGMA user_version")
}

fn game_count(path: &Path) -> i64 {
    count(path, "SELECT COUNT(*) FROM game")
}

fn restore_pre_tier_schema(conn: &Connection, version: u32) {
    conn.execute_batch(
        "DROP TABLE tier_list_entry;
         DROP TABLE tier_list_tier;
         DROP TABLE tier_list;",
    )
    .unwrap();
    conn.pragma_update(None, "user_version", version).unwrap();
}

/// Columna de `pragma_table_info`: nombre, tipo, `notnull` y posición en la clave primaria.
type Column = (String, String, i64, i64);

/// Objeto de `sqlite_master`: tipo, nombre, tabla y columnas (solo para tablas).
type SchemaObject = (String, String, String, Vec<Column>);

/// Aviso recibido por el listener junto con lo que vio al volver a consultar.
type Seen = (BTreeSet<ChangeTopic>, usize, usize);

/// Tablas e índices con sus columnas, para comparar esquemas sin depender del texto SQL.
fn schema_shape(path: &Path) -> Vec<SchemaObject> {
    let conn = Connection::open(path).unwrap();
    let mut stmt = conn
        .prepare(
            "SELECT type, name, tbl_name FROM sqlite_master \
             WHERE type IN ('table', 'index') ORDER BY type, name",
        )
        .unwrap();
    let objects: Vec<(String, String, String)> = stmt
        .query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))
        .unwrap()
        .collect::<Result<_, _>>()
        .unwrap();
    objects
        .into_iter()
        .map(|(kind, name, table)| {
            let columns = if kind == "table" {
                let mut info = conn
                    .prepare(
                        "SELECT name, type, \"notnull\", pk FROM pragma_table_info(?1) ORDER BY cid",
                    )
                    .unwrap();
                info.query_map([&name], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)))
                    .unwrap()
                    .collect::<Result<_, _>>()
                    .unwrap()
            } else {
                Vec::new()
            };
            (kind, name, table, columns)
        })
        .collect()
}

fn game(platform: Platform, id: &str, title: &str) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        title: title.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn account(platform: Platform, id: &str) -> Account {
    Account {
        platform,
        external_id: id.into(),
        username: "ana".into(),
        avatar_url: None,
        native_stats: Default::default(),
    }
}

#[test]
fn new_database_is_created_with_schema_version() {
    let (_dir, path) = db_file();
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(user_version(&path), i64::from(SCHEMA_VERSION));
    assert_eq!(game_count(&path), 0);
}

#[test]
fn reopening_keeps_data_and_version() {
    let (_dir, path) = db_file();
    {
        let store = Store::open(&path).unwrap();
        store
            .save_game_summary(
                &game(Platform::RetroAchievements, "1", "Sonic"),
                None,
                None,
                None,
            )
            .unwrap();
    }
    let again = Store::open(&path).unwrap();
    assert_eq!(game_count(&path), 1);
    assert_eq!(again.schema_version().unwrap(), SCHEMA_VERSION);
}

#[test]
fn legacy_unversioned_database_is_rebuilt() {
    let (_dir, path) = db_file();
    // Base creada antes del versionado: tablas presentes con user_version = 0 y columnas viejas.
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "CREATE TABLE game (platform TEXT NOT NULL, external_id TEXT NOT NULL, title TEXT NOT NULL);
             INSERT INTO game VALUES ('RETROACHIEVEMENTS', '1', 'x');",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    // La caché se reconstruye vacía con el esquema actual (se vuelve a llenar al sincronizar).
    assert_eq!(game_count(&path), 0);
    let key = GameKey {
        platform: Platform::RetroAchievements,
        external_id: "1".into(),
    };
    assert_eq!(store.stored_detail_counts(&key).unwrap(), None);
}

#[test]
fn migrates_v1_file_to_latest() {
    // Fixture v1: copia del snapshot confirmado de la versión 1 del esquema.
    let (_dir, path) = snapshot(1);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 1;
             INSERT INTO game(platform, external_id, title) VALUES ('RETROACHIEVEMENTS', '1', 'Sonic');",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(game_count(&path), 1);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'sync_error'"
        ),
        1
    );
}

#[test]
fn migrates_v2_file_to_latest() {
    let (_dir, path) = snapshot(2);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 2;
             INSERT INTO sync_error(platform, kind, message, at) VALUES ('STEAM', 'NETWORK', NULL, 5000);
             INSERT INTO sync_error(platform, kind, message, at) VALUES ('PSN', 'UNAUTHORIZED', 'caducó', 6000);",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);

    let errors = store.sync_errors().unwrap();
    assert_eq!(errors.len(), 2);
    assert_eq!(
        errors[&Platform::Steam],
        SyncError {
            kind: SyncErrorKind::Network,
            message: None,
            at: ts(5000),
        }
    );
    assert_eq!(
        errors[&Platform::Psn],
        SyncError {
            kind: SyncErrorKind::Unauthorized,
            message: Some("caducó".into()),
            at: ts(6000),
        }
    );

    for table in ["app_setting", "game_art", "profile_snapshot"] {
        assert_eq!(
            count(
                &path,
                &format!(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = '{table}'"
                )
            ),
            1,
            "falta la tabla {table}"
        );
    }
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM pragma_table_info('game_art') WHERE name = 'portrait_thumb_url'"
        ),
        1
    );

    let (_fresh_dir, fresh) = db_file();
    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
}

#[test]
fn migrates_v6_snapshot_without_losing_accounts() {
    let (_dir, path) = snapshot(6);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 6;
             INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('PSN', 'p1', 'ana', NULL, '{}');",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(
        store.accounts().unwrap(),
        vec![account(Platform::Psn, "p1")]
    );
    let (_fresh_dir, fresh) = db_file();
    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
}

#[test]
fn rejects_future_schema_version() {
    let (_dir, path) = db_file();
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch("CREATE TABLE futuro (x INTEGER); PRAGMA user_version = 99;")
            .unwrap();
    }
    let err = Store::open(&path).unwrap_err();
    assert!(
        matches!(
            err,
            StoreError::UnsupportedSchemaVersion {
                found: 99,
                supported: SCHEMA_VERSION,
            }
        ),
        "error inesperado: {err:?}"
    );
    // No borra ni toca el archivo de una versión más nueva.
    assert_eq!(user_version(&path), 99);
    assert_eq!(count(&path, "SELECT COUNT(*) FROM futuro"), 0);
}

#[test]
fn listener_can_requery_store_without_deadlock() {
    let store = Store::open_in_memory().unwrap();
    let seen: Arc<Mutex<Vec<Seen>>> = Arc::default();

    let reader = store.clone();
    let sink = Arc::clone(&seen);
    let id = store.add_listener(Arc::new(move |topics| {
        // Vuelve a consultar desde el propio callback: el cerrojo de SQLite ya está libre.
        let accounts = reader.accounts().unwrap().len();
        let games = reader.games(None, None).unwrap().len();
        sink.lock().unwrap().push((topics.clone(), accounts, games));
    }));

    store
        .upsert_account(&account(Platform::Steam, "1"))
        .unwrap();
    store
        .save_game_summary(&game(Platform::Steam, "620", "Portal 2"), None, None, None)
        .unwrap();

    assert_eq!(
        *seen.lock().unwrap(),
        vec![
            (BTreeSet::from([ChangeTopic::Accounts]), 1, 0),
            (BTreeSet::from([ChangeTopic::Games]), 1, 1),
        ]
    );
    // Rompe el ciclo store → listener → store.
    assert!(store.remove_listener(id));
}

#[test]
fn remove_listener_stops_delivery() {
    let store = Store::open_in_memory().unwrap();
    let calls = Arc::new(AtomicUsize::new(0));
    let counter = Arc::clone(&calls);
    let id = store.add_listener(Arc::new(move |_| {
        counter.fetch_add(1, Ordering::SeqCst);
    }));

    store.set_sync_state(Platform::Psn, ts(1_000)).unwrap();
    assert_eq!(calls.load(Ordering::SeqCst), 1);

    assert!(store.remove_listener(id));
    store.set_sync_state(Platform::Psn, ts(2_000)).unwrap();
    assert_eq!(calls.load(Ordering::SeqCst), 1);

    assert!(!store.remove_listener(id));
}

#[test]
fn noop_writes_do_not_notify() {
    let store = Store::open_in_memory().unwrap();
    let mut rx = store.subscribe();
    let calls = Arc::new(AtomicUsize::new(0));
    let counter = Arc::clone(&calls);
    let id = store.add_listener(Arc::new(move |_| {
        counter.fetch_add(1, Ordering::SeqCst);
    }));

    store.save_game_summaries(&[]).unwrap();
    assert_eq!(calls.load(Ordering::SeqCst), 0);
    assert_eq!(rx.try_recv(), None);

    let snapshot = ProfileSnapshot {
        platform: Platform::Psn,
        at: ts(1_000),
        games_count: 10,
        completed_count: 3,
        unlocks_count: 120,
        mean_completion: Some(50.0),
        native_level: Some(300),
        native_points: None,
    };
    assert!(store.save_profile_snapshot_if_changed(&snapshot).unwrap());
    assert_eq!(calls.load(Ordering::SeqCst), 1);
    assert_eq!(
        rx.try_recv(),
        Some(BTreeSet::from([ChangeTopic::ProfileSnapshots]))
    );

    let same = ProfileSnapshot {
        at: ts(2_000),
        ..snapshot.clone()
    };
    assert!(!store.save_profile_snapshot_if_changed(&same).unwrap());
    assert!(!store.save_profile_snapshot_if_changed(&same).unwrap());
    assert_eq!(calls.load(Ordering::SeqCst), 1);
    assert_eq!(rx.try_recv(), None);
    assert_eq!(store.profile_snapshots(None).unwrap(), vec![snapshot]);

    // `clear_sync_error` y `clear_platform` sin filas afectadas no emiten avisos.
    store.clear_sync_error(Platform::Steam).unwrap();
    store.clear_platform(Platform::Xbox).unwrap();
    assert_eq!(calls.load(Ordering::SeqCst), 1);
    assert_eq!(rx.try_recv(), None);

    // `clear_platform` con solo una cuenta emite únicamente `Accounts`.
    store
        .upsert_account(&account(Platform::Xbox, "x1"))
        .unwrap();
    let _ = rx.try_recv();
    store.clear_platform(Platform::Xbox).unwrap();
    assert_eq!(rx.try_recv(), Some(BTreeSet::from([ChangeTopic::Accounts])));

    assert!(store.remove_listener(id));
}

#[test]
fn concurrent_open_migrates_safely() {
    let (_dir, path) = snapshot(1);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 1;
             INSERT INTO game(platform, external_id, title) VALUES ('RETROACHIEVEMENTS', '1', 'Sonic');",
        )
        .unwrap();
    }

    let p1 = path.clone();
    let p2 = path.clone();
    let barrier = Arc::new(std::sync::Barrier::new(2));
    let b1 = Arc::clone(&barrier);
    let b2 = Arc::clone(&barrier);

    let h1 = std::thread::spawn(move || {
        b1.wait();
        Store::open(&p1)
    });
    let h2 = std::thread::spawn(move || {
        b2.wait();
        Store::open(&p2)
    });

    let s1 = h1.join().unwrap().unwrap();
    let s2 = h2.join().unwrap().unwrap();
    assert_eq!(s1.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(s2.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(s1.games(None, None).unwrap().len(), 1);
}

#[test]
fn panicking_listener_does_not_block_other_listeners() {
    let store = Store::open_in_memory().unwrap();
    let calls = Arc::new(AtomicUsize::new(0));
    let counter = Arc::clone(&calls);

    let id1 = store.add_listener(Arc::new(|_| {
        panic!("fallo simulado en listener");
    }));
    let id2 = store.add_listener(Arc::new(move |_| {
        counter.fetch_add(1, Ordering::SeqCst);
    }));

    store.set_sync_state(Platform::Steam, ts(1_000)).unwrap();
    assert_eq!(calls.load(Ordering::SeqCst), 1);

    assert!(store.remove_listener(id1));
    assert!(store.remove_listener(id2));
}

#[test]
fn title_whitespace_preserves_nbsp() {
    let store = Store::open_in_memory().unwrap();
    let g = game(Platform::Psn, "1", "  A\u{00A0}B\n  C ");
    store.save_game_summary(&g, None, None, None).unwrap();
    assert_eq!(
        store.games(None, None).unwrap()[0].game.title,
        "A\u{00A0}B C"
    );
}

#[test]
fn migrates_v9_rewrites_legacy_steam_icon_urls() {
    let (_dir, path) = db_file();
    let (_fresh_dir, fresh) = db_file();
    drop(Store::open(&path).unwrap());

    let target = "https://shared.akamai.steamstatic.com/community_assets/images/apps/";
    let cover = "https://cdn.cloudflare.steamstatic.com/steam/apps/4108000/library_600x900.jpg";

    let game_cases = [
        (
            "STEAM",
            "4108000",
            Some("https://media.steampowered.com/steamcommunity/public/images/apps/4108000/g1.jpg"),
            Some(format!("{target}4108000/g1.jpg")),
        ),
        (
            "STEAM",
            "620",
            Some("http://media.steampowered.com/steamcommunity/public/images/apps/620/g2.jpg"),
            Some(format!("{target}620/g2.jpg")),
        ),
        (
            "STEAM",
            "1222680",
            Some(
                "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/1222680/g3.jpg",
            ),
            Some(format!("{target}1222680/g3.jpg")),
        ),
        (
            "STEAM",
            "1367590",
            Some(
                "https://shared.akamai.steamstatic.com/community_assets/images/apps/1367590/ok.jpg",
            ),
            Some(format!("{target}1367590/ok.jpg")),
        ),
        (
            "STEAM",
            "10",
            Some("https://example.com/steamcommunity/public/images/apps/10/otro.jpg"),
            Some("https://example.com/steamcommunity/public/images/apps/10/otro.jpg".into()),
        ),
        (
            "STEAM",
            "20",
            Some("https://cdn.akamai.steamstatic.com/steam/apps/20/header.jpg"),
            Some("https://cdn.akamai.steamstatic.com/steam/apps/20/header.jpg".into()),
        ),
        ("STEAM", "30", None, None),
        (
            "PSN",
            "np1",
            Some(
                "https://media.steampowered.com/steamcommunity/public/images/apps/99/no_tocar.jpg",
            ),
            Some(
                "https://media.steampowered.com/steamcommunity/public/images/apps/99/no_tocar.jpg"
                    .into(),
            ),
        ),
    ];

    let ach_cases = [
        (
            "STEAM",
            "4108000",
            "a1",
            Some(
                "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/9b06aa60b5d6174f11a9700e0c53d5307d595586.jpg",
            ),
            Some(format!(
                "{target}4108000/9b06aa60b5d6174f11a9700e0c53d5307d595586.jpg"
            )),
        ),
        (
            "STEAM",
            "4108000",
            "a2",
            Some("http://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/4108000/h1.jpg"),
            Some(format!("{target}4108000/h1.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a3",
            Some("https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/620/k1.jpg"),
            Some(format!("{target}620/k1.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a4",
            Some("http://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/620/k2.jpg"),
            Some(format!("{target}620/k2.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a5",
            Some(
                "https://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/apps/620/c1.jpg",
            ),
            Some(format!("{target}620/c1.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a6",
            Some(
                "http://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/apps/620/c2.jpg",
            ),
            Some(format!("{target}620/c2.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a7",
            Some("https://media.steampowered.com/steamcommunity/public/images/apps/620/m1.jpg"),
            Some(format!("{target}620/m1.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a8",
            Some("http://media.steampowered.com/steamcommunity/public/images/apps/620/m2.jpg"),
            Some(format!("{target}620/m2.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a9",
            Some(
                "https://shared.akamai.steamstatic.com/community_assets/images/apps/4108000/ya.jpg",
            ),
            Some(format!("{target}4108000/ya.jpg")),
        ),
        (
            "STEAM",
            "4108000",
            "a10",
            Some("https://example.com/steamcommunity/public/images/apps/4108000/otro.jpg"),
            Some("https://example.com/steamcommunity/public/images/apps/4108000/otro.jpg".into()),
        ),
        (
            "STEAM",
            "4108000",
            "a11",
            Some("https://steamcdn-a.akamaihd.net/steam/apps/4108000/otra_ruta.jpg"),
            Some("https://steamcdn-a.akamaihd.net/steam/apps/4108000/otra_ruta.jpg".into()),
        ),
        (
            "STEAM",
            "4108000",
            "a12",
            Some("https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/"),
            Some("https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/".into()),
        ),
        ("STEAM", "4108000", "a13", None, None),
        (
            "PSN",
            "np1",
            "p1",
            Some("https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/99/psn.jpg"),
            Some(
                "https://steamcdn-a.akamaihd.net/steamcommunity/public/images/apps/99/psn.jpg"
                    .into(),
            ),
        ),
    ];

    {
        let conn = Connection::open(&path).unwrap();
        for &(platform, external_id, icon, _) in &game_cases {
            conn.execute(
                "INSERT INTO game(platform, external_id, title, cover_url, icon_url) VALUES (?1, ?2, 't', ?3, ?4)",
                rusqlite::params![platform, external_id, cover, icon],
            )
            .unwrap();
        }
        for &(platform, game_id, external_id, icon, _) in &ach_cases {
            conn.execute(
                "INSERT INTO achievement(platform, game_id, external_id, group_id, name, description, icon_url, hidden, display_order) \
                 VALUES (?1, ?2, ?3, 'default', 'n', '', ?4, 0, 0)",
                rusqlite::params![platform, game_id, external_id, icon],
            )
            .unwrap();
        }
        restore_pre_tier_schema(&conn, 9);
    }

    let check_all = |db_path: &Path| {
        let conn = Connection::open(db_path).unwrap();
        for &(platform, external_id, _, ref expected) in &game_cases {
            let (actual_icon, actual_cover): (Option<String>, Option<String>) = conn
                .query_row(
                    "SELECT icon_url, cover_url FROM game WHERE platform = ?1 AND external_id = ?2",
                    rusqlite::params![platform, external_id],
                    |r| Ok((r.get(0)?, r.get(1)?)),
                )
                .unwrap();
            assert_eq!(&actual_icon, expected, "game {platform}/{external_id}");
            assert_eq!(actual_cover.as_deref(), Some(cover));
        }
        for &(platform, game_id, external_id, _, ref expected) in &ach_cases {
            let actual_icon: Option<String> = conn
                .query_row(
                    "SELECT icon_url FROM achievement WHERE platform = ?1 AND game_id = ?2 AND external_id = ?3",
                    rusqlite::params![platform, game_id, external_id],
                    |r| r.get(0),
                )
                .unwrap();
            assert_eq!(
                &actual_icon, expected,
                "achievement {platform}/{game_id}/{external_id}"
            );
        }
    };

    let store = Store::open(&path).unwrap();
    assert_eq!(SCHEMA_VERSION, 12);
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    drop(store);
    check_all(&path);

    // Idempotencia: re-ejecutar la migración 9 → 10 no altera ningún registro.
    restore_pre_tier_schema(&Connection::open(&path).unwrap(), 9);
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    drop(store);
    check_all(&path);

    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
}

#[test]
fn migrates_v10_normalizes_xbox_urls_and_resyncs_missing_icons() {
    let (_dir, path) = db_file();
    let (_fresh_dir, fresh) = db_file();
    drop(Store::open(&path).unwrap());

    {
        let conn = Connection::open(&path).unwrap();
        // Juego legado de Xbox (como Asura's Wrath): logros sin icono y portada en HTTP.
        conn.execute(
            "INSERT INTO game(platform, external_id, title, cover_url, icon_url, detail_synced_at) \
             VALUES ('XBOX', '1128466455', 'ASURA''S WRATH', \
                     'http://store-images.s-microsoft.com/image/apps.12003', \
                     'http://store-images.s-microsoft.com/image/apps.12003', 5000)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO achievement(platform, game_id, external_id, group_id, name, description, icon_url, hidden, display_order) \
             VALUES ('XBOX', '1128466455', '1', 'default', 'Like a Fish', '', NULL, 0, 0)",
            [],
        )
        .unwrap();

        // Juego Xbox con host antiguo `images-eds` y metadatos nativos rotos por HTTPS sin `-ssl`.
        conn.execute(
            "INSERT INTO game(platform, external_id, title, cover_url, icon_url, detail_synced_at) \
             VALUES ('XBOX', '1195776867', 'Modern Combat 5', \
                     'http://images-eds.xboxlive.com/image?url=mc5', \
                     'https://images-eds.xboxlive.com/image?url=mc5', 6000)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO achievement(platform, game_id, external_id, group_id, name, description, icon_url, hidden, display_order) \
             VALUES ('XBOX', '1195776867', '1', 'default', 'A1', '', '   ', 0, 0)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO game_metadata(platform, game_id, source, payload) \
             VALUES ('XBOX', '1195776867', 'native', \
                     '{\"cover_url\":\"https://images-eds.xboxlive.com/image?url=box\",\"hero_url\":\"http://image.xboxlive.com/global/t.47461b63/h\"}')",
            [],
        )
        .unwrap();

        // Juego moderno de Xbox cuyos logros ya tienen icono: no debe perder `detail_synced_at`.
        conn.execute(
            "INSERT INTO game(platform, external_id, title, cover_url, icon_url, detail_synced_at) \
             VALUES ('XBOX', '2030093255', 'Forza Horizon 5', \
                     'http://image.xboxlive.com/global/t.forza/cover', \
                     'https://image.xboxlive.com/global/t.forza/icon', 7000)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO achievement(platform, game_id, external_id, group_id, name, description, icon_url, hidden, display_order) \
             VALUES ('XBOX', '2030093255', '1', 'default', 'Ok', '', \
                     'http://images-eds.xboxlive.com/image?url=ok-icon', 0, 0)",
            [],
        )
        .unwrap();

        // Otra plataforma con HTTP y logro sin icono: la migración de Xbox no debe tocarla.
        conn.execute(
            "INSERT INTO game(platform, external_id, title, cover_url, icon_url, detail_synced_at) \
             VALUES ('STEAM', '620', 'Portal 2', 'http://example.com/c.jpg', 'http://example.com/i.jpg', 8000)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO achievement(platform, game_id, external_id, group_id, name, description, icon_url, hidden, display_order) \
             VALUES ('STEAM', '620', 'a1', 'default', 'P1', '', NULL, 0, 0)",
            [],
        )
        .unwrap();

        restore_pre_tier_schema(&conn, 10);
    }

    let check_all = |db_path: &Path| {
        let conn = Connection::open(db_path).unwrap();
        let row = |platform: &str, id: &str| {
            conn.query_row(
                "SELECT cover_url, icon_url, detail_synced_at FROM game WHERE platform = ?1 AND external_id = ?2",
                rusqlite::params![platform, id],
                |r| {
                    Ok((
                        r.get::<_, Option<String>>(0)?,
                        r.get::<_, Option<String>>(1)?,
                        r.get::<_, Option<i64>>(2)?,
                    ))
                },
            )
            .unwrap()
        };

        assert_eq!(
            row("XBOX", "1128466455"),
            (
                Some("https://store-images.s-microsoft.com/image/apps.12003".into()),
                Some("https://store-images.s-microsoft.com/image/apps.12003".into()),
                None,
            )
        );
        assert_eq!(
            row("XBOX", "1195776867"),
            (
                Some("https://images-eds-ssl.xboxlive.com/image?url=mc5".into()),
                Some("https://images-eds-ssl.xboxlive.com/image?url=mc5".into()),
                None,
            )
        );
        assert_eq!(
            row("XBOX", "2030093255"),
            (
                Some("https://image-ssl.xboxlive.com/global/t.forza/cover".into()),
                Some("https://image-ssl.xboxlive.com/global/t.forza/icon".into()),
                Some(7000),
            )
        );
        assert_eq!(
            row("STEAM", "620"),
            (
                Some("http://example.com/c.jpg".into()),
                Some("http://example.com/i.jpg".into()),
                Some(8000),
            )
        );

        let forza_ach_icon: Option<String> = conn
            .query_row(
                "SELECT icon_url FROM achievement WHERE platform = 'XBOX' AND game_id = '2030093255' AND external_id = '1'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(
            forza_ach_icon.as_deref(),
            Some("https://images-eds-ssl.xboxlive.com/image?url=ok-icon")
        );

        let mc5_meta: String = conn
            .query_row(
                "SELECT payload FROM game_metadata WHERE platform = 'XBOX' AND game_id = '1195776867' AND source = 'native'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(
            mc5_meta,
            r#"{"cover_url":"https://images-eds-ssl.xboxlive.com/image?url=box","hero_url":"https://image-ssl.xboxlive.com/global/t.47461b63/h"}"#
        );
    };

    let store = Store::open(&path).unwrap();
    assert_eq!(SCHEMA_VERSION, 12);
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    drop(store);
    check_all(&path);

    // Idempotencia: re-ejecutar la migración 10 → 11 conserva exactamente el mismo estado.
    restore_pre_tier_schema(&Connection::open(&path).unwrap(), 10);
    let store = Store::open(&path).unwrap();
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    drop(store);
    check_all(&path);

    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
}

#[test]
fn migrates_v11_to_v12_creating_tier_tables() {
    let (dir, path) = db_file();
    let store = Store::open(&path).unwrap();
    let user = account(Platform::Steam, "42");
    store.upsert_account(&user).unwrap();
    for id in ["1", "2"] {
        store
            .save_game_summary(&game(Platform::Steam, id, id), None, Some(ts(1)), None)
            .unwrap();
    }
    store.put_setting("clave", Some("valor")).unwrap();
    let games = store.game_list().unwrap();
    drop(store);
    restore_pre_tier_schema(&Connection::open(&path).unwrap(), 11);
    assert_eq!(user_version(&path), 11);

    let store = Store::open(&path).unwrap();
    assert_eq!(user_version(&path), 12);
    assert_eq!(store.accounts().unwrap(), [user]);
    assert_eq!(store.game_list().unwrap(), games);
    assert_eq!(store.setting("clave").unwrap().as_deref(), Some("valor"));
    for table in ["tier_list", "tier_list_tier", "tier_list_entry"] {
        assert_eq!(count(&path, &format!("SELECT COUNT(*) FROM {table}")), 0);
    }
    let fresh = dir.path().join("fresh.db");
    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
}
