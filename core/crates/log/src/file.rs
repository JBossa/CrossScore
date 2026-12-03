use std::fs::{self, File, OpenOptions};
use std::io::{self, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

use chrono::{DateTime, Local, NaiveDate};

use crate::TIMESTAMP_FORMAT;

const CAP_WARNING: &str = " WARN  [log] tope diario alcanzado; se descartan líneas hasta mañana\n";
const CAP_LINE_LEN: usize = "0000-00-00T00:00:00.000+00:00".len() + CAP_WARNING.len();

pub struct RollingFile {
    dir: PathBuf,
    prefix: String,
    max_files: usize,
    max_bytes: u64,
    today: Box<dyn Fn() -> NaiveDate + Send + Sync>,
    day: NaiveDate,
    log: DailyFile,
}

struct DailyFile {
    writer: BufWriter<File>,
    bytes: u64,
    capped: bool,
}

impl RollingFile {
    pub fn open(
        dir: &Path,
        prefix: &str,
        max_files: usize,
        max_bytes: u64,
        today: Box<dyn Fn() -> NaiveDate + Send + Sync>,
    ) -> io::Result<Self> {
        if max_files == 0 {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "max_files debe ser mayor que cero",
            ));
        }
        fs::create_dir_all(dir)?;
        let day = today();
        let log = DailyFile::open(dir, prefix, day, max_files, max_bytes)?;
        Ok(Self {
            dir: dir.to_owned(),
            prefix: prefix.to_owned(),
            max_files,
            max_bytes,
            today,
            day,
            log,
        })
    }

    /// Escribe una línea previamente redactada, si todavía cabe en el archivo del día.
    pub fn write_line(&mut self, line: &str) -> io::Result<()> {
        let day = (self.today)();
        if day != self.day {
            self.flush()?;
            self.log =
                DailyFile::open(&self.dir, &self.prefix, day, self.max_files, self.max_bytes)?;
            self.day = day;
        }
        if self.log.capped {
            return Ok(());
        }

        let total = self
            .log
            .bytes
            .saturating_add(line.len() as u64)
            .saturating_add(1);
        if total <= self.max_bytes {
            if let Err(error) = writeln!(self.log.writer, "{line}") {
                // Una escritura parcial no debe permitir que los reintentos superen el tope.
                self.log.capped = true;
                return Err(error);
            }
            self.log.bytes = total;
        }
        if total >= self.max_bytes {
            self.log.cap()?;
        }
        Ok(())
    }

    pub fn flush(&mut self) -> io::Result<()> {
        self.log.writer.flush()
    }
}

impl DailyFile {
    fn open(
        dir: &Path,
        prefix: &str,
        day: NaiveDate,
        max_files: usize,
        max_bytes: u64,
    ) -> io::Result<Self> {
        let path = dir.join(format!("{prefix}.{}.log", day.format("%Y-%m-%d")));
        let mut file = OpenOptions::new()
            .create(true)
            .read(true)
            .append(true)
            .open(&path)?;
        let bytes = file.metadata()?.len();
        let capped = has_cap_warning(&mut file, bytes)?;
        retain_logs(dir, &path, max_files)?;
        let mut log = Self {
            writer: BufWriter::new(file),
            bytes,
            capped,
        };
        if !log.capped && bytes >= max_bytes {
            log.cap()?;
        }
        Ok(log)
    }

    fn cap(&mut self) -> io::Result<()> {
        self.capped = true;
        write!(
            self.writer,
            "{}{CAP_WARNING}",
            Local::now().format(TIMESTAMP_FORMAT)
        )?;
        self.writer.flush()
    }
}

fn has_cap_warning(file: &mut File, bytes: u64) -> io::Result<bool> {
    // El aviso es la última línea de un archivo que llegó al tope. Basta leer
    // su sufijo incluso si quedaron bytes libres al descartar una línea grande.
    if bytes < CAP_LINE_LEN as u64 {
        return Ok(false);
    }
    let mut tail = [0; CAP_LINE_LEN + 1];
    let tail = if bytes > CAP_LINE_LEN as u64 {
        &mut tail[..]
    } else {
        &mut tail[1..]
    };
    file.seek(SeekFrom::End(-(tail.len() as i64)))?;
    file.read_exact(tail)?;
    let line = if tail.len() > CAP_LINE_LEN {
        if tail[0] != b'\n' {
            return Ok(false);
        }
        &tail[1..]
    } else {
        tail
    };
    Ok(std::str::from_utf8(line)
        .ok()
        .and_then(|text| text.strip_suffix(CAP_WARNING))
        .is_some_and(|timestamp| DateTime::parse_from_str(timestamp, TIMESTAMP_FORMAT).is_ok()))
}

fn retain_logs(dir: &Path, active: &Path, max_files: usize) -> io::Result<()> {
    let mut logs = Vec::new();
    for entry in fs::read_dir(dir)? {
        let entry = entry?;
        let name = entry.file_name();
        let date = name
            .to_str()
            .and_then(|name| name.strip_prefix("logros."))
            .and_then(|name| name.strip_suffix(".log"))
            .filter(|date| date.len() == 10)
            .and_then(|date| NaiveDate::parse_from_str(date, "%Y-%m-%d").ok());
        if let Some(date) = date
            && entry.file_type()?.is_file()
        {
            logs.push((date, entry.path()));
        }
    }
    let excess = logs.len().saturating_sub(max_files);
    if excess > 0 {
        logs.sort_unstable();
        for (_, path) in logs
            .into_iter()
            .filter(|(_, path)| path != active)
            .take(excess)
        {
            fs::remove_file(path)?;
        }
    }
    Ok(())
}
