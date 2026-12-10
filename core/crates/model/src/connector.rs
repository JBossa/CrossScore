//! Contrato común de los conectores de plataformas.

use std::collections::BTreeMap;
use std::time::Duration;

use async_trait::async_trait;

use crate::GameMetadata;
use crate::game::{
    Account, Achievement, AchievementGroup, Game, GameKey, RaGameAward, Timestamp, Unlock,
};
use crate::platform::Platform;

#[derive(Debug, Clone, PartialEq)]
pub struct GameSummary {
    pub game: Game,
    pub metadata: Option<GameMetadata>,
    /// `None`: la plataforma no da los contadores en el resumen (Steam).
    pub earned: Option<i32>,
    pub total: Option<i32>,
    pub last_activity_at: Option<Timestamp>,
    pub ra_award: Option<RaGameAward>,
    /// Ids externos de juegos de la plataforma fusionados en este (p. ej. subsets de RA).
    /// Sus filas independientes se borran del almacenamiento local.
    pub merged_external_ids: Vec<String>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct GameDetail {
    pub game: Game,
    pub metadata: Option<GameMetadata>,
    pub groups: Vec<AchievementGroup>,
    pub achievements: Vec<Achievement>,
    pub unlocks: Vec<Unlock>,
    /// Premios de RA de los grupos no base (subsets), por `group_id`.
    pub group_awards: BTreeMap<String, RaGameAward>,
}

/// Error de un conector. Ningún mensaje puede llevar URLs, claves ni tokens.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum ConnectorError {
    #[error("{0}")]
    Unauthorized(String),
    #[error("rate limited")]
    RateLimited { retry_after_seconds: Option<u64> },
    /// Solo el tipo de fallo ya saneado (p. ej. `Timeout`): los mensajes originales
    /// de la biblioteca HTTP pueden contener la URL con la clave.
    #[error("network ({0})")]
    Network(String),
    #[error("{0}")]
    Unexpected(String),
}

#[derive(Debug, thiserror::Error)]
#[error("token save failed")]
pub struct TokenSaveError;

#[async_trait]
pub trait PlatformConnector: Send + Sync {
    fn platform(&self) -> Platform;

    /// Solicita una actualización de detalle para juegos anteriores al catálogo local.
    fn detail_includes_metadata(&self) -> bool {
        false
    }

    /// Pausa entre descargas de detalle (para plataformas con límite de peticiones).
    fn detail_pacing(&self) -> Duration {
        Duration::ZERO
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError>;

    /// Todos los juegos con actividad del usuario.
    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError>;

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError>;
}
