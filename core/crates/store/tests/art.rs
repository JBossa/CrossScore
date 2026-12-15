#![allow(clippy::unwrap_used)]
//! Arte por juego y reglas de reintento (port de `SqlGameArtRepositoryTest.kt`).

use std::collections::{BTreeMap, BTreeSet};
use std::path::{Path, PathBuf};

use chrono::{DateTime, TimeDelta, Utc};
use logros_model::{Game, GameArt, GameKey, Platform, Timestamp};
use logros_store::{ART_RETRY_NOT_FOUND, ChangeTopic, SCHEMA_VERSION, Store};
use rusqlite::Connection;
use tempfile::TempDir;

fn now() -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(1_800_000_000_000).unwrap()
}

fn days(n: i64) -> TimeDelta {
    TimeDelta::days(n)
}

fn hours(n: i64) -> TimeDelta {
    TimeDelta::hours(n)
}

fn game(platform: Platform, id: &str) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        title: format!("Juego {id}"),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn some_art() -> GameArt {
    GameArt {
        sgdb_id: Some(7),
        hero_url: Some("h".into()),
        logo_url: Some("l".into()),
        portrait_url: Some("p".into()),
        portrait_thumb_url: Some("pt".into()),
    }
}

fn needing_ids(store: &Store, at: Timestamp, limit: i32) -> Vec<String> {
    store
        .games_needing_art(at, ART_RETRY_NOT_FOUND, limit)
        .unwrap()
        .into_iter()
        .map(|g| g.key.external_id)
        .collect()
}

#[test]
fn saved_art_is_observed() {
    let store = Store::open_in_memory().unwrap();
    let g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    assert!(store.found_art().unwrap().is_empty());
    store.save_art_found(&g.key, &some_art(), now()).unwrap();
    assert_eq!(
        store.found_art().unwrap(),
        BTreeMap::from([(g.key.clone(), some_art())])
    );
    store
        .save_art_not_found(&game(Platform::Steam, "2").key, now())
        .unwrap();
    assert_eq!(
        store
            .found_art()
            .unwrap()
            .into_keys()
            .collect::<BTreeSet<_>>(),
        BTreeSet::from([g.key])
    );
}

#[test]
fn needing_art_orders_by_activity_and_limits() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(
            &game(Platform::Steam, "old"),
            None,
            Some(now() - days(30)),
            None,
        )
        .unwrap();
    store
        .save_game_summary(
            &game(Platform::Steam, "new"),
            None,
            Some(now() - days(1)),
            None,
        )
        .unwrap();
    store
        .save_game_summary(
            &game(Platform::Steam, "mid"),
            None,
            Some(now() - days(10)),
            None,
        )
        .unwrap();
    store
        .save_game_summary(&game(Platform::Steam, "none"), None, None, None)
        .unwrap();
    assert_eq!(needing_ids(&store, now(), 2), ["new", "mid"]);
    assert_eq!(
        needing_ids(&store, now(), 10),
        ["new", "mid", "old", "none"]
    );
}

#[test]
fn not_found_is_retried_after_30_days() {
    let store = Store::open_in_memory().unwrap();
    let recent = game(Platform::Steam, "recent");
    let stale = game(Platform::Steam, "stale");
    store.save_game_summary(&recent, None, None, None).unwrap();
    store.save_game_summary(&stale, None, None, None).unwrap();
    store
        .save_art_not_found(&recent.key, now() - days(10))
        .unwrap();
    store
        .save_art_not_found(&stale.key, now() - days(31))
        .unwrap();
    assert_eq!(needing_ids(&store, now(), 10), ["stale"]);
}

/// Un fallo puntual no es un «no encontrado»: se reintenta al día siguiente, no a los 30 días.
#[test]
fn failure_is_retried_after_one_day_while_not_found_waits_30() {
    let store = Store::open_in_memory().unwrap();
    let failed = game(Platform::Steam, "failed");
    let missing = game(Platform::Steam, "missing");
    store.save_game_summary(&failed, None, None, None).unwrap();
    store.save_game_summary(&missing, None, None, None).unwrap();
    store.save_art_failed(&failed.key, now()).unwrap();
    store.save_art_not_found(&missing.key, now()).unwrap();
    assert!(needing_ids(&store, now(), 10).is_empty());
    assert!(needing_ids(&store, now() + hours(23), 10).is_empty());
    assert_eq!(needing_ids(&store, now() + hours(25), 10), ["failed"]);
    assert_eq!(
        needing_ids(&store, now() + days(31), 10)
            .into_iter()
            .collect::<BTreeSet<_>>(),
        BTreeSet::from(["failed".to_owned(), "missing".to_owned()])
    );
    assert!(store.found_art().unwrap().is_empty());
}

/// Un «no encontrado» viejo que se vuelve a buscar y ahora sí está se guarda como encontrado y ya no se reintenta.
#[test]
fn not_found_then_found_is_updated() {
    let store = Store::open_in_memory().unwrap();
    let g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    store.save_art_not_found(&g.key, now() - days(31)).unwrap();
    assert_eq!(
        store
            .games_needing_art(now(), ART_RETRY_NOT_FOUND, 10)
            .unwrap()
            .into_iter()
            .map(|g| g.key)
            .collect::<Vec<_>>(),
        std::slice::from_ref(&g.key)
    );
    store.save_art_found(&g.key, &some_art(), now()).unwrap();
    assert_eq!(
        store.found_art().unwrap(),
        BTreeMap::from([(g.key.clone(), some_art())])
    );
    assert!(needing_ids(&store, now() + days(400), 10).is_empty());
}

#[test]
fn found_is_never_retried() {
    let store = Store::open_in_memory().unwrap();
    let g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    store
        .save_art_found(&g.key, &some_art(), now() - days(400))
        .unwrap();
    assert!(needing_ids(&store, now(), 10).is_empty());
}

#[test]
fn game_needing_art_checks_the_key_and_current_retry_state() {
    let store = Store::open_in_memory().unwrap();
    let mut g = game(Platform::Psn, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    let pending = |at| {
        store
            .game_needing_art(&g.key, at, ART_RETRY_NOT_FOUND)
            .unwrap()
    };

    assert_eq!(pending(now()).as_ref(), Some(&g));
    store.save_art_found(&g.key, &some_art(), now()).unwrap();
    assert_eq!(pending(now() + days(31)), None);

    store.save_art_not_found(&g.key, now()).unwrap();
    let retry_at = now() + days(30);
    assert_eq!(pending(retry_at), None);
    assert_eq!(
        pending(retry_at + TimeDelta::milliseconds(1)).as_ref(),
        Some(&g)
    );

    store
        .set_art_search_title(&g.key, Some("Ficha manual"))
        .unwrap();
    g.title = "Ficha manual".into();
    let epoch = DateTime::<Utc>::from_timestamp_millis(0).unwrap();
    assert_eq!(pending(epoch).as_ref(), Some(&g));
    assert_eq!(
        store
            .game_needing_art(&game(Platform::Steam, "1").key, now(), ART_RETRY_NOT_FOUND)
            .unwrap(),
        None
    );
}

#[test]
fn search_title_replaces_title_in_art_queue() {
    let store = Store::open_in_memory().unwrap();
    let mut g = Game {
        cover_url: Some("cover".into()),
        icon_url: Some("icon".into()),
        sub_platform: Some("PS5".into()),
        last_played_at: Some(now()),
        playtime_minutes: Some(60),
        ..game(Platform::Psn, "1")
    };
    store.save_game_summary(&g, None, None, None).unwrap();
    assert_eq!(store.game_for_art(&g.key).unwrap().as_ref(), Some(&g));

    store
        .set_art_search_title(&g.key, Some("  Rise of the Ronin "))
        .unwrap();

    g.title = "Rise of the Ronin".into();
    assert_eq!(
        store
            .games_needing_art(now(), ART_RETRY_NOT_FOUND, 10)
            .unwrap(),
        std::slice::from_ref(&g)
    );
    assert_eq!(store.game_for_art(&g.key).unwrap().as_ref(), Some(&g));
    assert_eq!(
        store.game_detail(&g.key).unwrap().unwrap().game.title,
        "Juego 1"
    );
}

#[test]
fn set_search_title_clears_found_art_and_makes_it_pending() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    store.save_art_found(&g.key, &some_art(), now()).unwrap();
    let mut changes = store.subscribe();

    store.set_art_search_title(&g.key, Some("X")).unwrap();

    assert_eq!(
        changes.try_recv(),
        Some(BTreeSet::from([ChangeTopic::GameArt]))
    );
    assert!(!store.found_art().unwrap().contains_key(&g.key));
    assert_eq!(needing_ids(&store, now(), 10), ["1"]);
    assert_eq!(needing_ids(&store, DateTime::<Utc>::UNIX_EPOCH, 10), ["1"]);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM game_art WHERE search_title = 'X' AND found = 0 AND fetched_at = 0
             AND sgdb_id IS NULL AND hero_url IS NULL AND logo_url IS NULL
             AND portrait_url IS NULL AND portrait_thumb_url IS NULL"
        ),
        1
    );
}

#[test]
fn saving_art_keeps_search_title() {
    let store = Store::open_in_memory().unwrap();
    let mut g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();
    store.set_art_search_title(&g.key, Some("X")).unwrap();
    g.title = "X".into();

    store.save_art_not_found(&g.key, now()).unwrap();
    let retry_at = now() + days(31);
    assert_eq!(
        store
            .games_needing_art(retry_at, ART_RETRY_NOT_FOUND, 10)
            .unwrap(),
        std::slice::from_ref(&g)
    );

    store.save_art_found(&g.key, &some_art(), retry_at).unwrap();
    assert_eq!(store.game_for_art(&g.key).unwrap().as_ref(), Some(&g));
    store.save_art_failed(&g.key, retry_at).unwrap();
    assert_eq!(
        store
            .games_needing_art(retry_at + hours(25), ART_RETRY_NOT_FOUND, 10)
            .unwrap(),
        [g]
    );
}

#[test]
fn blank_search_title_falls_back_to_platform_title() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let g = game(Platform::Steam, "1");
    store.save_game_summary(&g, None, None, None).unwrap();

    for title in [Some("   "), None] {
        store.set_art_search_title(&g.key, Some("X")).unwrap();
        store.save_art_found(&g.key, &some_art(), now()).unwrap();
        store.set_art_search_title(&g.key, title).unwrap();

        assert_eq!(store.game_for_art(&g.key).unwrap().as_ref(), Some(&g));
        assert_eq!(
            store
                .games_needing_art(now(), ART_RETRY_NOT_FOUND, 10)
                .unwrap(),
            std::slice::from_ref(&g)
        );
        assert_eq!(
            count(
                &path,
                "SELECT COUNT(*) FROM game_art WHERE search_title IS NULL"
            ),
            1
        );
    }
}

#[test]
fn game_for_art_is_none_for_unknown_game() {
    let store = Store::open_in_memory().unwrap();
    let g = game(Platform::Steam, "1");
    store.set_art_search_title(&g.key, Some("X")).unwrap();
    assert_eq!(store.game_for_art(&g.key).unwrap(), None);
}

#[test]
fn clear_platform_removes_its_art() {
    let store = Store::open_in_memory().unwrap();
    let psn = game(Platform::Psn, "a");
    let steam = game(Platform::Steam, "b");
    store.save_game_summary(&psn, None, None, None).unwrap();
    store.save_game_summary(&steam, None, None, None).unwrap();
    store.save_art_found(&psn.key, &some_art(), now()).unwrap();
    store
        .save_art_found(&steam.key, &some_art(), now())
        .unwrap();
    store.clear_platform(Platform::Psn).unwrap();
    assert_eq!(
        store
            .found_art()
            .unwrap()
            .into_keys()
            .collect::<BTreeSet<_>>(),
        BTreeSet::from([steam.key])
    );
}

/// Copia el snapshot `<version>.db` de SQLDelight a un archivo temporal.
fn snapshot(version: u32) -> (TempDir, PathBuf) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    std::fs::copy(
        Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../fixtures/db")
            .join(format!("{version}.db")),
        &path,
    )
    .unwrap();
    (dir, path)
}

fn count(path: &Path, sql: &str) -> i64 {
    Connection::open(path)
        .unwrap()
        .query_row(sql, [], |r| r.get(0))
        .unwrap()
}

#[test]
fn migration_from_version_3_keeps_data() {
    let (_dir, path) = snapshot(3);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 3;
             INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('STEAM', '1', 'ana', NULL, '{}');
             INSERT INTO app_setting(key, value) VALUES ('k', 'v');",
        )
        .unwrap();
    }
    let _store = Store::open(&path).unwrap();
    assert_eq!(SCHEMA_VERSION, 9);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'game_art'"
        ),
        1
    );
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM pragma_table_info('game_art') WHERE name = 'portrait_thumb_url'"
        ),
        1
    );
    assert_eq!(count(&path, "SELECT COUNT(*) FROM account"), 1);
    assert_eq!(count(&path, "SELECT COUNT(*) FROM app_setting"), 1);
}

/// v4 (game_art sin miniatura, como la dejó la primera versión de esta rama) → v5: las filas de arte se conservan.
#[test]
fn migration_from_version_4_keeps_art_rows() {
    let (_dir, path) = snapshot(4);
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 4;
             INSERT INTO game_art(platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, fetched_at, found) \
             VALUES ('STEAM', '620', 9, 'h', 'l', 'p', 1, 1), ('PSN', 'x', NULL, NULL, NULL, NULL, 2, 0);",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(
        count(&path, "PRAGMA user_version"),
        i64::from(SCHEMA_VERSION)
    );
    assert_eq!(count(&path, "SELECT COUNT(*) FROM game_art"), 2);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM game_art WHERE found = 0 AND platform = 'PSN'"
        ),
        1
    );
    let steam = GameKey {
        platform: Platform::Steam,
        external_id: "620".into(),
    };
    assert_eq!(
        store.found_art().unwrap(),
        BTreeMap::from([(
            steam.clone(),
            GameArt {
                sgdb_id: Some(9),
                hero_url: Some("h".into()),
                logo_url: Some("l".into()),
                portrait_url: Some("p".into()),
                portrait_thumb_url: None,
            }
        )])
    );
    store.save_art_found(&steam, &some_art(), now()).unwrap();
    assert_eq!(
        store.found_art().unwrap(),
        BTreeMap::from([(steam, some_art())])
    );
}

#[test]
fn migration_8_to_9_keeps_art_rows() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "CREATE TABLE game_art (
                 platform TEXT NOT NULL,
                 game_id TEXT NOT NULL,
                 sgdb_id INTEGER,
                 hero_url TEXT,
                 logo_url TEXT,
                 portrait_url TEXT,
                 fetched_at INTEGER NOT NULL,
                 found INTEGER NOT NULL,
                 portrait_thumb_url TEXT,
                 PRIMARY KEY (platform, game_id)
             );
             INSERT INTO game_art VALUES ('STEAM', '1', 7, 'h', 'l', 'p', 1, 1, 'pt');
             PRAGMA user_version = 8;",
        )
        .unwrap();
    }

    let store = Store::open(&path).unwrap();
    assert_eq!(
        store.found_art().unwrap(),
        BTreeMap::from([(game(Platform::Steam, "1").key, some_art())])
    );
    assert_eq!(count(&path, "PRAGMA user_version"), 9);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM game_art WHERE search_title IS NULL"
        ),
        1
    );
}
