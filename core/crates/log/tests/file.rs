#![allow(clippy::unwrap_used)]

use std::fs;
use std::path::Path;
use std::sync::{Arc, Mutex};

use chrono::NaiveDate;
use logros_log::file::RollingFile;

fn day(number: u32) -> NaiveDate {
    NaiveDate::from_ymd_opt(2026, 12, number).unwrap()
}

fn open(dir: &Path, date: &Arc<Mutex<NaiveDate>>, max_files: usize, max_bytes: u64) -> RollingFile {
    let date = Arc::clone(date);
    RollingFile::open(
        dir,
        "logros",
        max_files,
        max_bytes,
        Box::new(move || *date.lock().unwrap()),
    )
    .unwrap()
}

#[test]
fn rotates_by_local_day() {
    let dir = tempfile::tempdir().unwrap();
    let date = Arc::new(Mutex::new(day(1)));
    let mut file = open(dir.path(), &date, 7, 1024);
    file.write_line("ayer").unwrap();
    *date.lock().unwrap() = day(2);
    file.write_line("hoy").unwrap();
    file.flush().unwrap();

    assert_eq!(
        fs::read_to_string(dir.path().join("logros.2026-12-01.log")).unwrap(),
        "ayer\n"
    );
    assert_eq!(
        fs::read_to_string(dir.path().join("logros.2026-12-02.log")).unwrap(),
        "hoy\n"
    );
    assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 2);
}

#[test]
fn keeps_only_newest_max_files() {
    let dir = tempfile::tempdir().unwrap();
    fs::write(dir.path().join("otro.txt"), "ajeno").unwrap();
    fs::write(dir.path().join("logros.manual.log"), "ajeno").unwrap();
    let date = Arc::new(Mutex::new(day(1)));
    let mut file = open(dir.path(), &date, 7, 1024);
    for number in 1..=10 {
        *date.lock().unwrap() = day(number);
        file.write_line("registro").unwrap();
    }

    for number in 1..=10 {
        let path = dir.path().join(format!("logros.{}.log", day(number)));
        assert_eq!(path.exists(), number >= 4, "{path:?}");
    }
    assert!(dir.path().join("otro.txt").is_file());
    assert!(dir.path().join("logros.manual.log").is_file());
    drop(file);

    let _file = open(dir.path(), &date, 2, 1024);
    assert!(!dir.path().join("logros.2026-12-08.log").exists());
    assert!(dir.path().join("logros.2026-12-09.log").is_file());
    assert!(dir.path().join("logros.2026-12-10.log").is_file());
}

#[test]
fn retention_uses_its_prefix_and_ignores_dated_directories() {
    let dir = tempfile::tempdir().unwrap();
    let unrelated = dir.path().join("logros.2020-01-01.log");
    let dated_directory = dir.path().join("otro.2020-01-01.log");
    fs::write(&unrelated, "ajeno").unwrap();
    fs::create_dir(&dated_directory).unwrap();

    let date = Arc::new(Mutex::new(day(1)));
    let clock = Arc::clone(&date);
    let mut file = RollingFile::open(
        dir.path(),
        "otro",
        1,
        1024,
        Box::new(move || *clock.lock().unwrap()),
    )
    .unwrap();
    file.write_line("ayer").unwrap();
    *date.lock().unwrap() = day(2);
    file.write_line("hoy").unwrap();
    file.flush().unwrap();

    assert!(unrelated.is_file());
    assert!(dated_directory.is_dir());
    assert!(!dir.path().join("otro.2026-12-01.log").exists());
    assert_eq!(
        fs::read_to_string(dir.path().join("otro.2026-12-02.log")).unwrap(),
        "hoy\n"
    );
}

#[test]
fn caps_file_at_max_bytes_with_single_warning() {
    let dir = tempfile::tempdir().unwrap();
    let date = Arc::new(Mutex::new(day(1)));
    let mut file = open(dir.path(), &date, 7, 1024);
    let line = "0123456789".repeat(5);
    for _ in 0..100 {
        file.write_line(&line).unwrap();
    }
    file.flush().unwrap();
    let path = dir.path().join("logros.2026-12-01.log");
    let contents = fs::read_to_string(&path).unwrap();
    let warning = contents.lines().last().unwrap();
    assert!(
        warning.ends_with("WARN  [log] tope diario alcanzado; se descartan líneas hasta mañana")
    );
    assert_eq!(contents.matches("tope diario alcanzado").count(), 1);
    assert!(contents.len() <= 1024 + warning.len() + 1);
    drop(file);

    let mut file = open(dir.path(), &date, 7, 1024);
    file.write_line("cabe").unwrap();
    file.write_line(&line).unwrap();
    file.flush().unwrap();
    assert_eq!(fs::read_to_string(path).unwrap(), contents);

    *date.lock().unwrap() = day(2);
    file.write_line("hoy").unwrap();
    file.flush().unwrap();
    assert_eq!(
        fs::read_to_string(dir.path().join("logros.2026-12-02.log")).unwrap(),
        "hoy\n"
    );
}

#[test]
fn reopening_same_day_appends() {
    let dir = tempfile::tempdir().unwrap();
    let date = Arc::new(Mutex::new(day(1)));
    let mut file = open(dir.path(), &date, 7, 1024);
    file.write_line("primero").unwrap();
    file.flush().unwrap();
    drop(file);

    let mut file = open(dir.path(), &date, 7, 1024);
    file.write_line("segundo").unwrap();
    file.flush().unwrap();
    assert_eq!(
        fs::read_to_string(dir.path().join("logros.2026-12-01.log")).unwrap(),
        "primero\nsegundo\n"
    );
}

#[test]
fn enforces_cap_when_opening_an_existing_full_file() {
    let dir = tempfile::tempdir().unwrap();
    let date = Arc::new(Mutex::new(day(1)));
    let path = dir.path().join("logros.2026-12-01.log");
    fs::write(&path, "0123456789\n").unwrap();
    let _file = open(dir.path(), &date, 7, 11);
    let contents = fs::read_to_string(path).unwrap();
    assert!(contents.starts_with("0123456789\n"));
    assert_eq!(contents.matches("tope diario alcanzado").count(), 1);
}
