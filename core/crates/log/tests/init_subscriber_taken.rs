#![allow(clippy::unwrap_used)]

use std::fs;

use logros_log::{LogSettings, init, log_dir};

#[test]
fn rejected_subscriber_leaves_no_startup_line() {
    tracing::subscriber::set_global_default(tracing_subscriber::Registry::default()).unwrap();
    let dir = tempfile::tempdir().unwrap();

    assert!(!init(LogSettings::new(dir.path().to_owned(), "test")));
    assert!(log_dir().is_none());
    for entry in fs::read_dir(dir.path()).unwrap() {
        assert_eq!(entry.unwrap().metadata().unwrap().len(), 0);
    }
}
