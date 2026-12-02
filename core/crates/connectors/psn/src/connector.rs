use std::collections::HashMap;
use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use async_trait::async_trait;
use logros_http::{ApiClient, Clock};
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};

use crate::api::PsnApi;
use crate::mapper::{build_psn_account, build_psn_detail, non_blank};
use crate::{PSN_SERVICE, PsnTokenStore};

/// Conector de PSN con cliente HTTP, almacén de tokens y reloj inyectados.
pub struct PsnConnector {
    api: PsnApi,
    known: Mutex<HashMap<String, Known>>,
}

#[derive(Clone)]
struct Known {
    service: String,
    title: String,
}

impl PsnConnector {
    pub fn new(http: ApiClient, tokens: Arc<dyn PsnTokenStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            api: PsnApi::new(http, tokens, clock),
            known: Mutex::default(),
        }
    }
}

impl fmt::Debug for PsnConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PsnConnector").finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for PsnConnector {
    fn platform(&self) -> Platform {
        Platform::Psn
    }

    fn detail_pacing(&self) -> Duration {
        Duration::from_secs(3)
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let mut summary = self.api.trophy_summary().await?;
        let account_id = summary
            .account_id
            .take()
            .filter(|id| non_blank(id))
            .ok_or_else(|| {
                ConnectorError::Unexpected(format!("Respuesta inesperada de {PSN_SERVICE}"))
            })?;
        let profile = match self.api.profile(&account_id).await {
            Ok(profile) => Some(profile),
            Err(ConnectorError::Unexpected(_)) => None,
            Err(error) => return Err(error),
        };
        Ok(build_psn_account(summary, account_id, profile))
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let titles = self.api.trophy_titles().await?;
        let mut known = HashMap::new();
        let mut games = Vec::new();
        for mut title in titles {
            let service = title
                .np_service_name
                .take()
                .filter(|service| non_blank(service));
            let Some(summary) = title.into_summary() else {
                continue;
            };
            let service = service.unwrap_or_else(|| "trophy".into());
            known.insert(
                summary.game.key.external_id.clone(),
                Known {
                    service,
                    title: summary.game.title.clone(),
                },
            );
            games.push(summary);
        }
        *self.known.lock().unwrap_or_else(PoisonError::into_inner) = known;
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
            .ok_or_else(|| ConnectorError::Unexpected("PSN: juego sin datos de servicio".into()))?;
        let groups = self.api.trophy_groups(id, &info.service).await?;
        let definitions = self.api.title_trophies(id, &info.service).await?;
        let earned = self.api.earned_trophies(id, &info.service).await?;
        Ok(build_psn_detail(
            game,
            info.title,
            groups,
            definitions,
            earned,
        ))
    }
}
