//! Interfaz de almacén de secretos aportada por cada plataforma y adaptador hacia `logros-app`.

use std::panic::{AssertUnwindSafe, catch_unwind};

/// Error genérico del almacén de secretos de la plataforma. Nunca incluye texto ni valores.
#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum SecretStoreError {
    #[error("fallo en el almacén de secretos")]
    Failed,
}

impl From<uniffi::UnexpectedUniFFICallbackError> for SecretStoreError {
    fn from(_: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Failed
    }
}

/// Almacén síncrono de secretos que implementa cada plataforma (Keystore/Tink en Android, DPAPI en Windows).
#[uniffi::export(callback_interface)]
pub trait SecretStore: Send + Sync {
    fn get(&self, key: String) -> Result<Option<String>, SecretStoreError>;
    fn put(&self, key: String, value: String) -> Result<(), SecretStoreError>;
    fn remove(&self, key: String) -> Result<(), SecretStoreError>;
}

/// Adapta el callback FFI [`SecretStore`] al trait interno [`logros_app::SecretStore`].
pub(crate) struct FfiSecretStoreAdapter {
    inner: Box<dyn SecretStore>,
}

impl FfiSecretStoreAdapter {
    pub(crate) fn new(inner: Box<dyn SecretStore>) -> Self {
        Self { inner }
    }
}

impl logros_app::SecretStore for FfiSecretStoreAdapter {
    fn get(&self, key: &str) -> Result<Option<String>, logros_app::SecretStoreError> {
        catch_unwind(AssertUnwindSafe(|| self.inner.get(key.to_owned())))
            .map_err(|_| logros_app::SecretStoreError)?
            .map_err(|_| logros_app::SecretStoreError)
    }

    fn put(&self, key: &str, value: &str) -> Result<(), logros_app::SecretStoreError> {
        catch_unwind(AssertUnwindSafe(|| {
            self.inner.put(key.to_owned(), value.to_owned())
        }))
        .map_err(|_| logros_app::SecretStoreError)?
        .map_err(|_| logros_app::SecretStoreError)
    }

    fn remove(&self, key: &str) -> Result<(), logros_app::SecretStoreError> {
        catch_unwind(AssertUnwindSafe(|| self.inner.remove(key.to_owned())))
            .map_err(|_| logros_app::SecretStoreError)?
            .map_err(|_| logros_app::SecretStoreError)
    }
}
