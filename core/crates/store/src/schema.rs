//! Esquema SQLite y migraciones versionadas por `PRAGMA user_version`.
//!
//! Admite la migración desde el esquema de SQLDelight sin pérdida de datos.

use std::fs;
use std::path::Path;
use std::time::{Duration, Instant};

use rusqlite::{Connection, Transaction, TransactionBehavior};

use crate::error::StoreError;

/// Versión actual del esquema.
pub const SCHEMA_VERSION: u32 = 12;

const BUSY_TIMEOUT: Duration = Duration::from_secs(5);

// La base ya incluye las columnas actuales. Reutilizamos el SQL que crea las tablas
// de metadatos (6 → 7) y de tier lists (11 → 12) para no duplicar sus definiciones.
const CREATE_SCHEMA_SQL: &[&str] = &[BASE_SCHEMA_SQL, MIGRATION_6_TO_7, MIGRATION_11_TO_12];

const BASE_SCHEMA_SQL: &str = r#"
CREATE TABLE account (
    platform TEXT NOT NULL,
    external_id TEXT NOT NULL,
    username TEXT NOT NULL,
    avatar_url TEXT,
    native_stats TEXT NOT NULL,
    PRIMARY KEY (platform, external_id)
);

CREATE TABLE game (
    platform TEXT NOT NULL,
    external_id TEXT NOT NULL,
    title TEXT NOT NULL,
    cover_url TEXT,
    icon_url TEXT,
    sub_platform TEXT,
    last_played_at INTEGER,
    playtime_minutes INTEGER,
    last_activity_at INTEGER,
    summary_earned INTEGER,
    summary_total INTEGER,
    detail_synced_at INTEGER,
    detail_activity_at INTEGER,
    detail_earned INTEGER,
    detail_total INTEGER,
    PRIMARY KEY (platform, external_id)
);

CREATE TABLE achievement_group (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    group_id TEXT NOT NULL,
    name TEXT NOT NULL,
    is_base INTEGER NOT NULL,
    award_kind TEXT,
    award_at INTEGER,
    PRIMARY KEY (platform, game_id, group_id)
);

CREATE TABLE achievement (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    external_id TEXT NOT NULL,
    group_id TEXT NOT NULL,
    name TEXT NOT NULL,
    description TEXT NOT NULL,
    icon_url TEXT,
    tier TEXT,
    points INTEGER,
    global_rarity_percent REAL,
    hidden INTEGER NOT NULL,
    display_order INTEGER NOT NULL,
    PRIMARY KEY (platform, game_id, external_id)
);

CREATE TABLE unlock (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    achievement_id TEXT NOT NULL,
    unlocked_at INTEGER NOT NULL,
    hardcore_at INTEGER,
    PRIMARY KEY (platform, game_id, achievement_id)
);

CREATE TABLE ra_award (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    kind TEXT NOT NULL,
    at INTEGER NOT NULL,
    PRIMARY KEY (platform, game_id)
);

CREATE TABLE sync_state (
    platform TEXT NOT NULL PRIMARY KEY,
    last_success_at INTEGER NOT NULL
);

CREATE TABLE sync_error (
    platform TEXT NOT NULL PRIMARY KEY,
    kind TEXT NOT NULL,
    message TEXT,
    at INTEGER NOT NULL
);

CREATE TABLE app_setting (
    key TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL
);

CREATE TABLE game_art (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    sgdb_id INTEGER,
    hero_url TEXT,
    logo_url TEXT,
    portrait_url TEXT,
    fetched_at INTEGER NOT NULL,
    found INTEGER NOT NULL,
    portrait_thumb_url TEXT,
    search_title TEXT,
    PRIMARY KEY (platform, game_id)
);

CREATE INDEX IF NOT EXISTS idx_unlock_unlocked_at ON unlock(unlocked_at);
CREATE INDEX IF NOT EXISTS idx_unlock_platform_unlocked_at ON unlock(platform, unlocked_at);
CREATE INDEX IF NOT EXISTS idx_achievement_platform_game ON achievement(platform, game_id);

CREATE TABLE IF NOT EXISTS profile_snapshot (
    platform TEXT NOT NULL,
    at INTEGER NOT NULL,
    games_count INTEGER NOT NULL,
    completed_count INTEGER NOT NULL,
    unlocks_count INTEGER NOT NULL,
    mean_completion REAL,
    native_level INTEGER,
    native_points INTEGER,
    PRIMARY KEY (platform, at)
);
"#;

const MIGRATION_1_TO_2: &str = r#"
CREATE TABLE sync_error (
    platform TEXT NOT NULL PRIMARY KEY,
    kind TEXT NOT NULL,
    message TEXT,
    at INTEGER NOT NULL
);
"#;

const MIGRATION_2_TO_3: &str = r#"
CREATE TABLE app_setting (
    key TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL
);
"#;

const MIGRATION_3_TO_4: &str = r#"
CREATE TABLE game_art (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    sgdb_id INTEGER,
    hero_url TEXT,
    logo_url TEXT,
    portrait_url TEXT,
    fetched_at INTEGER NOT NULL,
    found INTEGER NOT NULL,
    PRIMARY KEY (platform, game_id)
);
"#;

const MIGRATION_4_TO_5: &str = r#"
ALTER TABLE game_art ADD COLUMN portrait_thumb_url TEXT;
"#;

const MIGRATION_5_TO_6: &str = r#"
CREATE INDEX IF NOT EXISTS idx_unlock_unlocked_at ON unlock(unlocked_at);
CREATE INDEX IF NOT EXISTS idx_unlock_platform_unlocked_at ON unlock(platform, unlocked_at);
CREATE INDEX IF NOT EXISTS idx_achievement_platform_game ON achievement(platform, game_id);

CREATE TABLE IF NOT EXISTS profile_snapshot (
    platform TEXT NOT NULL,
    at INTEGER NOT NULL,
    games_count INTEGER NOT NULL,
    completed_count INTEGER NOT NULL,
    unlocks_count INTEGER NOT NULL,
    mean_completion REAL,
    native_level INTEGER,
    native_points INTEGER,
    PRIMARY KEY (platform, at)
);
"#;

const MIGRATION_6_TO_7: &str = r#"
CREATE TABLE game_metadata (
    platform TEXT NOT NULL,
    game_id TEXT NOT NULL,
    source TEXT NOT NULL,
    payload TEXT NOT NULL,
    PRIMARY KEY (platform, game_id, source)
);
"#;

/// Premios de los subsets de RA. Se fuerza a resincronizar el detalle de RA para descubrirlos.
const MIGRATION_7_TO_8: &str = r#"
ALTER TABLE achievement_group ADD COLUMN award_kind TEXT;
ALTER TABLE achievement_group ADD COLUMN award_at INTEGER;
UPDATE game SET detail_synced_at = NULL WHERE platform = 'RETROACHIEVEMENTS';
"#;

const MIGRATION_8_TO_9: &str = r#"
ALTER TABLE game_art ADD COLUMN search_title TEXT;
"#;

/// Reescribe los iconos de juegos y logros de Steam desde los hosts antiguos que devuelven 404
/// para juegos nuevos hacia el host vigente de `community_assets`.
const MIGRATION_9_TO_10: &str = r#"
UPDATE achievement
SET icon_url = 'https://shared.akamai.steamstatic.com/community_assets/images/apps/'
    || substr(
        icon_url,
        instr(icon_url, '/steamcommunity/public/images/apps/')
            + length('/steamcommunity/public/images/apps/')
    )
WHERE platform = 'STEAM'
  AND instr(icon_url, '/steamcommunity/public/images/apps/') > 1
  AND lower(substr(icon_url, 1, instr(icon_url, '/steamcommunity/public/images/apps/') - 1)) IN (
      'https://steamcdn-a.akamaihd.net',
      'http://steamcdn-a.akamaihd.net',
      'https://cdn.akamai.steamstatic.com',
      'http://cdn.akamai.steamstatic.com',
      'https://cdn.cloudflare.steamstatic.com',
      'http://cdn.cloudflare.steamstatic.com',
      'https://media.steampowered.com',
      'http://media.steampowered.com'
  )
  AND length(icon_url)
      >= instr(icon_url, '/steamcommunity/public/images/apps/')
          + length('/steamcommunity/public/images/apps/');

UPDATE game
SET icon_url = 'https://shared.akamai.steamstatic.com/community_assets/images/apps/'
    || substr(
        icon_url,
        instr(icon_url, '/steamcommunity/public/images/apps/')
            + length('/steamcommunity/public/images/apps/')
    )
WHERE platform = 'STEAM'
  AND instr(icon_url, '/steamcommunity/public/images/apps/') > 1
  AND lower(substr(icon_url, 1, instr(icon_url, '/steamcommunity/public/images/apps/') - 1)) IN (
      'https://steamcdn-a.akamaihd.net',
      'http://steamcdn-a.akamaihd.net',
      'https://cdn.akamai.steamstatic.com',
      'http://cdn.akamai.steamstatic.com',
      'https://cdn.cloudflare.steamstatic.com',
      'http://cdn.cloudflare.steamstatic.com',
      'https://media.steampowered.com',
      'http://media.steampowered.com'
  )
  AND length(icon_url)
      >= instr(icon_url, '/steamcommunity/public/images/apps/')
          + length('/steamcommunity/public/images/apps/');
"#;

/// Normaliza las URLs de imágenes de Xbox (HTTPS y hosts SSL vigentes) y vuelve a pedir el
/// detalle de los juegos de Xbox con logros sin icono (p. ej. catálogo legado de Xbox 360).
const MIGRATION_10_TO_11: &str = r#"
UPDATE game
SET cover_url = CASE
    WHEN lower(cover_url) LIKE 'http://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(cover_url, length('http://images-eds.xboxlive.com/') + 1)
    WHEN lower(cover_url) LIKE 'https://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(cover_url, length('https://images-eds.xboxlive.com/') + 1)
    WHEN lower(cover_url) LIKE 'http://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(cover_url, length('http://image.xboxlive.com/') + 1)
    WHEN lower(cover_url) LIKE 'https://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(cover_url, length('https://image.xboxlive.com/') + 1)
    WHEN lower(cover_url) LIKE 'http://%'
        THEN 'https://' || substr(cover_url, length('http://') + 1)
    ELSE cover_url
END,
icon_url = CASE
    WHEN lower(icon_url) LIKE 'http://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(icon_url, length('http://images-eds.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'https://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(icon_url, length('https://images-eds.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'http://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(icon_url, length('http://image.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'https://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(icon_url, length('https://image.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'http://%'
        THEN 'https://' || substr(icon_url, length('http://') + 1)
    ELSE icon_url
END
WHERE platform = 'XBOX'
  AND (
      lower(cover_url) LIKE 'http://%'
      OR lower(cover_url) LIKE 'https://images-eds.xboxlive.com/%'
      OR lower(cover_url) LIKE 'https://image.xboxlive.com/%'
      OR lower(icon_url) LIKE 'http://%'
      OR lower(icon_url) LIKE 'https://images-eds.xboxlive.com/%'
      OR lower(icon_url) LIKE 'https://image.xboxlive.com/%'
  );

UPDATE achievement
SET icon_url = CASE
    WHEN lower(icon_url) LIKE 'http://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(icon_url, length('http://images-eds.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'https://images-eds.xboxlive.com/%'
        THEN 'https://images-eds-ssl.xboxlive.com/' || substr(icon_url, length('https://images-eds.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'http://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(icon_url, length('http://image.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'https://image.xboxlive.com/%'
        THEN 'https://image-ssl.xboxlive.com/' || substr(icon_url, length('https://image.xboxlive.com/') + 1)
    WHEN lower(icon_url) LIKE 'http://%'
        THEN 'https://' || substr(icon_url, length('http://') + 1)
    ELSE icon_url
END
WHERE platform = 'XBOX'
  AND (
      lower(icon_url) LIKE 'http://%'
      OR lower(icon_url) LIKE 'https://images-eds.xboxlive.com/%'
      OR lower(icon_url) LIKE 'https://image.xboxlive.com/%'
  );

UPDATE game_metadata
SET payload = replace(
    replace(
        replace(
            replace(
                payload,
                'https://images-eds.xboxlive.com/',
                'https://images-eds-ssl.xboxlive.com/'
            ),
            'http://images-eds.xboxlive.com/',
            'https://images-eds-ssl.xboxlive.com/'
        ),
        'https://image.xboxlive.com/',
        'https://image-ssl.xboxlive.com/'
    ),
    'http://image.xboxlive.com/',
    'https://image-ssl.xboxlive.com/'
)
WHERE platform = 'XBOX'
  AND source = 'native'
  AND (
      payload LIKE '%://images-eds.xboxlive.com/%'
      OR payload LIKE '%://image.xboxlive.com/%'
  );

UPDATE game
SET detail_synced_at = NULL
WHERE platform = 'XBOX'
  AND EXISTS (
      SELECT 1
      FROM achievement a
      WHERE a.platform = game.platform
        AND a.game_id = game.external_id
        AND (a.icon_url IS NULL OR trim(a.icon_url) = '')
  );
"#;

const MIGRATION_11_TO_12: &str = r#"
CREATE TABLE tier_list (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    source_kind TEXT NOT NULL,
    source_platform TEXT,
    position INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);
CREATE TABLE tier_list_tier (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    list_id INTEGER NOT NULL REFERENCES tier_list(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    color TEXT NOT NULL,
    position INTEGER NOT NULL
);
CREATE TABLE tier_list_entry (
    list_id INTEGER NOT NULL REFERENCES tier_list(id) ON DELETE CASCADE,
    platform TEXT NOT NULL,
    external_id TEXT NOT NULL,
    tier_id INTEGER REFERENCES tier_list_tier(id) ON DELETE SET NULL,
    position INTEGER NOT NULL DEFAULT 0,
    manual INTEGER NOT NULL DEFAULT 0,
    excluded INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (list_id, platform, external_id)
);
"#;

const MIGRATIONS: &[(u32, &str)] = &[
    (1, MIGRATION_1_TO_2),
    (2, MIGRATION_2_TO_3),
    (3, MIGRATION_3_TO_4),
    (4, MIGRATION_4_TO_5),
    (5, MIGRATION_5_TO_6),
    (6, MIGRATION_6_TO_7),
    (7, MIGRATION_7_TO_8),
    (8, MIGRATION_8_TO_9),
    (9, MIGRATION_9_TO_10),
    (10, MIGRATION_10_TO_11),
    (11, MIGRATION_11_TO_12),
];

/// Abre un archivo SQLite versionado por `PRAGMA user_version`.
///
/// La comprobación de versión, la reconstrucción de bases heredadas sin
/// versionado (`user_version = 0` con tablas) y las migraciones pendientes se
/// ejecutan de forma atómica bajo una transacción `IMMEDIATE`, evitando carreras
/// entre aperturas concurrentes y sin alterar archivos de versiones futuras.
pub(crate) fn open_file(path: &Path) -> Result<Connection, StoreError> {
    let started = Instant::now();
    if let Some(parent) = path.parent()
        && !parent.as_os_str().is_empty()
    {
        fs::create_dir_all(parent)?;
    }

    let mut conn = Connection::open(path)?;
    conn.busy_timeout(BUSY_TIMEOUT)?;
    let migrations = ensure_schema(&mut conn)?;
    tracing::info!(
        target: "logros_store",
        "BD abierta esquema={SCHEMA_VERSION} migraciones={migrations} en {} ms",
        started.elapsed().as_millis()
    );
    Ok(conn)
}

/// Abre una base de datos SQLite en memoria con el esquema actual ya aplicado.
pub(crate) fn open_in_memory() -> Result<Connection, StoreError> {
    let started = Instant::now();
    let mut conn = Connection::open_in_memory()?;
    conn.busy_timeout(BUSY_TIMEOUT)?;
    let migrations = ensure_schema(&mut conn)?;
    tracing::info!(
        target: "logros_store",
        "BD abierta esquema={SCHEMA_VERSION} migraciones={migrations} en {} ms",
        started.elapsed().as_millis()
    );
    Ok(conn)
}

pub(crate) fn read_user_version(conn: &Connection) -> Result<u32, StoreError> {
    let raw: i64 = conn.query_row("PRAGMA user_version", [], |r| r.get(0))?;
    u32::try_from(raw).map_err(|_| StoreError::InvalidInteger {
        column: "user_version",
        value: raw,
    })
}

fn ensure_schema(conn: &mut Connection) -> Result<u32, StoreError> {
    // Lectura rápida para una BD actual o futura sin adquirir
    // bloqueo de escritura ni mutar el archivo.
    let initial_version = read_user_version(conn)?;
    if initial_version == SCHEMA_VERSION {
        return Ok(0);
    }
    if initial_version > SCHEMA_VERSION {
        return Err(StoreError::UnsupportedSchemaVersion {
            found: initial_version,
            supported: SCHEMA_VERSION,
        });
    }

    // Adquirimos bloqueo de escritura y re-leemos `user_version` dentro de la
    // transacción para serializar aperturas concurrentes (creación, legacy o migración).
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let version = read_user_version(&tx)?;
    if version == SCHEMA_VERSION {
        tx.commit()?;
        return Ok(0);
    }
    if version > SCHEMA_VERSION {
        return Err(StoreError::UnsupportedSchemaVersion {
            found: version,
            supported: SCHEMA_VERSION,
        });
    }

    let mut migrations: u32 = 0;
    if version == 0 {
        // Base nueva o base heredada anterior al versionado (`user_version = 0` con tablas):
        // se eliminan atómicamente los objetos antiguos antes de recrear el esquema actual.
        drop_all_user_objects(&tx)?;
        // `CREATE_SCHEMA_SQL` ya incluye las columnas de las migraciones 7 → 8 y 8 → 9.
        for sql in CREATE_SCHEMA_SQL {
            tx.execute_batch(sql)?;
        }
    } else {
        for &(from_version, sql) in MIGRATIONS {
            if from_version >= version {
                tx.execute_batch(sql)?;
                migrations = migrations.saturating_add(1);
            }
        }
    }
    tx.execute_batch(&format!("PRAGMA user_version = {SCHEMA_VERSION};"))?;
    tx.commit()?;
    Ok(migrations)
}

fn drop_all_user_objects(tx: &Transaction<'_>) -> Result<(), StoreError> {
    let objects: Vec<(String, String)> = {
        let mut stmt = tx.prepare(
            "SELECT type, name FROM sqlite_master \
             WHERE type IN ('trigger', 'view', 'index', 'table') \
               AND sql IS NOT NULL \
               AND name NOT LIKE 'sqlite_%' \
             ORDER BY CASE type \
                 WHEN 'trigger' THEN 1 \
                 WHEN 'view' THEN 2 \
                 WHEN 'index' THEN 3 \
                 ELSE 4 END",
        )?;
        let rows = stmt.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?)))?;
        let mut list = Vec::new();
        for row in rows {
            list.push(row?);
        }
        list
    };

    for (kind, name) in objects {
        let escaped = name.replace('"', "\"\"");
        let stmt = match kind.as_str() {
            "trigger" => format!("DROP TRIGGER IF EXISTS \"{escaped}\""),
            "view" => format!("DROP VIEW IF EXISTS \"{escaped}\""),
            "index" => format!("DROP INDEX IF EXISTS \"{escaped}\""),
            _ => format!("DROP TABLE IF EXISTS \"{escaped}\""),
        };
        tx.execute_batch(&stmt)?;
    }
    Ok(())
}
