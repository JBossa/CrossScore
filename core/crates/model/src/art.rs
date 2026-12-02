//! Arte de juegos de fuentes externas (SteamGridDB).

use async_trait::async_trait;

use crate::connector::ConnectorError;
use crate::game::Game;

/// Arte de un juego en una fuente externa; cualquier URL puede faltar.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct GameArt {
    pub sgdb_id: Option<i64>,
    pub hero_url: Option<String>,
    pub logo_url: Option<String>,
    pub portrait_url: Option<String>,
    pub portrait_thumb_url: Option<String>,
}

#[async_trait]
pub trait ArtSource: Send + Sync {
    /// `None` si la fuente no encontró el juego; propaga [`ConnectorError`].
    async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError>;
}
