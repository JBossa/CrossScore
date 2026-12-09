//! Conector de PlayStation Network: perfil, juegos y detalle de logros.
//!
//! La fachada de la fase 5 debe usar un runtime multihilo de Tokio
//! (`new_multi_thread().enable_all()`) que viva tanto como `LogrosCore`. La
//! renovación usa `tokio::spawn`, que entra en pánico fuera del runtime.
//! `reqwest` y `SystemClock::sleep` requieren los controladores de E/S y tiempo.
//!
//! Al cerrar, la fachada debe esperar las renovaciones en curso con el runtime
//! activo y prever el tiempo de petición (~30 s). Después debe cerrar el runtime
//! con `shutdown_timeout` (~30 s). Tokio cancela las tareas asíncronas pendientes
//! durante el apagado.
//!
//! El plan de la fase 5 debe incluir una prueba que suelte la sincronización
//! durante la renovación mediante la fachada real (`block_on` y `cancel_sync`)
//! y verifique que los tokens rotados quedan guardados.
#![forbid(unsafe_code)]

mod api;
mod auth;
mod connector;
mod mapper;
mod playtime;
mod title_map;
mod tokens;

pub use api::{PSN_PRIVATE_MESSAGE, PSN_SESSION_SAVE_MESSAGE};
pub use auth::{
    PSN_API_BASE, PSN_AUTH_BASE, PSN_BASIC_AUTH, PSN_CLIENT_ID, PSN_INVALID_NPSSO_MESSAGE,
    PSN_NPSSO_PAGE, PSN_REDIRECT_URI, PSN_SCOPE, PSN_SERVICE, PSN_SESSION_EXPIRED_MESSAGE,
    PSN_WEB_LOGIN, PsnAuth, clean_npsso, psn_authorize_url, psn_code_from_redirect,
};
pub use connector::PsnConnector;
pub use playtime::parse_play_duration;
pub use title_map::{MemoryPsnTitleMapStore, PsnTitleMapStore};
pub use tokens::{MemoryPsnTokenStore, PsnTokenStore, PsnTokens};
