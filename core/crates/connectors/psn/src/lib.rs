//! Conector de PlayStation Network: perfil, juegos y detalle de logros.
#![forbid(unsafe_code)]

mod api;
mod auth;
mod connector;
mod mapper;
mod tokens;

pub use api::{PSN_PRIVATE_MESSAGE, PSN_SESSION_SAVE_MESSAGE};
pub use auth::{
    PSN_API_BASE, PSN_AUTH_BASE, PSN_BASIC_AUTH, PSN_CLIENT_ID, PSN_INVALID_NPSSO_MESSAGE,
    PSN_NPSSO_PAGE, PSN_REDIRECT_URI, PSN_SCOPE, PSN_SERVICE, PSN_SESSION_EXPIRED_MESSAGE,
    PSN_WEB_LOGIN, PsnAuth, clean_npsso, psn_authorize_url, psn_code_from_redirect,
};
pub use connector::PsnConnector;
pub use tokens::{MemoryPsnTokenStore, PsnTokenStore, PsnTokens};
