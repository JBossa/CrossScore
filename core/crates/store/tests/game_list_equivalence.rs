#![allow(clippy::unwrap_used, clippy::expect_used)]
//! Pruebas de equivalencia exacta para [`Store::game_list`].
//!
//! Usa la consulta con subconsultas correlacionadas como referencia
//! (`SELECT_GAME_LIST_REFERENCE`) y calcula la actividad efectiva en Rust.
//! Verifica fila a fila la implementación optimizada tanto sobre un conjunto
//! sintético variado como sobre todos los casos borde.

use std::collections::BTreeMap;

use chrono::{DateTime, Utc};
use logros_model::{
    BASE_GROUP_ID, Game, GameKey, Platform, Progress, RaAwardKind, RaGameAward, Tier, Timestamp,
};
use logros_store::{GameListEntry, Store};
use rusqlite::{Connection, params};
use tempfile::tempdir;

/// Consulta de referencia con subconsultas correlacionadas para las pruebas de equivalencia.
const SELECT_GAME_LIST_REFERENCE: &str = r#"
SELECT
    g.platform, g.external_id, g.title, g.cover_url, g.icon_url, g.sub_platform,
    g.last_played_at, g.playtime_minutes, g.last_activity_at,
    g.detail_synced_at, g.summary_earned, g.summary_total,
    r.kind AS award_kind, r.at AS award_at,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1) AS base_total,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1) AS base_earned,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 0) AS dlc_total,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 0) AS dlc_earned,
    (SELECT COUNT(*) FROM achievement_group ag
        WHERE ag.platform = g.platform AND ag.game_id = g.external_id AND ag.is_base = 0) AS dlc_groups,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1 AND a.tier = 'PLATINUM') AS base_platinum,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1 AND a.tier = 'GOLD') AS base_gold,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1 AND a.tier = 'SILVER') AS base_silver,
    (SELECT COUNT(*) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1 AND a.tier = 'BRONZE') AS base_bronze,
    (SELECT COUNT(a.points) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1) AS base_points_known,
    (SELECT COALESCE(SUM(a.points), 0) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1) AS base_points_total,
    (SELECT COALESCE(SUM(a.points), 0) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1) AS base_points_earned,
    (SELECT MIN(u.unlocked_at) FROM achievement a
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND a.tier = 'PLATINUM' AND u.unlocked_at > 0) AS platinum_at,
    (SELECT MIN(u.unlocked_at) FROM unlock u
        WHERE u.platform = g.platform AND u.game_id = g.external_id AND u.unlocked_at > 0) AS first_unlock_at,
    (SELECT MAX(u.unlocked_at) FROM achievement a
        JOIN achievement_group ag ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND ag.is_base = 1 AND u.unlocked_at > 0) AS last_base_unlock_at,
    (SELECT MAX(u.unlocked_at) FROM unlock u
        WHERE u.platform = g.platform AND u.game_id = g.external_id AND u.unlocked_at > 0) AS last_unlock_at,
    (SELECT COUNT(*) FROM achievement a
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND a.global_rarity_percent < 10) AS rare_earned,
    (SELECT AVG(a.global_rarity_percent) FROM achievement a
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND a.global_rarity_percent IS NOT NULL) AS mean_rarity
FROM game g
LEFT JOIN ra_award r ON r.platform = g.platform AND r.game_id = g.external_id
"#;

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn opt_ts(ms: Option<i64>) -> Option<Timestamp> {
    ms.map(ts)
}

fn query_game_list_reference(conn: &Connection) -> Vec<GameListEntry> {
    let mut stmt = conn.prepare(SELECT_GAME_LIST_REFERENCE).unwrap();
    let rows = stmt
        .query_map([], |r| {
            let platform_s: String = r.get(0)?;
            let external_id: String = r.get(1)?;
            let title: String = r.get(2)?;
            let cover_url: Option<String> = r.get(3)?;
            let icon_url: Option<String> = r.get(4)?;
            let sub_platform: Option<String> = r.get(5)?;
            let last_played_at: Option<i64> = r.get(6)?;
            let playtime_minutes: Option<i64> = r.get(7)?;
            let last_activity_at: Option<i64> = r.get(8)?;
            let detail_synced_at: Option<i64> = r.get(9)?;
            let summary_earned: Option<i64> = r.get(10)?;
            let summary_total: Option<i64> = r.get(11)?;
            let award_kind: Option<String> = r.get(12)?;
            let award_at: Option<i64> = r.get(13)?;
            let base_total: i64 = r.get(14)?;
            let base_earned: i64 = r.get(15)?;
            let dlc_total: i64 = r.get(16)?;
            let dlc_earned: i64 = r.get(17)?;
            let dlc_groups: i64 = r.get(18)?;
            let base_platinum: i64 = r.get(19)?;
            let base_gold: i64 = r.get(20)?;
            let base_silver: i64 = r.get(21)?;
            let base_bronze: i64 = r.get(22)?;
            let base_points_known: i64 = r.get(23)?;
            let base_points_total: i64 = r.get(24)?;
            let base_points_earned: i64 = r.get(25)?;
            let platinum_at: Option<i64> = r.get(26)?;
            let first_unlock_at: Option<i64> = r.get(27)?;
            let last_base_unlock_at: Option<i64> = r.get(28)?;
            let last_unlock_at: Option<i64> = r.get(29)?;
            let rare_earned: i64 = r.get(30)?;
            let mean_rarity: Option<f64> = r.get(31)?;

            let has_detail = detail_synced_at.is_some();
            let mut earned_by_tier = BTreeMap::new();
            if base_platinum > 0 {
                earned_by_tier.insert(Tier::Platinum, i32::try_from(base_platinum).unwrap());
            }
            if base_gold > 0 {
                earned_by_tier.insert(Tier::Gold, i32::try_from(base_gold).unwrap());
            }
            if base_silver > 0 {
                earned_by_tier.insert(Tier::Silver, i32::try_from(base_silver).unwrap());
            }
            if base_bronze > 0 {
                earned_by_tier.insert(Tier::Bronze, i32::try_from(base_bronze).unwrap());
            }

            let base = if has_detail {
                Progress::new(
                    i32::try_from(base_earned).unwrap(),
                    i32::try_from(base_total).unwrap(),
                )
            } else {
                Progress::new(
                    i32::try_from(summary_earned.unwrap_or(0)).unwrap(),
                    i32::try_from(summary_total.unwrap_or(0)).unwrap(),
                )
            };

            let points = if base_points_known > 0 {
                Some(Progress::new(
                    i32::try_from(base_points_earned).unwrap(),
                    i32::try_from(base_points_total).unwrap(),
                ))
            } else {
                None
            };

            let ra_award = match (award_kind, award_at) {
                (Some(kind), Some(at)) => Some(RaGameAward {
                    kind: kind.parse().unwrap(),
                    at: ts(at),
                }),
                _ => None,
            };

            Ok(GameListEntry {
                game: Game {
                    key: GameKey {
                        platform: platform_s.parse().unwrap(),
                        external_id,
                    },
                    title,
                    cover_url,
                    icon_url,
                    sub_platform,
                    last_played_at: opt_ts(last_played_at),
                    playtime_minutes: playtime_minutes.map(|v| i32::try_from(v).unwrap()),
                },
                has_detail,
                base,
                dlc: Progress::new(
                    i32::try_from(dlc_earned).unwrap(),
                    i32::try_from(dlc_total).unwrap(),
                ),
                dlc_groups: i32::try_from(dlc_groups).unwrap(),
                earned_by_tier,
                points,
                platinum_at: opt_ts(platinum_at),
                first_unlock_at: opt_ts(first_unlock_at),
                last_base_unlock_at: opt_ts(last_base_unlock_at),
                last_unlock_at: opt_ts(last_unlock_at),
                ra_award,
                // La consulta de referencia no lee los premios de los subsets.
                subset_ra_awards: Vec::new(),
                last_activity_at: opt_ts(last_activity_at.max(last_unlock_at)),
                rare_earned: i32::try_from(rare_earned).unwrap(),
                mean_rarity,
            })
        })
        .unwrap();

    let mut entries = rows.collect::<Result<Vec<_>, _>>().unwrap();
    entries.sort_by(|a, b| {
        b.last_activity_at
            .cmp(&a.last_activity_at)
            .then_with(|| a.game.title.cmp(&b.game.title))
    });
    entries
}

fn assert_game_lists_equivalent(actual: &[GameListEntry], expected: &[GameListEntry]) {
    assert_eq!(
        actual.len(),
        expected.len(),
        "distinto número de filas en game_list"
    );
    for (idx, (a, e)) in actual.iter().zip(expected.iter()).enumerate() {
        assert_eq!(
            a.game, e.game,
            "fila {idx} ({:?}): distinto game",
            e.game.key
        );
        assert_eq!(
            a.has_detail, e.has_detail,
            "fila {idx} ({:?}): distinto has_detail",
            e.game.key
        );
        assert_eq!(
            a.base, e.base,
            "fila {idx} ({:?}): distinto base",
            e.game.key
        );
        assert_eq!(a.dlc, e.dlc, "fila {idx} ({:?}): distinto dlc", e.game.key);
        assert_eq!(
            a.dlc_groups, e.dlc_groups,
            "fila {idx} ({:?}): distinto dlc_groups",
            e.game.key
        );
        assert_eq!(
            a.earned_by_tier, e.earned_by_tier,
            "fila {idx} ({:?}): distinto earned_by_tier",
            e.game.key
        );
        assert_eq!(
            a.points, e.points,
            "fila {idx} ({:?}): distinto points",
            e.game.key
        );
        assert_eq!(
            a.platinum_at, e.platinum_at,
            "fila {idx} ({:?}): distinto platinum_at",
            e.game.key
        );
        assert_eq!(
            a.first_unlock_at, e.first_unlock_at,
            "fila {idx} ({:?}): distinto first_unlock_at",
            e.game.key
        );
        assert_eq!(
            a.last_base_unlock_at, e.last_base_unlock_at,
            "fila {idx} ({:?}): distinto last_base_unlock_at",
            e.game.key
        );
        assert_eq!(
            a.last_unlock_at, e.last_unlock_at,
            "fila {idx} ({:?}): distinto last_unlock_at",
            e.game.key
        );
        assert_eq!(
            a.ra_award, e.ra_award,
            "fila {idx} ({:?}): distinto ra_award",
            e.game.key
        );
        assert_eq!(
            a.last_activity_at, e.last_activity_at,
            "fila {idx} ({:?}): distinto last_activity_at",
            e.game.key
        );
        assert_eq!(
            a.rare_earned, e.rare_earned,
            "fila {idx} ({:?}): distinto rare_earned",
            e.game.key
        );
        match (a.mean_rarity, e.mean_rarity) {
            (None, None) => {}
            (Some(av), Some(ev)) => {
                assert_eq!(
                    av.to_bits(),
                    ev.to_bits(),
                    "fila {idx} ({:?}): distinto mean_rarity (actual={av:?}, expected={ev:?})",
                    e.game.key
                );
            }
            (av, ev) => panic!(
                "fila {idx} ({:?}): distinto mean_rarity (actual={av:?}, expected={ev:?})",
                e.game.key
            ),
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn insert_game_row(
    conn: &Connection,
    platform: Platform,
    external_id: &str,
    title: &str,
    sub_platform: Option<&str>,
    last_played_at: Option<i64>,
    playtime_minutes: Option<i64>,
    last_activity_at: Option<i64>,
    summary_earned: Option<i64>,
    summary_total: Option<i64>,
    detail_synced_at: Option<i64>,
) {
    conn.execute(
        "INSERT INTO game(\
             platform, external_id, title, cover_url, icon_url, sub_platform, \
             last_played_at, playtime_minutes, last_activity_at, \
             summary_earned, summary_total, detail_synced_at, detail_activity_at, \
             detail_earned, detail_total\
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)",
        params![
            platform.as_str(),
            external_id,
            title,
            Some(format!("https://example.invalid/cover/{external_id}.jpg")),
            Some(format!("https://example.invalid/icon/{external_id}.png")),
            sub_platform,
            last_played_at,
            playtime_minutes,
            last_activity_at,
            summary_earned,
            summary_total,
            detail_synced_at,
            last_activity_at,
            summary_earned,
            summary_total,
        ],
    )
    .unwrap();
}

fn insert_group_row(
    conn: &Connection,
    platform: Platform,
    game_id: &str,
    group_id: &str,
    name: &str,
    is_base: i64,
) {
    conn.execute(
        "INSERT INTO achievement_group(platform, game_id, group_id, name, is_base) \
         VALUES (?1, ?2, ?3, ?4, ?5)",
        params![platform.as_str(), game_id, group_id, name, is_base],
    )
    .unwrap();
}

#[allow(clippy::too_many_arguments)]
fn insert_ach_row(
    conn: &Connection,
    platform: Platform,
    game_id: &str,
    external_id: &str,
    group_id: &str,
    tier: Option<Tier>,
    points: Option<i64>,
    rarity: Option<f64>,
    display_order: i64,
) {
    conn.execute(
        "INSERT INTO achievement(\
             platform, game_id, external_id, group_id, name, description, \
             icon_url, tier, points, global_rarity_percent, hidden, display_order\
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)",
        params![
            platform.as_str(),
            game_id,
            external_id,
            group_id,
            format!("Ach {external_id}"),
            "desc",
            Option::<String>::None,
            tier.map(|t| t.as_str()),
            points,
            rarity,
            0_i64,
            display_order,
        ],
    )
    .unwrap();
}

fn insert_unlock_row(
    conn: &Connection,
    platform: Platform,
    game_id: &str,
    achievement_id: &str,
    unlocked_at: i64,
    hardcore_at: Option<i64>,
) {
    conn.execute(
        "INSERT INTO unlock(platform, game_id, achievement_id, unlocked_at, hardcore_at) \
         VALUES (?1, ?2, ?3, ?4, ?5)",
        params![
            platform.as_str(),
            game_id,
            achievement_id,
            unlocked_at,
            hardcore_at
        ],
    )
    .unwrap();
}

fn insert_award_row(
    conn: &Connection,
    platform: Platform,
    game_id: &str,
    kind: RaAwardKind,
    at: i64,
) {
    conn.execute(
        "INSERT INTO ra_award(platform, game_id, kind, at) VALUES (?1, ?2, ?3, ?4)",
        params![platform.as_str(), game_id, kind.as_str(), at],
    )
    .unwrap();
}

#[test]
fn game_list_matches_reference_on_empty_database() {
    let dir = tempdir().unwrap();
    let db_path = dir.path().join("empty.db");
    let store = Store::open(&db_path).unwrap();
    let conn = Connection::open(&db_path).unwrap();

    let actual = store.game_list().unwrap();
    let expected = query_game_list_reference(&conn);
    assert!(actual.is_empty());
    assert_game_lists_equivalent(&actual, &expected);
}

#[test]
fn game_list_matches_reference_on_edge_cases() {
    let dir = tempdir().unwrap();
    let db_path = dir.path().join("edge-cases.db");
    let store = Store::open(&db_path).unwrap();
    let conn = Connection::open(&db_path).unwrap();

    // 1. Juego sin detalle, sin logros, con resumen.
    insert_game_row(
        &conn,
        Platform::Steam,
        "no-detail-summary",
        "No Detail Summary",
        Some("PC"),
        Some(1_000),
        Some(45),
        Some(5_000),
        Some(4),
        Some(12),
        None,
    );

    // 2. Juego sin detalle y sin contadores de resumen, actividad nula (al final).
    insert_game_row(
        &conn,
        Platform::Steam,
        "no-detail-empty",
        "Alpha Null Activity",
        None,
        None,
        None,
        None,
        None,
        None,
        None,
    );

    // 3. Juego con detalle pero 0 logros, 0 grupos y 0 desbloqueos.
    insert_game_row(
        &conn,
        Platform::Xbox,
        "detail-zero-achs",
        "Detail Zero Achs",
        Some("Xbox Series"),
        None,
        Some(10),
        Some(4_000),
        Some(2),
        Some(5),
        Some(9_000),
    );

    // 4. Juego con grupo base vacío y 2 grupos DLC vacíos.
    insert_game_row(
        &conn,
        Platform::Psn,
        "empty-dlc-groups",
        "Empty DLC Groups",
        Some("PS5"),
        None,
        None,
        Some(3_000),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "empty-dlc-groups",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "empty-dlc-groups",
        "dlc_1",
        "DLC 1",
        0,
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "empty-dlc-groups",
        "dlc_2",
        "DLC 2",
        0,
    );

    // 5. Logros sin grupo (group_id ausente en achievement_group) mezclados con grupo base.
    //    Los logros sin grupo NO cuentan en base/DLC/tier/points/last_base_unlock_at,
    //    pero SÍ en platinum_at, rare_earned, mean_rarity y first_unlock_at.
    insert_game_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        "Orphan Achievements",
        Some("PS4"),
        None,
        None,
        Some(6_000),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        "b1",
        BASE_GROUP_ID,
        Some(Tier::Bronze),
        Some(10),
        Some(40.0),
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        "orph_plat",
        "missing_group",
        Some(Tier::Platinum),
        Some(100),
        Some(2.5),
        2,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        "orph_locked",
        "missing_group",
        Some(Tier::Gold),
        Some(50),
        Some(80.0),
        3,
    );
    insert_unlock_row(&conn, Platform::Psn, "orphan-achs", "b1", 2_000, None);
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "orphan-achs",
        "orph_plat",
        1_500,
        None,
    );

    // 6. Juego que SOLO tiene logros sin grupo (ninguna fila en achievement_group).
    insert_game_row(
        &conn,
        Platform::Steam,
        "only-orphan-achs",
        "Only Orphan Achs",
        Some("PC"),
        None,
        None,
        Some(6_000),
        None,
        None,
        Some(9_000),
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "only-orphan-achs",
        "o1",
        "ghost",
        None,
        Some(20),
        Some(5.0),
        1,
    );
    insert_unlock_row(
        &conn,
        Platform::Steam,
        "only-orphan-achs",
        "o1",
        1_100,
        None,
    );

    // 7. Unlock huérfano (sin fila en achievement) con fecha más antigua que cualquier logro real.
    insert_game_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        "Orphan Unlock Mixed",
        Some("Xbox One"),
        None,
        None,
        Some(7_000),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        "a1",
        BASE_GROUP_ID,
        None,
        Some(15),
        Some(25.0),
        1,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        "a1",
        5_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        "deleted_ach",
        500,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "orphan-unlock-mixed",
        "deleted_undated",
        0,
        None,
    );

    // 8. Juego con ÚNICAMENTE unlocks huérfanos (sin achievements ni achievement_group).
    insert_game_row(
        &conn,
        Platform::Xbox,
        "only-orphan-unlocks",
        "Only Orphan Unlocks",
        None,
        None,
        None,
        None,
        None,
        None,
        Some(9_000),
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "only-orphan-unlocks",
        "ghost1",
        0,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "only-orphan-unlocks",
        "ghost2",
        777,
        None,
    );

    // 9. Puntos nulos en base + puntos no nulos en DLC -> points debe ser None.
    insert_game_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        "Null Base Points DLC Points",
        None,
        None,
        None,
        Some(8_000),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_group_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        "dlc1",
        "DLC 1",
        0,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        "b1",
        BASE_GROUP_ID,
        None,
        None,
        None,
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        "d1",
        "dlc1",
        None,
        Some(50),
        None,
        2,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "null-base-points-dlc-points",
        "d1",
        1_200,
        None,
    );

    // 10. Puntos parcialmente nulos (incluye points = 0 y bloqueado con puntos vs desbloqueado NULL).
    insert_game_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        "Partial Points",
        None,
        None,
        None,
        Some(8_500),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        "p0",
        BASE_GROUP_ID,
        None,
        Some(0),
        None,
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        "p_null",
        BASE_GROUP_ID,
        None,
        None,
        None,
        2,
    );
    insert_ach_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        "p_locked",
        BASE_GROUP_ID,
        None,
        Some(25),
        None,
        3,
    );
    insert_unlock_row(
        &conn,
        Platform::Xbox,
        "partial-points",
        "p_null",
        1_300,
        None,
    );

    // 11. Fronteras de rareza (< 10 vs == 10, NULL, 0.0, DLC raro, raro con unlocked_at = 0).
    insert_game_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "Rarity Bounds",
        Some("PC"),
        None,
        None,
        Some(9_000),
        None,
        None,
        Some(9_500),
    );
    insert_group_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_group_row(&conn, Platform::Steam, "rarity-bounds", "dlc1", "DLC 1", 0);
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_zero",
        BASE_GROUP_ID,
        None,
        None,
        Some(0.0),
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_below",
        BASE_GROUP_ID,
        None,
        None,
        Some(9.999),
        2,
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_exact10",
        BASE_GROUP_ID,
        None,
        None,
        Some(10.0),
        3,
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_null",
        BASE_GROUP_ID,
        None,
        None,
        None,
        4,
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_locked_rare",
        BASE_GROUP_ID,
        None,
        None,
        Some(1.5),
        5,
    );
    insert_ach_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_dlc_rare",
        "dlc1",
        None,
        None,
        Some(3.25),
        6,
    );
    insert_unlock_row(&conn, Platform::Steam, "rarity-bounds", "r_zero", 0, None);
    insert_unlock_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_below",
        2_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_exact10",
        2_100,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_null",
        2_200,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Steam,
        "rarity-bounds",
        "r_dlc_rare",
        2_300,
        None,
    );

    // 12. Todos los desbloqueos con unlocked_at = 0 (incluye platino sin fecha).
    insert_game_row(
        &conn,
        Platform::Psn,
        "all-undated",
        "All Undated",
        Some("PS3"),
        None,
        None,
        None,
        None,
        None,
        Some(9_500),
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "all-undated",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "all-undated",
        "p1",
        BASE_GROUP_ID,
        Some(Tier::Platinum),
        None,
        Some(1.0),
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "all-undated",
        "b1",
        BASE_GROUP_ID,
        Some(Tier::Bronze),
        None,
        Some(50.0),
        2,
    );
    insert_unlock_row(&conn, Platform::Psn, "all-undated", "p1", 0, None);
    insert_unlock_row(&conn, Platform::Psn, "all-undated", "b1", 0, None);

    // 13. PSN completo con los 4 tiers, varios DLC (uno vacío), platino en base + DLC con tier,
    //     y desbloqueos DLC más antiguos y más nuevos que los del grupo base.
    insert_game_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "PSN Full Multi-DLC",
        Some("PS5"),
        Some(12_000),
        Some(180),
        Some(12_000),
        Some(6),
        Some(9),
        Some(13_000),
    );
    insert_group_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        BASE_GROUP_ID,
        "Base",
        1,
    );
    insert_group_row(&conn, Platform::Psn, "psn-full-dlc", "dlc_a", "DLC A", 0);
    insert_group_row(&conn, Platform::Psn, "psn-full-dlc", "dlc_b", "DLC B", 0);
    insert_group_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_empty",
        "DLC Empty",
        0,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "plat_base",
        BASE_GROUP_ID,
        Some(Tier::Platinum),
        None,
        Some(4.2),
        1,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "gold_base",
        BASE_GROUP_ID,
        Some(Tier::Gold),
        None,
        Some(15.0),
        2,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "silver_base",
        BASE_GROUP_ID,
        Some(Tier::Silver),
        None,
        Some(30.0),
        3,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "bronze_base_1",
        BASE_GROUP_ID,
        Some(Tier::Bronze),
        None,
        Some(60.0),
        4,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "bronze_base_2",
        BASE_GROUP_ID,
        Some(Tier::Bronze),
        None,
        Some(70.0),
        5,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_a_gold",
        "dlc_a",
        Some(Tier::Gold),
        None,
        Some(8.0),
        6,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_b_plat",
        "dlc_b",
        Some(Tier::Platinum),
        None,
        Some(3.0),
        7,
    );
    insert_ach_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_b_locked",
        "dlc_b",
        Some(Tier::Bronze),
        None,
        Some(20.0),
        8,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_a_gold",
        1_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "bronze_base_1",
        2_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "silver_base",
        3_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "gold_base",
        4_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "plat_base",
        5_000,
        None,
    );
    insert_unlock_row(
        &conn,
        Platform::Psn,
        "psn-full-dlc",
        "dlc_b_plat",
        9_000,
        None,
    );

    // 14. RetroAchievements con cada variante de premio y sin premio.
    for (idx, award_kind) in [
        Some(RaAwardKind::Mastered),
        Some(RaAwardKind::Completed),
        Some(RaAwardKind::BeatenHardcore),
        Some(RaAwardKind::BeatenSoftcore),
        None,
    ]
    .into_iter()
    .enumerate()
    {
        let id = format!("ra-award-{idx}");
        let act = 10_000 + i64::try_from(idx).unwrap() * 100;
        insert_game_row(
            &conn,
            Platform::RetroAchievements,
            &id,
            &format!("RA Award {idx}"),
            Some("SNES"),
            Some(act),
            Some(120),
            Some(act),
            Some(2),
            Some(3),
            Some(13_000),
        );
        insert_group_row(
            &conn,
            Platform::RetroAchievements,
            &id,
            BASE_GROUP_ID,
            "Base",
            1,
        );
        insert_ach_row(
            &conn,
            Platform::RetroAchievements,
            &id,
            "a1",
            BASE_GROUP_ID,
            None,
            Some(10),
            Some(12.3),
            1,
        );
        insert_ach_row(
            &conn,
            Platform::RetroAchievements,
            &id,
            "a2",
            BASE_GROUP_ID,
            None,
            Some(25),
            Some(5.5),
            2,
        );
        insert_unlock_row(
            &conn,
            Platform::RetroAchievements,
            &id,
            "a1",
            act - 50,
            Some(act - 50),
        );
        if let Some(kind) = award_kind {
            insert_award_row(&conn, Platform::RetroAchievements, &id, kind, act);
        }
    }

    // 15. Mismo external_id en las 4 plataformas (sin mezcla entre plataformas) +
    //     empate en last_activity_at para probar desempate por title ASC.
    for (idx, platform) in Platform::ALL.iter().enumerate() {
        let idx_i64 = i64::try_from(idx).unwrap();
        insert_game_row(
            &conn,
            *platform,
            "shared-id",
            &format!("Shared Title {}", platform.as_str()),
            None,
            None,
            None,
            Some(15_000),
            Some(idx_i64),
            Some(idx_i64 + 1),
            Some(16_000),
        );
        insert_group_row(&conn, *platform, "shared-id", BASE_GROUP_ID, "Base", 1);
        for a in 0..=idx {
            let aid = format!("a{a}");
            insert_ach_row(
                &conn,
                *platform,
                "shared-id",
                &aid,
                BASE_GROUP_ID,
                if *platform == Platform::Psn && a == 0 {
                    Some(Tier::Gold)
                } else {
                    None
                },
                Some(10 * (idx_i64 + 1)),
                Some(5.0 + idx_i64 as f64 * 3.0),
                i64::try_from(a).unwrap(),
            );
            if a == 0 {
                insert_unlock_row(
                    &conn,
                    *platform,
                    "shared-id",
                    &aid,
                    1_000 + idx_i64 * 100,
                    None,
                );
            }
        }
    }

    // 16. Grupo con is_base = 2 (valor no booleano en BD) para verificar igualdad estricta a 0 y 1.
    insert_game_row(
        &conn,
        Platform::Steam,
        "weird-is-base",
        "Weird Is Base",
        None,
        None,
        None,
        Some(1_000),
        None,
        None,
        Some(9_000),
    );
    insert_group_row(&conn, Platform::Steam, "weird-is-base", "g2", "Weird", 2);
    insert_ach_row(
        &conn,
        Platform::Steam,
        "weird-is-base",
        "w1",
        "g2",
        Some(Tier::Platinum),
        Some(50),
        Some(4.0),
        1,
    );
    insert_unlock_row(&conn, Platform::Steam, "weird-is-base", "w1", 800, None);

    let actual = store.game_list().unwrap();
    let expected = query_game_list_reference(&conn);
    assert_game_lists_equivalent(&actual, &expected);

    // Comprobaciones puntuales clave sobre semántica conservada.
    let by_key: BTreeMap<GameKey, &GameListEntry> =
        actual.iter().map(|e| (e.game.key.clone(), e)).collect();

    let orph = by_key[&GameKey {
        platform: Platform::Psn,
        external_id: "orphan-achs".into(),
    }];
    assert_eq!(orph.base, Progress::new(1, 1));
    assert_eq!(orph.dlc, Progress::new(0, 0));
    assert_eq!(orph.earned_by_tier, BTreeMap::from([(Tier::Bronze, 1)]));
    assert_eq!(orph.points, Some(Progress::new(10, 10)));
    assert_eq!(orph.platinum_at, Some(ts(1_500)));
    assert_eq!(orph.first_unlock_at, Some(ts(1_500)));
    assert_eq!(orph.last_base_unlock_at, Some(ts(2_000)));
    assert_eq!(orph.rare_earned, 1);

    let orph_u = by_key[&GameKey {
        platform: Platform::Xbox,
        external_id: "orphan-unlock-mixed".into(),
    }];
    assert_eq!(orph_u.base, Progress::new(1, 1));
    assert_eq!(orph_u.first_unlock_at, Some(ts(500)));
    assert_eq!(orph_u.last_base_unlock_at, Some(ts(5_000)));

    let psn_full = by_key[&GameKey {
        platform: Platform::Psn,
        external_id: "psn-full-dlc".into(),
    }];
    assert_eq!(psn_full.base, Progress::new(4, 5));
    assert_eq!(psn_full.dlc, Progress::new(2, 3));
    assert_eq!(psn_full.dlc_groups, 3);
    assert_eq!(psn_full.first_unlock_at, Some(ts(1_000)));
    assert_eq!(psn_full.last_base_unlock_at, Some(ts(5_000)));
    assert_eq!(psn_full.platinum_at, Some(ts(5_000)));
    assert_eq!(
        psn_full.earned_by_tier,
        BTreeMap::from([
            (Tier::Platinum, 1),
            (Tier::Gold, 1),
            (Tier::Silver, 1),
            (Tier::Bronze, 1),
        ])
    );

    let null_pts = by_key[&GameKey {
        platform: Platform::Xbox,
        external_id: "null-base-points-dlc-points".into(),
    }];
    assert_eq!(null_pts.points, None);

    let part_pts = by_key[&GameKey {
        platform: Platform::Xbox,
        external_id: "partial-points".into(),
    }];
    assert_eq!(part_pts.points, Some(Progress::new(0, 25)));

    let rare_b = by_key[&GameKey {
        platform: Platform::Steam,
        external_id: "rarity-bounds".into(),
    }];
    assert_eq!(rare_b.rare_earned, 3);
}

#[test]
fn game_list_matches_reference_on_varied_synthetic_dataset() {
    let dir = tempdir().unwrap();
    let db_path = dir.path().join("synthetic-varied.db");
    let store = Store::open(&db_path).unwrap();
    let mut conn = Connection::open(&db_path).unwrap();

    const BASE_EPOCH_MS: i64 = 1_672_531_200_000;
    const DAY_MS: i64 = 86_400_000;
    const HOUR_MS: i64 = 3_600_000;
    let ra_points = [5_i64, 10, 25, 50];
    let xbox_points = [10_i64, 15, 25, 50, 100];

    let tx = conn.transaction().unwrap();
    for g in 0_usize..200 {
        let platform = Platform::ALL[g % Platform::ALL.len()];
        let game_id = format!("syn-{g:04}");
        let title = format!("Synthetic Title {g:04}");
        let has_detail = g % 13 != 0;
        let ach_count = if !has_detail || g % 17 == 0 {
            0
        } else {
            ((g * 7) % 35) + 5
        };

        let completion_pct = match g % 10 {
            0 => 0_usize,
            1 | 2 => 20,
            3 | 4 => 50,
            5 | 6 => 80,
            _ => 100,
        };
        let dlc_groups_count = if has_detail && g % 4 == 0 {
            (g / 4) % 3 + 1
        } else {
            0
        };
        let dlc_ach_count = if dlc_groups_count > 0 && ach_count >= 5 {
            (ach_count / 4).max(1)
        } else {
            0
        };
        let base_count = ach_count.saturating_sub(dlc_ach_count);
        let earned_count = (ach_count * completion_pct) / 100;

        let start_ms = BASE_EPOCH_MS + i64::try_from((g * 5) % 900).unwrap() * DAY_MS;
        let last_activity_ms = if g % 9 == 0 {
            None
        } else if g % 11 == 0 {
            // Fuerza empates de last_activity_at entre varios juegos.
            Some(BASE_EPOCH_MS + 500 * DAY_MS)
        } else if earned_count > 0 || !has_detail {
            Some(start_ms + i64::try_from(earned_count + 1).unwrap() * 4 * HOUR_MS)
        } else {
            None
        };
        let detail_synced_ms = if has_detail {
            Some(BASE_EPOCH_MS + 1_100 * DAY_MS)
        } else {
            None
        };

        insert_game_row(
            &tx,
            platform,
            &game_id,
            &title,
            Some("Sub"),
            last_activity_ms,
            Some(i64::try_from((g * 13) % 300).unwrap()),
            last_activity_ms,
            Some(i64::try_from(earned_count).unwrap()),
            Some(i64::try_from(ach_count.max(10)).unwrap()),
            detail_synced_ms,
        );

        if has_detail {
            insert_group_row(&tx, platform, &game_id, BASE_GROUP_ID, "Base", 1);
            for d in 1..=dlc_groups_count {
                insert_group_row(
                    &tx,
                    platform,
                    &game_id,
                    &format!("dlc_{d}"),
                    &format!("DLC {d}"),
                    0,
                );
            }

            for a in 0..ach_count {
                let is_orphan_ach = g % 23 == 0 && a == ach_count - 1;
                let group_id = if is_orphan_ach {
                    "orphan_grp".to_owned()
                } else if a < base_count {
                    BASE_GROUP_ID.to_owned()
                } else {
                    let dlc_idx = ((a - base_count) % dlc_groups_count) + 1;
                    format!("dlc_{dlc_idx}")
                };
                let tier = if platform == Platform::Psn {
                    Some(match a {
                        0 if a < base_count => Tier::Platinum,
                        x if x % 7 == 0 => Tier::Gold,
                        x if x % 3 == 0 => Tier::Silver,
                        _ => Tier::Bronze,
                    })
                } else {
                    None
                };
                let points = match platform {
                    Platform::RetroAchievements if (g + a) % 11 != 0 => {
                        Some(ra_points[(g + a) % ra_points.len()])
                    }
                    Platform::Xbox if (g + a) % 9 != 0 => {
                        Some(xbox_points[(g + a) % xbox_points.len()])
                    }
                    _ => None,
                };
                let rarity = if (g + a) % 7 == 0 {
                    None
                } else {
                    let raw = ((g * 37 + a * 19) % 1000) + 1;
                    Some(raw as f64 / 10.0)
                };

                let ach_id = format!("a-{a:03}");
                insert_ach_row(
                    &tx,
                    platform,
                    &game_id,
                    &ach_id,
                    &group_id,
                    tier,
                    points,
                    rarity,
                    i64::try_from(a).unwrap(),
                );

                let unlocked = if platform == Platform::Psn && a == 0 {
                    earned_count >= base_count && base_count > 0
                } else {
                    a < earned_count
                };
                if unlocked {
                    let unlocked_at = if (g + a) % 19 == 0 {
                        0
                    } else {
                        start_ms + i64::try_from(a + 1).unwrap() * 3 * HOUR_MS
                    };
                    let hardcore_at = if platform == Platform::RetroAchievements && a % 2 == 0 {
                        Some(unlocked_at)
                    } else {
                        None
                    };
                    insert_unlock_row(&tx, platform, &game_id, &ach_id, unlocked_at, hardcore_at);
                }
            }

            // Ocasionalmente añade un unlock huérfano sin fila en achievement.
            if g % 29 == 0 {
                insert_unlock_row(
                    &tx,
                    platform,
                    &game_id,
                    "orphan-unlock",
                    start_ms - HOUR_MS,
                    None,
                );
            }
        }

        if platform == Platform::RetroAchievements && completion_pct >= 50 {
            let kind = match completion_pct {
                100 if g % 2 == 0 => RaAwardKind::Mastered,
                100 => RaAwardKind::Completed,
                80 => RaAwardKind::BeatenHardcore,
                _ => RaAwardKind::BeatenSoftcore,
            };
            insert_award_row(
                &tx,
                platform,
                &game_id,
                kind,
                last_activity_ms.unwrap_or(start_ms),
            );
        }
    }
    tx.commit().unwrap();

    let actual = store.game_list().unwrap();
    let expected = query_game_list_reference(&conn);
    assert_eq!(actual.len(), 200);
    assert_game_lists_equivalent(&actual, &expected);
}
