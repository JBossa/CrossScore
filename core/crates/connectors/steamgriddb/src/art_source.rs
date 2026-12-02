use async_trait::async_trait;
use logros_model::{ArtSource, ConnectorError, Game, GameArt, Platform};

use crate::{SteamGridDbApi, clean_title_for_search};

pub struct SteamGridDbArtSource {
    api: SteamGridDbApi,
}

impl SteamGridDbArtSource {
    pub fn new(api: SteamGridDbApi) -> Self {
        Self { api }
    }
}

#[async_trait]
impl ArtSource for SteamGridDbArtSource {
    async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError> {
        let steam_id = if game.key.platform == Platform::Steam {
            self.api
                .game_id_for_steam_app(&game.key.external_id)
                .await?
        } else {
            None
        };
        let id = match steam_id {
            Some(id) => id,
            None => {
                let title = clean_title_for_search(&game.title);
                if title.is_empty() {
                    return Ok(None);
                }
                let Some(id) = self.api.search_game_id(&title).await? else {
                    return Ok(None);
                };
                id
            }
        };
        let hero_url = self.api.hero_url(id).await?;
        let logo_url = self.api.logo_url(id).await?;
        let portrait = self.api.portrait(id).await?;
        if hero_url.is_none() && logo_url.is_none() && portrait.is_none() {
            return Ok(None);
        }

        let (portrait_url, portrait_thumb_url) =
            portrait.map_or((None, None), |image| (Some(image.url), image.thumb_url));
        Ok(Some(GameArt {
            sgdb_id: Some(id),
            hero_url,
            logo_url,
            portrait_url,
            portrait_thumb_url,
        }))
    }
}
