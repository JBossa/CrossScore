//! Conector de Xbox: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod auth;
mod tokens;

pub use auth::{
    XBOX_CLIENT_ID, XBOX_CODE_DECLINED_MESSAGE, XBOX_CODE_EXPIRED_MESSAGE, XBOX_DEVICE_CODE_URL,
    XBOX_LINK_PAGE, XBOX_SCOPE, XBOX_SERVICE, XBOX_SESSION_EXPIRED_MESSAGE, XBOX_TOKEN_URL,
    XBOX_USER_AUTH_URL, XBOX_XSTS_URL, XboxAuth, xsts_error_message,
};
pub use tokens::{MemoryXboxTokenStore, XboxDeviceCode, XboxTokenStore, XboxTokens};
