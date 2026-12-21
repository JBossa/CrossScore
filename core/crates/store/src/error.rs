//! Errores del almacenamiento local sobre SQLite.

use logros_model::UnknownVariant;

/// Fallos posibles al abrir, migrar, leer o escribir la base de datos local.
#[derive(Debug, thiserror::Error)]
pub enum StoreError {
    #[error("error de SQLite: {0}")]
    Sqlite(#[from] rusqlite::Error),
    #[error("error de E/S al gestionar el archivo de base de datos: {0}")]
    Io(#[from] std::io::Error),
    #[error("error de JSON al leer o guardar datos locales: {0}")]
    Json(#[from] serde_json::Error),
    #[error("valor de enumeración desconocido en la base de datos: {0}")]
    InvalidEnum(#[from] UnknownVariant),
    #[error("marca de tiempo inválida en la base de datos: {0}")]
    InvalidTimestamp(i64),
    #[error("entero fuera de rango en la columna `{column}`: {value}")]
    InvalidInteger { column: &'static str, value: i64 },
    #[error("no existe la tier list {0}")]
    TierListNotFound(i64),
    #[error("no existe el nivel {0} en la tier list")]
    TierNotFound(i64),
    #[error("tier list inválida: {0}")]
    InvalidTierList(String),
    #[error("archivo de tier list inválido: {0}")]
    InvalidTierListFile(String),
    #[error("versión de esquema no soportada: {found} (máxima soportada: {supported})")]
    UnsupportedSchemaVersion { found: u32, supported: u32 },
}
