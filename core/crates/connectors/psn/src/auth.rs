use std::fmt;
use std::sync::Arc;

use logros_http::json::{JsonObject, decode_or_unexpected, deserialize_long};
use logros_http::{ApiClient, Clock, HttpRequest};
use logros_model::ConnectorError;
use serde::Deserialize;
use serde_json::Value;
use url::form_urlencoded::byte_serialize;

use crate::PsnTokens;

pub const PSN_CLIENT_ID: &str = "09515159-7237-4370-9b40-3806e67c0891";
pub const PSN_BASIC_AUTH: &str =
    "Basic MDk1MTUxNTktNzIzNy00MzcwLTliNDAtMzgwNmU2N2MwODkxOnVjUGprYTV0bnRCMktxc1A=";
pub const PSN_REDIRECT_URI: &str = "com.scee.psxandroid.scecompcall://redirect";
pub const PSN_SCOPE: &str = "psn:mobile.v2.core psn:clientapp";
pub const PSN_AUTH_BASE: &str = "https://ca.account.sony.com/api/authz/v3/oauth";
pub const PSN_API_BASE: &str = "https://m.np.playstation.com/api";
pub const PSN_NPSSO_PAGE: &str = "https://ca.account.sony.com/api/v1/ssocookie";
pub const PSN_WEB_LOGIN: &str = "https://www.playstation.com";
pub const PSN_SERVICE: &str = "PlayStation";

pub const PSN_INVALID_NPSSO_MESSAGE: &str = "El código NPSSO no es válido o ya venció. Inicia sesión en playstation.com y cópialo otra vez.";
pub const PSN_SESSION_EXPIRED_MESSAGE: &str =
    "Tu sesión de PlayStation venció. Vuelve a vincular PSN.";

/// Acepta el NPSSO tal cual, entre comillas o en el JSON de la página ssocookie.
pub fn clean_npsso(input: &str) -> String {
    let input = input.trim();
    if input.starts_with('{')
        && let Ok(json) = serde_json::from_str::<Value>(input)
        && let Some(value) = json.get("npsso").and_then(Value::as_str)
    {
        return value.trim().into();
    }
    input.trim_matches(['"', '\'']).trim().into()
}

/// Extrae el primer código de la redirección conservando su codificación.
pub fn psn_code_from_redirect(url: &str) -> Option<String> {
    let (_, query) = url.split_once('?')?;
    query
        .split('#')
        .next()?
        .split('&')
        .find_map(|param| param.strip_prefix("code="))
        .filter(|code| !code.is_empty())
        .map(str::to_owned)
}

/// URL que comparten la vinculación por NPSSO y el WebView de Android.
pub fn psn_authorize_url() -> String {
    let redirect: String = byte_serialize(PSN_REDIRECT_URI.as_bytes()).collect();
    let scope = byte_serialize(PSN_SCOPE.as_bytes())
        .collect::<String>()
        .replace('+', "%20");
    format!(
        "{PSN_AUTH_BASE}/authorize?access_type=offline&client_id={PSN_CLIENT_ID}&redirect_uri={redirect}&response_type=code&scope={scope}"
    )
}

#[derive(Deserialize)]
struct TokenResponse {
    access_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    expires_in: i64,
    refresh_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    refresh_token_expires_in: i64,
}

impl fmt::Debug for TokenResponse {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TokenResponse(***)")
    }
}

pub struct PsnAuth {
    http: ApiClient,
    clock: Arc<dyn Clock>,
}

impl PsnAuth {
    pub fn new(http: ApiClient, clock: Arc<dyn Clock>) -> Self {
        Self { http, clock }
    }

    pub async fn code_from_npsso(&self, npsso: &str) -> Result<String, ConnectorError> {
        let request = HttpRequest::get(&psn_authorize_url())
            .header("Cookie", format!("npsso={npsso}"))
            .no_redirects();
        let response = self.http.send(PSN_SERVICE, request).await?;
        response
            .location
            .as_deref()
            .and_then(psn_code_from_redirect)
            .ok_or_else(|| ConnectorError::Unauthorized(PSN_INVALID_NPSSO_MESSAGE.into()))
    }

    pub async fn tokens_from_code(&self, code: &str) -> Result<PsnTokens, ConnectorError> {
        self.request_tokens(
            &[
                ("code", code),
                ("redirect_uri", PSN_REDIRECT_URI),
                ("grant_type", "authorization_code"),
                ("token_format", "jwt"),
            ],
            PSN_INVALID_NPSSO_MESSAGE,
        )
        .await
    }

    pub async fn refresh(&self, refresh_token: &str) -> Result<PsnTokens, ConnectorError> {
        self.request_tokens(
            &[
                ("refresh_token", refresh_token),
                ("grant_type", "refresh_token"),
                ("token_format", "jwt"),
                ("scope", PSN_SCOPE),
            ],
            PSN_SESSION_EXPIRED_MESSAGE,
        )
        .await
    }

    async fn request_tokens(
        &self,
        form: &[(&str, &str)],
        unauthorized_message: &str,
    ) -> Result<PsnTokens, ConnectorError> {
        let request = HttpRequest::post_form(&format!("{PSN_AUTH_BASE}/token"), form)
            .header("Authorization", PSN_BASIC_AUTH);
        let response = self.http.send(PSN_SERVICE, request).await?;
        match response.status {
            200..=299 => {}
            400 | 401 => return Err(ConnectorError::Unauthorized(unauthorized_message.into())),
            status => {
                return Err(ConnectorError::Unexpected(format!(
                    "Respuesta inesperada de {PSN_SERVICE} (HTTP {status})"
                )));
            }
        }

        let JsonObject(tokens): JsonObject<TokenResponse> =
            decode_or_unexpected(PSN_SERVICE, &response.body)?;
        let now = self.clock.now_millis();
        Ok(PsnTokens {
            access_token: tokens.access_token,
            access_expires_at: now.wrapping_add(tokens.expires_in.wrapping_mul(1000)),
            refresh_token: tokens.refresh_token,
            refresh_expires_at: now
                .wrapping_add(tokens.refresh_token_expires_in.wrapping_mul(1000)),
        })
    }
}

impl fmt::Debug for PsnAuth {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PsnAuth").finish_non_exhaustive()
    }
}

#[cfg(test)]
mod tests {
    use super::{PsnAuth, TokenResponse};
    use crate::{MemoryPsnTitleMapStore, MemoryPsnTokenStore, PsnConnector, PsnTokens};
    use logros_http::ApiClient;
    use logros_http::testing::{ManualClock, MockTransport};
    use std::sync::Arc;

    #[test]
    fn debug_hides_secrets() {
        let tokens = PsnTokens {
            access_token: "ACCESS-SECRET".into(),
            access_expires_at: 1,
            refresh_token: "REFRESH-SECRET".into(),
            refresh_expires_at: 2,
        };
        let response = TokenResponse {
            access_token: tokens.access_token.clone(),
            expires_in: 1,
            refresh_token: tokens.refresh_token.clone(),
            refresh_token_expires_in: 2,
        };
        let http = ApiClient::new(Arc::new(MockTransport::new(|_| unreachable!())));
        let clock = Arc::new(ManualClock::new(0));
        let auth = PsnAuth::new(http.clone(), clock.clone());
        let store = Arc::new(MemoryPsnTokenStore::new(Some(tokens.clone())));
        let connector = PsnConnector::new(
            http,
            store,
            Arc::new(MemoryPsnTitleMapStore::default()),
            clock,
        );

        assert_eq!(format!("{tokens:?}"), "PsnTokens(***)");
        assert_eq!(format!("{response:?}"), "TokenResponse(***)");
        for debug in [format!("{auth:?}"), format!("{connector:?}")] {
            assert!(!debug.contains("ACCESS-SECRET"));
            assert!(!debug.contains("REFRESH-SECRET"));
        }
    }
}
