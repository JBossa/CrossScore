//! La fachada expone la versión del core a las apps.

#[test]
fn core_version_matches_package_version() {
    assert_eq!(logros_ffi::core_version(), env!("CARGO_PKG_VERSION"));
}
