use std::sync::LazyLock;

use regex::Regex;
use unicode_normalization::UnicodeNormalization;

static MARKS: LazyLock<Regex> = LazyLock::new(|| regex(r"[™®©]"));
static TILDE_BLOCK: LazyLock<Regex> = LazyLock::new(|| regex(r"~[^~]*~"));
static BRACKET_BLOCK: LazyLock<Regex> = LazyLock::new(|| regex(r"\[[^\]]*\]"));
// Java deja U+0085 al recortar y permite que $ coincida justo antes de ese salto.
static PLATFORM_SUFFIX: LazyLock<Regex> =
    LazyLock::new(|| regex(r"(?-u:\s+-\s+PS[45]|\s*\((?:PS[45]|PC)\)|\s+PS[45])(\x{0085}?)$"));
static SPACES: LazyLock<Regex> = LazyLock::new(|| regex(r"(?-u:\s+)"));
static PUNCTUATION: LazyLock<Regex> = LazyLock::new(|| regex(r"[^\p{L}\p{N}\x09-\x0D ]"));
static NONSPACING_MARKS: LazyLock<Regex> = LazyLock::new(|| regex(r"\p{Mn}+"));

/// Limpia un título para buscarlo en SteamGridDB. Un título vacío se omite.
pub fn clean_title_for_search(title: &str) -> String {
    let unmarked = MARKS.replace_all(title, "");
    let untilde = TILDE_BLOCK.replace_all(&unmarked, "");
    let unbracketed = BRACKET_BLOCK.replace_all(&untilde, "");
    let spaced = unbracketed.replace('/', " ");
    let collapsed = SPACES.replace_all(&spaced, " ");
    let base = trim(&collapsed);
    let unsuffixed = PLATFORM_SUFFIX.replace(base, "$1");
    trim(&SPACES.replace_all(&unsuffixed, " ")).into()
}

pub(super) fn normalize_for_match(name: &str) -> String {
    let stripped = strip_diacritics(&name.to_lowercase());
    let spaced = stripped.replace('&', " and ").replace('/', " ");
    let unpunctuated = PUNCTUATION.replace_all(&spaced, "");
    trim(&SPACES.replace_all(&unpunctuated, " ")).into()
}

fn strip_diacritics(text: &str) -> String {
    let decomposed: String = text.nfd().collect();
    NONSPACING_MARKS.replace_all(&decomposed, "").into_owned()
}

fn trim(text: &str) -> &str {
    // Kotlin/JVM combina Character.isWhitespace y Character.isSpaceChar.
    text.trim_matches(|ch: char| {
        (ch.is_whitespace() && ch != '\u{0085}') || matches!(ch, '\u{001C}'..='\u{001F}')
    })
}

fn regex(pattern: &str) -> Regex {
    Regex::new(pattern).unwrap_or_else(|error| panic!("Expresión regular inválida: {error}"))
}
