use std::collections::HashMap;
use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use async_trait::async_trait;
use logros_http::{ApiClient, Clock};
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};

use crate::XboxTokenStore;
use crate::api::{XboxApi, error_kind};
use crate::mapper::{
    TitleInfo, build_360_detail, build_modern_detail, build_xbox_account, map_xbox_game,
};

const MINUTES_BATCH: usize = 100;

/// Conector de Xbox con cliente HTTP, almacén de tokens y reloj inyectados.
pub struct XboxConnector {
    api: XboxApi,
    known: Mutex<HashMap<String, TitleInfo>>,
}

impl XboxConnector {
    pub fn new(http: ApiClient, tokens: Arc<dyn XboxTokenStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            api: XboxApi::new(http, tokens, clock),
            known: Mutex::default(),
        }
    }
}

impl fmt::Debug for XboxConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("XboxConnector").finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for XboxConnector {
    fn platform(&self) -> Platform {
        Platform::Xbox
    }

    fn detail_pacing(&self) -> Duration {
        Duration::from_millis(1500)
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let (user, xuid) = self.api.profile().await?;
        build_xbox_account(user, xuid)
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let titles = self.api.title_history().await?;
        let mut games = Vec::new();
        let mut known = HashMap::new();
        for (summary, info) in titles.into_iter().filter_map(map_xbox_game) {
            known.insert(summary.game.key.external_id.clone(), info);
            games.push(summary);
        }
        let title_ids: Vec<_> = known
            .iter()
            .filter(|(_, info)| !info.is_360)
            .map(|(id, _)| id.clone())
            .collect();
        *self.known.lock().unwrap_or_else(PoisonError::into_inner) = known;

        let mut playtime = HashMap::new();
        for batch in title_ids.chunks(MINUTES_BATCH) {
            match self.api.minutes_played(batch).await {
                Ok(minutes) => playtime.extend(
                    batch
                        .iter()
                        .filter_map(|id| minutes.get(id).map(|&value| (id.as_str(), value))),
                ),
                Err(error) => tracing::warn!(
                    target: "logros_connector_xbox",
                    "descarga de horas jugadas fallida {}",
                    error_kind(&error)
                ),
            }
        }
        for summary in &mut games {
            summary.game.playtime_minutes =
                playtime.get(summary.game.key.external_id.as_str()).copied();
        }
        Ok(games)
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let id = &game.external_id;
        let info = self
            .known
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .get(id)
            .cloned()
            .ok_or_else(|| ConnectorError::Unexpected("Xbox: juego sin datos".into()))?;
        if info.is_360 {
            let all = self.api.achievements_360_all(id).await?;
            let earned = self.api.achievements_360_earned(id).await?;
            Ok(build_360_detail(info.game, all, earned))
        } else {
            let achievements = self.api.modern_achievements(id).await?;
            Ok(build_modern_detail(info.game, achievements))
        }
    }
}
