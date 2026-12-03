//! Fachada UniFFI de registros, nivel dinámico y marcador de sesión.
//!
//! Todas las funciones van envueltas en `catch_unwind` y nunca lanzan errores:
//! el registro nunca puede impedir arrancar o cerrar la aplicación.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::PathBuf;

/// Nivel de registro expuesto a las apps nativas.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LogLevel {
    Error,
    Warn,
    Info,
    Debug,
}

impl From<LogLevel> for logros_log::Level {
    fn from(value: LogLevel) -> Self {
        match value {
            LogLevel::Error => Self::Error,
            LogLevel::Warn => Self::Warn,
            LogLevel::Info => Self::Info,
            LogLevel::Debug => Self::Debug,
        }
    }
}

/// Configuración inicial del subsistema de registros.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LogConfig {
    pub dir: String,
    pub level: LogLevel,
    pub max_files: u32,
    pub platform_tag: String,
    pub also_stderr: bool,
}

/// Inicializa el registro local una vez por proceso. Devuelve `false` si no se pudo abrir la carpeta.
#[uniffi::export]
pub fn init_logging(config: LogConfig) -> bool {
    catch_unwind(AssertUnwindSafe(move || {
        let mut settings =
            logros_log::LogSettings::new(PathBuf::from(config.dir), config.platform_tag);
        settings.level = config.level.into();
        settings.max_files = usize::try_from(config.max_files).unwrap_or(usize::MAX);
        settings.also_stderr = config.also_stderr;
        logros_log::init(settings)
    }))
    .unwrap_or(false)
}

/// Escribe una línea de registro desde C# o Kotlin pasando por el redactor común.
#[uniffi::export]
pub fn log_event(level: LogLevel, origin: String, message: String) {
    let _ = catch_unwind(AssertUnwindSafe(move || {
        logros_log::record(level.into(), &origin, &message);
    }));
}

/// Cambia el nivel de filtrado en caliente tras leer las preferencias de la base de datos.
#[uniffi::export]
pub fn set_log_level(level: LogLevel) {
    let _ = catch_unwind(AssertUnwindSafe(move || {
        logros_log::set_level(level.into());
    }));
}

/// Vacía el búfer del archivo de registro sin tocar el marcador de sesión.
#[uniffi::export]
pub fn flush_logs() {
    let _ = catch_unwind(AssertUnwindSafe(logros_log::flush));
}

/// Crea el marcador de sesión e indica si la sesión anterior terminó sin cierre limpio.
#[uniffi::export]
pub fn begin_session() -> bool {
    catch_unwind(AssertUnwindSafe(logros_log::begin_session)).unwrap_or(false)
}

/// Elimina el marcador de sesión al cerrar limpiamente.
#[uniffi::export]
pub fn end_session() {
    let _ = catch_unwind(AssertUnwindSafe(logros_log::end_session));
}

/// Devuelve la carpeta de registros si el subsistema se inicializó correctamente.
#[uniffi::export]
pub fn log_dir() -> Option<String> {
    catch_unwind(AssertUnwindSafe(|| {
        logros_log::log_dir().map(|dir| dir.to_string_lossy().into_owned())
    }))
    .unwrap_or(None)
}

/// Redacta secretos en un texto de registro usando las mismas reglas que el archivo local.
#[uniffi::export]
pub fn redact_log_text(text: String) -> String {
    catch_unwind(AssertUnwindSafe(move || logros_log::redact(&text)))
        .unwrap_or_else(|_| "***".to_owned())
}
