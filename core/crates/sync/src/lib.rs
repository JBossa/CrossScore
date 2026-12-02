//! Motor de sincronización: une conectores, almacenamiento y métricas.
#![forbid(unsafe_code)]

// Dependencias que fija el diseño (spec §5); se usarán al portar este crate.
use logros_connector_psn as _;
use logros_connector_ra as _;
use logros_connector_steam as _;
use logros_connector_steamgriddb as _;
use logros_connector_xbox as _;
use logros_metrics as _;
use logros_model as _;
use logros_store as _;
