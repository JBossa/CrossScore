//! Capa de aplicación del core: secretos, fábrica de conectores, fuentes y vinculación de cuentas.
#![forbid(unsafe_code)]

mod factory;
mod link;
mod secrets;
mod sources;

pub use factory::{ConnectorFactory, HttpConnectorFactory, PsnAuthPort, XboxAuthPort};
pub use link::{
    AccountLinker, GENERIC_LINK_ERROR_MESSAGE, LinkResult, NETWORK_ERROR_MESSAGE,
    SAVE_ERROR_MESSAGE, UNLINK_ERROR_MESSAGE, XboxLinkStep, xbox_link_url,
};
pub use logros_connector_psn::{
    PSN_NPSSO_PAGE, PSN_REDIRECT_URI, PSN_WEB_LOGIN, clean_npsso, psn_authorize_url,
    psn_code_from_redirect,
};
pub use logros_connector_steam::SteamBorrowedStore;
pub use secrets::{
    MemorySecretStore, SecretPsnTitleMap, SecretPsnTokens, SecretSteamBorrowed, SecretStore,
    SecretStoreError, SecretXboxTokens, secret_keys,
};
pub use sources::SecretSyncSources;
