#![allow(clippy::unwrap_used)]
//! Proyecciones para estadísticas e instantáneas de perfil (port de las pruebas de
//! almacenamiento de `StatsQueriesTest.kt`; la del motor de sincronización va en `logros-sync`).

use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;

use chrono::{DateTime, Utc};
use logros_model::{
    Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameKey, Platform, Tier,
    Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};
use logros_store::{GameDetailWrite, ProfileSnapshot, Store};
use rusqlite::Connection;

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn t1() -> Timestamp {
    ts(1_000_000)
}

fn t2() -> Timestamp {
    ts(2_000_000)
}

fn t3() -> Timestamp {
    ts(3_000_000)
}

fn game_key(platform: Platform, id: &str) -> GameKey {
    GameKey {
        platform,
        external_id: id.into(),
    }
}

fn achievement(
    game: &GameKey,
    id: &str,
    name: &str,
    tier: Option<Tier>,
    points: Option<i32>,
    rarity: Option<f64>,
    display_order: i32,
) -> Achievement {
    Achievement {
        key: AchievementKey {
            game: game.clone(),
            external_id: id.into(),
        },
        group_id: BASE_GROUP_ID.into(),
        name: name.into(),
        description: "desc".into(),
        icon_url: None,
        tier,
        points,
        global_rarity_percent: rarity,
        hidden: false,
        display_order,
    }
}

fn game(key: &GameKey, title: &str, sub_platform: &str) -> Game {
    Game {
        key: key.clone(),
        title: title.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: Some(sub_platform.into()),
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn save_detail(
    store: &Store,
    game: &Game,
    achievements: &[Achievement],
    unlocks: &[Unlock],
    synced_at: Timestamp,
    activity_at: Timestamp,
) {
    let groups = [AchievementGroup {
        game: game.key.clone(),
        group_id: BASE_GROUP_ID.into(),
        name: "Base".into(),
        is_base: true,
    }];
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game,
            groups: &groups,
            achievements,
            unlocks,
            synced_at,
            activity_at: Some(activity_at),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

#[test]
fn observe_unlock_stats_includes_dated_and_undated_filters_by_platform_and_preserves_fields() {
    let store = Store::open_in_memory().unwrap();
    let psn_game = game_key(Platform::Psn, "psn-1");
    let ra_game = game_key(Platform::RetroAchievements, "ra-1");

    let psn_a1 = achievement(
        &psn_game,
        "t1",
        "Platino",
        Some(Tier::Platinum),
        None,
        Some(2.4),
        1,
    );
    let psn_a2 = achievement(
        &psn_game,
        "t2",
        "Sin fecha",
        Some(Tier::Bronze),
        None,
        None,
        2,
    );
    save_detail(
        &store,
        &game(&psn_game, "Astro Bot", "PS5"),
        &[psn_a1.clone(), psn_a2.clone()],
        &[
            Unlock {
                achievement: psn_a1.key.clone(),
                unlocked_at: t1(),
                hardcore_at: None,
            },
            Unlock {
                achievement: psn_a2.key.clone(),
                unlocked_at: UNKNOWN_UNLOCK_TIME,
                hardcore_at: None,
            },
        ],
        t2(),
        t1(),
    );

    let ra_a1 = achievement(&ra_game, "a1", "Jefe final", None, Some(50), Some(12.5), 1);
    save_detail(
        &store,
        &game(&ra_game, "Super Metroid", "SNES"),
        std::slice::from_ref(&ra_a1),
        &[Unlock {
            achievement: ra_a1.key.clone(),
            unlocked_at: t2(),
            hardcore_at: Some(t2()),
        }],
        t3(),
        t2(),
    );

    let all: BTreeMap<_, _> = store
        .unlock_stats(None)
        .unwrap()
        .into_iter()
        .map(|row| (row.key.clone(), row))
        .collect();
    assert_eq!(all.len(), 3);

    let row_psn1 = &all[&psn_a1.key];
    assert_eq!(row_psn1.game_title, "Astro Bot");
    assert_eq!(row_psn1.achievement_name, "Platino");
    assert_eq!(row_psn1.tier, Some(Tier::Platinum));
    assert_eq!(row_psn1.points, None);
    assert_eq!(row_psn1.global_rarity_percent, Some(2.4));
    assert_eq!(row_psn1.unlocked_at, t1());
    assert_eq!(row_psn1.hardcore_at, None);

    let row_psn2 = &all[&psn_a2.key];
    assert_eq!(row_psn2.unlocked_at, UNKNOWN_UNLOCK_TIME);
    assert_eq!(row_psn2.global_rarity_percent, None);

    let row_ra = &all[&ra_a1.key];
    assert_eq!(row_ra.game_title, "Super Metroid");
    assert_eq!(row_ra.points, Some(50));
    assert_eq!(row_ra.global_rarity_percent, Some(12.5));
    assert_eq!(row_ra.hardcore_at, Some(t2()));

    let only_psn = store.unlock_stats(Some(Platform::Psn)).unwrap();
    assert_eq!(
        only_psn.into_iter().map(|r| r.key).collect::<BTreeSet<_>>(),
        BTreeSet::from([psn_a1.key.clone(), psn_a2.key.clone()])
    );

    let only_ra = store
        .unlock_stats(Some(Platform::RetroAchievements))
        .unwrap();
    assert_eq!(
        only_ra.into_iter().map(|r| r.key).collect::<Vec<_>>(),
        [ra_a1.key]
    );
}

#[test]
fn profile_snapshot_inserts_only_on_change_and_clears_with_platform() {
    let store = Store::open_in_memory().unwrap();
    let s1 = ProfileSnapshot {
        platform: Platform::Psn,
        at: t1(),
        games_count: 10,
        completed_count: 3,
        unlocks_count: 120,
        mean_completion: Some(50.0),
        native_level: Some(300),
        native_points: None,
    };
    store.save_profile_snapshot_if_changed(&s1).unwrap();
    assert_eq!(
        store.profile_snapshots(Some(Platform::Psn)).unwrap(),
        std::slice::from_ref(&s1)
    );

    // Mismos valores con distinta marca de tiempo o cambio de mean_completion < 0.05 -> se ignora.
    store
        .save_profile_snapshot_if_changed(&ProfileSnapshot {
            at: t2(),
            mean_completion: Some(50.04),
            ..s1.clone()
        })
        .unwrap();
    assert_eq!(
        store.profile_snapshots(Some(Platform::Psn)).unwrap(),
        std::slice::from_ref(&s1)
    );

    // Cambio en mean_completion >= 0.05 -> se inserta.
    let s2 = ProfileSnapshot {
        at: t2(),
        mean_completion: Some(50.05),
        ..s1.clone()
    };
    store.save_profile_snapshot_if_changed(&s2).unwrap();
    assert_eq!(
        store.profile_snapshots(Some(Platform::Psn)).unwrap(),
        [s1.clone(), s2.clone()]
    );

    // Cambio en unlocks_count -> se inserta.
    let s3 = ProfileSnapshot {
        at: t3(),
        unlocks_count: 121,
        ..s2.clone()
    };
    store.save_profile_snapshot_if_changed(&s3).unwrap();
    assert_eq!(
        store.profile_snapshots(Some(Platform::Psn)).unwrap(),
        [s1, s2, s3]
    );

    // Otra plataforma no interfiere y clear_platform borra solo la indicada.
    let steam = ProfileSnapshot {
        platform: Platform::Steam,
        at: t1(),
        games_count: 5,
        completed_count: 1,
        unlocks_count: 40,
        mean_completion: Some(60.0),
        native_level: Some(12),
        native_points: Some(900),
    };
    store.save_profile_snapshot_if_changed(&steam).unwrap();
    assert_eq!(store.profile_snapshots(None).unwrap().len(), 4);

    store.clear_platform(Platform::Psn).unwrap();
    assert!(
        store
            .profile_snapshots(Some(Platform::Psn))
            .unwrap()
            .is_empty()
    );
    assert_eq!(
        store.profile_snapshots(Some(Platform::Steam)).unwrap(),
        [steam]
    );
}

fn count(path: &Path, sql: &str) -> i64 {
    Connection::open(path)
        .unwrap()
        .query_row(sql, [], |r| r.get(0))
        .unwrap()
}

#[test]
fn migration_from_version_5_adds_indexes_and_profile_snapshot_keeping_data() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    std::fs::copy(
        Path::new(env!("CARGO_MANIFEST_DIR")).join("../../fixtures/db/5.db"),
        &path,
    )
    .unwrap();
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 5;
             INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('PSN', 'p1', 'ana', NULL, '{}');",
        )
        .unwrap();
    }
    let _store = Store::open(&path).unwrap();
    assert_eq!(
        count(&path, "PRAGMA user_version"),
        i64::from(logros_store::SCHEMA_VERSION)
    );
    assert_eq!(count(&path, "SELECT COUNT(*) FROM account"), 1);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'profile_snapshot'"
        ),
        1
    );
    for index in [
        "idx_unlock_unlocked_at",
        "idx_unlock_platform_unlocked_at",
        "idx_achievement_platform_game",
    ] {
        assert_eq!(
            count(
                &path,
                &format!(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = '{index}'"
                )
            ),
            1,
            "falta el índice {index}"
        );
    }
}
