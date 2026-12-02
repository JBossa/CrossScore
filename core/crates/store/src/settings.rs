//! Ajustes clave/valor de la aplicación (`app_setting`).

use rusqlite::{Connection, OptionalExtension, params};

use crate::error::StoreError;
use crate::notify::ChangeTopic;
use crate::store::Store;

pub(crate) fn select_setting(conn: &Connection, key: &str) -> Result<Option<String>, StoreError> {
    conn.query_row(
        "SELECT value FROM app_setting WHERE key = ?1",
        params![key],
        |r| r.get(0),
    )
    .optional()
    .map_err(StoreError::from)
}

impl Store {
    /// Lee el valor guardado para `key` en `app_setting`, o `None` si no existe.
    pub fn setting(&self, key: &str) -> Result<Option<String>, StoreError> {
        let conn = self.lock_conn();
        select_setting(&conn, key)
    }

    /// Guarda o borra (`None`) la clave `key` en `app_setting`.
    ///
    /// Emite [`ChangeTopic::Settings`] únicamente si la operación modificó
    /// alguna fila, después de confirmar la escritura y fuera del cerrojo.
    pub fn put_setting(&self, key: &str, value: Option<&str>) -> Result<(), StoreError> {
        let changed = {
            let conn = self.lock_conn();
            match value {
                Some(v) => conn.execute(
                    "INSERT OR REPLACE INTO app_setting(key, value) VALUES (?1, ?2)",
                    params![key, v],
                )?,
                None => conn.execute("DELETE FROM app_setting WHERE key = ?1", params![key])?,
            }
        };
        if changed > 0 {
            self.notify(&[ChangeTopic::Settings]);
        }
        Ok(())
    }
}
