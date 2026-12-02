//! Fachada UniFFI del core: lo único que ven las apps.
//!
//! Aquí no puede haber `unwrap`/`expect` (lo prohíben los lints del workspace):
//! un pánico que cruce la frontera tumba la app.

// Dependencias que fija el diseño (spec §5); se usarán al completar la fachada.
use logros_model as _;
use logros_sync as _;

uniffi::setup_scaffolding!();

/// Versión del core, para mostrarla en las apps y comprobar que la biblioteca carga.
#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_owned()
}
