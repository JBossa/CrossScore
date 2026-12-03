//! Registro local del core y las aplicaciones.

pub mod file;
mod panic;
mod redact;
pub mod session;

use std::fmt::{self, Write as _};
use std::io::{self, Write as _};
use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, PoisonError, TryLockError};

use chrono::Local;
use tracing::field::{Field, Visit};
use tracing::{Event, Subscriber};
use tracing_subscriber::filter::LevelFilter;
use tracing_subscriber::layer::{Context, Layer, SubscriberExt};
use tracing_subscriber::{Registry, reload};

use file::RollingFile;
pub use redact::{add_known_secret, redact};

const TIMESTAMP_FORMAT: &str = "%Y-%m-%dT%H:%M:%S%.3f%:z";
static LOGGER: OnceLock<Option<Logger>> = OnceLock::new();

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Level {
    Error,
    Warn,
    Info,
    Debug,
    Trace,
}

impl Level {
    fn filter(self) -> LevelFilter {
        match self {
            Self::Error => LevelFilter::ERROR,
            Self::Warn => LevelFilter::WARN,
            Self::Info => LevelFilter::INFO,
            Self::Debug => LevelFilter::DEBUG,
            Self::Trace => LevelFilter::TRACE,
        }
    }
}

pub struct LogSettings {
    pub dir: PathBuf,
    pub level: Level,
    pub max_files: usize,
    pub max_file_bytes: u64,
    pub platform_tag: String,
    pub also_stderr: bool,
}

impl LogSettings {
    pub fn new(dir: PathBuf, platform_tag: impl Into<String>) -> Self {
        Self {
            dir,
            level: Level::Info,
            max_files: 7,
            max_file_bytes: 10 * 1024 * 1024,
            platform_tag: platform_tag.into(),
            also_stderr: false,
        }
    }
}

struct Logger {
    dir: PathBuf,
    level: reload::Handle<LevelFilter, Registry>,
    sink: Arc<LogSink>,
}

#[derive(Debug, thiserror::Error)]
enum InitError {
    #[error(transparent)]
    File(#[from] io::Error),
    #[error(transparent)]
    Subscriber(#[from] tracing::subscriber::SetGlobalDefaultError),
}

impl Logger {
    fn start(settings: LogSettings) -> Result<Self, InitError> {
        let file = RollingFile::open(
            &settings.dir,
            "logros",
            settings.max_files,
            settings.max_file_bytes,
            Box::new(|| Local::now().date_naive()),
        )?;
        let sink = Arc::new(LogSink {
            file: Mutex::new(file),
            also_stderr: settings.also_stderr,
        });
        let (filter, level) = reload::Layer::new(settings.level.filter());
        let subscriber = Registry::default().with(filter).with(LogLayer);
        tracing::subscriber::set_global_default(subscriber)?;

        let start_line = format_line(
            tracing::Level::INFO,
            "log",
            &format!(
                "inicio {} core {}",
                settings.platform_tag,
                env!("CARGO_PKG_VERSION")
            ),
            "",
        );
        sink.write(&start_line, true)?;
        panic::install(Arc::clone(&sink));
        Ok(Self {
            dir: settings.dir,
            level,
            sink,
        })
    }
}

fn logger() -> Option<&'static Logger> {
    LOGGER.get().and_then(Option::as_ref)
}

/// Inicializa una vez por proceso, incluido el caso en que falle el primer intento.
pub fn init(settings: LogSettings) -> bool {
    LOGGER
        .get_or_init(|| Logger::start(settings).ok())
        .is_some()
}

pub fn set_level(level: Level) {
    if let Some(logger) = logger() {
        let _ = logger.level.reload(level.filter());
    }
}

pub fn record(level: Level, origin: &str, message: &str) {
    if logger().is_none() {
        return;
    }
    match level {
        Level::Error => tracing::error!(target: "app", origin, message),
        Level::Warn => tracing::warn!(target: "app", origin, message),
        Level::Info => tracing::info!(target: "app", origin, message),
        Level::Debug => tracing::debug!(target: "app", origin, message),
        Level::Trace => tracing::trace!(target: "app", origin, message),
    }
}

/// Vacía el registro sin modificar el marcador de sesión.
pub fn flush() {
    if let Some(logger) = logger() {
        let _ = logger.sink.lock_file().flush();
    }
}

pub fn begin_session() -> bool {
    logger().is_some_and(|logger| session::begin(&logger.dir))
}

pub fn end_session() {
    if let Some(logger) = logger() {
        session::end(&logger.dir);
    }
}

pub fn log_dir() -> Option<PathBuf> {
    logger().map(|logger| logger.dir.clone())
}

struct LogSink {
    file: Mutex<RollingFile>,
    also_stderr: bool,
}

impl LogSink {
    fn lock_file(&self) -> MutexGuard<'_, RollingFile> {
        self.file.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn write(&self, line: &str, flush: bool) -> io::Result<()> {
        self.write_with_file(line, flush, self.lock_file())
    }

    fn try_write_panic(&self, line: &str) {
        let file = match self.file.try_lock() {
            Ok(file) => file,
            Err(TryLockError::Poisoned(error)) => error.into_inner(),
            Err(TryLockError::WouldBlock) => return,
        };
        let _ = self.write_with_file(line, true, file);
    }

    fn write_with_file(
        &self,
        line: &str,
        flush: bool,
        mut file: MutexGuard<'_, RollingFile>,
    ) -> io::Result<()> {
        // Redacta antes de escapar saltos de línea para limitar cada cabecera
        // sensible a su línea original y conservar una sola línea por evento.
        let line = line.replace('\r', "\\r").replace('\n', "\\n");
        let mut result = file.write_line(&line);
        if flush {
            result = result.and(file.flush());
        }
        drop(file);
        if self.also_stderr {
            let _ = writeln!(io::stderr().lock(), "{line}");
        }
        result
    }
}

fn format_line(level: tracing::Level, origin: &str, message: &str, fields: &str) -> String {
    redact(&format!(
        "{} {:<5} [{origin}] {message}{fields}",
        Local::now().format(TIMESTAMP_FORMAT),
        level.as_str(),
    ))
}

struct LogLayer;

impl<S: Subscriber> Layer<S> for LogLayer {
    fn on_event(&self, event: &Event<'_>, _ctx: Context<'_, S>) {
        // La cabecera debe preceder a los eventos aunque otro hilo emita durante init.
        let Some(logger) = logger() else { return };
        let target = event.metadata().target();
        let mut visitor = EventFields {
            from_app: target == "app",
            ..EventFields::default()
        };
        event.record(&mut visitor);
        let line = format_line(
            *event.metadata().level(),
            visitor.origin.as_deref().unwrap_or(target),
            &visitor.message,
            &visitor.fields,
        );
        let _ = logger
            .sink
            .write(&line, *event.metadata().level() == tracing::Level::ERROR);
    }
}

#[derive(Default)]
struct EventFields {
    from_app: bool,
    origin: Option<String>,
    message: String,
    fields: String,
}

impl Visit for EventFields {
    fn record_str(&mut self, field: &Field, value: &str) {
        match field.name() {
            "message" => self.message.push_str(value),
            "origin" if self.from_app => self.origin = Some(value.to_owned()),
            _ => self.record_debug(field, &value),
        }
    }

    fn record_debug(&mut self, field: &Field, value: &dyn fmt::Debug) {
        let name = field.name();
        if name == "message" {
            let _ = write!(self.message, "{value:?}");
        } else if redact::is_sensitive_field(name) {
            let _ = write!(self.fields, " {name}=***");
        } else {
            let _ = write!(self.fields, " {name}={value:?}");
        }
    }
}
