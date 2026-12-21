//! Intercambio de tier lists entre dispositivos. Los identificadores locales no salen del store.

use std::collections::{HashMap, HashSet};

use logros_model::{Platform, Timestamp};
use rusqlite::{OptionalExtension, Transaction, params};
use serde_json::{Value, json};

use crate::tier_lists::{
    MAX_LIST_NAME, check_tier_count, checked_color, checked_list_name, checked_tier_name,
    insert_list, insert_tier,
};
use crate::{Store, StoreError, TierListSource, TierListSourceKind};

const FORMAT: &str = "logros.tierlist";
const VERSION: u32 = 1;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TierListImport {
    pub list_id: i64,
    pub skipped: u32,
}

impl Store {
    pub fn export_tier_list(&self, id: i64) -> Result<String, StoreError> {
        let file = {
            let mut conn = self.lock_conn();
            let tx = conn.transaction()?;
            let file = read_file(&tx, id)?;
            tx.commit()?;
            file
        };
        Ok(serde_json::to_string_pretty(&file)?)
    }

    pub fn import_tier_list(
        &self,
        json: &str,
        now: Timestamp,
    ) -> Result<TierListImport, StoreError> {
        let json = json.strip_prefix('\u{feff}').unwrap_or(json);
        let file: Value = serde_json::from_str(json)
            .map_err(|e| StoreError::InvalidTierListFile(e.to_string()))?;
        if file["format"] != FORMAT || file["version"] != VERSION {
            return Err(StoreError::InvalidTierListFile(
                "formato o versión no soportados".into(),
            ));
        }
        self.write_tier_list(|tx| import_file(tx, &file, now))
            .map_err(|e| match e {
                StoreError::InvalidTierList(reason) => StoreError::InvalidTierListFile(reason),
                StoreError::InvalidEnum(variant) => {
                    StoreError::InvalidTierListFile(variant.to_string())
                }
                other => other,
            })
    }
}

fn read_file(tx: &Transaction<'_>, id: i64) -> Result<Value, StoreError> {
    let (name, kind, platform) = tx
        .query_row(
            "SELECT name, source_kind, source_platform FROM tier_list WHERE id = ?1",
            [id],
            |r| {
                Ok((
                    r.get::<_, String>(0)?,
                    r.get::<_, String>(1)?,
                    r.get::<_, Option<String>>(2)?,
                ))
            },
        )
        .optional()?
        .ok_or(StoreError::TierListNotFound(id))?;

    // Conserva también las decisiones sobre juegos de una cuenta desvinculada.
    let mut stmt = tx.prepare(
        "SELECT e.tier_id, e.manual, e.excluded, e.platform, e.external_id, COALESCE(g.title, '')
         FROM tier_list_entry e LEFT JOIN game g USING (platform, external_id)
         WHERE e.list_id = ?1 ORDER BY e.tier_id, e.position, e.platform, e.external_id",
    )?;
    let mut rows = stmt.query([id])?;
    let mut ranked: HashMap<i64, Vec<Value>> = HashMap::new();
    let mut added = Vec::new();
    let mut excluded = Vec::new();
    while let Some(row) = rows.next()? {
        let manual = row.get::<_, bool>(1)?;
        let mut game = json!({
            "platform": row.get::<_, String>(3)?,
            "id": row.get::<_, String>(4)?,
            "title": row.get::<_, String>(5)?,
        });
        if row.get::<_, bool>(2)? {
            excluded.push(game);
        } else if let Some(tier) = row.get::<_, Option<i64>>(0)? {
            if manual {
                game["manual"] = Value::Bool(true);
            }
            ranked.entry(tier).or_default().push(game);
        } else if manual {
            added.push(game);
        }
    }

    let mut stmt = tx.prepare(
        "SELECT id, name, color FROM tier_list_tier WHERE list_id = ?1 ORDER BY position",
    )?;
    let mut rows = stmt.query([id])?;
    let mut tiers = Vec::new();
    while let Some(row) = rows.next()? {
        let tier_id = row.get::<_, i64>(0)?;
        tiers.push(json!({
            "name": row.get::<_, String>(1)?,
            "color": row.get::<_, String>(2)?,
            "games": ranked.remove(&tier_id).unwrap_or_default(),
        }));
    }
    Ok(json!({
        "format": FORMAT,
        "version": VERSION,
        "name": name,
        "source": { "kind": kind, "platform": platform },
        "tiers": tiers,
        "added": added,
        "excluded": excluded,
    }))
}

fn text<'a>(object: &'a Value, field: &str) -> Result<&'a str, StoreError> {
    object[field]
        .as_str()
        .ok_or_else(|| StoreError::InvalidTierListFile(format!("se esperaba texto en {field}")))
}

fn array<'a>(object: &'a Value, field: &str) -> Result<&'a [Value], StoreError> {
    object[field]
        .as_array()
        .map(Vec::as_slice)
        .ok_or_else(|| StoreError::InvalidTierListFile(format!("se esperaba una lista en {field}")))
}

fn import_file(
    tx: &Transaction<'_>,
    file: &Value,
    now: Timestamp,
) -> Result<TierListImport, StoreError> {
    let mut name = checked_list_name(text(file, "name")?)?.to_owned();
    let source = &file["source"];
    let source = TierListSource {
        kind: text(source, "kind")?.parse()?,
        platform: match &source["platform"] {
            Value::Null => None,
            _ => Some(text(source, "platform")?.parse()?),
        },
    };
    let tiers = array(file, "tiers")?;
    check_tier_count(tiers.len())?;
    let exists: bool = tx.query_row(
        "SELECT EXISTS(SELECT 1 FROM tier_list WHERE name = ?1)",
        [&name],
        |row| row.get(0),
    )?;
    if exists {
        const SUFFIX: &str = " (importada)";
        name = name
            .chars()
            .take(MAX_LIST_NAME - SUFFIX.chars().count())
            .collect();
        name.push_str(SUFFIX);
    }
    let list_id = insert_list(tx, &name, &source, now)?;
    let mut insert = tx.prepare(
        "INSERT INTO tier_list_entry(list_id, platform, external_id, tier_id, position, manual, excluded)
         SELECT ?1, platform, external_id, ?4, ?5, ?6, ?7 FROM game
         WHERE platform = ?2 AND external_id = ?3",
    )?;
    let mut seen = HashSet::new();
    let mut skipped = 0;
    let mut add_games =
        |games: &[Value], tier_id: Option<i64>, excluded: bool| -> Result<(), StoreError> {
            let mut position = 0i64;
            for game in games {
                let platform: Platform = text(game, "platform")?.parse()?;
                let id = text(game, "id")?;
                let manual = match game.get("manual") {
                    Some(Value::Bool(value)) if tier_id.is_some() => *value,
                    // Los archivos v1 antiguos omiten la marca en los juegos clasificados.
                    None | Some(Value::Bool(_)) => {
                        !excluded
                            && (tier_id.is_none() || source.kind == TierListSourceKind::Manual)
                    }
                    Some(_) => {
                        return Err(StoreError::InvalidTierListFile(
                            "se esperaba un booleano en manual".into(),
                        ));
                    }
                };
                if !seen.insert((platform, id.to_owned())) {
                    continue;
                }
                let inserted = insert.execute(params![
                    list_id,
                    platform.as_str(),
                    id,
                    tier_id,
                    position,
                    manual,
                    excluded
                ])?;
                if inserted == 0 && !excluded {
                    skipped += 1;
                } else if tier_id.is_some() {
                    position += 1;
                }
            }
            Ok(())
        };

    for (position, tier) in (0..).zip(tiers) {
        let name = checked_tier_name(text(tier, "name")?)?;
        let color = checked_color(text(tier, "color")?)?;
        let tier_id = insert_tier(tx, list_id, name, &color, position)?;
        add_games(array(tier, "games")?, Some(tier_id), false)?;
    }
    add_games(array(file, "added")?, None, false)?;
    add_games(array(file, "excluded")?, None, true)?;
    Ok(TierListImport { list_id, skipped })
}
