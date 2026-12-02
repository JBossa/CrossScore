//! Repositorio de arte por juego (`game_art`), con reglas de reintento.

use std::collections::BTreeMap;
use std::time::Duration;

use chrono::TimeDelta;
use logros_model::{Game, GameArt, GameKey, Timestamp};
use rusqlite::params;

use crate::error::StoreError;
use crate::notify::ChangeTopic;
use crate::store::{Store, opt_from_ms, opt_to_i32, parse_enum, to_ms};
use crate::types::{ART_RETRY_FAILED, ART_RETRY_NOT_FOUND};

impl Store {
    /// Solo los juegos con arte encontrado (`found = 1`).
    pub fn found_art(&self) -> Result<BTreeMap<GameKey, GameArt>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, portrait_thumb_url \
             FROM game_art WHERE found = 1",
        )?;
        let rows = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, Option<i64>>(2)?,
                r.get::<_, Option<String>>(3)?,
                r.get::<_, Option<String>>(4)?,
                r.get::<_, Option<String>>(5)?,
                r.get::<_, Option<String>>(6)?,
            ))
        })?;
        let mut out = BTreeMap::new();
        for row in rows {
            let (platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, portrait_thumb_url) =
                row?;
            out.insert(
                GameKey {
                    platform: parse_enum(&platform)?,
                    external_id: game_id,
                },
                GameArt {
                    sgdb_id,
                    hero_url,
                    logo_url,
                    portrait_url,
                    portrait_thumb_url,
                },
            );
        }
        Ok(out)
    }

    /// Juegos sin fila de arte, o «no encontrados» hace más de `retry_not_found_after`; los más recientes primero.
    pub fn games_needing_art(
        &self,
        now: Timestamp,
        retry_not_found_after: Duration,
        limit: i32,
    ) -> Result<Vec<Game>, StoreError> {
        let delta = TimeDelta::from_std(retry_not_found_after).unwrap_or(TimeDelta::MAX);
        let before = to_ms(now - delta);

        let conn = self.lock_conn();
        let mut stmt = conn.prepare(
            "SELECT g.platform, g.external_id, g.title, g.cover_url, g.icon_url, g.sub_platform, \
             g.last_played_at, g.playtime_minutes \
             FROM game g \
             LEFT JOIN game_art a ON a.platform = g.platform AND a.game_id = g.external_id \
             WHERE a.platform IS NULL OR (a.found = 0 AND a.fetched_at < ?1) \
             ORDER BY (g.last_activity_at IS NULL), g.last_activity_at DESC, \
                      (g.last_played_at IS NULL), g.last_played_at DESC \
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![before, i64::from(limit)], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, Option<String>>(3)?,
                r.get::<_, Option<String>>(4)?,
                r.get::<_, Option<String>>(5)?,
                r.get::<_, Option<i64>>(6)?,
                r.get::<_, Option<i64>>(7)?,
            ))
        })?;
        let mut out = Vec::new();
        for row in rows {
            let (
                platform,
                external_id,
                title,
                cover_url,
                icon_url,
                sub_platform,
                last_played_at,
                playtime_minutes,
            ) = row?;
            out.push(Game {
                key: GameKey {
                    platform: parse_enum(&platform)?,
                    external_id,
                },
                title,
                cover_url,
                icon_url,
                sub_platform,
                last_played_at: opt_from_ms(last_played_at)?,
                playtime_minutes: opt_to_i32("playtime_minutes", playtime_minutes)?,
            });
        }
        Ok(out)
    }

    pub fn save_art_found(
        &self,
        key: &GameKey,
        art: &GameArt,
        at: Timestamp,
    ) -> Result<(), StoreError> {
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT OR REPLACE INTO game_art(\
                     platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, \
                     portrait_thumb_url, fetched_at, found\
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 1)",
                params![
                    key.platform.as_str(),
                    &key.external_id,
                    art.sgdb_id,
                    &art.hero_url,
                    &art.logo_url,
                    &art.portrait_url,
                    &art.portrait_thumb_url,
                    to_ms(at),
                ],
            )?;
        }
        self.notify(&[ChangeTopic::GameArt]);
        Ok(())
    }

    pub fn save_art_not_found(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT OR REPLACE INTO game_art(\
                     platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, \
                     portrait_thumb_url, fetched_at, found\
                 ) VALUES (?1, ?2, NULL, NULL, NULL, NULL, NULL, ?3, 0)",
                params![key.platform.as_str(), &key.external_id, to_ms(at)],
            )?;
        }
        self.notify(&[ChangeTopic::GameArt]);
        Ok(())
    }

    /// Un fallo puntual de búsqueda se reintenta al cabo de [`ART_RETRY_FAILED`] (1 día),
    /// no de [`ART_RETRY_NOT_FOUND`] (30 días), adelantando `fetched_at` sin cambiar el esquema.
    pub fn save_art_failed(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        let delta = TimeDelta::from_std(ART_RETRY_NOT_FOUND.saturating_sub(ART_RETRY_FAILED))
            .unwrap_or(TimeDelta::MAX);
        let adjusted_ms = to_ms(at - delta);
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT OR REPLACE INTO game_art(\
                     platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, \
                     portrait_thumb_url, fetched_at, found\
                 ) VALUES (?1, ?2, NULL, NULL, NULL, NULL, NULL, ?3, 0)",
                params![key.platform.as_str(), &key.external_id, adjusted_ms],
            )?;
        }
        self.notify(&[ChangeTopic::GameArt]);
        Ok(())
    }
}
