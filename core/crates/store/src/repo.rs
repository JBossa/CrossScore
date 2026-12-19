//! Repositorio de cuentas, juegos, logros, desbloqueos, sincronización y estadísticas.

use std::collections::{BTreeMap, HashMap};

use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, Game, GameKey, GameMetadata, Platform,
    Progress, RaGameAward, Tier, Timestamp, Unlock,
};
use rusqlite::{OptionalExtension, Transaction, TransactionBehavior, params};

use crate::error::StoreError;
use crate::notify::ChangeTopic;
use crate::store::{
    Store, clean_title, from_ms, opt_from_ms, opt_parse_enum, opt_to_i32, parse_enum,
    parse_ra_award, to_i32, to_ms,
};
use crate::types::{
    DatabaseStats, DetailState, GameDetailData, GameDetailWrite, GameGroupProgress, GameListEntry,
    GameSummaryRow, GameWithProgress, ProfileSnapshot, RecentUnlock, SyncError, SyncErrorKind,
    UnlockStatRow,
};

const SELECT_GAMES_WITH_PROGRESS: &str = r#"
WITH unlock_agg AS (
    SELECT platform, game_id, MAX(unlocked_at) AS last_unlock_at
    FROM unlock
    WHERE unlocked_at > 0 AND (?1 IS NULL OR platform = ?1)
    GROUP BY platform, game_id
)
SELECT
    g.platform, g.external_id, g.title, g.cover_url, g.icon_url, g.sub_platform,
    g.last_played_at, g.playtime_minutes,
    COALESCE(MAX(g.last_activity_at, ua.last_unlock_at), g.last_activity_at, ua.last_unlock_at) AS effective_activity_at,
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
        JOIN unlock u ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
        WHERE a.platform = g.platform AND a.game_id = g.external_id AND a.tier = 'PLATINUM') AS platinum_earned
FROM game g
LEFT JOIN ra_award r ON r.platform = g.platform AND r.game_id = g.external_id
LEFT JOIN unlock_agg ua ON ua.platform = g.platform AND ua.game_id = g.external_id
WHERE (?1 IS NULL OR g.platform = ?1)
ORDER BY effective_activity_at DESC, g.title ASC
LIMIT ?2
"#;

const SELECT_GAME_LIST: &str = r#"
WITH ach_agg AS (
    SELECT
        a.platform,
        a.game_id,
        SUM(CASE WHEN ag.is_base = 1 THEN 1 ELSE 0 END) AS base_total,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL THEN 1 ELSE 0 END) AS base_earned,
        SUM(CASE WHEN ag.is_base = 0 THEN 1 ELSE 0 END) AS dlc_total,
        SUM(CASE WHEN ag.is_base = 0 AND u.achievement_id IS NOT NULL THEN 1 ELSE 0 END) AS dlc_earned,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL AND a.tier = 'PLATINUM' THEN 1 ELSE 0 END) AS base_platinum,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL AND a.tier = 'GOLD' THEN 1 ELSE 0 END) AS base_gold,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL AND a.tier = 'SILVER' THEN 1 ELSE 0 END) AS base_silver,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL AND a.tier = 'BRONZE' THEN 1 ELSE 0 END) AS base_bronze,
        SUM(CASE WHEN ag.is_base = 1 AND a.points IS NOT NULL THEN 1 ELSE 0 END) AS base_points_known,
        SUM(CASE WHEN ag.is_base = 1 THEN COALESCE(a.points, 0) ELSE 0 END) AS base_points_total,
        SUM(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL THEN COALESCE(a.points, 0) ELSE 0 END) AS base_points_earned,
        MIN(CASE WHEN u.achievement_id IS NOT NULL AND a.tier = 'PLATINUM' AND u.unlocked_at > 0 THEN u.unlocked_at END) AS platinum_at,
        MAX(CASE WHEN ag.is_base = 1 AND u.achievement_id IS NOT NULL AND u.unlocked_at > 0 THEN u.unlocked_at END) AS last_base_unlock_at,
        SUM(CASE WHEN u.achievement_id IS NOT NULL AND a.global_rarity_percent < 10 THEN 1 ELSE 0 END) AS rare_earned,
        AVG(a.global_rarity_percent) AS mean_rarity
    FROM achievement a
    LEFT JOIN achievement_group ag
        ON ag.platform = a.platform AND ag.game_id = a.game_id AND ag.group_id = a.group_id
    LEFT JOIN unlock u
        ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
    GROUP BY a.platform, a.game_id
),
grp_agg AS (
    SELECT
        platform,
        game_id,
        COUNT(*) AS dlc_groups
    FROM achievement_group
    WHERE is_base = 0
    GROUP BY platform, game_id
),
unlock_agg AS (
    SELECT
        platform,
        game_id,
        MIN(CASE WHEN unlocked_at > 0 THEN unlocked_at END) AS first_unlock_at,
        MAX(CASE WHEN unlocked_at > 0 THEN unlocked_at END) AS last_unlock_at
    FROM unlock
    GROUP BY platform, game_id
)
SELECT
    g.platform, g.external_id, g.title, g.cover_url, g.icon_url, g.sub_platform,
    g.last_played_at, g.playtime_minutes,
    COALESCE(MAX(g.last_activity_at, ua.last_unlock_at), g.last_activity_at, ua.last_unlock_at) AS effective_activity_at,
    g.detail_synced_at, g.summary_earned, g.summary_total,
    r.kind AS award_kind, r.at AS award_at,
    COALESCE(aa.base_total, 0) AS base_total,
    COALESCE(aa.base_earned, 0) AS base_earned,
    COALESCE(aa.dlc_total, 0) AS dlc_total,
    COALESCE(aa.dlc_earned, 0) AS dlc_earned,
    COALESCE(ga.dlc_groups, 0) AS dlc_groups,
    COALESCE(aa.base_platinum, 0) AS base_platinum,
    COALESCE(aa.base_gold, 0) AS base_gold,
    COALESCE(aa.base_silver, 0) AS base_silver,
    COALESCE(aa.base_bronze, 0) AS base_bronze,
    COALESCE(aa.base_points_known, 0) AS base_points_known,
    COALESCE(aa.base_points_total, 0) AS base_points_total,
    COALESCE(aa.base_points_earned, 0) AS base_points_earned,
    aa.platinum_at,
    ua.first_unlock_at,
    aa.last_base_unlock_at,
    ua.last_unlock_at,
    COALESCE(aa.rare_earned, 0) AS rare_earned,
    aa.mean_rarity
FROM game g
LEFT JOIN ra_award r ON r.platform = g.platform AND r.game_id = g.external_id
LEFT JOIN ach_agg aa ON aa.platform = g.platform AND aa.game_id = g.external_id
LEFT JOIN grp_agg ga ON ga.platform = g.platform AND ga.game_id = g.external_id
LEFT JOIN unlock_agg ua ON ua.platform = g.platform AND ua.game_id = g.external_id
ORDER BY effective_activity_at DESC, g.title ASC
"#;

const SELECT_GAME_GROUP_PROGRESS: &str = r#"
WITH multi_group AS (
    SELECT platform, game_id
    FROM achievement_group
    GROUP BY platform, game_id
    HAVING COUNT(*) > 1 OR SUM(CASE WHEN is_base = 0 THEN 1 ELSE 0 END) > 0
)
SELECT
    ag.platform,
    ag.game_id,
    ag.group_id,
    ag.name,
    ag.is_base,
    COALESCE(SUM(CASE WHEN u.achievement_id IS NOT NULL THEN 1 ELSE 0 END), 0) AS earned,
    COUNT(a.external_id) AS total,
    MAX(CASE WHEN ag.is_base = 1 THEN r.kind ELSE ag.award_kind END) AS award_kind,
    MAX(CASE WHEN ag.is_base = 1 THEN r.at ELSE ag.award_at END) AS award_at
FROM achievement_group ag
INNER JOIN multi_group mg
    ON mg.platform = ag.platform AND mg.game_id = ag.game_id
LEFT JOIN ra_award r
    ON r.platform = ag.platform AND r.game_id = ag.game_id
LEFT JOIN achievement a
    ON a.platform = ag.platform AND a.game_id = ag.game_id AND a.group_id = ag.group_id
LEFT JOIN unlock u
    ON u.platform = a.platform AND u.game_id = a.game_id AND u.achievement_id = a.external_id
GROUP BY ag.platform, ag.game_id, ag.group_id, ag.name, ag.is_base
ORDER BY ag.platform, ag.game_id, ag.is_base DESC, ag.group_id
"#;

const SELECT_GAME_DETAIL_HEADER: &str = r#"
SELECT
    g.platform, g.external_id, g.title, g.cover_url, g.icon_url, g.sub_platform,
    g.last_played_at, g.playtime_minutes, g.detail_synced_at, g.summary_earned, g.summary_total,
    r.kind AS award_kind, r.at AS award_at,
    c.username AS account_name
FROM game g
LEFT JOIN ra_award r ON r.platform = g.platform AND r.game_id = g.external_id
LEFT JOIN account c ON c.platform = g.platform
WHERE g.platform = ?1 AND g.external_id = ?2
"#;

const SELECT_DATABASE_STATS: &str = r#"
SELECT
    (SELECT COUNT(*) FROM account) AS accounts,
    (SELECT COUNT(*) FROM game) AS games_total,
    (SELECT COUNT(*) FROM game WHERE detail_synced_at IS NOT NULL) AS games_with_detail,
    (SELECT COUNT(*) FROM game_art WHERE found = 1) AS games_with_art,
    (SELECT COUNT(*) FROM achievement) AS achievements_total,
    (SELECT COUNT(*) FROM unlock) AS unlocks_total,
    (SELECT COUNT(*) FROM unlock WHERE unlocked_at = 0) AS unlocks_undated
"#;

const SELECT_UNLOCK_STATS: &str = r#"
SELECT
    u.platform,
    u.game_id,
    u.achievement_id,
    g.title AS game_title,
    a.name AS achievement_name,
    a.icon_url,
    a.tier,
    a.points,
    a.global_rarity_percent,
    u.unlocked_at,
    u.hardcore_at
FROM unlock u
JOIN achievement a
    ON a.platform = u.platform AND a.game_id = u.game_id AND a.external_id = u.achievement_id
JOIN game g
    ON g.platform = u.platform AND g.external_id = u.game_id
WHERE (?1 IS NULL OR u.platform = ?1)
"#;

impl Store {
    /// Deja una sola cuenta por plataforma: borra las otras filas de esa plataforma.
    pub fn upsert_account(&self, account: &Account) -> Result<(), StoreError> {
        let native_stats = serde_json::to_string(&account.native_stats)?;
        {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            tx.execute(
                "DELETE FROM account WHERE platform = ?1 AND external_id <> ?2",
                params![account.platform.as_str(), &account.external_id],
            )?;
            tx.execute(
                "INSERT OR REPLACE INTO account(platform, external_id, username, avatar_url, native_stats) \
                 VALUES (?1, ?2, ?3, ?4, ?5)",
                params![
                    account.platform.as_str(),
                    &account.external_id,
                    &account.username,
                    &account.avatar_url,
                    &native_stats,
                ],
            )?;
            tx.commit()?;
        }
        self.notify(&[ChangeTopic::Accounts]);
        Ok(())
    }

    pub fn account_of(&self, platform: Platform) -> Result<Option<Account>, StoreError> {
        let conn = self.lock_conn();
        let row = conn
            .query_row(
                "SELECT external_id, username, avatar_url, native_stats \
                 FROM account WHERE platform = ?1 ORDER BY external_id LIMIT 1",
                params![platform.as_str()],
                |r| {
                    Ok((
                        r.get::<_, String>(0)?,
                        r.get::<_, String>(1)?,
                        r.get::<_, Option<String>>(2)?,
                        r.get::<_, String>(3)?,
                    ))
                },
            )
            .optional()?;
        match row {
            Some((external_id, username, avatar_url, stats_json)) => Ok(Some(Account {
                platform,
                external_id,
                username,
                avatar_url,
                native_stats: serde_json::from_str(&stats_json)?,
            })),
            None => Ok(None),
        }
    }

    pub fn accounts(&self) -> Result<Vec<Account>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT platform, external_id, username, avatar_url, native_stats \
             FROM account ORDER BY platform, external_id",
        )?;
        let rows = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, Option<String>>(3)?,
                r.get::<_, String>(4)?,
            ))
        })?;
        let mut out = Vec::new();
        for row in rows {
            let (platform, external_id, username, avatar_url, stats_json) = row?;
            out.push(Account {
                platform: parse_enum(&platform)?,
                external_id,
                username,
                avatar_url,
                native_stats: serde_json::from_str(&stats_json)?,
            });
        }
        Ok(out)
    }

    /// Guarda solo el resumen del juego; no borra el detalle ya sincronizado.
    pub fn save_game_summary(
        &self,
        game: &Game,
        ra_award: Option<&RaGameAward>,
        last_activity_at: Option<Timestamp>,
        counts: Option<Progress>,
    ) -> Result<(), StoreError> {
        {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            write_summary(&tx, game, ra_award, last_activity_at, counts)?;
            tx.commit()?;
        }
        self.notify(&[ChangeTopic::Games]);
        Ok(())
    }

    /// Como [`Store::save_game_summary`] para muchas filas en una sola transacción.
    ///
    /// Borra las filas independientes de los juegos fusionados en otro (`merged_external_ids`).
    pub fn save_game_summaries(&self, items: &[GameSummaryRow]) -> Result<(), StoreError> {
        if items.is_empty() {
            return Ok(());
        }
        let removed = {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            let mut removed = RemovedRows::default();
            for item in items {
                write_summary(
                    &tx,
                    &item.game,
                    item.ra_award.as_ref(),
                    item.last_activity_at,
                    item.counts,
                )?;
                if let Some(metadata) = &item.metadata {
                    write_native_metadata(&tx, &item.game.key, metadata)?;
                }
                let platform = item.game.key.platform.as_str();
                for merged_id in &item.merged_external_ids {
                    if *merged_id != item.game.key.external_id {
                        removed.add(delete_game_rows(&tx, platform, merged_id)?);
                    }
                }
            }
            tx.commit()?;
            removed
        };
        let mut topics = vec![ChangeTopic::Games];
        if removed.achievements > 0 {
            topics.push(ChangeTopic::Achievements);
        }
        if removed.art > 0 {
            topics.push(ChangeTopic::GameArt);
        }
        self.notify(&topics);
        Ok(())
    }

    /// Reemplaza grupos, logros y desbloqueos del juego en una sola transacción.
    pub fn save_game_detail(&self, detail: &GameDetailWrite<'_>) -> Result<(), StoreError> {
        let p = detail.game.key.platform.as_str();
        let id = detail.game.key.external_id.as_str();
        {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            upsert_game_metadata(&tx, detail.game)?;
            if let Some(metadata) = detail.metadata {
                write_native_metadata(&tx, &detail.game.key, metadata)?;
            }
            tx.execute(
                "DELETE FROM unlock WHERE platform = ?1 AND game_id = ?2",
                params![p, id],
            )?;
            tx.execute(
                "DELETE FROM achievement WHERE platform = ?1 AND game_id = ?2",
                params![p, id],
            )?;
            tx.execute(
                "DELETE FROM achievement_group WHERE platform = ?1 AND game_id = ?2",
                params![p, id],
            )?;

            {
                let mut stmt = tx.prepare_cached(
                    "INSERT OR REPLACE INTO achievement_group(\
                         platform, game_id, group_id, name, is_base, award_kind, award_at\
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                )?;
                for g in detail.groups {
                    // El premio del grupo base vive en `ra_award` (resumen del juego).
                    let award = (!g.is_base)
                        .then(|| detail.group_awards.get(&g.group_id))
                        .flatten();
                    stmt.execute(params![
                        p,
                        id,
                        &g.group_id,
                        &g.name,
                        if g.is_base { 1_i64 } else { 0_i64 },
                        award.map(|a| a.kind.as_str()),
                        award.map(|a| to_ms(a.at)),
                    ])?;
                }
            }

            {
                let mut stmt = tx.prepare_cached(
                    "INSERT OR REPLACE INTO achievement(\
                         platform, game_id, external_id, group_id, name, description, \
                         icon_url, tier, points, global_rarity_percent, hidden, display_order\
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)",
                )?;
                for a in detail.achievements {
                    stmt.execute(params![
                        p,
                        id,
                        &a.key.external_id,
                        &a.group_id,
                        &a.name,
                        &a.description,
                        &a.icon_url,
                        a.tier.map(|t| t.as_str()),
                        a.points.map(i64::from),
                        a.global_rarity_percent,
                        if a.hidden { 1_i64 } else { 0_i64 },
                        i64::from(a.display_order),
                    ])?;
                }
            }

            {
                let mut stmt = tx.prepare_cached(
                    "INSERT OR REPLACE INTO unlock(platform, game_id, achievement_id, unlocked_at, hardcore_at) \
                     VALUES (?1, ?2, ?3, ?4, ?5)",
                )?;
                for u in detail.unlocks {
                    stmt.execute(params![
                        p,
                        id,
                        &u.achievement.external_id,
                        to_ms(u.unlocked_at),
                        u.hardcore_at.map(to_ms),
                    ])?;
                }
            }

            let detail_earned = detail
                .summary_counts
                .map(|c| c.earned)
                .or(detail.summary_earned)
                .map(i64::from);
            let detail_total = detail.summary_counts.map(|c| i64::from(c.total));
            tx.execute(
                "UPDATE game SET detail_synced_at = ?1, detail_activity_at = ?2, \
                 detail_earned = ?3, detail_total = ?4 \
                 WHERE platform = ?5 AND external_id = ?6",
                params![
                    to_ms(detail.synced_at),
                    detail.activity_at.map(to_ms),
                    detail_earned,
                    detail_total,
                    p,
                    id,
                ],
            )?;
            tx.commit()?;
        }
        self.notify(&[ChangeTopic::Games, ChangeTopic::Achievements]);
        Ok(())
    }

    pub fn detail_synced_at(&self, game: &GameKey) -> Result<Option<Timestamp>, StoreError> {
        let conn = self.lock_conn();
        let ms: Option<i64> = conn
            .query_row(
                "SELECT detail_synced_at FROM game WHERE platform = ?1 AND external_id = ?2",
                params![game.platform.as_str(), &game.external_id],
                |r| r.get(0),
            )
            .optional()?
            .flatten();
        opt_from_ms(ms)
    }

    /// Actividad registrada en el último guardado de detalle (no la del resumen).
    pub fn stored_last_activity(&self, game: &GameKey) -> Result<Option<Timestamp>, StoreError> {
        let conn = self.lock_conn();
        let ms: Option<i64> = conn
            .query_row(
                "SELECT detail_activity_at FROM game WHERE platform = ?1 AND external_id = ?2",
                params![game.platform.as_str(), &game.external_id],
                |r| r.get(0),
            )
            .optional()?
            .flatten();
        opt_from_ms(ms)
    }

    /// Contadores del resumen registrados en el último guardado de detalle.
    pub fn stored_detail_counts(&self, game: &GameKey) -> Result<Option<Progress>, StoreError> {
        let conn = self.lock_conn();
        let row: Option<(Option<i64>, Option<i64>)> = conn
            .query_row(
                "SELECT detail_earned, detail_total FROM game WHERE platform = ?1 AND external_id = ?2",
                params![game.platform.as_str(), &game.external_id],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )
            .optional()?;
        match row {
            Some((Some(earned), Some(total))) => Ok(Some(Progress::new(
                to_i32("detail_earned", earned)?,
                to_i32("detail_total", total)?,
            ))),
            _ => Ok(None),
        }
    }

    /// Estado de detalle de todos los juegos de la plataforma, en una sola consulta.
    pub fn detail_states(
        &self,
        platform: Platform,
    ) -> Result<BTreeMap<GameKey, DetailState>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT external_id, detail_synced_at, detail_activity_at, detail_earned, detail_total, \
                    EXISTS(SELECT 1 FROM game_metadata m WHERE m.platform = g.platform AND \
                           m.game_id = g.external_id AND m.source = 'native') \
             FROM game g WHERE platform = ?1",
        )?;
        let rows = stmt.query_map(params![platform.as_str()], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, Option<i64>>(1)?,
                r.get::<_, Option<i64>>(2)?,
                r.get::<_, Option<i64>>(3)?,
                r.get::<_, Option<i64>>(4)?,
                r.get::<_, bool>(5)?,
            ))
        })?;
        let mut out = BTreeMap::new();
        for row in rows {
            let (external_id, synced_at, activity_at, earned, total, has_metadata) = row?;
            let earned_i32 = opt_to_i32("detail_earned", earned)?;
            let total_i32 = opt_to_i32("detail_total", total)?;
            let counts = match (earned_i32, total_i32) {
                (Some(e), Some(t)) => Some(Progress::new(e, t)),
                _ => None,
            };
            out.insert(
                GameKey {
                    platform,
                    external_id,
                },
                DetailState {
                    has_metadata,
                    synced_at: opt_from_ms(synced_at)?,
                    activity_at: opt_from_ms(activity_at)?,
                    counts,
                    earned: earned_i32,
                },
            );
        }
        Ok(out)
    }

    /// Juegos con progreso base, ordenados por la actividad más reciente entre la plataforma y los desbloqueos con fecha.
    pub fn games(
        &self,
        platform: Option<Platform>,
        limit: Option<i32>,
    ) -> Result<Vec<GameWithProgress>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(SELECT_GAMES_WITH_PROGRESS)?;
        let limit_param = limit.map(i64::from).unwrap_or(-1);
        let rows = stmt.query_map(params![platform.map(|p| p.as_str()), limit_param], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, Option<String>>(3)?,
                r.get::<_, Option<String>>(4)?,
                r.get::<_, Option<String>>(5)?,
                r.get::<_, Option<i64>>(6)?,
                r.get::<_, Option<i64>>(7)?,
                r.get::<_, Option<i64>>(8)?,
                r.get::<_, Option<i64>>(9)?,
                r.get::<_, Option<i64>>(10)?,
                r.get::<_, Option<i64>>(11)?,
                r.get::<_, Option<String>>(12)?,
                r.get::<_, Option<i64>>(13)?,
                r.get::<_, i64>(14)?,
                r.get::<_, i64>(15)?,
                r.get::<_, i64>(16)?,
            ))
        })?;

        let mut out = Vec::new();
        for row in rows {
            let (
                platform_s,
                external_id,
                title,
                cover_url,
                icon_url,
                sub_platform,
                last_played_at,
                playtime_minutes,
                last_activity_at,
                detail_synced_at,
                summary_earned,
                summary_total,
                award_kind,
                award_at,
                base_total,
                base_earned,
                platinum_earned,
            ) = row?;

            let base = if detail_synced_at.is_none() {
                Progress::new(
                    to_i32("summary_earned", summary_earned.unwrap_or(0))?,
                    to_i32("summary_total", summary_total.unwrap_or(0))?,
                )
            } else {
                Progress::new(
                    to_i32("base_earned", base_earned)?,
                    to_i32("base_total", base_total)?,
                )
            };

            out.push(GameWithProgress {
                game: Game {
                    key: GameKey {
                        platform: parse_enum(&platform_s)?,
                        external_id,
                    },
                    title,
                    cover_url,
                    icon_url,
                    sub_platform,
                    last_played_at: opt_from_ms(last_played_at)?,
                    playtime_minutes: opt_to_i32("playtime_minutes", playtime_minutes)?,
                },
                base,
                platinum_earned: platinum_earned > 0,
                ra_award: parse_ra_award(award_kind, award_at)?,
                last_activity_at: opt_from_ms(last_activity_at)?,
            });
        }
        Ok(out)
    }

    /// Lista completa con el mismo orden de actividad que [`Store::games`].
    pub fn game_list(&self) -> Result<Vec<GameListEntry>, StoreError> {
        let mut conn = self.lock_conn();
        let tx = conn.transaction_with_behavior(TransactionBehavior::Deferred)?;
        let games = Self::read_game_list(&tx)?;
        tx.commit()?;
        Ok(games)
    }

    /// Permite leer la biblioteca y las tier lists en la misma instantánea de SQLite.
    pub(crate) fn read_game_list(tx: &Transaction<'_>) -> Result<Vec<GameListEntry>, StoreError> {
        let mut subset_awards = read_subset_awards(tx)?;
        let mut stmt = tx.prepare(SELECT_GAME_LIST)?;
        let rows = stmt.query_map([], |r| {
            Ok(RawGameListRow {
                platform: r.get(0)?,
                external_id: r.get(1)?,
                title: r.get(2)?,
                cover_url: r.get(3)?,
                icon_url: r.get(4)?,
                sub_platform: r.get(5)?,
                last_played_at: r.get(6)?,
                playtime_minutes: r.get(7)?,
                last_activity_at: r.get(8)?,
                detail_synced_at: r.get(9)?,
                summary_earned: r.get(10)?,
                summary_total: r.get(11)?,
                award_kind: r.get(12)?,
                award_at: r.get(13)?,
                base_total: r.get(14)?,
                base_earned: r.get(15)?,
                dlc_total: r.get(16)?,
                dlc_earned: r.get(17)?,
                dlc_groups: r.get(18)?,
                base_platinum: r.get(19)?,
                base_gold: r.get(20)?,
                base_silver: r.get(21)?,
                base_bronze: r.get(22)?,
                base_points_known: r.get(23)?,
                base_points_total: r.get(24)?,
                base_points_earned: r.get(25)?,
                platinum_at: r.get(26)?,
                first_unlock_at: r.get(27)?,
                last_base_unlock_at: r.get(28)?,
                last_unlock_at: r.get(29)?,
                rare_earned: r.get(30)?,
                mean_rarity: r.get(31)?,
            })
        })?;

        let mut out = Vec::new();
        for row in rows {
            let r = row?;
            let subset_ra_awards = subset_awards
                .get_mut(&r.platform)
                .and_then(|games| games.remove(&r.external_id))
                .unwrap_or_default();
            let has_detail = r.detail_synced_at.is_some();
            let mut earned_by_tier = BTreeMap::new();
            if r.base_platinum > 0 {
                earned_by_tier.insert(Tier::Platinum, to_i32("base_platinum", r.base_platinum)?);
            }
            if r.base_gold > 0 {
                earned_by_tier.insert(Tier::Gold, to_i32("base_gold", r.base_gold)?);
            }
            if r.base_silver > 0 {
                earned_by_tier.insert(Tier::Silver, to_i32("base_silver", r.base_silver)?);
            }
            if r.base_bronze > 0 {
                earned_by_tier.insert(Tier::Bronze, to_i32("base_bronze", r.base_bronze)?);
            }

            let base = if has_detail {
                Progress::new(
                    to_i32("base_earned", r.base_earned)?,
                    to_i32("base_total", r.base_total)?,
                )
            } else {
                Progress::new(
                    to_i32("summary_earned", r.summary_earned.unwrap_or(0))?,
                    to_i32("summary_total", r.summary_total.unwrap_or(0))?,
                )
            };

            let points = if r.base_points_known > 0 {
                Some(Progress::new(
                    to_i32("base_points_earned", r.base_points_earned)?,
                    to_i32("base_points_total", r.base_points_total)?,
                ))
            } else {
                None
            };

            out.push(GameListEntry {
                game: Game {
                    key: GameKey {
                        platform: parse_enum(&r.platform)?,
                        external_id: r.external_id,
                    },
                    title: r.title,
                    cover_url: r.cover_url,
                    icon_url: r.icon_url,
                    sub_platform: r.sub_platform,
                    last_played_at: opt_from_ms(r.last_played_at)?,
                    playtime_minutes: opt_to_i32("playtime_minutes", r.playtime_minutes)?,
                },
                has_detail,
                base,
                dlc: Progress::new(
                    to_i32("dlc_earned", r.dlc_earned)?,
                    to_i32("dlc_total", r.dlc_total)?,
                ),
                dlc_groups: to_i32("dlc_groups", r.dlc_groups)?,
                earned_by_tier,
                points,
                platinum_at: opt_from_ms(r.platinum_at)?,
                first_unlock_at: opt_from_ms(r.first_unlock_at)?,
                last_base_unlock_at: opt_from_ms(r.last_base_unlock_at)?,
                last_unlock_at: opt_from_ms(r.last_unlock_at)?,
                ra_award: parse_ra_award(r.award_kind, r.award_at)?,
                subset_ra_awards,
                last_activity_at: opt_from_ms(r.last_activity_at)?,
                rare_earned: to_i32("rare_earned", r.rare_earned)?,
                mean_rarity: r.mean_rarity,
            });
        }
        Ok(out)
    }

    /// Progreso individual de cada grupo/subset para los juegos que tienen varios grupos.
    pub fn game_group_progress(&self) -> Result<Vec<GameGroupProgress>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(SELECT_GAME_GROUP_PROGRESS)?;
        let rows = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, String>(3)?,
                r.get::<_, i64>(4)?,
                r.get::<_, i64>(5)?,
                r.get::<_, i64>(6)?,
                r.get::<_, Option<String>>(7)?,
                r.get::<_, Option<i64>>(8)?,
            ))
        })?;

        let mut out = Vec::new();
        for row in rows {
            let (platform, game_id, group_id, name, is_base, earned, total, award_kind, award_at) =
                row?;
            out.push(GameGroupProgress {
                game: GameKey {
                    platform: parse_enum(&platform)?,
                    external_id: game_id,
                },
                group_id,
                name,
                is_base: is_base != 0,
                progress: Progress::new(to_i32("earned", earned)?, to_i32("total", total)?),
                ra_award: parse_ra_award(award_kind, award_at)?,
            });
        }
        Ok(out)
    }

    /// Detalle consistente de un juego (`None` si no existe).
    pub fn game_detail(&self, key: &GameKey) -> Result<Option<GameDetailData>, StoreError> {
        let mut conn = self.lock_conn();
        let tx = conn.transaction_with_behavior(TransactionBehavior::Deferred)?;
        let p = key.platform.as_str();
        let id = key.external_id.as_str();

        let header = tx
            .query_row(SELECT_GAME_DETAIL_HEADER, params![p, id], |r| {
                Ok((
                    r.get::<_, String>(2)?,
                    r.get::<_, Option<String>>(3)?,
                    r.get::<_, Option<String>>(4)?,
                    r.get::<_, Option<String>>(5)?,
                    r.get::<_, Option<i64>>(6)?,
                    r.get::<_, Option<i64>>(7)?,
                    r.get::<_, Option<i64>>(8)?,
                    r.get::<_, Option<i64>>(9)?,
                    r.get::<_, Option<i64>>(10)?,
                    r.get::<_, Option<String>>(11)?,
                    r.get::<_, Option<i64>>(12)?,
                    r.get::<_, Option<String>>(13)?,
                ))
            })
            .optional()?;

        let Some((
            title,
            cover_url,
            icon_url,
            sub_platform,
            last_played_at,
            playtime_minutes,
            detail_synced_at,
            summary_earned,
            summary_total,
            award_kind,
            award_at,
            account_name,
        )) = header
        else {
            return Ok(None);
        };

        let mut group_awards = BTreeMap::new();
        let groups = {
            let mut stmt = tx.prepare(
                "SELECT group_id, name, is_base, award_kind, award_at FROM achievement_group \
                 WHERE platform = ?1 AND game_id = ?2 ORDER BY is_base DESC, group_id",
            )?;
            let rows = stmt.query_map(params![p, id], |r| {
                Ok((
                    r.get::<_, String>(0)?,
                    r.get::<_, String>(1)?,
                    r.get::<_, i64>(2)?,
                    r.get::<_, Option<String>>(3)?,
                    r.get::<_, Option<i64>>(4)?,
                ))
            })?;
            let mut out = Vec::new();
            for row in rows {
                let (group_id, name, is_base, award_kind, award_at) = row?;
                let is_base = is_base != 0;
                if !is_base && let Some(award) = parse_ra_award(award_kind, award_at)? {
                    group_awards.insert(group_id.clone(), award);
                }
                out.push(AchievementGroup {
                    game: key.clone(),
                    group_id,
                    name,
                    is_base,
                });
            }
            out
        };

        let achievements = {
            let mut stmt = tx.prepare(
                "SELECT external_id, group_id, name, description, icon_url, tier, points, \
                 global_rarity_percent, hidden, display_order \
                 FROM achievement WHERE platform = ?1 AND game_id = ?2 \
                 ORDER BY display_order, external_id",
            )?;
            let rows = stmt.query_map(params![p, id], |r| {
                Ok((
                    r.get::<_, String>(0)?,
                    r.get::<_, String>(1)?,
                    r.get::<_, String>(2)?,
                    r.get::<_, String>(3)?,
                    r.get::<_, Option<String>>(4)?,
                    r.get::<_, Option<String>>(5)?,
                    r.get::<_, Option<i64>>(6)?,
                    r.get::<_, Option<f64>>(7)?,
                    r.get::<_, i64>(8)?,
                    r.get::<_, i64>(9)?,
                ))
            })?;
            let mut out = Vec::new();
            for row in rows {
                let (
                    external_id,
                    group_id,
                    name,
                    description,
                    icon_url,
                    tier,
                    points,
                    global_rarity_percent,
                    hidden,
                    display_order,
                ) = row?;
                out.push(Achievement {
                    key: AchievementKey {
                        game: key.clone(),
                        external_id,
                    },
                    group_id,
                    name,
                    description,
                    icon_url,
                    tier: opt_parse_enum(tier)?,
                    points: opt_to_i32("points", points)?,
                    global_rarity_percent,
                    hidden: hidden != 0,
                    display_order: to_i32("display_order", display_order)?,
                });
            }
            out
        };

        let unlocks = {
            let mut stmt = tx.prepare(
                "SELECT achievement_id, unlocked_at, hardcore_at FROM unlock \
                 WHERE platform = ?1 AND game_id = ?2",
            )?;
            let rows = stmt.query_map(params![p, id], |r| {
                Ok((
                    r.get::<_, String>(0)?,
                    r.get::<_, i64>(1)?,
                    r.get::<_, Option<i64>>(2)?,
                ))
            })?;
            let mut out = BTreeMap::new();
            for row in rows {
                let (achievement_id, unlocked_at, hardcore_at) = row?;
                let ak = AchievementKey {
                    game: key.clone(),
                    external_id: achievement_id,
                };
                out.insert(
                    ak.clone(),
                    Unlock {
                        achievement: ak,
                        unlocked_at: from_ms(unlocked_at)?,
                        hardcore_at: opt_from_ms(hardcore_at)?,
                    },
                );
            }
            out
        };

        tx.commit()?;

        let summary = if summary_earned.is_none() && summary_total.is_none() {
            None
        } else {
            Some(Progress::new(
                to_i32("summary_earned", summary_earned.unwrap_or(0))?,
                to_i32("summary_total", summary_total.unwrap_or(0))?,
            ))
        };

        Ok(Some(GameDetailData {
            game: Game {
                key: key.clone(),
                title,
                cover_url,
                icon_url,
                sub_platform,
                last_played_at: opt_from_ms(last_played_at)?,
                playtime_minutes: opt_to_i32("playtime_minutes", playtime_minutes)?,
            },
            account_name,
            ra_award: parse_ra_award(award_kind, award_at)?,
            has_detail: detail_synced_at.is_some(),
            groups,
            achievements,
            unlocks,
            summary,
            group_awards,
        }))
    }

    pub fn game_catalog_metadata(
        &self,
        key: &GameKey,
        igdb: bool,
    ) -> Result<Option<GameMetadata>, StoreError> {
        read_catalog_metadata(&self.lock_conn(), key, if igdb { "igdb" } else { "native" })
    }

    pub fn save_igdb_metadata(
        &self,
        key: &GameKey,
        metadata: &GameMetadata,
    ) -> Result<(), StoreError> {
        let changed = self.lock_conn().execute(
            "INSERT INTO game_metadata(platform, game_id, source, payload)
             SELECT platform, external_id, 'igdb', ?3 FROM game WHERE platform = ?1 AND external_id = ?2
             ON CONFLICT(platform, game_id, source) DO UPDATE SET payload = excluded.payload",
            params![key.platform.as_str(), &key.external_id, serde_json::to_string(metadata)?],
        )?;
        if changed != 0 {
            self.notify(&[ChangeTopic::GameArt]);
        }
        Ok(())
    }

    /// Los `limit` desbloqueos más recientes de todas las plataformas (sin fecha desconocida).
    pub fn recent_unlocks(&self, limit: i32) -> Result<Vec<RecentUnlock>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT u.platform, u.game_id, g.title AS game_title, a.name, a.icon_url, a.tier, a.points, u.unlocked_at, u.achievement_id \
             FROM unlock u \
             JOIN achievement a ON a.platform = u.platform AND a.game_id = u.game_id AND a.external_id = u.achievement_id \
             JOIN game g ON g.platform = u.platform AND g.external_id = u.game_id \
             WHERE u.unlocked_at > 0 \
             ORDER BY u.unlocked_at DESC \
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![i64::from(limit)], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, String>(3)?,
                r.get::<_, Option<String>>(4)?,
                r.get::<_, Option<String>>(5)?,
                r.get::<_, Option<i64>>(6)?,
                r.get::<_, i64>(7)?,
                r.get::<_, String>(8)?,
            ))
        })?;

        let mut out = Vec::new();
        for row in rows {
            let (
                platform,
                game_id,
                game_title,
                name,
                icon_url,
                tier,
                points,
                unlocked_at,
                achievement_id,
            ) = row?;
            let game = GameKey {
                platform: parse_enum(&platform)?,
                external_id: game_id,
            };
            out.push(RecentUnlock {
                key: AchievementKey {
                    game: game.clone(),
                    external_id: achievement_id,
                },
                game,
                game_title,
                name,
                icon_url,
                tier: opt_parse_enum(tier)?,
                points: opt_to_i32("points", points)?,
                at: from_ms(unlocked_at)?,
            });
        }
        Ok(out)
    }

    /// Fechas de desbloqueo conocidas posteriores a `since`, ordenadas de más vieja a más nueva.
    pub fn unlock_times_since(&self, since: Timestamp) -> Result<Vec<Timestamp>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT unlocked_at FROM unlock WHERE unlocked_at > 0 AND unlocked_at > ?1 ORDER BY unlocked_at",
        )?;
        let rows = stmt.query_map(params![to_ms(since)], |r| r.get::<_, i64>(0))?;
        let mut out = Vec::new();
        for row in rows {
            out.push(from_ms(row?)?);
        }
        Ok(out)
    }

    pub fn sync_state(&self, platform: Platform) -> Result<Option<Timestamp>, StoreError> {
        let conn = self.lock_conn();
        let ms: Option<i64> = conn
            .query_row(
                "SELECT last_success_at FROM sync_state WHERE platform = ?1",
                params![platform.as_str()],
                |r| r.get(0),
            )
            .optional()?;
        opt_from_ms(ms)
    }

    pub fn set_sync_state(
        &self,
        platform: Platform,
        last_success_at: Timestamp,
    ) -> Result<(), StoreError> {
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT OR REPLACE INTO sync_state(platform, last_success_at) VALUES (?1, ?2)",
                params![platform.as_str(), to_ms(last_success_at)],
            )?;
        }
        self.notify(&[ChangeTopic::SyncState]);
        Ok(())
    }

    pub fn sync_states(&self) -> Result<BTreeMap<Platform, Timestamp>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare("SELECT platform, last_success_at FROM sync_state")?;
        let rows = stmt.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?)))?;
        let mut out = BTreeMap::new();
        for row in rows {
            let (platform, last_success_at) = row?;
            out.insert(parse_enum(&platform)?, from_ms(last_success_at)?);
        }
        Ok(out)
    }

    pub fn set_sync_error(&self, platform: Platform, error: &SyncError) -> Result<(), StoreError> {
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT OR REPLACE INTO sync_error(platform, kind, message, at) VALUES (?1, ?2, ?3, ?4)",
                params![
                    platform.as_str(),
                    error.kind.as_str(),
                    &error.message,
                    to_ms(error.at),
                ],
            )?;
        }
        self.notify(&[ChangeTopic::SyncErrors]);
        Ok(())
    }

    pub fn clear_sync_error(&self, platform: Platform) -> Result<(), StoreError> {
        let deleted = {
            let conn = self.lock_conn();
            conn.execute(
                "DELETE FROM sync_error WHERE platform = ?1",
                params![platform.as_str()],
            )?
        };
        if deleted > 0 {
            self.notify(&[ChangeTopic::SyncErrors]);
        }
        Ok(())
    }

    pub fn sync_errors(&self) -> Result<BTreeMap<Platform, SyncError>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare("SELECT platform, kind, message, at FROM sync_error")?;
        let rows = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, Option<String>>(2)?,
                r.get::<_, i64>(3)?,
            ))
        })?;
        let mut out = BTreeMap::new();
        for row in rows {
            let (platform, kind, message, at) = row?;
            out.insert(
                parse_enum(&platform)?,
                SyncError {
                    kind: parse_enum::<SyncErrorKind>(&kind)?,
                    message,
                    at: from_ms(at)?,
                },
            );
        }
        Ok(out)
    }

    /// Borra todos los datos locales de la plataforma en una sola transacción.
    pub fn clear_platform(&self, platform: Platform) -> Result<(), StoreError> {
        let p = platform.as_str();
        let topics = {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            let unlocks = tx.execute("DELETE FROM unlock WHERE platform = ?1", params![p])?;
            let achievements =
                tx.execute("DELETE FROM achievement WHERE platform = ?1", params![p])?;
            let groups = tx.execute(
                "DELETE FROM achievement_group WHERE platform = ?1",
                params![p],
            )?;
            let ra_awards = tx.execute("DELETE FROM ra_award WHERE platform = ?1", params![p])?;
            let game_art = tx.execute("DELETE FROM game_art WHERE platform = ?1", params![p])?;
            tx.execute("DELETE FROM game_metadata WHERE platform = ?1", params![p])?;
            let games = tx.execute("DELETE FROM game WHERE platform = ?1", params![p])?;
            let accounts = tx.execute("DELETE FROM account WHERE platform = ?1", params![p])?;
            let sync_state =
                tx.execute("DELETE FROM sync_state WHERE platform = ?1", params![p])?;
            let sync_error =
                tx.execute("DELETE FROM sync_error WHERE platform = ?1", params![p])?;
            let snapshots = tx.execute(
                "DELETE FROM profile_snapshot WHERE platform = ?1",
                params![p],
            )?;
            tx.commit()?;

            let mut changed = Vec::new();
            if accounts > 0 {
                changed.push(ChangeTopic::Accounts);
            }
            if games > 0 || ra_awards > 0 {
                changed.push(ChangeTopic::Games);
            }
            if unlocks > 0 || achievements > 0 || groups > 0 {
                changed.push(ChangeTopic::Achievements);
            }
            if sync_state > 0 {
                changed.push(ChangeTopic::SyncState);
            }
            if sync_error > 0 {
                changed.push(ChangeTopic::SyncErrors);
            }
            if game_art > 0 {
                changed.push(ChangeTopic::GameArt);
            }
            if snapshots > 0 {
                changed.push(ChangeTopic::ProfileSnapshots);
            }
            changed
        };
        if !topics.is_empty() {
            self.notify(&topics);
        }
        Ok(())
    }

    pub fn database_stats(&self) -> Result<DatabaseStats, StoreError> {
        let conn = self.lock_conn();
        let (
            accounts,
            games_total,
            games_with_detail,
            games_with_art,
            achievements_total,
            unlocks_total,
            unlocks_undated,
        ) = conn.query_row(SELECT_DATABASE_STATS, [], |r| {
            Ok((
                r.get::<_, i64>(0)?,
                r.get::<_, i64>(1)?,
                r.get::<_, i64>(2)?,
                r.get::<_, i64>(3)?,
                r.get::<_, i64>(4)?,
                r.get::<_, i64>(5)?,
                r.get::<_, i64>(6)?,
            ))
        })?;
        Ok(DatabaseStats {
            accounts: to_i32("accounts", accounts)?,
            games_total: to_i32("games_total", games_total)?,
            games_with_detail: to_i32("games_with_detail", games_with_detail)?,
            games_with_art: to_i32("games_with_art", games_with_art)?,
            achievements_total: to_i32("achievements_total", achievements_total)?,
            unlocks_total: to_i32("unlocks_total", unlocks_total)?,
            unlocks_undated: to_i32("unlocks_undated", unlocks_undated)?,
        })
    }

    /// Desbloqueos proyectados para estadísticas (incluye fecha desconocida `UNKNOWN_UNLOCK_TIME`).
    pub fn unlock_stats(
        &self,
        platform: Option<Platform>,
    ) -> Result<Vec<UnlockStatRow>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(SELECT_UNLOCK_STATS)?;
        let rows = stmt.query_map(params![platform.map(|p| p.as_str())], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, String>(3)?,
                r.get::<_, String>(4)?,
                r.get::<_, Option<String>>(5)?,
                r.get::<_, Option<String>>(6)?,
                r.get::<_, Option<i64>>(7)?,
                r.get::<_, Option<f64>>(8)?,
                r.get::<_, i64>(9)?,
                r.get::<_, Option<i64>>(10)?,
            ))
        })?;
        let mut out = Vec::new();
        for row in rows {
            let (
                platform_s,
                game_id,
                achievement_id,
                game_title,
                achievement_name,
                icon_url,
                tier,
                points,
                global_rarity_percent,
                unlocked_at,
                hardcore_at,
            ) = row?;
            let game = GameKey {
                platform: parse_enum(&platform_s)?,
                external_id: game_id,
            };
            out.push(UnlockStatRow {
                key: AchievementKey {
                    game,
                    external_id: achievement_id,
                },
                game_title,
                achievement_name,
                tier: opt_parse_enum(tier)?,
                points: opt_to_i32("points", points)?,
                global_rarity_percent,
                unlocked_at: from_ms(unlocked_at)?,
                hardcore_at: opt_from_ms(hardcore_at)?,
                icon_url,
            });
        }
        Ok(out)
    }

    /// Guarda la instantánea solo si no hay previa o cambió algún valor relevante.
    ///
    /// Devuelve `true` si se insertó una fila nueva (en cuyo caso emite
    /// [`ChangeTopic::ProfileSnapshots`]).
    pub fn save_profile_snapshot_if_changed(
        &self,
        snapshot: &ProfileSnapshot,
    ) -> Result<bool, StoreError> {
        let inserted = {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            let latest = tx
                .query_row(
                    "SELECT games_count, completed_count, unlocks_count, mean_completion, \
                     native_level, native_points \
                     FROM profile_snapshot WHERE platform = ?1 ORDER BY at DESC LIMIT 1",
                    params![snapshot.platform.as_str()],
                    |r| {
                        Ok((
                            r.get::<_, i64>(0)?,
                            r.get::<_, i64>(1)?,
                            r.get::<_, i64>(2)?,
                            r.get::<_, Option<f64>>(3)?,
                            r.get::<_, Option<i64>>(4)?,
                            r.get::<_, Option<i64>>(5)?,
                        ))
                    },
                )
                .optional()?;

            let changed = match latest {
                None => true,
                Some((
                    games_count,
                    completed_count,
                    unlocks_count,
                    mean_completion,
                    native_level,
                    native_points,
                )) => {
                    to_i32("games_count", games_count)? != snapshot.games_count
                        || to_i32("completed_count", completed_count)? != snapshot.completed_count
                        || to_i32("unlocks_count", unlocks_count)? != snapshot.unlocks_count
                        || opt_to_i32("native_level", native_level)? != snapshot.native_level
                        || opt_to_i32("native_points", native_points)? != snapshot.native_points
                        || mean_completion_changed(mean_completion, snapshot.mean_completion)
                }
            };

            if changed {
                tx.execute(
                    "INSERT OR REPLACE INTO profile_snapshot(\
                         platform, at, games_count, completed_count, unlocks_count, \
                         mean_completion, native_level, native_points\
                     ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
                    params![
                        snapshot.platform.as_str(),
                        to_ms(snapshot.at),
                        i64::from(snapshot.games_count),
                        i64::from(snapshot.completed_count),
                        i64::from(snapshot.unlocks_count),
                        snapshot.mean_completion,
                        snapshot.native_level.map(i64::from),
                        snapshot.native_points.map(i64::from),
                    ],
                )?;
            }
            tx.commit()?;
            changed
        };
        if inserted {
            self.notify(&[ChangeTopic::ProfileSnapshots]);
        }
        Ok(inserted)
    }

    /// Instantáneas de perfil ordenadas cronológicamente (`at ASC`).
    pub fn profile_snapshots(
        &self,
        platform: Option<Platform>,
    ) -> Result<Vec<ProfileSnapshot>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT platform, at, games_count, completed_count, unlocks_count, \
             mean_completion, native_level, native_points \
             FROM profile_snapshot \
             WHERE (?1 IS NULL OR platform = ?1) \
             ORDER BY at ASC",
        )?;
        let rows = stmt.query_map(params![platform.map(|p| p.as_str())], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, i64>(1)?,
                r.get::<_, i64>(2)?,
                r.get::<_, i64>(3)?,
                r.get::<_, i64>(4)?,
                r.get::<_, Option<f64>>(5)?,
                r.get::<_, Option<i64>>(6)?,
                r.get::<_, Option<i64>>(7)?,
            ))
        })?;
        let mut out = Vec::new();
        for row in rows {
            let (
                platform_s,
                at,
                games_count,
                completed_count,
                unlocks_count,
                mean_completion,
                native_level,
                native_points,
            ) = row?;
            out.push(ProfileSnapshot {
                platform: parse_enum(&platform_s)?,
                at: from_ms(at)?,
                games_count: to_i32("games_count", games_count)?,
                completed_count: to_i32("completed_count", completed_count)?,
                unlocks_count: to_i32("unlocks_count", unlocks_count)?,
                mean_completion,
                native_level: opt_to_i32("native_level", native_level)?,
                native_points: opt_to_i32("native_points", native_points)?,
            });
        }
        Ok(out)
    }
}

fn write_summary(
    tx: &Transaction<'_>,
    game: &Game,
    ra_award: Option<&RaGameAward>,
    last_activity_at: Option<Timestamp>,
    counts: Option<Progress>,
) -> Result<(), StoreError> {
    let p = game.key.platform.as_str();
    let id = game.key.external_id.as_str();
    upsert_game_metadata(tx, game)?;
    tx.execute(
        "UPDATE game SET last_activity_at = ?1, \
         summary_earned = COALESCE(?2, summary_earned), \
         summary_total = COALESCE(?3, summary_total) \
         WHERE platform = ?4 AND external_id = ?5",
        params![
            last_activity_at.map(to_ms),
            counts.map(|c| i64::from(c.earned)),
            counts.map(|c| i64::from(c.total)),
            p,
            id,
        ],
    )?;
    match ra_award {
        Some(award) => {
            tx.execute(
                "INSERT OR REPLACE INTO ra_award(platform, game_id, kind, at) VALUES (?1, ?2, ?3, ?4)",
                params![p, id, award.kind.as_str(), to_ms(award.at)],
            )?;
        }
        None => {
            tx.execute(
                "DELETE FROM ra_award WHERE platform = ?1 AND game_id = ?2",
                params![p, id],
            )?;
        }
    }
    Ok(())
}

/// Filas borradas al eliminar un juego fusionado en otro.
#[derive(Default)]
struct RemovedRows {
    achievements: usize,
    art: usize,
}

impl RemovedRows {
    fn add(&mut self, other: Self) {
        self.achievements += other.achievements;
        self.art += other.art;
    }
}

/// Borra todas las filas de un juego (p. ej. un subset de RA fundido en su juego padre).
fn delete_game_rows(
    tx: &Transaction<'_>,
    platform: &str,
    game_id: &str,
) -> Result<RemovedRows, StoreError> {
    let mut achievements = 0;
    for table in ["unlock", "achievement", "achievement_group"] {
        achievements += tx.execute(
            &format!("DELETE FROM {table} WHERE platform = ?1 AND game_id = ?2"),
            params![platform, game_id],
        )?;
    }
    tx.execute(
        "DELETE FROM ra_award WHERE platform = ?1 AND game_id = ?2",
        params![platform, game_id],
    )?;
    let art = tx.execute(
        "DELETE FROM game_art WHERE platform = ?1 AND game_id = ?2",
        params![platform, game_id],
    )?;
    tx.execute(
        "DELETE FROM game_metadata WHERE platform = ?1 AND game_id = ?2",
        params![platform, game_id],
    )?;
    tx.execute(
        "DELETE FROM game WHERE platform = ?1 AND external_id = ?2",
        params![platform, game_id],
    )?;
    Ok(RemovedRows { achievements, art })
}

/// Premios de los grupos no base: plataforma → juego → premios ordenados por `group_id`.
fn read_subset_awards(
    conn: &rusqlite::Connection,
) -> Result<HashMap<String, HashMap<String, Vec<RaGameAward>>>, StoreError> {
    let mut stmt = conn.prepare(
        "SELECT platform, game_id, award_kind, award_at FROM achievement_group \
         WHERE is_base = 0 AND award_kind IS NOT NULL \
         ORDER BY platform, game_id, group_id",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, Option<String>>(2)?,
            r.get::<_, Option<i64>>(3)?,
        ))
    })?;
    let mut out: HashMap<String, HashMap<String, Vec<RaGameAward>>> = HashMap::new();
    for row in rows {
        let (platform, game_id, kind, at) = row?;
        if let Some(award) = parse_ra_award(kind, at)? {
            out.entry(platform)
                .or_default()
                .entry(game_id)
                .or_default()
                .push(award);
        }
    }
    Ok(out)
}

fn read_catalog_metadata(
    conn: &rusqlite::Connection,
    key: &GameKey,
    source: &str,
) -> Result<Option<GameMetadata>, StoreError> {
    let json: Option<String> = conn
        .query_row(
            "SELECT payload FROM game_metadata WHERE platform = ?1 AND game_id = ?2 AND source = ?3",
            params![key.platform.as_str(), &key.external_id, source],
            |row| row.get(0),
        )
        .optional()?;
    Ok(json.as_deref().map(serde_json::from_str).transpose()?)
}

fn write_native_metadata(
    tx: &Transaction<'_>,
    key: &GameKey,
    metadata: &GameMetadata,
) -> Result<(), StoreError> {
    let mut updated = metadata.clone();
    if let Some(previous) = read_catalog_metadata(tx, key, "native")? {
        updated.fill_missing(previous);
    }
    tx.execute(
        "INSERT INTO game_metadata(platform, game_id, source, payload) VALUES (?1, ?2, 'native', ?3)
         ON CONFLICT(platform, game_id, source) DO UPDATE SET payload = excluded.payload",
        params![key.platform.as_str(), &key.external_id, serde_json::to_string(&updated)?],
    )?;
    Ok(())
}

fn upsert_game_metadata(tx: &Transaction<'_>, game: &Game) -> Result<(), StoreError> {
    let p = game.key.platform.as_str();
    let id = game.key.external_id.as_str();
    let title = clean_title(&game.title);
    tx.execute(
        "INSERT OR IGNORE INTO game(platform, external_id, title) VALUES (?1, ?2, ?3)",
        params![p, id, &title],
    )?;
    tx.execute(
        "UPDATE game SET title = ?1, \
         cover_url = COALESCE(?2, cover_url), \
         icon_url = COALESCE(?3, icon_url), \
         sub_platform = COALESCE(?4, sub_platform), \
         last_played_at = COALESCE(?5, last_played_at), \
         playtime_minutes = COALESCE(?6, playtime_minutes) \
         WHERE platform = ?7 AND external_id = ?8",
        params![
            &title,
            &game.cover_url,
            &game.icon_url,
            &game.sub_platform,
            game.last_played_at.map(to_ms),
            game.playtime_minutes.map(i64::from),
            p,
            id,
        ],
    )?;
    Ok(())
}

fn mean_completion_changed(previous: Option<f64>, current: Option<f64>) -> bool {
    match (previous, current) {
        (None, None) => false,
        (None, Some(_)) | (Some(_), None) => true,
        (Some(prev), Some(curr)) => (prev - curr).abs() >= 0.05 - 1e-9,
    }
}

struct RawGameListRow {
    platform: String,
    external_id: String,
    title: String,
    cover_url: Option<String>,
    icon_url: Option<String>,
    sub_platform: Option<String>,
    last_played_at: Option<i64>,
    playtime_minutes: Option<i64>,
    last_activity_at: Option<i64>,
    detail_synced_at: Option<i64>,
    summary_earned: Option<i64>,
    summary_total: Option<i64>,
    award_kind: Option<String>,
    award_at: Option<i64>,
    base_total: i64,
    base_earned: i64,
    dlc_total: i64,
    dlc_earned: i64,
    dlc_groups: i64,
    base_platinum: i64,
    base_gold: i64,
    base_silver: i64,
    base_bronze: i64,
    base_points_known: i64,
    base_points_total: i64,
    base_points_earned: i64,
    platinum_at: Option<i64>,
    first_unlock_at: Option<i64>,
    last_base_unlock_at: Option<i64>,
    last_unlock_at: Option<i64>,
    rare_earned: i64,
    mean_rarity: Option<f64>,
}
