#![allow(clippy::unwrap_used)]

use logros_log::{
    Level, LogSettings, begin_session, end_session, flush, init, log_dir, record, set_level,
};

#[test]
fn init_in_unwritable_dir_returns_false_and_logging_is_noop() {
    let file = tempfile::NamedTempFile::new().unwrap();
    assert!(!begin_session());
    assert!(!init(LogSettings::new(
        file.path().to_owned(),
        "test".to_owned()
    )));
    set_level(Level::Debug);
    record(Level::Error, "app", "token=ejemplo123");
    flush();
    assert!(!begin_session());
    end_session();
    assert!(log_dir().is_none());

    let dir = tempfile::tempdir().unwrap();
    assert!(!init(LogSettings::new(
        dir.path().to_owned(),
        "segundo".to_owned()
    )));
    assert_eq!(dir.path().read_dir().unwrap().count(), 0);
}
