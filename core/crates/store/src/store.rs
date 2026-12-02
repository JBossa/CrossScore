//! Fachada principal del almacenamiento local ([`Store`]) y utilidades internas.

use std::fmt;
use std::path::Path;
use std::str::FromStr;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use chrono::{DateTime, Utc};
use logros_model::{RaAwardKind, RaGameAward, Timestamp, UnknownVariant};
use rusqlite::Connection;

use crate::error::StoreError;
use crate::notify::{ChangeCallback, ChangeHub, ChangeReceiver, ChangeTopic, ListenerId};
use crate::schema;

/// Almacenamiento local persistente sobre SQLite.
///
/// Es barato de clonar (`Arc` interno), seguro entre hilos (`Send + Sync`) y
/// síncrono. Tras cada escritura confirmada emite [`ChangeTopic`] fuera del
/// cerrojo de SQLite para evitar interbloqueos al volver a consultar.
#[derive(Clone)]
pub struct Store {
    inner: Arc<StoreInner>,
}

struct StoreInner {
    conn: Mutex<Connection>,
    changes: ChangeHub,
}

impl fmt::Debug for Store {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Store").finish_non_exhaustive()
    }
}

impl Store {
    /// Abre (o crea y migra) el archivo SQLite en `path`.
    pub fn open(path: impl AsRef<Path>) -> Result<Self, StoreError> {
        let conn = schema::open_file(path.as_ref())?;
        Ok(Self::from_connection(conn))
    }

    /// Crea una base de datos SQLite en memoria con el esquema actual aplicado.
    pub fn open_in_memory() -> Result<Self, StoreError> {
        let conn = schema::open_in_memory()?;
        Ok(Self::from_connection(conn))
    }

    fn from_connection(conn: Connection) -> Self {
        Self {
            inner: Arc::new(StoreInner {
                conn: Mutex::new(conn),
                changes: ChangeHub::new(),
            }),
        }
    }

    /// Versión de esquema actual de la conexión (`PRAGMA user_version`).
    pub fn schema_version(&self) -> Result<u32, StoreError> {
        let conn = self.lock_conn();
        schema::read_user_version(&conn)
    }

    /// Suscripción asíncrona a los avisos de cambio tras cada escritura confirmada.
    pub fn subscribe(&self) -> ChangeReceiver {
        self.inner.changes.subscribe()
    }

    /// Registra un listener síncrono que se invoca tras cada escritura confirmada.
    pub fn add_listener(&self, callback: ChangeCallback) -> ListenerId {
        self.inner.changes.add_listener(callback)
    }

    /// Elimina un listener registrado previamente.
    pub fn remove_listener(&self, id: ListenerId) -> bool {
        self.inner.changes.remove_listener(id)
    }

    pub(crate) fn lock_conn(&self) -> MutexGuard<'_, Connection> {
        self.inner
            .conn
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
    }

    pub(crate) fn notify(&self, topics: &[ChangeTopic]) {
        self.inner.changes.notify(topics);
    }
}

pub(crate) fn to_ms(ts: Timestamp) -> i64 {
    ts.timestamp_millis()
}

pub(crate) fn from_ms(ms: i64) -> Result<Timestamp, StoreError> {
    DateTime::<Utc>::from_timestamp_millis(ms).ok_or(StoreError::InvalidTimestamp(ms))
}

pub(crate) fn opt_from_ms(ms: Option<i64>) -> Result<Option<Timestamp>, StoreError> {
    ms.map(from_ms).transpose()
}

pub(crate) fn to_i32(column: &'static str, value: i64) -> Result<i32, StoreError> {
    i32::try_from(value).map_err(|_| StoreError::InvalidInteger { column, value })
}

pub(crate) fn opt_to_i32(
    column: &'static str,
    value: Option<i64>,
) -> Result<Option<i32>, StoreError> {
    value.map(|v| to_i32(column, v)).transpose()
}

pub(crate) fn parse_enum<T>(raw: &str) -> Result<T, StoreError>
where
    T: FromStr<Err = UnknownVariant>,
{
    raw.parse().map_err(StoreError::InvalidEnum)
}

pub(crate) fn opt_parse_enum<T>(raw: Option<String>) -> Result<Option<T>, StoreError>
where
    T: FromStr<Err = UnknownVariant>,
{
    raw.as_deref().map(parse_enum).transpose()
}

pub(crate) fn parse_ra_award(
    kind: Option<String>,
    at: Option<i64>,
) -> Result<Option<RaGameAward>, StoreError> {
    match (kind, at) {
        (Some(kind), Some(at)) => Ok(Some(RaGameAward {
            kind: parse_enum::<RaAwardKind>(&kind)?,
            at: from_ms(at)?,
        })),
        _ => Ok(None),
    }
}

/// Limpia saltos de línea y espacios repetidos en títulos (p. ej. PSN).
///
/// Reproduce `title.trim().replace(Regex("\\s+"), " ")` de Kotlin/JVM: recorta
/// espacios Unicode en los extremos y colapsa secuencias de espacios ASCII
/// (`[ \t\n\x0B\f\r]`) en un solo espacio, conservando `\u{00A0}` interior.
pub(crate) fn clean_title(title: &str) -> String {
    let trimmed = title.trim();
    let mut out = String::with_capacity(trimmed.len());
    let mut in_ws = false;
    for ch in trimmed.chars() {
        if matches!(ch, ' ' | '\t' | '\n' | '\x0B' | '\x0C' | '\r') {
            if !in_ws {
                out.push(' ');
                in_ws = true;
            }
        } else {
            out.push(ch);
            in_ws = false;
        }
    }
    out
}
