use std::backtrace::Backtrace;
use std::panic;
use std::sync::Arc;

use crate::{LogSink, format_line, redact};

pub(super) fn install(sink: Arc<LogSink>) {
    let previous = panic::take_hook();
    panic::set_hook(Box::new(move |info| {
        let message = info.payload_as_str().unwrap_or("pánico sin mensaje");
        let mut line = format_line(tracing::Level::ERROR, "panic", message, "");
        if let Some(location) = info.location() {
            line.push_str(&redact(&format!(
                " en {}:{}",
                location.file(),
                location.line()
            )));
        }
        if std::env::var_os("RUST_BACKTRACE").is_some_and(|value| !value.is_empty() && value != "0")
        {
            line.push('\n');
            line.push_str(&redact(&Backtrace::force_capture().to_string()));
        }
        sink.try_write_panic(&line);
        // El gancho anterior puede escribir el mensaje original en stderr.
        // Las apps WinExe y Android no conectan esa salida a un destino de registro.
        previous(info);
    }));
}

#[cfg(test)]
mod tests {
    #![allow(clippy::unwrap_used)]

    use std::fs;
    use std::sync::{Mutex, mpsc};
    use std::time::Duration;

    use chrono::NaiveDate;

    use super::*;
    use crate::file::RollingFile;

    #[test]
    fn panic_while_file_is_locked_does_not_block_and_logging_recovers() {
        let dir = tempfile::tempdir().unwrap();
        let date = NaiveDate::from_ymd_opt(2026, 12, 1).unwrap();
        let file =
            RollingFile::open(dir.path(), "logros", 7, 1024, Box::new(move || date)).unwrap();
        let sink = Arc::new(LogSink {
            file: Mutex::new(file),
            also_stderr: false,
        });

        let locked = sink.file.lock().unwrap();
        let worker_sink = Arc::clone(&sink);
        let (completed, result) = mpsc::channel();
        let worker = std::thread::spawn(move || {
            worker_sink.try_write_panic("pánico con archivo ocupado");
            completed.send(()).unwrap();
        });
        let finished_while_locked = result.recv_timeout(Duration::from_secs(5));
        drop(locked);
        worker.join().unwrap();
        finished_while_locked.unwrap();

        let panic = std::panic::catch_unwind(|| {
            let _file = sink.file.lock().unwrap();
            panic!("pánico mientras se escribe");
        });
        assert!(panic.is_err());
        sink.try_write_panic("pánico tras recuperar el archivo");
        sink.write("registro posterior", true).unwrap();
        let contents = fs::read_to_string(dir.path().join("logros.2026-12-01.log")).unwrap();
        assert!(!contents.contains("pánico con archivo ocupado"));
        assert!(contents.contains("pánico tras recuperar el archivo"));
        assert!(contents.contains("registro posterior"));
    }
}
