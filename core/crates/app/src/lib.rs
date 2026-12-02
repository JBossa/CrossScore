//! Capa de aplicación del core: secretos, fábrica de conectores y fuentes de sincronización.
#![forbid(unsafe_code)]

mod factory;
mod secrets;
mod sources;

pub use factory::{ConnectorFactory, HttpConnectorFactory, PsnAuthPort, XboxAuthPort};
pub use secrets::{
    MemorySecretStore, SecretPsnTokens, SecretStore, SecretStoreError, SecretXboxTokens,
    secret_keys,
};
pub use sources::SecretSyncSources;
