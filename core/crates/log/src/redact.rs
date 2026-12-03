use std::ops::Range;
use std::sync::{LazyLock, RwLock};

use regex::Regex;

const MASK: &str = "***";
const PAIRS: [&str; 12] = [
    "key",
    "apikey",
    "api_key",
    "y",
    "token",
    "access_token",
    "refresh_token",
    "id_token",
    "code",
    "npsso",
    "password",
    "secret",
];
const HEADERS: [&str; 4] = ["authorization", "cookie", "set-cookie", "x-authorization"];

static KNOWN: RwLock<Vec<String>> = RwLock::new(Vec::new());
static PATTERNS: LazyLock<Result<Patterns, regex::Error>> = LazyLock::new(Patterns::new);

struct Patterns {
    headers: Regex,
    query: Regex,
    pairs: Regex,
    tokens: [Regex; 3],
}

impl Patterns {
    fn new() -> Result<Self, regex::Error> {
        Ok(Self {
            headers: Regex::new(&format!(
                r#"(?i)\b(?:{})["']?[ \t]*[:=][ \t]*([^\r\n]+)"#,
                HEADERS.join("|")
            ))?,
            query: Regex::new(&format!(r#"(?i)[?&](?:{})=([^&#\s"<>]+)"#, PAIRS.join("|")))?,
            pairs: Regex::new(&format!(
                r#"(?imx)
                \b(?:{})["']?[\x20\t]*[:=][\x20\t]*
                (?:
                    "(?<double>(?:\\[^\r\n]|[^"\\\r\n])*)(?:"|\\?\r?$)
                    | '(?<single>(?:\\[^\r\n]|[^'\\\r\n])*)(?:'|\\?\r?$)
                    | (?<plain>[^&\s\#"'<>\)\]\}}]+)
                )"#,
                PAIRS.join("|")
            ))?,
            tokens: [
                Regex::new(r#"XBL3\.0 x=[^;\s]+;[^\s"]+"#)?,
                Regex::new(r"eyJ[\w-]+\.[\w-]+\.[\w-]*")?,
                Regex::new(r"[a-zA-Z0-9]{32,}")?,
            ],
        })
    }
}

pub(super) fn is_sensitive_field(name: &str) -> bool {
    PAIRS
        .iter()
        .chain(&HEADERS)
        .any(|key| key.eq_ignore_ascii_case(name))
}

/// Añade un valor a la lista de redacción exacta de todo el proceso.
pub fn add_known_secret(value: &str) {
    let value = value.trim();
    if value.chars().take(6).count() < 6 {
        return;
    }

    let mut known = KNOWN
        .write()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if known.iter().any(|secret| secret == value) {
        return;
    }
    known.push(value.to_owned());

    // Un campo Debug de tracing puede incorporar el secreto con escapes de Rust.
    let quoted = format!("{value:?}");
    let escaped = &quoted[1..quoted.len() - 1];
    if escaped != value && !known.iter().any(|secret| secret == escaped) {
        known.push(escaped.to_owned());
    }
}

/// Oculta credenciales reconocibles y los secretos conocidos en un texto.
pub fn redact(input: &str) -> String {
    let Ok(patterns) = &*PATTERNS else {
        return MASK.to_owned();
    };

    let mut secrets: Vec<Range<usize>> = Vec::new();
    for capture in patterns
        .headers
        .captures_iter(input)
        .chain(patterns.query.captures_iter(input))
    {
        if let Some(value) = capture.get(1) {
            secrets.push(value.range());
        }
    }
    for pair in patterns.pairs.captures_iter(input) {
        let Some(key) = pair.get(0) else { continue };
        if input[..key.start()].ends_with('-') {
            continue;
        }
        let value = pair
            .name("double")
            .or_else(|| pair.name("single"))
            .or_else(|| pair.name("plain"));
        if let Some(value) = value.filter(|value| !value.is_empty()) {
            secrets.push(value.range());
        }
    }
    for pattern in &patterns.tokens {
        secrets.extend(pattern.find_iter(input).map(|secret| secret.range()));
    }
    {
        let known = KNOWN
            .read()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        for secret in known.iter() {
            secrets.extend(
                input
                    .match_indices(secret)
                    .map(|(start, value)| start..start + value.len()),
            );
        }
    }

    // Aplica todas las reglas sobre la entrada original para que una coincidencia
    // parcial no impida encontrar el resto del secreto con otra regla.
    secrets.sort_unstable_by_key(|secret| secret.start);
    let mut result = String::with_capacity(input.len());
    let mut end = 0;
    for secret in secrets {
        if secret.start >= end {
            result.push_str(&input[end..secret.start]);
            result.push_str(MASK);
        }
        end = end.max(secret.end);
    }
    result.push_str(&input[end..]);
    result
}
