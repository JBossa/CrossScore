//! Generación determinista de bases de datos sintéticas con el esquema v6.

use std::error::Error;
use std::ffi::OsString;
use std::fs;
use std::path::{Path, PathBuf};

use logros_model::{BASE_GROUP_ID, Platform, RaAwardKind, Tier};
use logros_store::{KEY_SYNC_INTERVAL, Store, SyncInterval};
use rusqlite::{Connection, OpenFlags, params};

const BASE_EPOCH_MS: i64 = 1_672_531_200_000; // 2023-01-01T00:00:00Z
const DAY_MS: i64 = 86_400_000;
const HOUR_MS: i64 = 3_600_000;

/// Genera una base de datos SQLite v6 en `path` con `num_games` juegos y
/// `achievements_per_game` logros por juego, repartidos entre las 4 plataformas.
pub fn generate_synthetic_db(
    path: &Path,
    num_games: usize,
    achievements_per_game: usize,
) -> Result<(), Box<dyn Error>> {
    if path.exists() {
        fs::remove_file(path)?;
    }

    // Crea el archivo y aplica el esquema v6 oficial mediante `Store::open`.
    let store = Store::open(path)?;
    drop(store);

    let mut conn = Connection::open(path)?;
    conn.execute_batch("PRAGMA synchronous = OFF; PRAGMA journal_mode = MEMORY;")?;

    let tx = conn.transaction()?;

    // Cuentas (una por plataforma).
    {
        let mut stmt = tx.prepare(
            "INSERT INTO account(platform, external_id, username, avatar_url, native_stats) \
             VALUES (?1, ?2, ?3, ?4, ?5)",
        )?;
        for (idx, platform) in Platform::ALL.iter().enumerate() {
            stmt.execute(params![
                platform.as_str(),
                format!("bench-user-{idx}"),
                format!("BenchPlayer{idx}"),
                format!("https://example.invalid/avatar/{idx}.png"),
                "{}",
            ])?;
        }
    }

    // Ajuste sync.interval = MANUAL para que las apps no sincronicen red.
    tx.execute(
        "INSERT OR REPLACE INTO app_setting(key, value) VALUES (?1, ?2)",
        params![KEY_SYNC_INTERVAL, SyncInterval::Manual.as_str()],
    )?;

    // Estado de sincronización de las 4 plataformas.
    {
        let mut stmt =
            tx.prepare("INSERT INTO sync_state(platform, last_success_at) VALUES (?1, ?2)")?;
        let sync_ts = BASE_EPOCH_MS + 1_100 * DAY_MS;
        for platform in Platform::ALL {
            stmt.execute(params![platform.as_str(), sync_ts])?;
        }
    }

    let mut insert_game = tx.prepare(
        "INSERT INTO game(\
            platform, external_id, title, cover_url, icon_url, sub_platform, \
            last_played_at, playtime_minutes, last_activity_at, \
            summary_earned, summary_total, detail_synced_at, detail_activity_at, \
            detail_earned, detail_total\
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)",
    )?;
    let mut insert_group = tx.prepare(
        "INSERT INTO achievement_group(platform, game_id, group_id, name, is_base) \
         VALUES (?1, ?2, ?3, ?4, ?5)",
    )?;
    let mut insert_ach = tx.prepare(
        "INSERT INTO achievement(\
            platform, game_id, external_id, group_id, name, description, \
            icon_url, tier, points, global_rarity_percent, hidden, display_order\
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)",
    )?;
    let mut insert_unlock = tx.prepare(
        "INSERT INTO unlock(platform, game_id, achievement_id, unlocked_at, hardcore_at) \
         VALUES (?1, ?2, ?3, ?4, ?5)",
    )?;
    let mut insert_award =
        tx.prepare("INSERT INTO ra_award(platform, game_id, kind, at) VALUES (?1, ?2, ?3, ?4)")?;
    let mut insert_art = tx.prepare(
        "INSERT INTO game_art(\
            platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, \
            fetched_at, found, portrait_thumb_url\
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)",
    )?;

    let psn_subs = ["PS5", "PS4", "PS3"];
    let ra_subs = ["SNES", "PS1", "GBA", "N64"];
    let xbox_subs = ["Xbox Series", "Xbox One", "Xbox 360"];
    let ra_points = [5_i64, 10, 25, 50];
    let xbox_points = [10_i64, 15, 25, 50, 100];

    for g in 0..num_games {
        let platform = Platform::ALL[g % Platform::ALL.len()];
        let p_str = platform.as_str();
        let game_id = format!("g-{g:05}");
        let title = format!("Synthetic Game {g:05}");
        let sub_platform: Option<&str> = match platform {
            Platform::Psn => Some(psn_subs[g % psn_subs.len()]),
            Platform::Steam => Some("PC"),
            Platform::RetroAchievements => Some(ra_subs[g % ra_subs.len()]),
            Platform::Xbox => Some(xbox_subs[g % xbox_subs.len()]),
        };

        // Variación determinista de completado (0%, 20%, 50%, 80%, 100%).
        let completion_pct = match g % 10 {
            0 => 0_usize,
            1 | 2 => 20,
            3 | 4 => 50,
            5 | 6 => 80,
            _ => 100,
        };
        let has_dlc = g % 5 == 0 && achievements_per_game >= 5;
        let dlc_count = if has_dlc {
            (achievements_per_game / 5).max(1)
        } else {
            0
        };
        let base_count = achievements_per_game.saturating_sub(dlc_count);
        let earned_count = (achievements_per_game * completion_pct) / 100;

        let start_day = i64::try_from((g * 3) % 1_050).unwrap_or(0);
        let game_start_ms = BASE_EPOCH_MS + start_day * DAY_MS;
        let last_activity_ms = if earned_count > 0 {
            Some(game_start_ms + i64::try_from(earned_count).unwrap_or(0) * 6 * HOUR_MS)
        } else {
            None
        };
        let detail_synced_ms = BASE_EPOCH_MS + 1_100 * DAY_MS;
        let playtime = i64::try_from(((g * 17) % 600) + 15).unwrap_or(60);

        let earned_i64 = i64::try_from(earned_count).unwrap_or(0);
        let total_i64 = i64::try_from(achievements_per_game).unwrap_or(0);

        insert_game.execute(params![
            p_str,
            &game_id,
            &title,
            format!("https://example.invalid/cover/{g}.jpg"),
            format!("https://example.invalid/icon/{g}.png"),
            sub_platform,
            last_activity_ms,
            playtime,
            last_activity_ms,
            earned_i64,
            total_i64,
            detail_synced_ms,
            last_activity_ms,
            earned_i64,
            total_i64,
        ])?;

        insert_group.execute(params![p_str, &game_id, BASE_GROUP_ID, "Base", 1_i64])?;
        if has_dlc {
            insert_group.execute(params![p_str, &game_id, "dlc_1", "Expansion 1", 0_i64])?;
        }

        for a in 0..achievements_per_game {
            let is_base = a < base_count;
            let group_id = if is_base { BASE_GROUP_ID } else { "dlc_1" };
            let ach_id = format!("a-{a:03}");
            let tier: Option<&str> = if platform == Platform::Psn {
                Some(
                    match a {
                        0 if is_base => Tier::Platinum,
                        x if x % 7 == 0 => Tier::Gold,
                        x if x % 3 == 0 => Tier::Silver,
                        _ => Tier::Bronze,
                    }
                    .as_str(),
                )
            } else {
                None
            };
            let points: Option<i64> = match platform {
                Platform::RetroAchievements => Some(ra_points[(g + a) % ra_points.len()]),
                Platform::Xbox => Some(xbox_points[(g + a) % xbox_points.len()]),
                Platform::Psn | Platform::Steam => None,
            };
            let rarity: Option<f64> = if (g + a) % 19 == 0 {
                None
            } else {
                let raw = ((g * 31 + a * 17) % 990) + 5; // 0.5 .. 99.4
                Some(raw as f64 / 10.0)
            };
            let hidden = i64::from(a % 11 == 0);
            let display_order = i64::try_from(a).unwrap_or(0);

            insert_ach.execute(params![
                p_str,
                &game_id,
                &ach_id,
                group_id,
                format!("Achievement {a:03}"),
                format!("Description for achievement {a:03} in game {g:05}"),
                format!("https://example.invalid/ach/{g}/{a}.png"),
                tier,
                points,
                rarity,
                hidden,
                display_order,
            ])?;

            // En PSN el platino (a == 0) se desbloquea solo al 100 % base.
            let unlocked = if platform == Platform::Psn && a == 0 {
                earned_count >= base_count && base_count > 0
            } else {
                a < earned_count
            };
            if unlocked {
                // ~2 % sin fecha conocida (`unlocked_at = 0`).
                let is_undated = (g + a) % 50 == 0;
                let unlocked_at = if is_undated {
                    0_i64
                } else if platform == Platform::Psn && a == 0 {
                    game_start_ms + i64::try_from(base_count).unwrap_or(1) * 6 * HOUR_MS
                } else {
                    game_start_ms + i64::try_from(a + 1).unwrap_or(1) * 6 * HOUR_MS
                };
                let hardcore_at = if platform == Platform::RetroAchievements && a % 2 == 0 {
                    Some(unlocked_at)
                } else {
                    None
                };
                insert_unlock.execute(params![
                    p_str,
                    &game_id,
                    &ach_id,
                    unlocked_at,
                    hardcore_at,
                ])?;
            }
        }

        if platform == Platform::RetroAchievements && completion_pct >= 50 {
            let kind = match completion_pct {
                100 if g % 2 == 0 => RaAwardKind::Mastered,
                100 => RaAwardKind::Completed,
                80 => RaAwardKind::BeatenHardcore,
                _ => RaAwardKind::BeatenSoftcore,
            };
            let award_at = last_activity_ms.unwrap_or(game_start_ms);
            insert_award.execute(params![p_str, &game_id, kind.as_str(), award_at])?;
        }

        if g % 2 == 0 {
            insert_art.execute(params![
                p_str,
                &game_id,
                i64::try_from(100_000 + g).unwrap_or(0),
                format!("https://example.invalid/hero/{g}.jpg"),
                format!("https://example.invalid/logo/{g}.png"),
                format!("https://example.invalid/portrait/{g}.jpg"),
                detail_synced_ms,
                1_i64,
                format!("https://example.invalid/thumb/{g}.jpg"),
            ])?;
        }
    }

    drop(insert_game);
    drop(insert_group);
    drop(insert_ach);
    drop(insert_unlock);
    drop(insert_award);
    drop(insert_art);

    tx.commit()?;
    conn.execute_batch("PRAGMA journal_mode = DELETE; PRAGMA synchronous = FULL;")?;
    Ok(())
}

fn path_with_suffix(path: &Path, suffix: &str) -> PathBuf {
    let mut os = OsString::from(path.as_os_str());
    os.push(suffix);
    PathBuf::from(os)
}

/// Crea una copia consistente de `src` en `dst` mediante `VACUUM INTO` (segura incluso si la BD
/// origen está abierta en modo WAL por la app real), sin modificar el archivo origen y preservando
/// `PRAGMA user_version`. Si `VACUUM INTO` en solo lectura no es posible (p. ej. WAL sin `-shm`),
/// recurre a copiar el archivo principal y sus acompañantes `-wal`/`-shm`.
pub fn copy_db_consistent(src: &Path, dst: &Path) -> Result<(), Box<dyn Error>> {
    if !src.exists() {
        return Err(format!("la base de datos origen no existe: {}", src.display()).into());
    }
    if let Some(parent) = dst.parent()
        && !parent.as_os_str().is_empty()
    {
        fs::create_dir_all(parent)?;
    }
    for suffix in ["", "-wal", "-shm", "-journal"] {
        let candidate = path_with_suffix(dst, suffix);
        if candidate.exists() {
            let _ = fs::remove_file(&candidate);
        }
    }

    let vacuum_result: Result<(), rusqlite::Error> = (|| {
        let conn = Connection::open_with_flags(
            src,
            OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
        )?;
        conn.busy_timeout(std::time::Duration::from_secs(5))?;
        let dst_str = dst.to_string_lossy();
        conn.execute("VACUUM INTO ?1", params![dst_str.as_ref()])?;
        Ok(())
    })();

    if vacuum_result.is_ok() {
        return Ok(());
    }

    // Respaldo: copiar el archivo y sus acompañantes `-wal`/`-shm` si existen.
    fs::copy(src, dst)?;
    for suffix in ["-wal", "-shm"] {
        let src_sidecar = path_with_suffix(src, suffix);
        if src_sidecar.exists() {
            let dst_sidecar = path_with_suffix(dst, suffix);
            fs::copy(&src_sidecar, &dst_sidecar)?;
        }
    }
    Ok(())
}

/// Fija `sync.interval = MANUAL` en `app_setting` sin alterar `PRAGMA user_version`.
pub fn set_sync_interval_manual(path: &Path) -> Result<(), Box<dyn Error>> {
    let conn = Connection::open(path)?;
    let has_table: i64 = conn.query_row(
        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'app_setting'",
        [],
        |r| r.get(0),
    )?;
    if has_table > 0 {
        conn.execute(
            "INSERT OR REPLACE INTO app_setting(key, value) VALUES (?1, ?2)",
            params![KEY_SYNC_INTERVAL, SyncInterval::Manual.as_str()],
        )?;
    }
    Ok(())
}
