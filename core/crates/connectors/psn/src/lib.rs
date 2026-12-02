//! Conector de PlayStation Network: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

// Dependencias que fija el diseño (spec §5); se usarán al portar este crate.
use logros_http as _;
use logros_model as _;
