use std::collections::HashMap;
use std::fmt;
use std::sync::{Mutex, PoisonError};
use std::time::Duration;

use async_trait::async_trait;
use logros_http::ApiClient;
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};

use crate::api::{SteamApi, private_profile, profile_not_found};
use crate::mapper::build_steam_detail;

/// Conector de Steam con cliente HTTP inyectado.
pub struct SteamConnector {
    api: SteamApi,
    steam_id: String,
    titles: Mutex<HashMap<String, String>>,
}

impl SteamConnector {
    pub fn new(http: ApiClient, steam_id: &str, api_key: &str) -> Self {
        Self {
            api: SteamApi::new(http, api_key),
            steam_id: steam_id.into(),
            titles: Mutex::default(),
        }
    }
}

impl fmt::Debug for SteamConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SteamConnector").finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for SteamConnector {
    fn platform(&self) -> Platform {
        Platform::Steam
    }

    fn detail_pacing(&self) -> Duration {
        Duration::from_millis(200)
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let player = self
            .api
            .player_summary(&self.steam_id)
            .await?
            .ok_or_else(profile_not_found)?;
        if player.communityvisibilitystate != Some(3) {
            return Err(private_profile());
        }
        let badges = optional(self.api.badges(&self.steam_id).await)?;
        let items = optional(self.api.equipped_items(&self.steam_id).await)?;
        let recent = optional(self.api.recently_played(&self.steam_id).await)?;
        Ok(player.into_account(&self.steam_id, badges, items, recent.unwrap_or_default()))
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let summaries: Vec<_> = self
            .api
            .owned_games(&self.steam_id)
            .await?
            .into_iter()
            .filter(|game| {
                game.playtime_forever.unwrap_or_default() > 0
                    || game.rtime_last_played.unwrap_or_default() > 0
            })
            .filter_map(|game| game.into_summary())
            .collect();

        let titles = summaries
            .iter()
            .map(|summary| {
                (
                    summary.game.key.external_id.clone(),
                    summary.game.title.clone(),
                )
            })
            .collect();
        *self.titles.lock().unwrap_or_else(PoisonError::into_inner) = titles;
        Ok(summaries)
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let app_id = &game.external_id;
        let schema = self.api.schema(app_id).await?;
        let (stats, percents) = if schema
            .available_game_stats
            .as_ref()
            .is_none_or(|stats| stats.achievements.is_empty())
        {
            // Sin logros, el esquema basta para construir el detalle.
            (None, Vec::new())
        } else {
            let stats = self.api.player_achievements(&self.steam_id, app_id).await?;
            let percents = match self.api.global_percentages(app_id).await {
                Ok(percents) => percents,
                Err(ConnectorError::Unexpected(_)) => Vec::new(),
                Err(error) => return Err(error),
            };
            (stats, percents)
        };
        let cached_title = self
            .titles
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .get(app_id)
            .cloned();
        let title = cached_title
            .or_else(|| {
                stats
                    .as_ref()?
                    .game_name
                    .clone()
                    .filter(|name| !name.trim().is_empty())
            })
            .or_else(|| {
                schema
                    .game_name
                    .clone()
                    .filter(|name| !name.trim().is_empty())
            })
            .unwrap_or_else(|| app_id.clone());
        Ok(build_steam_detail(game, title, schema, stats, percents))
    }
}

/// Los datos accesorios pueden faltar. La cancelación descarta el future.
fn optional<T>(result: Result<T, ConnectorError>) -> Result<Option<T>, ConnectorError> {
    match result {
        Ok(value) => Ok(Some(value)),
        Err(error @ ConnectorError::Unauthorized(_)) => Err(error),
        Err(_) => Ok(None),
    }
}
