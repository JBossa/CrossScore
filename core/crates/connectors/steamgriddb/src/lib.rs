//! Fuente de arte de SteamGridDB (portadas, héroes y logos).
#![forbid(unsafe_code)]

mod api;
mod art_source;
mod title_cleaner;

pub use api::{SGDB_INVALID_KEY_MESSAGE, SgdbImage, SteamGridDbApi};
pub use art_source::SteamGridDbArtSource;
pub use title_cleaner::clean_title_for_search;
