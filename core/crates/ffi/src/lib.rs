//! Fachada UniFFI del core: lo único que ven las apps.
#![forbid(unsafe_code)]

// Dependencias que fija el diseño (spec §5); se usarán al portar este crate.
use logros_model as _;
use logros_sync as _;
