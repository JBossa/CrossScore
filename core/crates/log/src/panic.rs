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
        let _ = sink.write(&line, true);
        previous(info);
    }));
}
