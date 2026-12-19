#![allow(clippy::unwrap_used)]
//! Subsets de RetroAchievements: migración 7 → 8, limpieza de los juegos fusionados en su
//! padre y premios por grupo.

use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;

use chrono::{DateTime, Utc};
use logros_model::{
    Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameKey, GameMetadata,
    Platform, Progress, RaAwardKind, RaGameAward, Timestamp, Unlock,
};
use logros_store::{ChangeTopic, GameDetailWrite, GameSummaryRow, SCHEMA_VERSION, Store};
use rusqlite::Connection;

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn key(platform: Platform, id: &str) -> GameKey {
    GameKey {
        platform,
        external_id: id.into(),
    }
}

fn ra(id: &str) -> GameKey {
    key(Platform::RetroAchievements, id)
}

fn game(key: &GameKey, title: &str) -> Game {
    Game {
        key: key.clone(),
        title: title.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn group(key: &GameKey, id: &str, name: &str, is_base: bool) -> AchievementGroup {
    AchievementGroup {
        game: key.clone(),
        group_id: id.into(),
        name: name.into(),
        is_base,
    }
}

fn achievement(key: &GameKey, id: &str, group_id: &str) -> Achievement {
    Achievement {
        key: AchievementKey {
            game: key.clone(),
            external_id: id.into(),
        },
        group_id: group_id.into(),
        name: format!("Logro {id}"),
        description: String::new(),
        icon_url: None,
        tier: None,
        points: Some(5),
        global_rarity_percent: None,
        hidden: false,
        display_order: 0,
    }
}

fn unlock(key: &GameKey, id: &str, at: i64) -> Unlock {
    Unlock {
        achievement: AchievementKey {
            game: key.clone(),
            external_id: id.into(),
        },
        unlocked_at: ts(at),
        hardcore_at: Some(ts(at)),
    }
}

fn award(kind: RaAwardKind, at: i64) -> RaGameAward {
    RaGameAward { kind, at: ts(at) }
}

fn summary(
    key: &GameKey,
    title: &str,
    ra_award: Option<RaGameAward>,
    merged: &[&str],
) -> GameSummaryRow {
    GameSummaryRow {
        game: game(key, title),
        metadata: None,
        ra_award,
        last_activity_at: Some(ts(5_000)),
        counts: Some(Progress::new(1, 10)),
        merged_external_ids: merged.iter().map(|id| (*id).to_owned()).collect(),
    }
}

/// Guarda un detalle de un grupo base con un logro desbloqueado.
fn save_simple_detail(store: &Store, key: &GameKey) {
    let groups = [group(key, BASE_GROUP_ID, "Logros", true)];
    let achievements = [achievement(key, "1", BASE_GROUP_ID)];
    let unlocks = [unlock(key, "1", 1_000)];
    store
        .save_game_detail(&GameDetailWrite {
            game: &game(key, "x"),
            metadata: None,
            groups: &groups,
            achievements: &achievements,
            unlocks: &unlocks,
            synced_at: ts(2_000),
            activity_at: None,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

fn count(conn: &Connection, sql: &str) -> i64 {
    conn.query_row(sql, [], |r| r.get(0)).unwrap()
}

/// Columna de `pragma_table_info`: nombre, tipo, `notnull` y posición en la clave primaria.
type Column = (String, String, i64, i64);

/// Tablas e índices con sus columnas.
fn schema_shape(path: &Path) -> Vec<(String, String, Vec<Column>)> {
    let conn = Connection::open(path).unwrap();
    let mut stmt = conn
        .prepare("SELECT type, name FROM sqlite_master WHERE type IN ('table', 'index') ORDER BY type, name")
        .unwrap();
    let objects: Vec<(String, String)> = stmt
        .query_map([], |r| Ok((r.get(0)?, r.get(1)?)))
        .unwrap()
        .collect::<Result<_, _>>()
        .unwrap();
    objects
        .into_iter()
        .map(|(kind, name)| {
            let mut info = conn
                .prepare(
                    "SELECT name, type, \"notnull\", pk FROM pragma_table_info(?1) ORDER BY cid",
                )
                .unwrap();
            let columns = info
                .query_map([&name], |r| {
                    Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?))
                })
                .unwrap()
                .collect::<Result<_, _>>()
                .unwrap();
            (kind, name, columns)
        })
        .collect()
}

#[test]
fn migrates_v7_adds_group_awards_and_resyncs_ra_details() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let fresh = dir.path().join("fresh.db");
    {
        let store = Store::open(&path).unwrap();
        for k in [ra("1"), key(Platform::Steam, "620")] {
            store
                .save_game_summary(&game(&k, "x"), None, None, None)
                .unwrap();
            save_simple_detail(&store, &k);
        }
    }
    // Vuelve el archivo a la forma de la versión 7.
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "DROP TABLE tier_list_entry;
             DROP TABLE tier_list_tier;
             DROP TABLE tier_list;
             ALTER TABLE achievement_group DROP COLUMN award_kind;
             ALTER TABLE achievement_group DROP COLUMN award_at;
             ALTER TABLE game_art DROP COLUMN search_title;
             PRAGMA user_version = 7;",
        )
        .unwrap();
        assert_eq!(
            count(
                &conn,
                "SELECT COUNT(*) FROM pragma_table_info('achievement_group') WHERE name LIKE 'award_%'"
            ),
            0
        );
    }

    let store = Store::open(&path).unwrap();
    assert_eq!(SCHEMA_VERSION, 12);
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    // RA vuelve a pedir el detalle para descubrir sus subsets; el resto de plataformas no.
    assert_eq!(store.detail_synced_at(&ra("1")).unwrap(), None);
    assert_eq!(
        store
            .detail_synced_at(&key(Platform::Steam, "620"))
            .unwrap(),
        Some(ts(2_000))
    );
    // Los datos ya guardados se conservan.
    assert_eq!(
        store
            .game_detail(&ra("1"))
            .unwrap()
            .unwrap()
            .achievements
            .len(),
        1
    );
    drop(store);

    drop(Store::open(&fresh).unwrap());
    assert_eq!(schema_shape(&path), schema_shape(&fresh));
    let conn = Connection::open(&fresh).unwrap();
    assert_eq!(
        count(
            &conn,
            "SELECT COUNT(*) FROM pragma_table_info('achievement_group') WHERE name IN ('award_kind', 'award_at')"
        ),
        2
    );
}

#[test]
fn merged_subsets_are_removed_when_saving_summaries() {
    let store = Store::open_in_memory().unwrap();
    let parent = ra("515");
    let subset = ra("28036");
    let other = key(Platform::Steam, "28036");

    // Versión anterior: el subset se guardaba como juego independiente con todo su detalle.
    store
        .save_game_summaries(&[summary(
            &subset,
            "Emerald [Subset - Bonus]",
            Some(award(RaAwardKind::Mastered, 9_000)),
            &[],
        )])
        .unwrap();
    save_simple_detail(&store, &subset);
    store.save_art_not_found(&subset, ts(3_000)).unwrap();
    store
        .save_igdb_metadata(&subset, &GameMetadata::default())
        .unwrap();
    // Mismo id en otra plataforma: no se toca.
    store
        .save_game_summary(&game(&other, "Steam"), None, None, None)
        .unwrap();
    save_simple_detail(&store, &other);

    let mut rx = store.subscribe();
    store
        .save_game_summaries(&[summary(
            &parent,
            "Pokémon Emerald",
            Some(award(RaAwardKind::BeatenHardcore, 8_000)),
            &["28036", "515", "404"],
        )])
        .unwrap();
    assert_eq!(
        rx.try_recv(),
        Some(BTreeSet::from([
            ChangeTopic::Games,
            ChangeTopic::Achievements,
            ChangeTopic::GameArt,
        ]))
    );

    let keys: Vec<_> = store
        .game_list()
        .unwrap()
        .into_iter()
        .map(|entry| entry.game.key)
        .collect();
    assert_eq!(keys.len(), 2);
    assert!(keys.contains(&parent) && keys.contains(&other));
    assert_eq!(store.game_detail(&subset).unwrap(), None);
    assert_eq!(store.game_catalog_metadata(&subset, true).unwrap(), None);
    assert_eq!(store.detail_synced_at(&other).unwrap(), Some(ts(2_000)));
    assert_eq!(
        store
            .game_detail(&other)
            .unwrap()
            .unwrap()
            .achievements
            .len(),
        1
    );
    let stats = store.database_stats().unwrap();
    assert_eq!((stats.achievements_total, stats.unlocks_total), (1, 1));
    // El premio del padre es el suyo; el propio id en `merged_external_ids` se ignora.
    assert_eq!(
        store.game_detail(&parent).unwrap().unwrap().ra_award,
        Some(award(RaAwardKind::BeatenHardcore, 8_000))
    );

    // Sin filas que borrar, solo cambia la lista de juegos.
    store
        .save_game_summaries(&[summary(&parent, "Pokémon Emerald", None, &["28036"])])
        .unwrap();
    assert_eq!(rx.try_recv(), Some(BTreeSet::from([ChangeTopic::Games])));
}

#[test]
fn subset_awards_are_saved_and_read_per_group() {
    let store = Store::open_in_memory().unwrap();
    let k = ra("515");
    store
        .save_game_summaries(&[summary(
            &k,
            "Pokémon Emerald",
            Some(award(RaAwardKind::BeatenHardcore, 1_000)),
            &[],
        )])
        .unwrap();
    let groups = [
        group(&k, BASE_GROUP_ID, "Logros", true),
        group(&k, "set:23", "Bonus", false),
        group(&k, "set:21", "Specialty", false),
        group(&k, "set:22", "Exclusive", false),
    ];
    let achievements = [
        achievement(&k, "1", BASE_GROUP_ID),
        achievement(&k, "2101", "set:21"),
        achievement(&k, "2201", "set:22"),
        achievement(&k, "2301", "set:23"),
    ];
    let unlocks = [
        unlock(&k, "1", 1_000),
        unlock(&k, "2101", 2_000),
        unlock(&k, "2301", 3_000),
    ];
    let group_awards = BTreeMap::from([
        ("set:21".to_owned(), award(RaAwardKind::Mastered, 2_000)),
        ("set:23".to_owned(), award(RaAwardKind::Completed, 3_000)),
        // El base nunca toma su premio de aquí ni un grupo inexistente se guarda.
        (
            BASE_GROUP_ID.to_owned(),
            award(RaAwardKind::Mastered, 4_000),
        ),
        ("set:99".to_owned(), award(RaAwardKind::Mastered, 4_000)),
    ]);
    let write = GameDetailWrite {
        game: &game(&k, "Pokémon Emerald"),
        metadata: None,
        groups: &groups,
        achievements: &achievements,
        unlocks: &unlocks,
        synced_at: ts(5_000),
        activity_at: None,
        summary_counts: None,
        summary_earned: None,
        group_awards: &group_awards,
    };
    store.save_game_detail(&write).unwrap();

    let detail = store.game_detail(&k).unwrap().unwrap();
    assert_eq!(
        detail.ra_award,
        Some(award(RaAwardKind::BeatenHardcore, 1_000))
    );
    assert_eq!(
        detail.group_awards,
        BTreeMap::from([
            ("set:21".to_owned(), award(RaAwardKind::Mastered, 2_000)),
            ("set:23".to_owned(), award(RaAwardKind::Completed, 3_000)),
        ])
    );

    let entry = store.game_list().unwrap().remove(0);
    assert_eq!(
        entry.ra_award,
        Some(award(RaAwardKind::BeatenHardcore, 1_000))
    );
    // Ordenados por `group_id`.
    assert_eq!(
        entry.subset_ra_awards,
        [
            award(RaAwardKind::Mastered, 2_000),
            award(RaAwardKind::Completed, 3_000)
        ]
    );
    assert_eq!(entry.dlc, Progress::new(2, 3));
    assert_eq!(entry.dlc_groups, 3);
    assert_eq!(entry.base, Progress::new(1, 1));

    let progress: Vec<_> = store
        .game_group_progress()
        .unwrap()
        .into_iter()
        .map(|g| (g.group_id, g.progress, g.ra_award))
        .collect();
    assert_eq!(
        progress,
        [
            (
                BASE_GROUP_ID.to_owned(),
                Progress::new(1, 1),
                Some(award(RaAwardKind::BeatenHardcore, 1_000))
            ),
            (
                "set:21".to_owned(),
                Progress::new(1, 1),
                Some(award(RaAwardKind::Mastered, 2_000))
            ),
            ("set:22".to_owned(), Progress::new(0, 1), None),
            (
                "set:23".to_owned(),
                Progress::new(1, 1),
                Some(award(RaAwardKind::Completed, 3_000))
            ),
        ]
    );

    // Un nuevo detalle sin premios los borra.
    let empty = BTreeMap::new();
    store
        .save_game_detail(&GameDetailWrite {
            group_awards: &empty,
            ..write
        })
        .unwrap();
    assert!(
        store
            .game_detail(&k)
            .unwrap()
            .unwrap()
            .group_awards
            .is_empty()
    );
    assert!(store.game_list().unwrap()[0].subset_ra_awards.is_empty());
    assert!(
        store
            .game_group_progress()
            .unwrap()
            .iter()
            .filter(|g| !g.is_base)
            .all(|g| g.ra_award.is_none())
    );
}
