//! Conector de Xbox: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod api;
mod auth;
mod connector;
mod mapper;
mod tokens;

pub use auth::{
    XBOX_CLIENT_ID, XBOX_CODE_DECLINED_MESSAGE, XBOX_CODE_EXPIRED_MESSAGE, XBOX_DEVICE_CODE_URL,
    XBOX_LINK_PAGE, XBOX_SCOPE, XBOX_SERVICE, XBOX_SESSION_EXPIRED_MESSAGE, XBOX_TOKEN_URL,
    XBOX_USER_AUTH_URL, XBOX_XSTS_URL, XboxAuth, xsts_error_message,
};
pub use connector::XboxConnector;
pub use tokens::{MemoryXboxTokenStore, XboxDeviceCode, XboxTokenStore, XboxTokens};
