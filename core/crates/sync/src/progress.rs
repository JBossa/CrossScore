//! Tipos de resultado y progreso observable de una sincronización.

use logros_model::{ConnectorError, Platform};

/// Resultado de sincronizar una plataforma individual dentro de una corrida.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PlatformSyncResult {
    /// `skipped`: juegos cuyo detalle falló de forma aislada; se reintentan en la siguiente sincronización.
    Ok {
        games_updated: i32,
        skipped: i32,
    },
    Failed(ConnectorError),
    /// Detenida por [`crate::SyncEngine::run_exclusive`] (vincular o desvincular una cuenta): no es un fallo,
    /// no guarda estado ni error y se completa en la siguiente sincronización. También la reciben las
    /// plataformas que aún no habían empezado.
    Stopped,
}

/// Progreso lineal del paso activo (detalles de una plataforma o fase de arte).
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct SyncProgress {
    pub platform: Option<Platform>,
    pub done: i32,
    pub total: i32,
}

/// Fase de una plataforma dentro de la corrida actual.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SyncPhase {
    Pending,
    Profile,
    Games,
    Details,
    Done,
    Failed,
    Stopped,
}

/// Estado por plataforma dentro de [`SyncRunSnapshot`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PlatformRunProgress {
    pub platform: Platform,
    pub phase: SyncPhase,
    pub done: i32,
    pub total: i32,
    pub games_updated: i32,
    pub skipped: i32,
    pub error: Option<ConnectorError>,
}

impl PlatformRunProgress {
    pub(crate) fn pending(platform: Platform) -> Self {
        Self {
            platform,
            phase: SyncPhase::Pending,
            done: 0,
            total: 0,
            games_updated: 0,
            skipped: 0,
            error: None,
        }
    }
}

/// Progreso de la fase de descarga de arte (SteamGridDB).
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct ArtRunProgress {
    pub active: bool,
    pub done: i32,
    pub total: i32,
}

/// Instantánea completa de la corrida de sincronización en curso o de la última terminada.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct SyncRunSnapshot {
    pub running: bool,
    pub active_platform: Option<Platform>,
    /// Conserva el orden en el que se recibieron los conectores.
    pub platforms: Vec<PlatformRunProgress>,
    pub art: ArtRunProgress,
}

impl SyncRunSnapshot {
    /// Busca el progreso de `platform` en la instantánea actual.
    pub fn platform(&self, p: Platform) -> Option<&PlatformRunProgress> {
        self.platforms.iter().find(|entry| entry.platform == p)
    }
}
