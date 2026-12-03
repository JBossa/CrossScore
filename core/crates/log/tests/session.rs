#![allow(clippy::unwrap_used)]

use logros_log::session::{begin, end};

#[test]
fn first_begin_returns_false() {
    let dir = tempfile::tempdir().unwrap();
    assert!(!begin(dir.path()));
    assert!(dir.path().join(".session").is_file());
}

#[test]
fn begin_after_begin_without_end_returns_true() {
    let dir = tempfile::tempdir().unwrap();
    assert!(!begin(dir.path()));
    assert!(begin(dir.path()));
}

#[test]
fn begin_after_end_returns_false() {
    let dir = tempfile::tempdir().unwrap();
    assert!(!begin(dir.path()));
    end(dir.path());
    assert!(!dir.path().join(".session").exists());
    assert!(!begin(dir.path()));
}

#[test]
fn second_session_begin_while_marker_owned_returns_true_documented() {
    // Hay un marcador por carpeta, compartido entre procesos. Por eso Windows
    // debe limitarse a una instancia antes de que otra pueda tocar el marcador.
    let dir = tempfile::tempdir().unwrap();
    assert!(!begin(dir.path()));
    std::thread::scope(|scope| {
        assert!(scope.spawn(|| begin(dir.path())).join().unwrap());
    });
    assert!(dir.path().join(".session").is_file());
}
