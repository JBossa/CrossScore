use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use logros_http::json::{
    JsonObject, decode_lenient_or_unexpected, deserialize_lenient_string, deserialize_objects,
    deserialize_optional_lenient_bool, deserialize_optional_object, deserialize_tolerant_objects,
    lenient_i64,
};
use logros_http::{ApiClient, ApiResponse, Clock, HttpRequest};
use logros_model::ConnectorError;
use serde::Deserialize;
use serde::de::DeserializeOwned;
use serde_json::Value;
use tokio::sync::{Mutex, OwnedMutexGuard};

use crate::{
    PSN_API_BASE, PSN_SERVICE, PSN_SESSION_EXPIRED_MESSAGE, PsnAuth, PsnTokenStore, PsnTokens,
};

pub const PSN_SESSION_SAVE_MESSAGE: &str =
    "No se pudo guardar la sesión de PlayStation. Vuelve a vincular PSN.";
pub const PSN_PRIVATE_MESSAGE: &str =
    "PlayStation no permite ver tus trofeos. Revisa la privacidad de tu cuenta.";

const PSN_TROPHY_LANGUAGE: &str = "es-419";
const REFRESH_MARGIN_MS: i64 = 60_000;
pub(super) const TITLE_MAP_BATCH_SIZE: usize = 5;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnTrophySummaryDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub account_id: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub trophy_level: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub progress: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub tier: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub earned_trophies: Option<PsnEarnedDto>,
}

#[derive(Default, Deserialize)]
pub(super) struct PsnEarnedDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    pub bronze: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub silver: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub gold: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub platinum: Option<i64>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnProfileDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub online_id: Option<String>,
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub avatars: Vec<PsnAvatarDto>,
}

#[derive(Deserialize)]
pub(super) struct PsnAvatarDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub size: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub url: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnTitleDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub np_service_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub np_communication_id: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_title_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_title_icon_url: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_title_platform: Option<String>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub defined_trophies: Option<PsnEarnedDto>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub earned_trophies: Option<PsnEarnedDto>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub last_updated_date_time: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnTitlesPageDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    trophy_titles: Vec<PsnTitleDto>,
    #[serde(default, deserialize_with = "lenient_i64")]
    next_offset: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    total_item_count: Option<i64>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnPlayedTitleDto {
    pub title_id: String,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub play_duration: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnPlayedTitlesPageDto {
    #[serde(default, deserialize_with = "deserialize_tolerant_objects")]
    titles: Vec<PsnPlayedTitleDto>,
    #[serde(default, deserialize_with = "lenient_i64")]
    next_offset: Option<i64>,
}

#[derive(Deserialize)]
struct PsnTitleListsDto {
    #[serde(default, deserialize_with = "deserialize_tolerant_objects")]
    titles: Vec<PsnTitleListsEntryDto>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnTitleListsEntryDto {
    np_title_id: String,
    #[serde(default, deserialize_with = "deserialize_tolerant_objects")]
    trophy_titles: Vec<PsnTrophyListDto>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnTrophyListDto {
    np_communication_id: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnGroupDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_group_id: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_group_name: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnGroupsDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    trophy_groups: Vec<PsnGroupDto>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PsnTrophyDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    pub trophy_id: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_optional_lenient_bool")]
    pub trophy_hidden: Option<bool>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_type: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_detail: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_icon_url: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub trophy_group_id: Option<String>,
    #[serde(default, deserialize_with = "deserialize_optional_lenient_bool")]
    pub earned: Option<bool>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub earned_date_time: Option<String>,
    pub trophy_earned_rate: Option<Value>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PsnTrophiesPageDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    trophies: Vec<PsnTrophyDto>,
    #[serde(default, deserialize_with = "lenient_i64")]
    next_offset: Option<i64>,
}

pub(super) struct PsnApi {
    http: ApiClient,
    store: Arc<dyn PsnTokenStore>,
    clock: Arc<dyn Clock>,
    refresh_lock: Arc<Mutex<()>>,
}

impl PsnApi {
    pub fn new(http: ApiClient, store: Arc<dyn PsnTokenStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            http,
            store,
            clock,
            refresh_lock: Arc::default(),
        }
    }

    pub async fn trophy_summary(&self) -> Result<PsnTrophySummaryDto, ConnectorError> {
        self.get(
            HttpRequest::get(&format!("{PSN_API_BASE}/trophy/v1/users/me/trophySummary")),
            true,
        )
        .await
    }

    pub async fn trophy_titles(&self) -> Result<Vec<PsnTitleDto>, ConnectorError> {
        let url = format!("{PSN_API_BASE}/trophy/v1/users/me/trophyTitles");
        let mut all = Vec::new();
        let mut offset = 0_i64;
        loop {
            let request = HttpRequest::get(&url)
                .query("limit", "800")
                .query("offset", offset.to_string());
            let page: PsnTitlesPageDto = self.get(request, true).await?;
            let count = page.trophy_titles.len();
            all.extend(page.trophy_titles);
            let next = page.next_offset.or_else(|| {
                page.total_item_count
                    .map(|_| offset.wrapping_add(count as i64))
            });
            let Some(next) = next else { break };
            if count == 0
                || next <= offset
                || page.total_item_count.is_some_and(|total| next >= total)
            {
                break;
            }
            offset = next;
        }
        Ok(all)
    }

    pub async fn played_titles(&self) -> Result<Vec<PsnPlayedTitleDto>, ConnectorError> {
        let url = format!("{PSN_API_BASE}/gamelist/v2/users/me/titles");
        let mut all = Vec::new();
        let mut seen = HashSet::new();
        let mut offset = 0;
        loop {
            let request = HttpRequest::get(&url)
                .query("categories", "ps4_game,ps5_native_game")
                .query("limit", "200")
                .query("offset", offset.to_string());
            let page: PsnPlayedTitlesPageDto = self.get(request, false).await?;
            all.extend(
                page.titles
                    .into_iter()
                    .filter(|title| seen.insert(title.title_id.clone())),
            );
            let Some(next) = page.next_offset.filter(|&next| next > offset) else {
                break;
            };
            offset = next;
        }
        Ok(all)
    }

    pub async fn title_lists(
        &self,
        title_ids: &[String],
    ) -> Result<HashMap<String, Vec<String>>, ConnectorError> {
        debug_assert!(title_ids.len() <= TITLE_MAP_BATCH_SIZE);
        let request = HttpRequest::get(&format!(
            "{PSN_API_BASE}/trophy/v1/users/me/titles/trophyTitles"
        ))
        .query("npTitleIds", title_ids.join(","));
        let response: PsnTitleListsDto = self.get(request, true).await?;
        Ok(response
            .titles
            .into_iter()
            .map(|entry| {
                let lists = entry
                    .trophy_titles
                    .into_iter()
                    .map(|list| list.np_communication_id)
                    .collect();
                (entry.np_title_id, lists)
            })
            .collect())
    }

    pub async fn trophy_groups(
        &self,
        id: &str,
        service: &str,
    ) -> Result<Vec<PsnGroupDto>, ConnectorError> {
        let request = HttpRequest::get(&format!(
            "{PSN_API_BASE}/trophy/v1/npCommunicationIds/{id}/trophyGroups"
        ))
        .query("npServiceName", service);
        let response = self.request(request, true).await?;
        match response.status {
            200..=299 => Ok(decode::<PsnGroupsDto>(&response.body)?.trophy_groups),
            404 => Ok(Vec::new()),
            status => Err(unexpected_status(status)),
        }
    }

    pub async fn title_trophies(
        &self,
        id: &str,
        service: &str,
    ) -> Result<Vec<PsnTrophyDto>, ConnectorError> {
        self.trophy_pages(
            &format!("{PSN_API_BASE}/trophy/v1/npCommunicationIds/{id}/trophyGroups/all/trophies"),
            service,
        )
        .await
    }

    pub async fn earned_trophies(
        &self,
        id: &str,
        service: &str,
    ) -> Result<Vec<PsnTrophyDto>, ConnectorError> {
        self.trophy_pages(
            &format!("{PSN_API_BASE}/trophy/v1/users/me/npCommunicationIds/{id}/trophyGroups/all/trophies"), service,
        ).await
    }

    async fn trophy_pages(
        &self,
        url: &str,
        service: &str,
    ) -> Result<Vec<PsnTrophyDto>, ConnectorError> {
        let base = HttpRequest::get(url).query("npServiceName", service);
        let mut request = base.clone();
        let mut all = Vec::new();
        let mut offset = 0;
        loop {
            let page: PsnTrophiesPageDto = self.get(request, true).await?;
            let empty = page.trophies.is_empty();
            all.extend(page.trophies);
            let Some(next) = page.next_offset else { break };
            if empty || next <= offset {
                break;
            }
            offset = next;
            request = base
                .clone()
                .query("limit", "800")
                .query("offset", offset.to_string());
        }
        Ok(all)
    }

    pub async fn profile(&self, account_id: &str) -> Result<PsnProfileDto, ConnectorError> {
        self.get(
            HttpRequest::get(&format!(
                "{PSN_API_BASE}/userProfile/v1/internal/users/{account_id}/profiles"
            )),
            false,
        )
        .await
    }

    async fn get<T: DeserializeOwned>(
        &self,
        request: HttpRequest,
        trophy: bool,
    ) -> Result<T, ConnectorError> {
        let response = self.request(request, trophy).await?;
        if (200..=299).contains(&response.status) {
            decode(&response.body)
        } else {
            Err(unexpected_status(response.status))
        }
    }

    async fn request(
        &self,
        mut request: HttpRequest,
        trophy: bool,
    ) -> Result<ApiResponse, ConnectorError> {
        if trophy {
            request = request.header("Accept-Language", PSN_TROPHY_LANGUAGE);
        }
        let mut access = self.access_token(false).await?;
        let mut retried = false;
        loop {
            let authorized = request
                .clone()
                .header("Authorization", format!("Bearer {access}"));
            let response = self.http.send(PSN_SERVICE, authorized).await?;
            match response.status {
                401 if !retried => {
                    access = self.access_token(true).await?;
                    retried = true;
                }
                401 => return Err(session_expired()),
                403 => return Err(ConnectorError::Unauthorized(PSN_PRIVATE_MESSAGE.into())),
                _ => return Ok(response),
            }
        }
    }

    async fn access_token(&self, force_refresh: bool) -> Result<String, ConnectorError> {
        let guard = self.refresh_lock.clone().lock_owned().await;
        let tokens = self.store.load().await.ok_or_else(session_expired)?;
        if force_refresh
            || tokens
                .access_expires_at
                .wrapping_sub(self.clock.now_millis())
                < REFRESH_MARGIN_MS
        {
            self.renew(tokens, guard).await
        } else {
            Ok(tokens.access_token)
        }
    }

    async fn renew(
        &self,
        tokens: PsnTokens,
        guard: OwnedMutexGuard<()>,
    ) -> Result<String, ConnectorError> {
        let http = self.http.clone();
        let store = self.store.clone();
        let clock = self.clock.clone();
        // Si se cancela la llamada, la tarea conserva el cerrojo hasta guardar los tokens rotados.
        self.http
            .spawn_background(async move {
                let _guard = guard;
                let result: Result<String, ConnectorError> = async {
                    let fresh = PsnAuth::new(http, clock)
                        .refresh(&tokens.refresh_token)
                        .await?;
                    let access_token = fresh.access_token.clone();
                    store.save(fresh).await.map_err(|_| {
                        ConnectorError::Unauthorized(PSN_SESSION_SAVE_MESSAGE.into())
                    })?;
                    Ok(access_token)
                }
                .await;
                match &result {
                    Ok(_) => tracing::info!(target: "logros_connector_psn", "tokens renovados"),
                    Err(err) => tracing::warn!(
                        target: "logros_connector_psn",
                        "renovación de tokens fallida {}",
                        error_kind(err)
                    ),
                }
                result
            })
            .await
            .map_err(|_| {
                ConnectorError::Unexpected(format!("Respuesta inesperada de {PSN_SERVICE}"))
            })?
    }
}

pub(super) fn error_kind(err: &ConnectorError) -> &'static str {
    match err {
        ConnectorError::Unauthorized(_) => "Unauthorized",
        ConnectorError::RateLimited { .. } => "RateLimited",
        ConnectorError::Network(_) => "Network",
        ConnectorError::Unexpected(_) => "Unexpected",
    }
}

fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ConnectorError> {
    decode_lenient_or_unexpected::<JsonObject<T>>(PSN_SERVICE, body).map(|object| object.0)
}

fn session_expired() -> ConnectorError {
    ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into())
}

fn unexpected_status(status: u16) -> ConnectorError {
    ConnectorError::Unexpected(format!("PSN respondió HTTP {status}"))
}
