#![allow(clippy::unwrap_used)]

use std::fs;
use std::path::Path;
use std::sync::OnceLock;
use std::sync::atomic::{AtomicUsize, Ordering};

use logros_log::{
    Level, LogSettings, begin_session, end_session, flush, init, log_dir, record, set_level,
};

static PANICS_IN_PREVIOUS_HOOK: AtomicUsize = AtomicUsize::new(0);

fn initialized_dir() -> &'static Path {
    static DIR: OnceLock<tempfile::TempDir> = OnceLock::new();
    DIR.get_or_init(|| {
        let dir = tempfile::tempdir().unwrap();
        let settings = LogSettings::new(dir.path().to_owned(), "test".to_owned());
        assert!(matches!(settings.level, Level::Info));
        assert_eq!(settings.max_files, 7);
        assert_eq!(settings.max_file_bytes, 10 * 1024 * 1024);
        assert!(!settings.also_stderr);
        let previous = std::panic::take_hook();
        std::panic::set_hook(Box::new(move |info| {
            PANICS_IN_PREVIOUS_HOOK.fetch_add(1, Ordering::Relaxed);
            previous(info);
        }));
        assert!(init(settings));
        dir
    })
    .path()
}

fn read_log(dir: &Path) -> String {
    fs::read_dir(dir)
        .unwrap()
        .map(|entry| entry.unwrap().path())
        .filter(|path| path.extension().is_some_and(|ext| ext == "log"))
        .map(|path| fs::read_to_string(path).unwrap())
        .collect()
}

#[test]
fn init_writes_header_and_redacts_events() {
    let dir = initialized_dir();
    record(Level::Info, "app", "token=abc123def456");
    tracing::info!(target: "logros_sync::engine", juegos = 12, "sync PSN ok");
    tracing::info!(target: "logros_sync::engine", token = ?Some("otro valor"), "sync credencial");
    flush();
    let log = read_log(dir);
    let first = log.lines().next().unwrap();
    let (timestamp, _) = first.split_once(' ').unwrap();
    chrono::DateTime::parse_from_str(timestamp, "%Y-%m-%dT%H:%M:%S%.3f%:z").unwrap();
    assert!(first.ends_with(concat!(
        "INFO  [log] inicio test core ",
        env!("CARGO_PKG_VERSION")
    )));
    assert!(log.contains("INFO  [app] token=***"));
    assert!(!log.contains("abc123def456"));
    assert!(log.contains("INFO  [logros_sync::engine] sync PSN ok juegos=12"));
    assert!(log.contains("INFO  [logros_sync::engine] sync credencial token=***"));
    assert!(!log.contains("otro valor"));
    assert_eq!(log_dir().as_deref(), Some(dir));
}

#[test]
fn set_level_debug_lets_debug_through() {
    let dir = initialized_dir();
    record(Level::Debug, "app", "detalle filtrado");
    set_level(Level::Debug);
    record(Level::Debug, "app", "detalle visible");
    set_level(Level::Info);
    flush();
    let log = read_log(dir);
    assert!(!log.contains("detalle filtrado"));
    assert!(log.contains("DEBUG [app] detalle visible"));
}

#[test]
fn error_is_flushed_synchronously() {
    let dir = initialized_dir();
    record(Level::Error, "app", "error visible al volver");
    assert!(read_log(dir).contains("ERROR [app] error visible al volver"));
}

#[test]
fn panic_is_logged_redacted() {
    let dir = initialized_dir();
    let before = PANICS_IN_PREVIOUS_HOOK.load(Ordering::Relaxed);
    let panic = std::panic::catch_unwind(|| panic!("fallo key=SECRETO1234567"));
    assert!(panic.is_err());
    let header_panic = std::panic::catch_unwind(|| panic!("Cookie: login=valorprivado"));
    assert!(header_panic.is_err());
    assert!(PANICS_IN_PREVIOUS_HOOK.load(Ordering::Relaxed) >= before + 2);
    let log = read_log(dir);
    assert!(log.contains("ERROR [panic] fallo key=*** en "));
    assert!(log.lines().any(|line| line.contains("ERROR [panic] Cookie: *** en ") && line.contains("init.rs:")));
    assert!(!log.contains("SECRETO1234567"));
    assert!(!log.contains("valorprivado"));
    if std::env::var_os("RUST_BACKTRACE").is_some_and(|value| !value.is_empty() && value != "0") {
        assert!(log.lines().any(|line| {
            line.contains("ERROR [panic] fallo key=*** en ") && line.contains(r"\n")
        }));
    }
}

#[test]
fn second_init_is_noop() {
    let dir = initialized_dir();
    let other_dir = dir.join("otra-carpeta");
    assert!(init(LogSettings::new(
        other_dir.clone(),
        "segundo".to_owned()
    )));
    flush();
    assert!(!other_dir.exists());
    assert_eq!(log_dir().as_deref(), Some(dir));
    assert_eq!(read_log(dir).matches("[log] inicio ").count(), 1);
}

#[test]
fn flush_preserves_session_marker() {
    let dir = initialized_dir();
    assert!(!dir.join(".session").exists());
    assert!(!begin_session());
    flush();
    assert!(dir.join(".session").is_file());
    assert!(begin_session());
    end_session();
    assert!(!dir.join(".session").exists());
}
