//! Arnés de rendimiento del núcleo en Rust (`logros-store` y `logros-metrics`).
#![forbid(unsafe_code)]

mod synthetic;

use std::collections::BTreeMap;
use std::env;
use std::error::Error;
use std::fs;
use std::hint::black_box;
use std::path::{Path, PathBuf};
use std::process::ExitCode;
use std::time::{Instant, SystemTime};

use chrono::{DateTime, Utc};
use logros_metrics::{StatGameInput, StatUnlockInput, build_stats_report};
use logros_model::GameKey;
use logros_store::{GameListEntry, Store, UnlockStatRow};
use serde::Serialize;

const DEFAULT_RUNS: usize = 30;
const DEFAULT_WARMUP: usize = 5;
const TOP_DETAIL_GAMES: usize = 20;
const RECENT_UNLOCKS_LIMIT: i32 = 50;

#[derive(Debug, Clone)]
struct CliArgs {
    db: Option<PathBuf>,
    runs: usize,
    warmup: usize,
    out: Option<PathBuf>,
    synthetic: Option<(usize, usize)>,
    generate_only: bool,
    set_sync_manual: Option<PathBuf>,
    copy_db: Option<PathBuf>,
}

#[derive(Debug, Serialize)]
struct BenchReport {
    #[serde(rename = "impl")]
    impl_name: &'static str,
    metrics: BTreeMap<String, MetricSummary>,
}

#[derive(Debug, Clone, Copy, Serialize)]
struct MetricSummary {
    median_ms: f64,
    p95_ms: f64,
}

fn parse_synthetic(spec: &str) -> Result<(usize, usize), String> {
    let lower = spec.to_ascii_lowercase();
    let (games_s, achs_s) = lower.split_once('x').ok_or_else(|| {
        format!("formato inválido para --synthetic '{spec}', esperado NxM (ej. 2000x30)")
    })?;
    let games: usize = games_s
        .parse()
        .map_err(|_| format!("número de juegos inválido en --synthetic '{spec}'"))?;
    let achs: usize = achs_s
        .parse()
        .map_err(|_| format!("número de logros inválido en --synthetic '{spec}'"))?;
    if games == 0 || achs == 0 {
        return Err("--synthetic requiere valores mayores que 0".to_owned());
    }
    Ok((games, achs))
}

fn parse_args<I: IntoIterator<Item = String>>(args: I) -> Result<CliArgs, String> {
    let mut iter = args.into_iter();
    let mut db = None;
    let mut runs = DEFAULT_RUNS;
    let mut warmup = DEFAULT_WARMUP;
    let mut out = None;
    let mut synthetic = None;
    let mut generate_only = false;
    let mut set_sync_manual = None;
    let mut copy_db = None;

    while let Some(flag) = iter.next() {
        match flag.as_str() {
            "--db" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--db requiere una ruta".to_owned())?;
                db = Some(PathBuf::from(val));
            }
            "--runs" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--runs requiere un entero positivo".to_owned())?;
                runs = val
                    .parse::<usize>()
                    .map_err(|_| format!("valor inválido para --runs: '{val}'"))?;
                if runs == 0 {
                    return Err("--runs debe ser >= 1".to_owned());
                }
            }
            "--warmup" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--warmup requiere un entero >= 0".to_owned())?;
                warmup = val
                    .parse::<usize>()
                    .map_err(|_| format!("valor inválido para --warmup: '{val}'"))?;
            }
            "--out" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--out requiere una ruta".to_owned())?;
                out = Some(PathBuf::from(val));
            }
            "--synthetic" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--synthetic requiere NxM (ej. 2000x30)".to_owned())?;
                synthetic = Some(parse_synthetic(&val)?);
            }
            "--generate-only" => {
                generate_only = true;
            }
            "--set-sync-manual" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--set-sync-manual requiere una ruta".to_owned())?;
                set_sync_manual = Some(PathBuf::from(val));
            }
            "--copy-db" => {
                let val = iter
                    .next()
                    .ok_or_else(|| "--copy-db requiere una ruta de origen".to_owned())?;
                copy_db = Some(PathBuf::from(val));
            }
            "-h" | "--help" => {
                return Err(usage().to_owned());
            }
            other => {
                return Err(format!("argumento desconocido: '{other}'\n\n{}", usage()));
            }
        }
    }

    if copy_db.is_some() && out.is_none() {
        return Err("--copy-db requiere --out <ruta_destino>".to_owned());
    }
    if copy_db.is_none() && set_sync_manual.is_none() && db.is_none() && synthetic.is_none() {
        return Err(format!(
            "debe indicar --db <ruta> o --synthetic <NxM>\n\n{}",
            usage()
        ));
    }
    if generate_only && (synthetic.is_none() || db.is_none()) {
        return Err("--generate-only requiere --synthetic <NxM> y --db <ruta>".to_owned());
    }

    Ok(CliArgs {
        db,
        runs,
        warmup,
        out,
        synthetic,
        generate_only,
        set_sync_manual,
        copy_db,
    })
}

fn usage() -> &'static str {
    "Uso: logros-bench --db <ruta> [--runs 30] [--warmup 5] [--out <json>]\n\
     \x20    logros-bench --synthetic <NxM> [--db <ruta>] [--generate-only] [--runs 30] [--warmup 5] [--out <json>]\n\
     \x20    logros-bench --copy-db <origen> --out <destino>\n\
     \x20    logros-bench --set-sync-manual <ruta>"
}

fn round_ms(ms: f64) -> f64 {
    (ms * 10_000.0).round() / 10_000.0
}

fn summarize(mut samples: Vec<f64>) -> MetricSummary {
    samples.sort_by(f64::total_cmp);
    let n = samples.len();
    if n == 0 {
        return MetricSummary {
            median_ms: 0.0,
            p95_ms: 0.0,
        };
    }
    let median = if n % 2 == 1 {
        samples[n / 2]
    } else {
        (samples[n / 2 - 1] + samples[n / 2]) / 2.0
    };
    let p95_rank = ((0.95 * (n as f64)).ceil() as usize)
        .saturating_sub(1)
        .min(n - 1);
    let p95 = samples[p95_rank];
    MetricSummary {
        median_ms: round_ms(median),
        p95_ms: round_ms(p95),
    }
}

fn measure<F, T>(warmup: usize, runs: usize, mut op: F) -> Result<MetricSummary, Box<dyn Error>>
where
    F: FnMut() -> Result<T, Box<dyn Error>>,
{
    for _ in 0..warmup {
        let out = op()?;
        black_box(out);
    }
    let mut samples = Vec::with_capacity(runs);
    for _ in 0..runs {
        let start = Instant::now();
        let out = op()?;
        let elapsed_ms = start.elapsed().as_secs_f64() * 1_000.0;
        black_box(out);
        samples.push(elapsed_ms);
    }
    Ok(summarize(samples))
}

fn measure_open_migrate(
    source_db: &Path,
    warmup: usize,
    runs: usize,
) -> Result<MetricSummary, Box<dyn Error>> {
    let temp_dir = tempfile::tempdir()?;
    let total = warmup + runs;
    let mut samples = Vec::with_capacity(runs);

    for idx in 0..total {
        let copy_path = temp_dir.path().join(format!("open_{idx}.db"));
        fs::copy(source_db, &copy_path)?;

        let start = Instant::now();
        let store = Store::open(&copy_path)?;
        let elapsed_ms = start.elapsed().as_secs_f64() * 1_000.0;

        black_box(&store);
        drop(store);
        let _ = fs::remove_file(&copy_path);

        if idx >= warmup {
            samples.push(elapsed_ms);
        }
    }

    Ok(summarize(samples))
}

fn select_top_games(entries: &[GameListEntry], limit: usize) -> Vec<GameKey> {
    let mut ranked: Vec<(i32, &GameKey)> = entries
        .iter()
        .map(|e| (e.base.total.saturating_add(e.dlc.total), &e.game.key))
        .collect();
    ranked.sort_by(|(tot_a, key_a), (tot_b, key_b)| {
        tot_b
            .cmp(tot_a)
            .then_with(|| key_a.platform.as_str().cmp(key_b.platform.as_str()))
            .then_with(|| key_a.external_id.cmp(&key_b.external_id))
    });
    ranked
        .into_iter()
        .take(limit)
        .map(|(_, key)| key.clone())
        .collect()
}

fn to_stat_game_input(entry: &GameListEntry) -> StatGameInput {
    StatGameInput {
        key: entry.game.key.clone(),
        title: entry.game.title.clone(),
        sub_platform: entry.game.sub_platform.clone(),
        base: entry.base,
        dlc: entry.dlc,
        platinum_at: entry.platinum_at,
        first_unlock_at: entry.first_unlock_at,
        last_base_unlock_at: entry.last_base_unlock_at,
        ra_award: entry.ra_award.clone(),
        subset_ra_awards: entry.subset_ra_awards.clone(),
        cover_url: entry.game.cover_url.clone(),
    }
}

fn to_stat_unlock_input(row: &UnlockStatRow) -> StatUnlockInput {
    StatUnlockInput {
        key: row.key.clone(),
        game_title: row.game_title.clone(),
        achievement_name: row.achievement_name.clone(),
        tier: row.tier,
        points: row.points,
        global_rarity_percent: row.global_rarity_percent,
        unlocked_at: row.unlocked_at,
        hardcore_at: row.hardcore_at,
        icon_url: row.icon_url.clone(),
    }
}

fn run_benchmarks(
    source_db: &Path,
    warmup: usize,
    runs: usize,
) -> Result<BenchReport, Box<dyn Error>> {
    if !source_db.exists() {
        return Err(format!("la base de datos no existe: {}", source_db.display()).into());
    }

    let mut metrics = BTreeMap::new();

    // 1. open_migrate: copia a carpeta temporal en cada iteración.
    metrics.insert(
        "open_migrate".to_owned(),
        measure_open_migrate(source_db, warmup, runs)?,
    );

    // Copia de trabajo para las consultas de lectura (no toca la BD fuente).
    let work_dir = tempfile::tempdir()?;
    let work_db = work_dir.path().join("work.db");
    fs::copy(source_db, &work_db)?;
    let store = Store::open(&work_db)?;

    // 2. game_list
    metrics.insert(
        "game_list".to_owned(),
        measure(warmup, runs, || Ok(store.game_list()?.len()))?,
    );

    // Preparación determinista de los 20 juegos con más logros y entradas para stats_report.
    let all_games = store.game_list()?;
    let top20 = select_top_games(&all_games, TOP_DETAIL_GAMES);
    let all_unlocks = store.unlock_stats(None)?;
    let stat_games: Vec<StatGameInput> = all_games.iter().map(to_stat_game_input).collect();
    let stat_unlocks: Vec<StatUnlockInput> = all_unlocks.iter().map(to_stat_unlock_input).collect();
    let now = DateTime::<Utc>::from(SystemTime::now());

    // 3. game_detail_top20 (suma de las 20 llamadas).
    metrics.insert(
        "game_detail_top20".to_owned(),
        measure(warmup, runs, || {
            let mut total_achs = 0_usize;
            for key in &top20 {
                if let Some(detail) = store.game_detail(key)? {
                    total_achs += detail.achievements.len();
                }
            }
            Ok(total_achs)
        })?,
    );

    // 4. recent_unlocks_50
    metrics.insert(
        "recent_unlocks_50".to_owned(),
        measure(warmup, runs, || {
            Ok(store.recent_unlocks(RECENT_UNLOCKS_LIMIT)?.len())
        })?,
    );

    // 5. stats_report (cálculo puro sobre los datos ya cargados).
    metrics.insert(
        "stats_report".to_owned(),
        measure(warmup, runs, || {
            let report = build_stats_report(None, &stat_games, &stat_unlocks, now, &Utc);
            Ok(report.highlights.total_unlocks)
        })?,
    );

    // 6. unlock_stats
    metrics.insert(
        "unlock_stats".to_owned(),
        measure(warmup, runs, || Ok(store.unlock_stats(None)?.len()))?,
    );

    // 7. database_stats
    metrics.insert(
        "database_stats".to_owned(),
        measure(warmup, runs, || {
            Ok(store.database_stats()?.achievements_total)
        })?,
    );

    drop(store);

    Ok(BenchReport {
        impl_name: "rust",
        metrics,
    })
}

fn run() -> Result<(), Box<dyn Error>> {
    let args = parse_args(env::args().skip(1)).map_err(|msg| -> Box<dyn Error> { msg.into() })?;

    if let (Some(src), Some(dst)) = (&args.copy_db, &args.out) {
        synthetic::copy_db_consistent(src, dst)?;
        return Ok(());
    }

    if let Some(target_db) = &args.set_sync_manual {
        synthetic::set_sync_interval_manual(target_db)?;
        return Ok(());
    }

    let _synthetic_temp_dir;
    let db_path = match (&args.synthetic, &args.db) {
        (Some((games, achs)), Some(path)) => {
            if let Some(parent) = path.parent()
                && !parent.as_os_str().is_empty()
            {
                fs::create_dir_all(parent)?;
            }
            synthetic::generate_synthetic_db(path, *games, *achs)?;
            if args.generate_only {
                return Ok(());
            }
            path.clone()
        }
        (Some((games, achs)), None) => {
            let dir = tempfile::tempdir()?;
            let path = dir.path().join("synthetic.db");
            synthetic::generate_synthetic_db(&path, *games, *achs)?;
            _synthetic_temp_dir = dir;
            path
        }
        (None, Some(path)) => path.clone(),
        (None, None) => return Err("falta --db o --synthetic".into()),
    };

    let report = run_benchmarks(&db_path, args.warmup, args.runs)?;
    let json = serde_json::to_string_pretty(&report)?;

    if let Some(out_path) = &args.out {
        if let Some(parent) = out_path.parent()
            && !parent.as_os_str().is_empty()
        {
            fs::create_dir_all(parent)?;
        }
        fs::write(out_path, format!("{json}\n"))?;
    } else {
        println!("{json}");
    }

    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(err) => {
            eprintln!("logros-bench: {err}");
            ExitCode::FAILURE
        }
    }
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used, clippy::expect_used)]

    use super::*;

    #[test]
    fn summarize_computes_median_and_p95() {
        let odd = summarize(vec![10.0, 2.0, 5.0, 1.0, 8.0]);
        assert_eq!(odd.median_ms, 5.0);
        assert_eq!(odd.p95_ms, 10.0);

        let even = summarize((1..=20).map(f64::from).collect());
        assert_eq!(even.median_ms, 10.5);
        assert_eq!(even.p95_ms, 19.0);
    }

    #[test]
    fn parse_synthetic_accepts_nxm_and_rejects_invalid() {
        assert_eq!(parse_synthetic("2000x30"), Ok((2000, 30)));
        assert_eq!(parse_synthetic("10X5"), Ok((10, 5)));
        assert!(parse_synthetic("0x10").is_err());
        assert!(parse_synthetic("bad").is_err());
    }

    #[test]
    fn synthetic_db_and_benchmark_smoke() {
        let dir = tempfile::tempdir().unwrap();
        let db = dir.path().join("synth.db");
        synthetic::generate_synthetic_db(&db, 25, 10).unwrap();

        let report = run_benchmarks(&db, 1, 2).unwrap();
        assert_eq!(report.impl_name, "rust");
        for key in [
            "open_migrate",
            "game_list",
            "game_detail_top20",
            "recent_unlocks_50",
            "stats_report",
            "unlock_stats",
            "database_stats",
        ] {
            let m = report.metrics.get(key).unwrap();
            assert!(m.median_ms >= 0.0);
            assert!(m.p95_ms >= m.median_ms);
        }
    }

    #[test]
    fn copy_db_consistent_preserves_live_wal_writes_and_user_version() {
        let dir = tempfile::tempdir().unwrap();
        let src = dir.path().join("live.db");
        let dst = dir.path().join("copy.db");

        synthetic::generate_synthetic_db(&src, 5, 4).unwrap();

        // Abre la BD origen en modo WAL y escribe un registro sin checkpoint forzado,
        // simulando la app real abierta mientras se copia la BD.
        let live_conn = rusqlite::Connection::open(&src).unwrap();
        live_conn
            .execute_batch(
                "PRAGMA journal_mode = WAL; \
                 PRAGMA wal_autocheckpoint = 0; \
                 INSERT OR REPLACE INTO app_setting(key, value) VALUES ('wal.probe', 'ok');",
            )
            .unwrap();

        synthetic::copy_db_consistent(&src, &dst).unwrap();
        drop(live_conn);

        let copied = rusqlite::Connection::open(&dst).unwrap();
        let user_version: i64 = copied
            .query_row("PRAGMA user_version", [], |r| r.get(0))
            .unwrap();
        assert_eq!(user_version, i64::from(logros_store::SCHEMA_VERSION));

        let probe: String = copied
            .query_row(
                "SELECT value FROM app_setting WHERE key = 'wal.probe'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(probe, "ok");
    }
}
