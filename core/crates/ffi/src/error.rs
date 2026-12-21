//! Errores tipados que cruzan la frontera FFI sin exponer detalles internos ni secretos.

use logros_model::ConnectorError;
use logros_store::StoreError;

/// Error público devuelto por las operaciones de [`crate::LogrosCore`].
///
/// Ninguna variante incluye textos de SQLite, de la red, de excepciones ajenas ni de secretos.
/// Los mensajes de `Unauthorized` e `InvalidInput` son textos propios del core.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum CoreError {
    #[error("{message}")]
    Unauthorized { message: String },
    #[error("límite de peticiones alcanzado")]
    RateLimited { retry_after_seconds: Option<u64> },
    #[error("error de red")]
    Network,
    #[error("error de almacenamiento")]
    Storage,
    #[error("versión de base de datos no soportada: {found}")]
    UnsupportedDatabaseVersion { found: u32 },
    #[error("operación cancelada")]
    Cancelled,
    #[error("núcleo cerrado")]
    Closed,
    #[error("error inesperado")]
    Unexpected,
    #[error("no encontrado")]
    NotFound,
    #[error("{message}")]
    InvalidInput { message: String },
}

impl From<ConnectorError> for CoreError {
    fn from(err: ConnectorError) -> Self {
        match err {
            ConnectorError::Unauthorized(message) => Self::Unauthorized { message },
            ConnectorError::RateLimited {
                retry_after_seconds,
            } => Self::RateLimited {
                retry_after_seconds,
            },
            ConnectorError::Network(_) => Self::Network,
            ConnectorError::Unexpected(_) => Self::Unexpected,
        }
    }
}

impl From<StoreError> for CoreError {
    fn from(err: StoreError) -> Self {
        match err {
            StoreError::TierListNotFound(_) | StoreError::TierNotFound(_) => Self::NotFound,
            StoreError::InvalidTierList(message) => Self::InvalidInput { message },
            StoreError::InvalidTierListFile(_) => Self::InvalidInput {
                message: "El archivo no es una tier list válida.".into(),
            },
            StoreError::UnsupportedSchemaVersion { found, .. } => {
                Self::UnsupportedDatabaseVersion { found }
            }
            _ => Self::Storage,
        }
    }
}
