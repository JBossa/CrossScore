//! Almacenamiento SQLite: esquema, migraciones, repositorio y avisos de cambio.
#![forbid(unsafe_code)]

// Dependencias que fija el diseño (spec §5); se usarán al portar este crate.
use logros_model as _;
