use std::fmt::{self, Write as _};
use std::sync::{Arc, Mutex, PoisonError};

use logros_connector_psn::{
    MemoryPsnTitleMapStore, MemoryPsnTokenStore, PsnTokenStore, PsnTokens, clean_npsso,
};
use logros_connector_xbox::{MemoryXboxTokenStore, XboxDeviceCode, XboxTokenStore};
use logros_model::{Account, ConnectorError, Platform};
use logros_store::Store;
use logros_sync::SyncEngine;

use crate::{ConnectorFactory, SecretStore, XboxAuthPort, secret_keys};

/// Mensaje genérico ante errores de red al validar una cuenta.
pub const NETWORK_ERROR_MESSAGE: &str = "Sin conexión. Revisa tu internet e inténtalo de nuevo.";

/// Mensaje cuando falla el guardado de secretos o el borrado previo de datos.
pub const SAVE_ERROR_MESSAGE: &str = "No se pudo guardar la cuenta. Inténtalo de nuevo.";

/// Mensaje cuando falla algún paso obligatorio al desvincular una cuenta.
pub const UNLINK_ERROR_MESSAGE: &str = "No se pudo desvincular la cuenta. Inténtalo de nuevo.";

/// Mensaje genérico de validación cuando no hay un texto específico seguro para mostrar.
pub const GENERIC_LINK_ERROR_MESSAGE: &str = "No se pudo validar la cuenta. Inténtalo de nuevo.";

const RA_EMPTY_INPUT_MESSAGE: &str = "Escribe tu usuario y tu clave web de RetroAchievements";
const RA_INVALID_CREDENTIALS_MESSAGE: &str = "Usuario o clave de RetroAchievements inválidos";
const STEAM_EMPTY_INPUT_MESSAGE: &str = "Escribe tu perfil de Steam y tu clave de Steam Web API";
const STEAM_INVALID_CREDENTIALS_MESSAGE: &str = "Perfil o clave de Steam inválidos";
const PSN_EMPTY_NPSSO_MESSAGE: &str = "Pega tu código NPSSO";

/// Resultado de vincular o desvincular una cuenta.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LinkResult {
    Ok,
    Error(String),
}

/// Resultado del primer paso del flujo de código de dispositivo de Xbox.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum XboxLinkStep {
    ShowCode {
        user_code: String,
        uri: String,
        prefilled_uri: String,
    },
    Error(String),
}

/// Página de Microsoft con el código ya escrito: `microsoft.com/link?otc=CODIGO`
/// (como hace prismarine-auth). Si Microsoft devuelve otra página, se usa tal cual.
pub fn xbox_link_url(verification_uri: &str, user_code: &str) -> String {
    if !is_microsoft_link_page(verification_uri) {
        return verification_uri.to_owned();
    }
    let separator = if verification_uri.contains('?') {
        '&'
    } else {
        '?'
    };
    format!(
        "{verification_uri}{separator}otc={}",
        encode_url_parameter(user_code)
    )
}

fn strip_prefix_ignore_ascii_case<'a>(input: &'a str, prefix: &str) -> Option<&'a str> {
    let (head, tail) = input.split_at_checked(prefix.len())?;
    head.eq_ignore_ascii_case(prefix).then_some(tail)
}

fn is_microsoft_link_page(uri: &str) -> bool {
    let Some(rest) = strip_prefix_ignore_ascii_case(uri, "https://") else {
        return false;
    };
    let rest = strip_prefix_ignore_ascii_case(rest, "www.").unwrap_or(rest);
    let Some(tail) = strip_prefix_ignore_ascii_case(rest, "microsoft.com/link") else {
        return false;
    };
    tail.is_empty() || (tail.starts_with('?') && !tail.contains(['\n', '\r']))
}

/// Codifica un parámetro de URL como `encodeURLParameter` de Ktor (RFC 3986 sin `+`).
fn encode_url_parameter(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for byte in value.bytes() {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'.' | b'_' | b'~') {
            out.push(char::from(byte));
        } else {
            let _ = write!(out, "%{byte:02X}");
        }
    }
    out
}

fn map_connector_error(err: ConnectorError, unauthorized_fallback: &str) -> String {
    match err {
        ConnectorError::Unauthorized(msg) => {
            if msg.is_empty() {
                unauthorized_fallback.to_owned()
            } else {
                msg
            }
        }
        ConnectorError::Network(_) => NETWORK_ERROR_MESSAGE.to_owned(),
        ConnectorError::RateLimited { .. } | ConnectorError::Unexpected(_) => {
            GENERIC_LINK_ERROR_MESSAGE.to_owned()
        }
    }
}

fn platform_secret_keys(platform: Platform) -> &'static [&'static str] {
    match platform {
        Platform::RetroAchievements => &[secret_keys::RA_USERNAME, secret_keys::RA_API_KEY],
        Platform::Steam => &[
            secret_keys::STEAM_ID,
            secret_keys::STEAM_API_KEY,
            secret_keys::STEAM_BORROWED,
        ],
        Platform::Psn => &[secret_keys::PSN_TOKENS, secret_keys::PSN_TITLE_MAP],
        Platform::Xbox => &[secret_keys::XBOX_TOKENS],
    }
}

/// Validación, vinculación y desvinculación de cuentas de todas las plataformas.
///
/// Guardar secretos y borrar datos ocurre dentro de [`SyncEngine::run_exclusive`] para que ninguna
/// sincronización en curso escriba filas de la cuenta anterior después del borrado. La interfaz
/// lanza la primera sincronización al recibir [`LinkResult::Ok`].
pub struct AccountLinker {
    secrets: Arc<dyn SecretStore>,
    store: Arc<Store>,
    engine: Arc<SyncEngine>,
    factory: Arc<dyn ConnectorFactory>,
    pending_xbox: Mutex<Option<(Arc<dyn XboxAuthPort>, XboxDeviceCode)>>,
}

impl fmt::Debug for AccountLinker {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("AccountLinker").finish_non_exhaustive()
    }
}

impl AccountLinker {
    pub fn new(
        secrets: Arc<dyn SecretStore>,
        store: Arc<Store>,
        engine: Arc<SyncEngine>,
        factory: Arc<dyn ConnectorFactory>,
    ) -> Self {
        Self {
            secrets,
            store,
            engine,
            factory,
            pending_xbox: Mutex::new(None),
        }
    }

    /// Valida las credenciales de RetroAchievements con `fetch_profile()` y las guarda.
    pub async fn link_retroachievements(&self, username: &str, api_key: &str) -> LinkResult {
        let user = username.trim();
        let key = api_key.trim();
        if user.is_empty() || key.is_empty() {
            return LinkResult::Error(RA_EMPTY_INPUT_MESSAGE.to_owned());
        }
        let connector = self.factory.retroachievements(user, key);
        let profile = match connector.fetch_profile().await {
            Ok(profile) => profile,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, RA_INVALID_CREDENTIALS_MESSAGE));
            }
        };
        self.complete(
            &profile,
            &[
                (secret_keys::RA_USERNAME, user),
                (secret_keys::RA_API_KEY, key),
            ],
        )
        .await
    }

    /// Resuelve el SteamID, valida el perfil y la visibilidad de juegos (`fetch_games()`) y guarda.
    pub async fn link_steam(&self, profile_input: &str, api_key: &str) -> LinkResult {
        let input = profile_input.trim();
        let key = api_key.trim();
        if input.is_empty() || key.is_empty() {
            return LinkResult::Error(STEAM_EMPTY_INPUT_MESSAGE.to_owned());
        }
        let steam_id = match self.factory.resolve_steam_id(key, input).await {
            Ok(id) => id,
            Err(err) => {
                return LinkResult::Error(map_connector_error(
                    err,
                    STEAM_INVALID_CREDENTIALS_MESSAGE,
                ));
            }
        };
        let connector = self.factory.steam(&steam_id, key, None);
        let profile = match connector.fetch_profile().await {
            Ok(profile) => profile,
            Err(err) => {
                return LinkResult::Error(map_connector_error(
                    err,
                    STEAM_INVALID_CREDENTIALS_MESSAGE,
                ));
            }
        };
        // Falla con mensaje claro si los detalles de juego son privados.
        if let Err(err) = connector.fetch_games().await {
            return LinkResult::Error(map_connector_error(err, STEAM_INVALID_CREDENTIALS_MESSAGE));
        }
        self.complete(
            &profile,
            &[
                (secret_keys::STEAM_ID, &steam_id),
                (secret_keys::STEAM_API_KEY, key),
            ],
        )
        .await
    }

    /// Intercambia un código NPSSO por tokens de PSN, valida el perfil y guarda solo el JSON final.
    pub async fn link_psn_with_npsso(&self, input: &str) -> LinkResult {
        let npsso = clean_npsso(input);
        if npsso.is_empty() {
            return LinkResult::Error(PSN_EMPTY_NPSSO_MESSAGE.to_owned());
        }
        let auth = self.factory.psn_auth();
        let code = match auth.code_from_npsso(&npsso).await {
            Ok(code) => code,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let tokens = match auth.tokens_from_code(&code).await {
            Ok(tokens) => tokens,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        self.complete_psn_with_tokens(tokens).await
    }

    /// Intercambia un código de redirección OAuth de PSN por tokens, valida y guarda el JSON final.
    pub async fn link_psn_with_code(&self, code: &str) -> LinkResult {
        let auth = self.factory.psn_auth();
        let tokens = match auth.tokens_from_code(code.trim()).await {
            Ok(tokens) => tokens,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        self.complete_psn_with_tokens(tokens).await
    }

    async fn complete_psn_with_tokens(&self, tokens: PsnTokens) -> LinkResult {
        let token_store = Arc::new(MemoryPsnTokenStore::new(Some(tokens)));
        let connector = self.factory.psn(
            Arc::clone(&token_store) as Arc<dyn PsnTokenStore>,
            Arc::new(MemoryPsnTitleMapStore::default()),
        );
        let profile = match connector.fetch_profile().await {
            Ok(profile) => profile,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let Some(final_tokens) = token_store.load().await else {
            return LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.to_owned());
        };
        let json = final_tokens.to_json();
        self.complete(&profile, &[(secret_keys::PSN_TOKENS, &json)])
            .await
    }

    /// Inicia un intento de vinculación de Xbox solicitando un código de dispositivo.
    /// Reemplaza cualquier intento anterior y guarda la misma instancia de [`XboxAuthPort`]
    /// para conservar su cookie de dispositivo hasta [`Self::finish_xbox_link`].
    pub async fn start_xbox_link(&self) -> XboxLinkStep {
        *self
            .pending_xbox
            .lock()
            .unwrap_or_else(PoisonError::into_inner) = None;

        let auth = self.factory.xbox_auth();
        let code = match auth.start_device_code().await {
            Ok(code) => code,
            Err(err) => {
                return XboxLinkStep::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let prefilled_uri = xbox_link_url(&code.verification_uri, &code.user_code);
        let step = XboxLinkStep::ShowCode {
            user_code: code.user_code.clone(),
            uri: code.verification_uri.clone(),
            prefilled_uri,
        };
        *self
            .pending_xbox
            .lock()
            .unwrap_or_else(PoisonError::into_inner) = Some((auth, code));
        step
    }

    /// Completa el intento de vinculación de Xbox pendiente: espera tokens, autoriza XSTS,
    /// valida el perfil y guarda el JSON de los tokens finales.
    pub async fn finish_xbox_link(&self) -> LinkResult {
        let pending = self
            .pending_xbox
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone();
        let Some((auth, code)) = pending else {
            return LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.to_owned());
        };

        let raw_tokens = match auth.await_tokens(&code).await {
            Ok(tokens) => tokens,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let xsts_tokens = match auth.authorize_xsts(&raw_tokens).await {
            Ok(tokens) => tokens,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let token_store = Arc::new(MemoryXboxTokenStore::new(Some(xsts_tokens)));
        let connector = self
            .factory
            .xbox(Arc::clone(&token_store) as Arc<dyn XboxTokenStore>);
        let profile = match connector.fetch_profile().await {
            Ok(profile) => profile,
            Err(err) => {
                return LinkResult::Error(map_connector_error(err, GENERIC_LINK_ERROR_MESSAGE));
            }
        };
        let Some(final_tokens) = token_store.load().await else {
            return LinkResult::Error(GENERIC_LINK_ERROR_MESSAGE.to_owned());
        };
        let json = final_tokens.to_json();
        let result = self
            .complete(&profile, &[(secret_keys::XBOX_TOKENS, &json)])
            .await;
        if result == LinkResult::Ok {
            let mut guard = self
                .pending_xbox
                .lock()
                .unwrap_or_else(PoisonError::into_inner);
            if guard
                .as_ref()
                .is_some_and(|(current, _)| Arc::ptr_eq(current, &auth))
            {
                *guard = None;
            }
        }
        result
    }

    /// Quita los secretos de la plataforma, borra sus datos locales y limpia preferencias asociadas.
    /// Siempre intenta todos los pasos.
    pub async fn unlink(&self, platform: Platform) -> LinkResult {
        self.engine
            .run_exclusive(|| async {
                let mut failed = false;
                for &key in platform_secret_keys(platform) {
                    if self.secrets.remove(key).is_err() {
                        failed = true;
                    }
                }
                if self.store.clear_platform(platform).is_err() {
                    failed = true;
                }
                self.clear_preferences_on_unlink(platform);
                if failed {
                    LinkResult::Error(UNLINK_ERROR_MESSAGE.to_owned())
                } else {
                    LinkResult::Ok
                }
            })
            .await
    }

    async fn complete(&self, account: &Account, new_secrets: &[(&str, &str)]) -> LinkResult {
        self.engine
            .run_exclusive(|| async { self.save_and_wipe(account, new_secrets) })
            .await
    }

    fn save_and_wipe(&self, account: &Account, new_secrets: &[(&str, &str)]) -> LinkResult {
        let mut save_ok = true;
        for &(key, value) in new_secrets {
            if self.secrets.put(key, value).is_err() {
                save_ok = false;
                break;
            }
        }

        if save_ok {
            // Si el borrado falla, no dejar secretos nuevos sobre los datos de la cuenta anterior.
            match self.store.account_of(account.platform) {
                Ok(Some(stored)) if stored.external_id != account.external_id => {
                    if self.store.clear_platform(account.platform).is_err() {
                        save_ok = false;
                    } else if account.platform == Platform::Steam {
                        // La preferencia queda invalidada automáticamente si los juegos ya no existen.
                        let _ = self.store.clear_steam_showcase();
                    }
                }
                Ok(_) => {}
                Err(_) => save_ok = false,
            }
        }

        if !save_ok {
            // No dejar una cuenta a medio guardar; el error original no se muestra (podría traer datos).
            for &(key, _) in new_secrets {
                let _ = self.secrets.remove(key);
            }
            return LinkResult::Error(SAVE_ERROR_MESSAGE.to_owned());
        }

        // Al volver a vincular la misma cuenta no debe quedar el error viejo (p. ej. "Vuelve a vincular").
        // Tolerante a fallos: la próxima sincronización correcta también lo borra.
        let _ = self.store.clear_sync_error(account.platform);
        LinkResult::Ok
    }

    fn clear_preferences_on_unlink(&self, platform: Platform) {
        // Limpieza auxiliar: la identidad principal y la vitrina hacen fallback si la plataforma no existe.
        if platform == Platform::Steam {
            let _ = self.store.clear_steam_showcase();
        }
        if matches!(self.store.primary_platform(), Ok(Some(primary)) if primary == platform) {
            let _ = self.store.set_primary_platform(None);
        }
    }
}
