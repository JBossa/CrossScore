use std::collections::HashSet;
use std::hash::Hash;
use std::sync::Arc;

use logros_http::json::{
    JsonObject, decode_or_unexpected, deserialize_objects, deserialize_optional_object, lenient_f64,
};
use logros_http::{ApiClient, ApiResponse, Clock, HttpRequest};
use logros_model::ConnectorError;
use serde::{Deserialize, Deserializer, de::DeserializeOwned};
use serde_json::value::RawValue;
use tokio::sync::{Mutex, OwnedMutexGuard};

use crate::auth::{deserialize_int, session_expired, unexpected};
use crate::{XBOX_SERVICE, XboxAuth, XboxTokenStore, XboxTokens};

const XBOX_PROFILE_BASE: &str = "https://profile.xboxlive.com";
const XBOX_TITLEHUB_BASE: &str = "https://titlehub.xboxlive.com";
const XBOX_ACHIEVEMENTS_BASE: &str = "https://achievements.xboxlive.com";
const XBOX_SESSION_SAVE_MESSAGE: &str =
    "No se pudo guardar la sesión de Xbox. Vuelve a vincular Xbox.";
const XBOX_PRIVATE_MESSAGE: &str =
    "Xbox no permite ver tus logros. Revisa la privacidad de tu cuenta en xbox.com.";
const XBOX_LANGUAGE: &str = "es-CO";
const REFRESH_MARGIN_MS: i64 = 60_000;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ProfileResponse {
    #[serde(default, deserialize_with = "deserialize_objects")]
    profile_users: Vec<ProfileUser>,
}

#[derive(Deserialize)]
pub(super) struct ProfileUser {
    pub id: Option<Text>,
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub settings: Vec<Setting>,
}

#[derive(Deserialize)]
pub(super) struct Setting {
    pub id: Option<Text>,
    pub value: Option<Box<RawValue>>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct TitleHistory {
    #[serde(default, deserialize_with = "deserialize_objects")]
    titles: Vec<Title>,
    #[serde(
        default,
        rename = "pagingInfo",
        deserialize_with = "deserialize_optional_object"
    )]
    _paging_info: Option<Paging>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Paging {
    continuation_token: Option<Text>,
    #[serde(rename = "totalRecords")]
    _total_records: Option<Int>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Title {
    pub title_id: Option<Text>,
    pub name: Option<Text>,
    #[serde(rename = "type")]
    pub kind: Option<Text>,
    #[serde(default)]
    pub devices: Vec<Text>,
    pub display_image: Option<Text>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub title_history: Option<TitleHistoryInfo>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub achievement: Option<TitleAchievement>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct TitleHistoryInfo {
    pub last_time_played: Option<Text>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct TitleAchievement {
    pub current_achievements: Option<Int>,
    pub total_achievements: Option<Int>,
    pub total_gamerscore: Option<Int>,
    pub source_version: Option<Int>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", bound(deserialize = "T: Deserialize<'de>"))]
struct AchievementsPage<T> {
    #[serde(default, deserialize_with = "deserialize_objects")]
    achievements: Vec<T>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    paging_info: Option<Paging>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct ModernAchievement {
    pub id: Option<Text>,
    pub name: Option<Text>,
    pub description: Option<Text>,
    pub locked_description: Option<Text>,
    pub progress_state: Option<Text>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub progression: Option<Progression>,
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub media_assets: Vec<MediaAsset>,
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub rewards: Vec<Reward>,
    #[serde(default, deserialize_with = "deserialize_bool")]
    pub is_secret: bool,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub rarity: Option<Rarity>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Progression {
    pub time_unlocked: Option<Text>,
}

#[derive(Deserialize)]
pub(super) struct MediaAsset {
    #[serde(rename = "type")]
    pub kind: Option<Text>,
    pub url: Option<Text>,
}

#[derive(Deserialize)]
pub(super) struct Reward {
    #[serde(rename = "type")]
    pub kind: Option<Text>,
    pub value: Option<Text>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Rarity {
    pub current_percentage: Option<Double>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct LegacyAchievement {
    pub id: Option<Int>,
    pub name: Option<Text>,
    pub description: Option<Text>,
    pub locked_description: Option<Text>,
    pub gamerscore: Option<Int>,
    #[serde(default, deserialize_with = "deserialize_bool")]
    pub is_secret: bool,
    pub time_unlocked: Option<Text>,
}

#[derive(Clone, Eq, Hash, PartialEq)]
pub(super) struct Text(pub String);

impl<'de> Deserialize<'de> for Text {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        let raw = Box::<RawValue>::deserialize(deserializer)?;
        primitive_content(&raw)
            .map(Self)
            .ok_or_else(|| serde::de::Error::custom("se esperaba una cadena"))
    }
}

pub(super) fn primitive_content(raw: &RawValue) -> Option<String> {
    let value = raw.get();
    match value.as_bytes().first()? {
        b'"' => serde_json::from_str(value).ok(),
        b'[' | b'{' | b'n' => None,
        _ => Some(value.into()),
    }
}

#[derive(Clone, Copy, Deserialize, Eq, Hash, PartialEq)]
pub(super) struct Int(#[serde(deserialize_with = "deserialize_int")] pub i32);

#[derive(Deserialize)]
pub(super) struct Double(#[serde(deserialize_with = "deserialize_double")] pub f64);

fn deserialize_double<'de, D: Deserializer<'de>>(deserializer: D) -> Result<f64, D::Error> {
    lenient_f64(deserializer)?
        .filter(|value| value.is_finite())
        .ok_or_else(|| serde::de::Error::custom("se esperaba un número finito"))
}

fn deserialize_bool<'de, D: Deserializer<'de>>(deserializer: D) -> Result<bool, D::Error> {
    let Text(value) = Text::deserialize(deserializer)?;
    if value.eq_ignore_ascii_case("true") {
        Ok(true)
    } else if value.eq_ignore_ascii_case("false") {
        Ok(false)
    } else {
        Err(serde::de::Error::custom("se esperaba un booleano"))
    }
}

struct Credentials {
    user_hash: String,
    xsts: String,
    xuid: Option<String>,
}

impl Credentials {
    fn from_tokens(tokens: XboxTokens) -> Result<Self, ConnectorError> {
        Ok(Self {
            user_hash: tokens.user_hash.ok_or_else(unexpected)?,
            xsts: tokens.xsts.ok_or_else(unexpected)?,
            xuid: tokens.xuid,
        })
    }
}

#[derive(Clone)]
pub(super) struct XboxApi {
    http: ApiClient,
    auth: Arc<XboxAuth>,
    store: Arc<dyn XboxTokenStore>,
    clock: Arc<dyn Clock>,
    refresh_lock: Arc<Mutex<()>>,
}

impl XboxApi {
    pub fn new(http: ApiClient, store: Arc<dyn XboxTokenStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            auth: Arc::new(XboxAuth::new(http.clone(), clock.clone())),
            http,
            store,
            clock,
            refresh_lock: Arc::default(),
        }
    }

    pub async fn profile(&self) -> Result<(ProfileUser, String), ConnectorError> {
        let (response, xuid) = self.request("3", |id| {
            HttpRequest::get(&format!(
                "{XBOX_PROFILE_BASE}/users/xuid({id})/profile/settings?settings=Gamertag,GameDisplayPicRaw,Gamerscore"
            ))
        }).await?;
        let dto: ProfileResponse = decode_response(&response)?;
        let user = dto
            .profile_users
            .into_iter()
            .next()
            .ok_or_else(unexpected)?;
        Ok((user, xuid))
    }

    pub async fn title_history(&self) -> Result<Vec<Title>, ConnectorError> {
        let (response, _) = self.request("2", |id| {
            HttpRequest::get(&format!(
                "{XBOX_TITLEHUB_BASE}/users/xuid({id})/titles/titlehistory/decoration/achievement,image?maxItems=1000"
            ))
            .header("x-xbl-client-name", "XboxApp")
            .header("x-xbl-client-type", "UWA")
            .header("x-xbl-client-version", "39.39.22001.0")
        }).await?;
        Ok(decode_response::<TitleHistory>(&response)?.titles)
    }

    pub async fn modern_achievements(
        &self,
        title_id: &str,
    ) -> Result<Vec<ModernAchievement>, ConnectorError> {
        self.pages("2", "achievements", title_id, |a: &ModernAchievement| {
            a.id.clone()
        })
        .await
    }

    pub async fn achievements_360_all(
        &self,
        title_id: &str,
    ) -> Result<Vec<LegacyAchievement>, ConnectorError> {
        self.pages(
            "1",
            "titleachievements",
            title_id,
            |a: &LegacyAchievement| a.id,
        )
        .await
    }

    pub async fn achievements_360_earned(
        &self,
        title_id: &str,
    ) -> Result<Vec<LegacyAchievement>, ConnectorError> {
        self.pages("1", "achievements", title_id, |a: &LegacyAchievement| a.id)
            .await
    }

    async fn pages<T: DeserializeOwned, K: Eq + Hash + Send>(
        &self,
        contract: &str,
        path: &str,
        title_id: &str,
        key: impl Fn(&T) -> K,
    ) -> Result<Vec<T>, ConnectorError> {
        let mut all = Vec::new();
        let mut seen_ids = HashSet::new();
        let mut seen_tokens = HashSet::new();
        let mut continuation = String::new();
        loop {
            let (response, _) = self.request(contract, |id| {
                HttpRequest::get(&format!(
                    "{XBOX_ACHIEVEMENTS_BASE}/users/xuid({id})/{path}?titleId={title_id}&maxItems=1000{continuation}"
                ))
            }).await?;
            let page: AchievementsPage<T> = decode_response(&response)?;
            all.extend(
                page.achievements
                    .into_iter()
                    .filter(|item| seen_ids.insert(key(item))),
            );
            let Some(Text(next)) = page
                .paging_info
                .and_then(|paging| paging.continuation_token)
            else {
                break;
            };
            if next.trim().is_empty() || !seen_tokens.insert(next.clone()) {
                break;
            }
            continuation = encode_continuation(&next);
        }
        Ok(all)
    }

    async fn request(
        &self,
        contract: &str,
        request_for_xuid: impl Fn(&str) -> HttpRequest,
    ) -> Result<(ApiResponse, String), ConnectorError> {
        let mut credentials = self.credentials(None).await?;
        let mut retried = false;
        loop {
            let xuid = credentials.xuid.ok_or_else(session_expired)?;
            let request = request_for_xuid(&xuid)
                .header(
                    "Authorization",
                    format!("XBL3.0 x={};{}", credentials.user_hash, credentials.xsts),
                )
                .header("x-xbl-contract-version", contract)
                .header("Accept-Language", XBOX_LANGUAGE);
            let response = self.http.send(XBOX_SERVICE, request).await?;
            match response.status {
                401 if !retried => {
                    retried = true;
                    credentials = self.credentials(Some(&credentials.xsts)).await?;
                }
                401 => return Err(session_expired()),
                403 => return Err(ConnectorError::Unauthorized(XBOX_PRIVATE_MESSAGE.into())),
                _ => return Ok((response, xuid)),
            }
        }
    }

    async fn credentials(&self, failed_xsts: Option<&str>) -> Result<Credentials, ConnectorError> {
        let guard = self.refresh_lock.clone().lock_owned().await;
        let tokens = self.store.load().await.ok_or_else(session_expired)?;
        let renew = match (tokens.xsts.as_deref(), failed_xsts) {
            (None, _) => true,
            // Otra llamada pudo haber renovado el XSTS antes de que obtuviéramos el cerrojo.
            (Some(current), Some(failed)) => current == failed,
            (Some(_), None) => self.expires_soon(tokens.xsts_expires_at),
        };
        let tokens = if renew {
            self.renew(tokens, guard).await?
        } else {
            tokens
        };
        Credentials::from_tokens(tokens)
    }

    fn expires_soon(&self, expires_at: i64) -> bool {
        expires_at.wrapping_sub(self.clock.now_millis()) < REFRESH_MARGIN_MS
    }

    async fn renew(
        &self,
        tokens: XboxTokens,
        guard: OwnedMutexGuard<()>,
    ) -> Result<XboxTokens, ConnectorError> {
        let api = self.clone();
        // La tarea conserva el cerrojo hasta guardar los tokens aunque se descarte la llamada.
        tokio::spawn(async move {
            let _guard = guard;
            api.renew_chain(tokens).await
        })
        .await
        .map_err(|_| unexpected())?
    }

    async fn renew_chain(&self, mut tokens: XboxTokens) -> Result<XboxTokens, ConnectorError> {
        let refreshed = self.expires_soon(tokens.access_expires_at);
        if refreshed {
            tokens = self.refresh_access(&tokens).await?;
        }
        let mut chained = self.auth.authorize_xsts_or_none(&tokens).await?;
        if chained.is_none() && !refreshed {
            tokens = self.refresh_access(&tokens).await?;
            chained = self.auth.authorize_xsts_or_none(&tokens).await?;
        }
        let tokens = chained.ok_or_else(session_expired)?;
        self.persist(&tokens).await?;
        Ok(tokens)
    }

    async fn refresh_access(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        let refreshed = self.auth.refresh_access(tokens).await?;
        self.persist(&refreshed).await?;
        Ok(refreshed)
    }

    async fn persist(&self, tokens: &XboxTokens) -> Result<(), ConnectorError> {
        self.store
            .save(tokens.clone())
            .await
            .map_err(|_| ConnectorError::Unauthorized(XBOX_SESSION_SAVE_MESSAGE.into()))
    }
}

fn encode_continuation(token: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut query = String::from("&continuationToken=");
    for byte in token.bytes() {
        if byte.is_ascii_alphanumeric() || b"-._~".contains(&byte) {
            query.push(char::from(byte));
        } else {
            query.push('%');
            query.push(char::from(HEX[usize::from(byte >> 4)]));
            query.push(char::from(HEX[usize::from(byte & 0x0F)]));
        }
    }
    query
}

fn decode_response<T: DeserializeOwned>(response: &ApiResponse) -> Result<T, ConnectorError> {
    if !(200..=299).contains(&response.status) {
        return Err(ConnectorError::Unexpected(format!(
            "Xbox respondió HTTP {}",
            response.status
        )));
    }
    let decoded = decode_or_unexpected::<JsonObject<T>>(XBOX_SERVICE, &response.body);
    decoded
        .or_else(|error| {
            let json = normalize_bare_literals(&response.body).ok_or(error)?;
            decode_or_unexpected(XBOX_SERVICE, &json)
        })
        .map(|object| object.0)
}

// Json.isLenient admite claves y cadenas sin comillas. Serde valida el resto de la sintaxis.
fn normalize_bare_literals(mut input: &str) -> Option<String> {
    let mut output = String::with_capacity(input.len());
    let mut changed = false;
    let is_delimiter = |ch: char| {
        matches!(
            ch,
            ' ' | '\n' | '\r' | '\t' | '"' | '{' | '}' | '[' | ']' | ':' | ','
        )
    };
    while let Some(first) = input.chars().next() {
        if first == '"' {
            let mut quoted = serde_json::Deserializer::from_str(input).into_iter::<&RawValue>();
            quoted.next()?.ok()?;
            let (literal, rest) = input.split_at(quoted.byte_offset());
            output.push_str(literal);
            input = rest;
        } else if is_delimiter(first) {
            output.push(first);
            input = &input[1..];
        } else {
            let (literal, rest) = input.split_at(input.find(is_delimiter).unwrap_or(input.len()));
            let key = rest
                .trim_start_matches([' ', '\n', '\r', '\t'])
                .starts_with(':');
            if key || serde_json::from_str::<&RawValue>(literal).is_err() {
                output.push_str(&serde_json::to_string(literal).ok()?);
                changed = true;
            } else {
                output.push_str(literal);
            }
            input = rest;
        }
    }
    changed.then_some(output)
}
