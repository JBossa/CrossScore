//! Motor de sincronización: une conectores, almacenamiento y métricas.
#![forbid(unsafe_code)]

mod engine;
mod ports;
mod progress;

// Conectores que fija el diseño (spec §5); la fachada los cablea al motor.
use logros_connector_psn as _;
use logros_connector_ra as _;
use logros_connector_steam as _;
use logros_connector_steamgriddb as _;
use logros_connector_xbox as _;

pub use engine::{SyncEngine, SyncEngineDeps};
pub use ports::{ArtRepository, SettingsWriter, SyncRepository, SyncSources};
pub use progress::{
    ArtRunProgress, PlatformRunProgress, PlatformSyncResult, SyncPhase, SyncProgress,
    SyncRunSnapshot,
};
