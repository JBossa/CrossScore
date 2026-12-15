//! Repositorio de arte por juego (`game_art`), con reglas de reintento.

use std::collections::BTreeMap;
use std::time::Duration;

use chrono::TimeDelta;
use logros_model::{Game, GameArt, GameKey, Timestamp};
use rusqlite::{Row, params};

use crate::error::StoreError;
use crate::notify::ChangeTopic;
use crate::store::{Store, opt_from_ms, opt_to_i32, parse_enum, to_ms};
use crate::types::{ART_RETRY_FAILED, ART_RETRY_NOT_FOUND};

const ART_GAME_SELECT: &str =
    "SELECT g.platform, g.external_id, COALESCE(NULLIF(a.search_title, ''), g.title),
            g.cover_url, g.icon_url, g.sub_platform, g.last_played_at, g.playtime_minutes
     FROM game g
     LEFT JOIN game_art a ON a.platform = g.platform AND a.game_id = g.external_id";

// Un título manual deja fetched_at = 0. Se comprueba aparte para reintentar de inmediato,
// incluso si el corte del plazo de reintento es cero o anterior.
const ART_PENDING: &str =
    "a.platform IS NULL OR (a.found = 0 AND (a.fetched_at = 0 OR a.fetched_at < ?1))";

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

    /// Devuelve el juego con su título de búsqueda de arte, o `None` si no existe.
    pub fn game_for_art(&self, key: &GameKey) -> Result<Option<Game>, StoreError> {
        let conn = self.lock_conn();
        let mut stmt = conn.prepare_cached(&format!(
            "{ART_GAME_SELECT} WHERE g.platform = ?1 AND g.external_id = ?2"
        ))?;
        let mut rows = stmt.query(params![key.platform.as_str(), &key.external_id])?;
        rows.next()?.map(read_art_game).transpose()
    }

    /// Devuelve el juego con su título de búsqueda si su arte sigue pendiente.
    pub fn game_needing_art(
        &self,
        key: &GameKey,
        now: Timestamp,
        retry_not_found_after: Duration,
    ) -> Result<Option<Game>, StoreError> {
        let before = art_retry_cutoff(now, retry_not_found_after);
        let conn = self.lock_conn();
        let mut stmt = conn.prepare_cached(&format!(
            "{ART_GAME_SELECT}
             WHERE g.platform = ?2 AND g.external_id = ?3 AND ({ART_PENDING})"
        ))?;
        let mut rows = stmt.query(params![before, key.platform.as_str(), &key.external_id])?;
        rows.next()?.map(read_art_game).transpose()
    }

    /// Juegos con arte pendiente o cuyo plazo de reintento venció, los más recientes primero.
    pub fn games_needing_art(
        &self,
        now: Timestamp,
        retry_not_found_after: Duration,
        limit: i32,
    ) -> Result<Vec<Game>, StoreError> {
        let before = art_retry_cutoff(now, retry_not_found_after);
        let conn = self.lock_conn();
        let mut stmt = conn.prepare(&format!(
            "WITH unlock_agg AS (
                 SELECT platform, game_id, MAX(unlocked_at) AS last_unlock_at
                 FROM unlock
                 WHERE unlocked_at > 0
                 GROUP BY platform, game_id
             )
             {ART_GAME_SELECT}
             LEFT JOIN unlock_agg ua ON ua.platform = g.platform AND ua.game_id = g.external_id
             WHERE {ART_PENDING}
             ORDER BY COALESCE(MAX(g.last_activity_at, ua.last_unlock_at), g.last_activity_at, ua.last_unlock_at) DESC,
                      (g.last_played_at IS NULL), g.last_played_at DESC
             LIMIT ?2"
        ))?;
        let mut rows = stmt.query(params![before, i64::from(limit)])?;
        let mut out = Vec::new();
        while let Some(row) = rows.next()? {
            out.push(read_art_game(row)?);
        }
        Ok(out)
    }

    /// Fija el título de búsqueda (vacío o ausente usa el de la plataforma) y deja el arte pendiente.
    pub fn set_art_search_title(
        &self,
        key: &GameKey,
        title: Option<&str>,
    ) -> Result<(), StoreError> {
        let title = title.map(str::trim).filter(|title| !title.is_empty());
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT INTO game_art(platform, game_id, search_title, fetched_at, found) \
                 VALUES (?1, ?2, ?3, 0, 0) \
                 ON CONFLICT(platform, game_id) DO UPDATE SET \
                     search_title = excluded.search_title, sgdb_id = NULL, hero_url = NULL, \
                     logo_url = NULL, portrait_url = NULL, portrait_thumb_url = NULL, \
                     fetched_at = 0, found = 0",
                params![key.platform.as_str(), &key.external_id, title],
            )?;
        }
        self.notify(&[ChangeTopic::GameArt]);
        Ok(())
    }

    pub fn save_art_found(
        &self,
        key: &GameKey,
        art: &GameArt,
        at: Timestamp,
    ) -> Result<(), StoreError> {
        self.save_art_result(key, Some(art), at)
    }

    pub fn save_art_not_found(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        self.save_art_result(key, None, at)
    }

    /// Un fallo puntual de búsqueda se reintenta al cabo de [`ART_RETRY_FAILED`] (1 día),
    /// no de [`ART_RETRY_NOT_FOUND`] (30 días), adelantando `fetched_at` sin cambiar el esquema.
    pub fn save_art_failed(&self, key: &GameKey, at: Timestamp) -> Result<(), StoreError> {
        let delta = TimeDelta::from_std(ART_RETRY_NOT_FOUND.saturating_sub(ART_RETRY_FAILED))
            .unwrap_or(TimeDelta::MAX);
        self.save_art_result(key, None, at - delta)
    }

    fn save_art_result(
        &self,
        key: &GameKey,
        art: Option<&GameArt>,
        at: Timestamp,
    ) -> Result<(), StoreError> {
        let found = art.is_some();
        let empty_art = GameArt::default();
        let art = art.unwrap_or(&empty_art);
        {
            let conn = self.lock_conn();
            conn.execute(
                "INSERT INTO game_art(\
                     platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, \
                     portrait_thumb_url, fetched_at, found\
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9) \
                 ON CONFLICT(platform, game_id) DO UPDATE SET \
                     sgdb_id = excluded.sgdb_id, hero_url = excluded.hero_url, \
                     logo_url = excluded.logo_url, portrait_url = excluded.portrait_url, \
                     portrait_thumb_url = excluded.portrait_thumb_url, \
                     fetched_at = excluded.fetched_at, found = excluded.found",
                params![
                    key.platform.as_str(),
                    &key.external_id,
                    art.sgdb_id,
                    &art.hero_url,
                    &art.logo_url,
                    &art.portrait_url,
                    &art.portrait_thumb_url,
                    to_ms(at),
                    found,
                ],
            )?;
        }
        self.notify(&[ChangeTopic::GameArt]);
        Ok(())
    }
}

fn art_retry_cutoff(now: Timestamp, retry_not_found_after: Duration) -> i64 {
    let delta = TimeDelta::from_std(retry_not_found_after).unwrap_or(TimeDelta::MAX);
    to_ms(now - delta)
}

fn read_art_game(row: &Row<'_>) -> Result<Game, StoreError> {
    Ok(Game {
        key: GameKey {
            platform: parse_enum(&row.get::<_, String>(0)?)?,
            external_id: row.get(1)?,
        },
        title: row.get(2)?,
        cover_url: row.get(3)?,
        icon_url: row.get(4)?,
        sub_platform: row.get(5)?,
        last_played_at: opt_from_ms(row.get(6)?)?,
        playtime_minutes: opt_to_i32("playtime_minutes", row.get(7)?)?,
    })
}
