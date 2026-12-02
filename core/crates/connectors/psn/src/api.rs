use std::sync::Arc;

use logros_http::json::{decode_or_unexpected, lenient_i64};
use logros_http::{ApiClient, ApiResponse, Clock, HttpRequest};
use logros_model::ConnectorError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Deserializer};
use serde_json::Value;
use serde_json::value::RawValue;
use tokio::sync::{Mutex, OwnedMutexGuard};

use crate::{
    JsonObject, PSN_API_BASE, PSN_SERVICE, PSN_SESSION_EXPIRED_MESSAGE, PsnAuth, PsnTokenStore,
    PsnTokens,
};

pub const PSN_SESSION_SAVE_MESSAGE: &str =
    "No se pudo guardar la sesión de PlayStation. Vuelve a vincular PSN.";
pub const PSN_PRIVATE_MESSAGE: &str =
    "PlayStation no permite ver tus trofeos. Revisa la privacidad de tu cuenta.";

const PSN_TROPHY_LANGUAGE: &str = "es-419";
const REFRESH_MARGIN_MS: i64 = 60_000;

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
    #[serde(default, deserialize_with = "deserialize_lenient_bool")]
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
    #[serde(default, deserialize_with = "deserialize_lenient_bool")]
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

// Las respuestas de la API usan Json.isLenient. Conserva el texto de los números y booleanos.
fn deserialize_lenient_string<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<Option<String>, D::Error> {
    let Some(raw) = Option::<Box<RawValue>>::deserialize(deserializer)? else {
        return Ok(None);
    };
    let text = raw.get();
    match text.as_bytes().first() {
        Some(b'"') => serde_json::from_str(text)
            .map(Some)
            .map_err(|_| serde::de::Error::custom("cadena JSON inválida")),
        Some(b'[' | b'{') => Err(serde::de::Error::custom("se esperaba un valor primitivo")),
        _ => Ok(Some(text.into())),
    }
}

fn deserialize_lenient_bool<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<Option<bool>, D::Error> {
    let Some(raw) = Option::<Box<RawValue>>::deserialize(deserializer)? else {
        return Ok(None);
    };
    let text = raw.get().trim_matches('"');
    if text.eq_ignore_ascii_case("true") {
        Ok(Some(true))
    } else if text.eq_ignore_ascii_case("false") {
        Ok(Some(false))
    } else {
        Err(serde::de::Error::custom("se esperaba un booleano"))
    }
}

fn deserialize_optional_object<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<Option<T>, D::Error> {
    let object = Option::<JsonObject<T>>::deserialize(deserializer)?;
    Ok(object.map(|object| object.0))
}

fn deserialize_objects<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<Vec<T>, D::Error> {
    let objects = Vec::<JsonObject<T>>::deserialize(deserializer)?;
    Ok(objects.into_iter().map(|object| object.0).collect())
}

pub(super) struct PsnApi {
    http: Arc<ApiClient>,
    store: Arc<dyn PsnTokenStore>,
    clock: Arc<dyn Clock>,
    refresh_lock: Arc<Mutex<()>>,
}

impl PsnApi {
    pub fn new(http: ApiClient, store: Arc<dyn PsnTokenStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            http: Arc::new(http),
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
        tokio::spawn(async move {
            let _guard = guard;
            let fresh = PsnAuth::new(http.as_ref().clone(), clock)
                .refresh(&tokens.refresh_token)
                .await?;
            let access_token = fresh.access_token.clone();
            store
                .save(fresh)
                .await
                .map_err(|_| ConnectorError::Unauthorized(PSN_SESSION_SAVE_MESSAGE.into()))?;
            Ok(access_token)
        })
        .await
        .map_err(|_| ConnectorError::Unexpected(format!("Respuesta inesperada de {PSN_SERVICE}")))?
    }
}

fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ConnectorError> {
    let result = decode_or_unexpected::<JsonObject<T>>(PSN_SERVICE, body);
    match result {
        Ok(object) => Ok(object.0),
        Err(error) => quote_bare_json_tokens(body)
            .and_then(|json| serde_json::from_str::<JsonObject<T>>(&json).ok())
            .map(|object| object.0)
            .ok_or(error),
    }
}

// Json.isLenient admite claves y textos sin comillas. Se conserva el resto de la sintaxis.
fn quote_bare_json_tokens(body: &str) -> Option<String> {
    const WHITESPACE: [char; 4] = [' ', '\t', '\r', '\n'];
    let is_delimiter =
        |ch| matches!(ch, '"' | '{' | '}' | '[' | ']' | ':' | ',') || WHITESPACE.contains(&ch);
    let mut chars = body.char_indices().peekable();
    let mut json = String::with_capacity(body.len());
    let mut changed = false;
    while let Some((start, ch)) = chars.next() {
        if ch == '"' {
            let end = loop {
                let (index, ch) = chars.next()?;
                match ch {
                    '"' => break index + 1,
                    '\\' => {
                        chars.next()?;
                    }
                    _ => {}
                }
            };
            json.push_str(&body[start..end]);
        } else if is_delimiter(ch) {
            json.push(ch);
        } else {
            while chars.next_if(|&(_, ch)| !is_delimiter(ch)).is_some() {}
            let end = chars.peek().map_or(body.len(), |&(index, _)| index);
            let token = &body[start..end];
            let is_key = body[end..].trim_start_matches(WHITESPACE).starts_with(':');
            if is_key || serde_json::from_str::<&RawValue>(token).is_err() {
                json.push_str(&serde_json::to_string(token).ok()?);
                changed = true;
            } else {
                json.push_str(token);
            }
        }
    }
    changed.then_some(json)
}

fn session_expired() -> ConnectorError {
    ConnectorError::Unauthorized(PSN_SESSION_EXPIRED_MESSAGE.into())
}

fn unexpected_status(status: u16) -> ConnectorError {
    ConnectorError::Unexpected(format!("PSN respondió HTTP {status}"))
}
