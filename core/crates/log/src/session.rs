use std::fs::{self, OpenOptions};
use std::io;
use std::path::Path;

const MARKER: &str = ".session";

/// Crea el marcador compartido por carpeta e indica si ya existía.
pub fn begin(dir: &Path) -> bool {
    OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(dir.join(MARKER))
        .is_err_and(|error| error.kind() == io::ErrorKind::AlreadyExists)
}

/// Borra el marcador al cerrar limpiamente.
pub fn end(dir: &Path) {
    let _ = fs::remove_file(dir.join(MARKER));
}
