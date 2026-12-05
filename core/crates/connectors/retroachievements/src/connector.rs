use std::collections::{HashMap, HashSet, hash_map::Entry};
use std::fmt;

use async_trait::async_trait;
use logros_http::ApiClient;
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};

use crate::api::{RA_RECENT_PAGE_SIZE, RaApi, unauthorized};
use crate::mapper::{parse_ra_date, update_last_played};

/// Conector de RetroAchievements con cliente HTTP inyectado.
pub struct RetroAchievementsConnector {
    api: RaApi,
}

impl RetroAchievementsConnector {
    pub fn new(http: ApiClient, username: &str, api_key: &str) -> Self {
        Self {
            api: RaApi::new(http, username, api_key),
        }
    }
}

impl fmt::Debug for RetroAchievementsConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RetroAchievementsConnector")
            .finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for RetroAchievementsConnector {
    fn platform(&self) -> Platform {
        Platform::RetroAchievements
    }

    fn detail_includes_metadata(&self) -> bool {
        true
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let mut profile = self.api.profile().await?;
        let username = profile
            .user
            .take()
            .filter(|user| !user.trim().is_empty())
            .ok_or_else(unauthorized)?;
        Ok(profile.into_account(username))
    }

    /// Combina el progreso de compleción con los juegos recientes, que incluyen juegos sin desbloqueos.
    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let mut games = Vec::new();
        let mut positions = HashMap::new();
        let mut offset = 0;
        loop {
            let page = self.api.completion_page(offset).await?;
            if page.results.is_empty() {
                break;
            }
            offset += page.results.len();
            for entry in page.results {
                let position = *positions.entry(entry.game_id).or_insert(games.len());
                if position == games.len() {
                    games.push(entry.into_summary());
                } else {
                    games[position] = entry.into_summary();
                }
            }
            if offset >= usize::try_from(page.total).unwrap_or_default() {
                break;
            }
        }

        offset = 0;
        let mut seen_recent = HashSet::new();
        loop {
            let page = self.api.recently_played_page(offset).await?;
            let seen_before = seen_recent.len();
            seen_recent.extend(page.iter().map(|recent| recent.game_id));
            // Si RA ignora el offset y repite una página, termina la paginación.
            if seen_recent.len() == seen_before {
                break;
            }
            let page_len = page.len();
            for recent in page {
                match positions.entry(recent.game_id) {
                    Entry::Occupied(position) => update_last_played(
                        &mut games[*position.get()],
                        parse_ra_date(recent.last_played.as_deref()),
                    ),
                    Entry::Vacant(position) => {
                        position.insert(games.len());
                        games.push(recent.into_summary());
                    }
                }
            }
            if page_len < RA_RECENT_PAGE_SIZE {
                break;
            }
            offset += page_len;
        }
        Ok(games)
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        Ok(self
            .api
            .game_progress(&game.external_id)
            .await?
            .into_detail(game))
    }
}
