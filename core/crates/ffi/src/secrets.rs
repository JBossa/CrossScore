//! Interfaz de almacén de secretos aportada por cada plataforma y adaptador hacia `logros-app`.

use std::panic::{AssertUnwindSafe, catch_unwind};

use serde_json::Value;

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
pub struct FfiSecretStoreAdapter {
    inner: Box<dyn SecretStore>,
}

impl FfiSecretStoreAdapter {
    pub fn new(inner: Box<dyn SecretStore>) -> Self {
        Self { inner }
    }
}

fn register_known_secret(value: &str) {
    logros_log::add_known_secret(value);
    if let Ok(json) = serde_json::from_str::<Value>(value) {
        register_json_strings(&json);
    }
}

fn register_json_strings(value: &Value) {
    match value {
        Value::String(text) => logros_log::add_known_secret(text),
        Value::Array(items) => {
            for item in items {
                register_json_strings(item);
            }
        }
        Value::Object(entries) => {
            for entry in entries.values() {
                register_json_strings(entry);
            }
        }
        Value::Null | Value::Bool(_) | Value::Number(_) => {}
    }
}

impl logros_app::SecretStore for FfiSecretStoreAdapter {
    fn get(&self, key: &str) -> Result<Option<String>, logros_app::SecretStoreError> {
        let value = catch_unwind(AssertUnwindSafe(|| self.inner.get(key.to_owned())))
            .map_err(|_| logros_app::SecretStoreError)?
            .map_err(|_| logros_app::SecretStoreError)?;
        if let Some(secret) = value.as_deref() {
            register_known_secret(secret);
        }
        Ok(value)
    }

    fn put(&self, key: &str, value: &str) -> Result<(), logros_app::SecretStoreError> {
        register_known_secret(value);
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

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used)]

    use std::collections::BTreeMap;
    use std::sync::Mutex;

    use logros_app::SecretStore as _;

    use super::{FfiSecretStoreAdapter, SecretStore, SecretStoreError};

    #[derive(Default)]
    struct MapStore {
        entries: Mutex<BTreeMap<String, String>>,
    }

    impl SecretStore for MapStore {
        fn get(&self, key: String) -> Result<Option<String>, SecretStoreError> {
            Ok(self.entries.lock().unwrap().get(&key).cloned())
        }

        fn put(&self, key: String, value: String) -> Result<(), SecretStoreError> {
            self.entries.lock().unwrap().insert(key, value);
            Ok(())
        }

        fn remove(&self, key: String) -> Result<(), SecretStoreError> {
            self.entries.lock().unwrap().remove(&key);
            Ok(())
        }
    }

    #[test]
    fn put_and_get_register_plain_and_json_interior_secrets() {
        let store = MapStore::default();
        store.entries.lock().unwrap().insert(
            "xbox.tokens".to_owned(),
            r#"{"accessToken":"xbox-get-secret-01","userHash":"uhs-get-99","short":"abcde","nested":["nested-get-sec"]}"#.to_owned(),
        );
        let adapter = FfiSecretStoreAdapter::new(Box::new(store));

        // Lectura: registra el JSON completo y sus cadenas interiores >= 6 chars.
        let loaded = adapter.get("xbox.tokens").unwrap().unwrap();
        assert!(loaded.contains("xbox-get-secret-01"));
        assert_eq!(
            logros_log::redact("leido xbox-get-secret-01 uhs-get-99 nested-get-sec abcde"),
            "leido *** *** *** abcde"
        );

        // Escritura: registra tanto valores simples como cadenas interiores de JSON.
        adapter
            .put(
                "psn.tokens",
                r#"{"accessToken":"psn-put-secret-02","refreshToken":"psn-put-ref-03"}"#,
            )
            .unwrap();
        adapter.put("custom.key", "plain-put-secret-04").unwrap();

        assert_eq!(
            logros_log::redact(
                "escrito psn-put-secret-02 psn-put-ref-03 plain-put-secret-04 accessToken"
            ),
            "escrito *** *** *** accessToken"
        );
    }
}
