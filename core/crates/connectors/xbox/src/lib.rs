//! Conector de Xbox: perfil, juegos y detalle de logros.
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
mod tokens;

pub use api::{XBOX_PRIVATE_MESSAGE, XBOX_SESSION_SAVE_MESSAGE};
pub use auth::{
    XBOX_CLIENT_ID, XBOX_CODE_DECLINED_MESSAGE, XBOX_CODE_EXPIRED_MESSAGE, XBOX_DEVICE_CODE_URL,
    XBOX_LINK_PAGE, XBOX_SCOPE, XBOX_SERVICE, XBOX_SESSION_EXPIRED_MESSAGE, XBOX_TOKEN_URL,
    XBOX_USER_AUTH_URL, XBOX_XSTS_URL, XboxAuth, xsts_error_message,
};
pub use connector::XboxConnector;
pub use tokens::{MemoryXboxTokenStore, XboxDeviceCode, XboxTokenStore, XboxTokens};
