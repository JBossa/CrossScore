use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use chrono::DateTime;
use logros_http::json::{JsonObject, decode_or_unexpected, deserialize_long};
use logros_http::{ApiClient, ApiResponse, Clock, HttpRequest};
use logros_model::ConnectorError;
use serde::{Deserialize, Deserializer, Serialize};
use serde_json::{Map, Value};

use crate::{XboxDeviceCode, XboxTokens};

pub const XBOX_CLIENT_ID: &str = "000000004c12ae6f";
pub const XBOX_SCOPE: &str = "service::user.auth.xboxlive.com::MBI_SSL";
pub const XBOX_DEVICE_CODE_URL: &str = "https://login.live.com/oauth20_connect.srf";
pub const XBOX_TOKEN_URL: &str = "https://login.live.com/oauth20_token.srf";
pub const XBOX_USER_AUTH_URL: &str = "https://user.auth.xboxlive.com/user/authenticate";
pub const XBOX_XSTS_URL: &str = "https://xsts.auth.xboxlive.com/xsts/authorize";
pub const XBOX_LINK_PAGE: &str = "https://www.microsoft.com/link";
pub const XBOX_SERVICE: &str = "Xbox";

pub const XBOX_CODE_EXPIRED_MESSAGE: &str = "El código venció. Vuelve a empezar.";
pub const XBOX_CODE_DECLINED_MESSAGE: &str = "Se canceló el inicio de sesión en Microsoft.";
pub const XBOX_SESSION_EXPIRED_MESSAGE: &str = "Tu sesión de Xbox venció. Vuelve a vincular Xbox.";

const MAX_POLL_RETRY_AFTER_SECONDS: u64 = 60;
const DEVICE_GRANT: &str = "urn:ietf:params:oauth:grant-type:device_code";

/// Mensaje en español para un `XErr` de XSTS.
pub fn xsts_error_message(xerr: i64) -> String {
    match xerr {
        2148916233 => "Esta cuenta Microsoft no tiene perfil de Xbox. Créalo en xbox.com e inténtalo de nuevo.".into(),
        2148916235 => "Xbox Live no está disponible en tu país o región.".into(),
        2148916236 | 2148916237 => "Microsoft pide verificar tu edad o tu cuenta tiene un límite de uso. Revísalo en account.microsoft.com.".into(),
        2148916238 => "Las cuentas de menores deben estar en una familia de Microsoft para usar Xbox Live.".into(),
        _ => format!("No se pudo iniciar sesión en Xbox Live (código {xerr})."),
    }
}

#[derive(Deserialize)]
struct DeviceCodeResponse {
    user_code: String,
    device_code: String,
    #[serde(default = "default_verification_uri")]
    verification_uri: String,
    #[serde(default = "default_expires_in", deserialize_with = "deserialize_int")]
    expires_in: i32,
    #[serde(default = "default_interval", deserialize_with = "deserialize_int")]
    interval: i32,
}

fn default_verification_uri() -> String {
    XBOX_LINK_PAGE.into()
}

fn default_expires_in() -> i32 {
    900
}

fn default_interval() -> i32 {
    5
}

pub(super) fn deserialize_int<'de, D: Deserializer<'de>>(deserializer: D) -> Result<i32, D::Error> {
    i32::try_from(deserialize_long(deserializer)?)
        .map_err(|_| serde::de::Error::custom("se esperaba un entero de 32 bits"))
}

#[derive(Deserialize)]
struct TokenResponse {
    access_token: String,
    #[serde(deserialize_with = "deserialize_long")]
    expires_in: i64,
    refresh_token: Option<String>,
}

#[derive(Deserialize)]
struct PollError {
    error: Option<String>,
}

// El orden de los campos reproduce el de XboxAuth.kt, también dentro de Properties.
#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct XboxLiveRequest<P> {
    relying_party: &'static str,
    token_type: &'static str,
    properties: P,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct UserTokenProperties {
    auth_method: &'static str,
    site_name: &'static str,
    rps_ticket: String,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct XstsProperties<'a> {
    user_tokens: [&'a str; 1],
    sandbox_id: &'static str,
}

pub struct XboxAuth {
    http: ApiClient,
    clock: Arc<dyn Clock>,
    device_cookie: Mutex<Option<String>>,
}

impl XboxAuth {
    pub fn new(http: ApiClient, clock: Arc<dyn Clock>) -> Self {
        Self {
            http,
            clock,
            device_cookie: Mutex::new(None),
        }
    }

    pub async fn start_device_code(&self) -> Result<XboxDeviceCode, ConnectorError> {
        let request = HttpRequest::post_form(
            XBOX_DEVICE_CODE_URL,
            &[
                ("client_id", XBOX_CLIENT_ID),
                ("scope", XBOX_SCOPE),
                ("response_type", "device_code"),
            ],
        );
        let response = self.http.send(XBOX_SERVICE, request).await?;
        if !(200..=299).contains(&response.status) {
            return Err(ConnectorError::Unexpected(format!(
                "No se pudo pedir el código a Microsoft (HTTP {})",
                response.status
            )));
        }

        let JsonObject(code): JsonObject<DeviceCodeResponse> =
            decode_or_unexpected(XBOX_SERVICE, &response.body)?;
        let cookie = response
            .set_cookies
            .iter()
            .filter_map(|value| value.split(';').next())
            .map(str::trim)
            .filter(|value| value.contains('='))
            .collect::<Vec<_>>()
            .join("; ");
        *self
            .device_cookie
            .lock()
            .unwrap_or_else(PoisonError::into_inner) = (!cookie.is_empty()).then_some(cookie);
        Ok(XboxDeviceCode {
            user_code: code.user_code,
            verification_uri: code.verification_uri,
            device_code: code.device_code,
            expires_in_seconds: code.expires_in,
            interval_seconds: code.interval,
        })
    }

    /// Sondea hasta obtener tokens o vencer el plazo. Si el último intento falló
    /// por red o límite de peticiones, devuelve ese fallo al vencer el plazo.
    pub async fn await_tokens(&self, code: &XboxDeviceCode) -> Result<XboxTokens, ConnectorError> {
        let deadline = self
            .clock
            .now_millis()
            .wrapping_add(i64::from(code.expires_in_seconds) * 1000);
        let mut interval = Duration::from_secs(code.interval_seconds.max(1) as u64);
        let mut transient = None;

        while self.clock.now_millis() < deadline {
            let mut request = HttpRequest::post_form(
                XBOX_TOKEN_URL,
                &[
                    ("client_id", XBOX_CLIENT_ID),
                    ("device_code", &code.device_code),
                    ("grant_type", DEVICE_GRANT),
                ],
            )
            .query("client_id", XBOX_CLIENT_ID);
            let cookie = self
                .device_cookie
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .clone();
            if let Some(cookie) = cookie {
                request = request.header("Cookie", cookie);
            }

            let response = match self.http.send(XBOX_SERVICE, request).await {
                Ok(response) => response,
                Err(error @ ConnectorError::Network(_)) => {
                    transient = Some(error);
                    self.clock.sleep(interval).await;
                    continue;
                }
                Err(
                    error @ ConnectorError::RateLimited {
                        retry_after_seconds,
                    },
                ) => {
                    transient = Some(error);
                    let retry_after = retry_after_seconds
                        .unwrap_or(0)
                        .min(MAX_POLL_RETRY_AFTER_SECONDS);
                    self.clock
                        .sleep(interval.max(Duration::from_secs(retry_after)))
                        .await;
                    continue;
                }
                Err(error) => return Err(error),
            };
            transient = None;
            if (200..=299).contains(&response.status) {
                return self.tokens_from(&response.body, None);
            }

            let error = serde_json::from_str::<JsonObject<PollError>>(&response.body)
                .ok()
                .and_then(|object| object.0.error);
            match error.as_deref() {
                Some("authorization_pending") => {}
                Some("slow_down") => interval += Duration::from_secs(5),
                Some("expired_token") => {
                    return Err(ConnectorError::Unauthorized(
                        XBOX_CODE_EXPIRED_MESSAGE.into(),
                    ));
                }
                Some("authorization_declined" | "access_denied") => {
                    return Err(ConnectorError::Unauthorized(
                        XBOX_CODE_DECLINED_MESSAGE.into(),
                    ));
                }
                // El campo `error` es texto del servidor y podría contener credenciales.
                _ => return Err(unexpected_status(response.status)),
            }
            self.clock.sleep(interval).await;
        }

        Err(transient
            .unwrap_or_else(|| ConnectorError::Unauthorized(XBOX_CODE_EXPIRED_MESSAGE.into())))
    }

    pub async fn refresh_access(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        let request = HttpRequest::post_form(
            XBOX_TOKEN_URL,
            &[
                ("client_id", XBOX_CLIENT_ID),
                ("grant_type", "refresh_token"),
                ("refresh_token", &tokens.refresh_token),
                ("scope", XBOX_SCOPE),
            ],
        );
        let response = self.http.send(XBOX_SERVICE, request).await?;
        match response.status {
            200..=299 => self.tokens_from(&response.body, Some(tokens)),
            400 | 401 => Err(session_expired()),
            status => Err(unexpected_status(status)),
        }
    }

    pub async fn authorize_xsts(&self, tokens: &XboxTokens) -> Result<XboxTokens, ConnectorError> {
        self.authorize_xsts_or_none(tokens)
            .await?
            .ok_or_else(session_expired)
    }

    /// Devuelve `None` si Xbox rechaza el access token y conviene renovarlo.
    pub(crate) async fn authorize_xsts_or_none(
        &self,
        tokens: &XboxTokens,
    ) -> Result<Option<XboxTokens>, ConnectorError> {
        let user_body = XboxLiveRequest {
            relying_party: "http://auth.xboxlive.com",
            token_type: "JWT",
            properties: UserTokenProperties {
                auth_method: "RPS",
                site_name: "user.auth.xboxlive.com",
                rps_ticket: format!("t={}", tokens.access_token),
            },
        };
        let user_response = self.post_xbox_live(XBOX_USER_AUTH_URL, user_body).await?;
        match user_response.status {
            200..=299 => {}
            400 | 401 | 403 => return Ok(None),
            status => return Err(unexpected_status(status)),
        }
        let user = parse_object(&user_response.body)?;
        let user_token = user
            .get("Token")
            .and_then(Value::as_str)
            .ok_or_else(unexpected)?;

        let xsts_body = XboxLiveRequest {
            relying_party: "http://xboxlive.com",
            token_type: "JWT",
            properties: XstsProperties {
                user_tokens: [user_token],
                sandbox_id: "RETAIL",
            },
        };
        let xsts_response = self.post_xbox_live(XBOX_XSTS_URL, xsts_body).await?;
        if !(200..=299).contains(&xsts_response.status) {
            if let Some(code) = xerr_of(&xsts_response) {
                return Err(ConnectorError::Unauthorized(xsts_error_message(code)));
            }
            return Err(match xsts_response.status {
                401 | 403 => session_expired(),
                status => unexpected_status(status),
            });
        }

        let xsts = parse_object(&xsts_response.body)?;
        let xsts_token = xsts
            .get("Token")
            .and_then(Value::as_str)
            .ok_or_else(unexpected)?;
        let not_after = xsts
            .get("NotAfter")
            .and_then(Value::as_str)
            .and_then(|value| DateTime::parse_from_rfc3339(value).ok())
            .ok_or_else(unexpected)?;
        let xsts_claims = first_claims(&xsts);
        let user_hash = claim(xsts_claims, "uhs").or_else(|| claim(first_claims(&user), "uhs"));
        Ok(Some(XboxTokens {
            user_token: Some(user_token.into()),
            xsts: Some(xsts_token.into()),
            xsts_expires_at: not_after.timestamp_millis(),
            user_hash,
            xuid: claim(xsts_claims, "xid"),
            ..tokens.clone()
        }))
    }

    async fn post_xbox_live(
        &self,
        url: &str,
        body: XboxLiveRequest<impl Serialize>,
    ) -> Result<ApiResponse, ConnectorError> {
        let body = serde_json::to_string(&body).map_err(|_| unexpected())?;
        let request = HttpRequest::post_json(url, body)
            .header("x-xbl-contract-version", "1")
            .header("Accept", "application/json");
        self.http.send(XBOX_SERVICE, request).await
    }

    fn tokens_from(
        &self,
        body: &str,
        previous: Option<&XboxTokens>,
    ) -> Result<XboxTokens, ConnectorError> {
        let JsonObject(response): JsonObject<TokenResponse> =
            decode_or_unexpected(XBOX_SERVICE, body)?;
        let refresh_token = response
            .refresh_token
            .or_else(|| previous.map(|tokens| tokens.refresh_token.clone()))
            .ok_or_else(unexpected)?;
        let access_expires_at = self
            .clock
            .now_millis()
            .wrapping_add(response.expires_in.wrapping_mul(1000));
        Ok(XboxTokens {
            refresh_token,
            access_token: response.access_token,
            access_expires_at,
            user_token: previous.and_then(|tokens| tokens.user_token.clone()),
            xsts: previous.and_then(|tokens| tokens.xsts.clone()),
            xsts_expires_at: previous.map_or(0, |tokens| tokens.xsts_expires_at),
            user_hash: previous.and_then(|tokens| tokens.user_hash.clone()),
            xuid: previous.and_then(|tokens| tokens.xuid.clone()),
        })
    }
}

impl fmt::Debug for XboxAuth {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("XboxAuth").finish_non_exhaustive()
    }
}

fn parse_object(body: &str) -> Result<Map<String, Value>, ConnectorError> {
    serde_json::from_str(body).map_err(|_| unexpected())
}

fn first_claims(object: &Map<String, Value>) -> Option<&Map<String, Value>> {
    object
        .get("DisplayClaims")?
        .as_object()?
        .get("xui")?
        .as_array()?
        .first()?
        .as_object()
}

fn claim(claims: Option<&Map<String, Value>>, key: &str) -> Option<String> {
    claims?.get(key)?.as_str().map(str::to_owned)
}

fn xerr_of(response: &ApiResponse) -> Option<i64> {
    let from_body = parse_object(&response.body).ok().and_then(|object| {
        let code = object.get("XErr")?;
        code.as_i64().or_else(|| code.as_str()?.parse().ok())
    });
    from_body.or_else(|| response.x_err.as_deref()?.trim().parse().ok())
}

pub(super) fn unexpected() -> ConnectorError {
    ConnectorError::Unexpected(format!("Respuesta inesperada de {XBOX_SERVICE}"))
}

fn unexpected_status(status: u16) -> ConnectorError {
    ConnectorError::Unexpected(format!(
        "Respuesta inesperada de {XBOX_SERVICE} (HTTP {status})"
    ))
}

pub(super) fn session_expired() -> ConnectorError {
    ConnectorError::Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE.into())
}
