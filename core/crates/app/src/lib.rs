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
pub use secrets::{
    MemorySecretStore, SecretPsnTokens, SecretStore, SecretStoreError, SecretXboxTokens,
    secret_keys,
};
pub use sources::SecretSyncSources;
