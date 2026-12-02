//! Cliente HTTP compartido por los conectores: respuestas, saneo de errores y ritmo de peticiones.
#![forbid(unsafe_code)]

// Dependencias que fija el diseño (spec §5); se usarán al portar este crate.
use logros_model as _;
