//! Tier lists. Solo se guardan los niveles y las decisiones del usuario.
//! Los filtros y el estado de completado se evalúan sobre la biblioteca actual.

use std::cmp::Reverse;
use std::collections::{HashMap, HashSet};
use std::str::FromStr;

use logros_metrics::is_completed;
use logros_model::{Game, GameKey, Platform, Timestamp, UnknownVariant};
use rusqlite::{OptionalExtension, Transaction, params};

use crate::store::{opt_parse_enum, parse_enum, to_ms};
use crate::{ChangeTopic, GameListEntry, Store, StoreError};

pub(super) const MAX_LIST_NAME: usize = 80;

const DEFAULT_TIERS: [(&str, &str); 5] = [
    ("S", "#FF7F7F"),
    ("A", "#FFBF7F"),
    ("B", "#FFDF7F"),
    ("C", "#BFFF7F"),
    ("D", "#7FBFFF"),
];

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum TierListSourceKind {
    Played,
    Completed,
    Platinum,
    Manual,
}

impl TierListSourceKind {
    pub const fn as_str(&self) -> &'static str {
        match self {
            Self::Played => "PLAYED",
            Self::Completed => "COMPLETED",
            Self::Platinum => "PLATINUM",
            Self::Manual => "MANUAL",
        }
    }
}

impl FromStr for TierListSourceKind {
    type Err = UnknownVariant;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "PLAYED" => Ok(Self::Played),
            "COMPLETED" => Ok(Self::Completed),
            "PLATINUM" => Ok(Self::Platinum),
            "MANUAL" => Ok(Self::Manual),
            other => Err(UnknownVariant(other.to_owned())),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TierListSource {
    pub kind: TierListSourceKind,
    pub platform: Option<Platform>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TierListGame {
    pub game: Game,
    pub completed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TierListTier {
    pub id: i64,
    pub name: String,
    pub color: String,
    pub games: Vec<TierListGame>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TierListView {
    pub id: i64,
    pub name: String,
    pub source: TierListSource,
    pub tiers: Vec<TierListTier>,
    pub unranked: Vec<TierListGame>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TierListSummary {
    pub id: i64,
    pub name: String,
    pub source: TierListSource,
    pub ranked: u32,
    pub total: u32,
    pub preview: Vec<TierListGame>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TierDraft {
    pub id: Option<i64>,
    pub name: String,
    pub color: String,
}

fn completed(entry: &GameListEntry) -> bool {
    is_completed(
        entry.base,
        entry.platinum_at.is_some(),
        entry.ra_award.as_ref().map(|a| a.kind),
    )
}

impl TierListSource {
    fn matches(&self, entry: &GameListEntry) -> bool {
        if self.platform.is_some_and(|p| p != entry.game.key.platform) {
            return false;
        }
        match self.kind {
            TierListSourceKind::Played => {
                entry.base.earned > 0 || entry.game.playtime_minutes.unwrap_or(0) > 0
            }
            TierListSourceKind::Completed => completed(entry),
            TierListSourceKind::Platinum => {
                entry.game.key.platform == Platform::Psn && entry.platinum_at.is_some()
            }
            TierListSourceKind::Manual => false,
        }
    }
}

impl From<&GameListEntry> for TierListGame {
    fn from(entry: &GameListEntry) -> Self {
        Self {
            game: entry.game.clone(),
            completed: completed(entry),
        }
    }
}

struct Entry {
    tier_id: Option<i64>,
    position: i64,
    manual: bool,
    excluded: bool,
}

struct StoredList {
    id: i64,
    name: String,
    source: TierListSource,
    tiers: Vec<TierListTier>,
    entries: HashMap<GameKey, Entry>,
}

struct Distribution<'a> {
    ranked: Vec<(usize, i64, &'a GameListEntry)>,
    unranked: Vec<&'a GameListEntry>,
}

impl StoredList {
    // Se recorre la biblioteca para ocultar las entradas de juegos desvinculados sin borrarlas.
    fn distribute<'a>(&self, games: &'a [GameListEntry]) -> Distribution<'a> {
        let mut ranked = Vec::new();
        let mut unranked = Vec::new();
        for game in games {
            let entry = self.entries.get(&game.game.key);
            if entry.is_some_and(|e| e.excluded) {
                continue;
            }
            if let Some(Entry {
                tier_id: Some(id),
                position,
                ..
            }) = entry
            {
                if let Some(index) = self.tiers.iter().position(|t| t.id == *id) {
                    ranked.push((index, *position, game));
                }
            } else if entry.is_some_and(|e| e.manual) || self.source.matches(game) {
                unranked.push(game);
            }
        }
        ranked.sort_unstable_by_key(|&(tier, position, _)| (tier, position));
        Distribution { ranked, unranked }
    }

    fn summary(self, games: &[GameListEntry]) -> TierListSummary {
        let distribution = self.distribute(games);
        let ranked = distribution.ranked.len() as u32;
        TierListSummary {
            id: self.id,
            name: self.name,
            source: self.source,
            ranked,
            total: ranked + distribution.unranked.len() as u32,
            preview: distribution
                .ranked
                .into_iter()
                .take(5)
                .map(|(_, _, g)| TierListGame::from(g))
                .collect(),
        }
    }

    fn view(mut self, games: &[GameListEntry]) -> TierListView {
        let Distribution {
            ranked,
            mut unranked,
        } = self.distribute(games);
        for (index, _, game) in ranked {
            self.tiers[index].games.push(game.into());
        }
        unranked.sort_by_cached_key(|g| {
            let latest = g
                .platinum_at
                .max(g.last_unlock_at)
                .max(g.game.last_played_at);
            (Reverse(latest), g.game.title.to_lowercase())
        });
        TierListView {
            id: self.id,
            name: self.name,
            source: self.source,
            tiers: self.tiers,
            unranked: unranked.into_iter().map(TierListGame::from).collect(),
        }
    }
}

fn read_lists(tx: &Transaction<'_>, id: Option<i64>) -> Result<Vec<StoredList>, StoreError> {
    let mut stmt = tx.prepare(
        "SELECT id, name, source_kind, source_platform FROM tier_list
         WHERE ?1 IS NULL OR id = ?1 ORDER BY position",
    )?;
    let mut rows = stmt.query([id])?;
    let mut lists = Vec::new();
    let mut indices = HashMap::new();
    while let Some(row) = rows.next()? {
        let id = row.get(0)?;
        indices.insert(id, lists.len());
        lists.push(StoredList {
            id,
            name: row.get(1)?,
            source: TierListSource {
                kind: parse_enum(&row.get::<_, String>(2)?)?,
                platform: opt_parse_enum(row.get(3)?)?,
            },
            tiers: Vec::new(),
            entries: HashMap::new(),
        });
    }
    if lists.is_empty() {
        return Ok(lists);
    }

    let mut stmt = tx.prepare(
        "SELECT list_id, id, name, color FROM tier_list_tier
         WHERE ?1 IS NULL OR list_id = ?1 ORDER BY position",
    )?;
    let mut rows = stmt.query([id])?;
    while let Some(row) = rows.next()? {
        if let Some(&index) = indices.get(&row.get::<_, i64>(0)?) {
            lists[index].tiers.push(TierListTier {
                id: row.get(1)?,
                name: row.get(2)?,
                color: row.get(3)?,
                games: Vec::new(),
            });
        }
    }
    let mut stmt = tx.prepare(
        "SELECT list_id, platform, external_id, tier_id, position, manual, excluded
         FROM tier_list_entry WHERE ?1 IS NULL OR list_id = ?1",
    )?;
    let mut rows = stmt.query([id])?;
    while let Some(row) = rows.next()? {
        if let Some(&index) = indices.get(&row.get::<_, i64>(0)?) {
            let key = GameKey {
                platform: parse_enum(&row.get::<_, String>(1)?)?,
                external_id: row.get(2)?,
            };
            lists[index].entries.insert(
                key,
                Entry {
                    tier_id: row.get(3)?,
                    position: row.get(4)?,
                    manual: row.get(5)?,
                    excluded: row.get(6)?,
                },
            );
        }
    }
    Ok(lists)
}

impl Store {
    fn tier_list_snapshot(
        &self,
        id: Option<i64>,
    ) -> Result<(Vec<StoredList>, Vec<GameListEntry>), StoreError> {
        let mut conn = self.lock_conn();
        let tx = conn.transaction()?;
        let lists = read_lists(&tx, id)?;
        let games = if lists.is_empty() {
            Vec::new()
        } else {
            Self::read_game_list(&tx)?
        };
        tx.commit()?;
        Ok((lists, games))
    }

    /// Galería en orden de posición. Todas las listas comparten una sola lectura de la biblioteca.
    pub fn tier_lists(&self) -> Result<Vec<TierListSummary>, StoreError> {
        let (lists, games) = self.tier_list_snapshot(None)?;
        Ok(lists.into_iter().map(|list| list.summary(&games)).collect())
    }

    pub fn tier_list(&self, id: i64) -> Result<Option<TierListView>, StoreError> {
        let (mut lists, games) = self.tier_list_snapshot(Some(id))?;
        Ok(lists.pop().map(|list| list.view(&games)))
    }

    pub(super) fn write_tier_list<T>(
        &self,
        write: impl FnOnce(&Transaction<'_>) -> Result<T, StoreError>,
    ) -> Result<T, StoreError> {
        let result = {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            let result = write(&tx)?;
            tx.commit()?;
            result
        };
        self.notify(&[ChangeTopic::TierLists]);
        Ok(result)
    }

    pub fn create_tier_list(
        &self,
        name: &str,
        source: &TierListSource,
        now: Timestamp,
    ) -> Result<i64, StoreError> {
        let name = checked_list_name(name)?;
        self.write_tier_list(|tx| {
            let id = insert_list(tx, name, source, now)?;
            for (position, (name, color)) in (0..).zip(DEFAULT_TIERS) {
                insert_tier(tx, id, name, color, position)?;
            }
            Ok(id)
        })
    }

    pub fn update_tier_list(
        &self,
        id: i64,
        name: &str,
        source: &TierListSource,
        now: Timestamp,
    ) -> Result<(), StoreError> {
        let name = checked_list_name(name)?;
        self.write_tier_list(|tx| {
            let count = tx.execute(
                "UPDATE tier_list SET name = ?2, source_kind = ?3, source_platform = ?4,
                 updated_at = ?5 WHERE id = ?1",
                params![
                    id,
                    name,
                    source.kind.as_str(),
                    source.platform.as_ref().map(Platform::as_str),
                    to_ms(now)
                ],
            )?;
            if count == 0 {
                return Err(StoreError::TierListNotFound(id));
            }
            Ok(())
        })
    }

    pub fn delete_tier_list(&self, id: i64) -> Result<(), StoreError> {
        self.write_tier_list(|tx| {
            tx.execute("DELETE FROM tier_list_entry WHERE list_id = ?1", [id])?;
            tx.execute("DELETE FROM tier_list_tier WHERE list_id = ?1", [id])?;
            if tx.execute("DELETE FROM tier_list WHERE id = ?1", [id])? == 0 {
                return Err(StoreError::TierListNotFound(id));
            }
            Ok(())
        })
    }

    /// Sustituye los niveles conservando los juegos de cada nivel que mantiene su identificador.
    pub fn set_tier_list_tiers(
        &self,
        id: i64,
        tiers: &[TierDraft],
        now: Timestamp,
    ) -> Result<(), StoreError> {
        check_tier_count(tiers.len())?;
        self.write_tier_list(|tx| {
            touch_list(tx, id, now)?;
            let mut stmt = tx.prepare("SELECT id FROM tier_list_tier WHERE list_id = ?1")?;
            let mut remaining = stmt
                .query_map([id], |r| r.get::<_, i64>(0))?
                .collect::<Result<HashSet<_>, _>>()?;
            let mut seen = HashSet::new();
            for (position, tier) in (0..).zip(tiers) {
                let name = checked_tier_name(&tier.name)?;
                let color = checked_color(&tier.color)?;
                if let Some(tier_id) = tier.id {
                    if !seen.insert(tier_id) {
                        return Err(StoreError::InvalidTierList("El mismo nivel aparece más de una vez.".into()));
                    }
                    if !remaining.remove(&tier_id) {
                        return Err(StoreError::TierNotFound(tier_id));
                    }
                    tx.execute(
                        "UPDATE tier_list_tier SET name = ?2, color = ?3, position = ?4 WHERE id = ?1",
                        params![tier_id, name, color, position],
                    )?;
                } else {
                    insert_tier(tx, id, name, &color, position)?;
                }
            }
            for tier_id in remaining {
                tx.execute(
                    "DELETE FROM tier_list_entry
                     WHERE list_id = ?1 AND tier_id = ?2 AND manual = 0 AND excluded = 0",
                    params![id, tier_id],
                )?;
                tx.execute(
                    "UPDATE tier_list_entry SET tier_id = NULL, position = 0
                     WHERE list_id = ?1 AND tier_id = ?2",
                    params![id, tier_id],
                )?;
                tx.execute("DELETE FROM tier_list_tier WHERE id = ?1", [tier_id])?;
            }
            Ok(())
        })
    }

    /// El índice se interpreta en el nivel de destino después de sacar el juego de su posición anterior.
    pub fn place_tier_list_game(
        &self,
        id: i64,
        key: &GameKey,
        tier_id: Option<i64>,
        index: u32,
        now: Timestamp,
    ) -> Result<(), StoreError> {
        self.write_tier_list(|tx| {
            touch_list(tx, id, now)?;
            detach_game(tx, id, key)?;
            let platform = key.platform.as_str();
            if let Some(tier_id) = tier_id {
                let exists: bool = tx.query_row(
                    "SELECT EXISTS(SELECT 1 FROM tier_list_tier WHERE list_id = ?1 AND id = ?2)",
                    params![id, tier_id],
                    |r| r.get(0),
                )?;
                if !exists {
                    return Err(StoreError::TierNotFound(tier_id));
                }
                // El índice visible no cuenta los juegos de cuentas desvinculadas.
                let position: i64 = tx.query_row(
                    "SELECT COALESCE(
                        (SELECT e.position FROM tier_list_entry e JOIN game USING (platform, external_id)
                         WHERE e.list_id = ?1 AND e.tier_id = ?2
                         ORDER BY e.position LIMIT 1 OFFSET ?3),
                        (SELECT COUNT(*) FROM tier_list_entry WHERE list_id = ?1 AND tier_id = ?2)
                     )",
                    params![id, tier_id, index],
                    |r| r.get(0),
                )?;
                tx.execute(
                    "UPDATE tier_list_entry SET position = position + 1
                     WHERE list_id = ?1 AND tier_id = ?2 AND position >= ?3",
                    params![id, tier_id, position],
                )?;
                tx.execute(
                    "INSERT INTO tier_list_entry(list_id, platform, external_id, tier_id, position)
                     VALUES (?1, ?2, ?3, ?4, ?5)
                     ON CONFLICT(list_id, platform, external_id) DO UPDATE SET
                     tier_id = ?4, position = ?5, excluded = 0",
                    params![id, platform, key.external_id, tier_id, position],
                )?;
            } else {
                tx.execute(
                    "DELETE FROM tier_list_entry WHERE list_id = ?1 AND platform = ?2 AND external_id = ?3
                     AND manual = 0 AND excluded = 0",
                    params![id, platform, key.external_id],
                )?;
            }
            Ok(())
        })
    }

    pub fn add_tier_list_game(
        &self,
        id: i64,
        key: &GameKey,
        now: Timestamp,
    ) -> Result<(), StoreError> {
        self.write_tier_list(|tx| {
            touch_list(tx, id, now)?;
            tx.execute(
                "INSERT INTO tier_list_entry(list_id, platform, external_id, manual) VALUES (?1, ?2, ?3, 1)
                 ON CONFLICT(list_id, platform, external_id) DO UPDATE SET manual = 1, excluded = 0",
                params![id, key.platform.as_str(), key.external_id],
            )?;
            Ok(())
        })
    }

    pub fn remove_tier_list_game(
        &self,
        id: i64,
        key: &GameKey,
        now: Timestamp,
    ) -> Result<(), StoreError> {
        self.write_tier_list(|tx| {
            touch_list(tx, id, now)?;
            detach_game(tx, id, key)?;
            tx.execute(
                "INSERT INTO tier_list_entry(list_id, platform, external_id, excluded) VALUES (?1, ?2, ?3, 1)
                 ON CONFLICT(list_id, platform, external_id) DO UPDATE SET manual = 0, excluded = 1",
                params![id, key.platform.as_str(), key.external_id],
            )?;
            Ok(())
        })
    }
}

pub(super) fn check_tier_count(count: usize) -> Result<(), StoreError> {
    if !(1..=20).contains(&count) {
        return Err(StoreError::InvalidTierList(
            "Una tier list necesita entre 1 y 20 niveles.".into(),
        ));
    }
    Ok(())
}

pub(super) fn checked_list_name(name: &str) -> Result<&str, StoreError> {
    checked_name(name, MAX_LIST_NAME, "de la lista")
}

pub(super) fn checked_tier_name(name: &str) -> Result<&str, StoreError> {
    checked_name(name, 24, "del nivel")
}

fn checked_name<'a>(name: &'a str, max: usize, subject: &str) -> Result<&'a str, StoreError> {
    let name = name.trim();
    if name.is_empty() || name.chars().count() > max {
        return Err(StoreError::InvalidTierList(format!(
            "El nombre {subject} debe tener entre 1 y {max} caracteres."
        )));
    }
    Ok(name)
}

pub(super) fn checked_color(color: &str) -> Result<String, StoreError> {
    if color.len() != 7
        || !color.starts_with('#')
        || !color[1..].bytes().all(|b| b.is_ascii_hexdigit())
    {
        return Err(StoreError::InvalidTierList(
            "El color debe tener el formato #RRGGBB.".into(),
        ));
    }
    Ok(color.to_ascii_uppercase())
}

fn touch_list(tx: &Transaction<'_>, id: i64, now: Timestamp) -> Result<(), StoreError> {
    if tx.execute(
        "UPDATE tier_list SET updated_at = ?2 WHERE id = ?1",
        params![id, to_ms(now)],
    )? == 0
    {
        return Err(StoreError::TierListNotFound(id));
    }
    Ok(())
}

pub(super) fn insert_list(
    tx: &Transaction<'_>,
    name: &str,
    source: &TierListSource,
    now: Timestamp,
) -> Result<i64, StoreError> {
    tx.execute("UPDATE tier_list SET position = position + 1", [])?;
    tx.execute(
        "INSERT INTO tier_list(name, source_kind, source_platform, position, created_at, updated_at)
         VALUES (?1, ?2, ?3, 0, ?4, ?4)",
        params![
            name, source.kind.as_str(), source.platform.as_ref().map(Platform::as_str), to_ms(now)
        ],
    )?;
    Ok(tx.last_insert_rowid())
}

pub(super) fn insert_tier(
    tx: &Transaction<'_>,
    id: i64,
    name: &str,
    color: &str,
    position: i64,
) -> Result<i64, StoreError> {
    tx.execute(
        "INSERT INTO tier_list_tier(list_id, name, color, position) VALUES (?1, ?2, ?3, ?4)",
        params![id, name, color, position],
    )?;
    Ok(tx.last_insert_rowid())
}

// Se compactan también las posiciones de juegos temporalmente ausentes de la biblioteca.
fn detach_game(tx: &Transaction<'_>, id: i64, key: &GameKey) -> Result<(), StoreError> {
    let params = params![id, key.platform.as_str(), key.external_id];
    let previous = tx
        .query_row(
            "SELECT tier_id, position FROM tier_list_entry
             WHERE list_id = ?1 AND platform = ?2 AND external_id = ?3 AND tier_id IS NOT NULL",
            params,
            |r| Ok((r.get::<_, i64>(0)?, r.get::<_, i64>(1)?)),
        )
        .optional()?;
    if let Some((tier_id, position)) = previous {
        tx.execute(
            "UPDATE tier_list_entry SET tier_id = NULL, position = 0
             WHERE list_id = ?1 AND platform = ?2 AND external_id = ?3",
            params,
        )?;
        tx.execute(
            "UPDATE tier_list_entry SET position = position - 1
             WHERE list_id = ?1 AND tier_id = ?2 AND position > ?3",
            params![id, tier_id, position],
        )?;
    }
    Ok(())
}
