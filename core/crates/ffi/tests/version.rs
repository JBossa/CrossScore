//! La fachada expone la versión del core a las apps.

#[test]
fn core_version_matches_package_version() {
    assert_eq!(logros_ffi::core_version(), "0.1.0");
}
