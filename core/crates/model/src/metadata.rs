//! Datos de catálogo independientes del progreso de una cuenta.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct GameMetadata {
    pub igdb_id: Option<i64>,
    pub summary: Option<String>,
    pub release_date: Option<String>,
    pub developers: Vec<String>,
    pub publishers: Vec<String>,
    pub genres: Vec<String>,
    pub screenshots: Vec<String>,
    pub cover_url: Option<String>,
    pub hero_url: Option<String>,
}

impl GameMetadata {
    pub fn fill_missing(&mut self, fallback: Self) {
        self.summary = self.summary.take().or(fallback.summary);
        self.release_date = self.release_date.take().or(fallback.release_date);
        self.cover_url = self.cover_url.take().or(fallback.cover_url);
        self.hero_url = self.hero_url.take().or(fallback.hero_url);
        if self.developers.is_empty() {
            self.developers = fallback.developers;
        }
        if self.publishers.is_empty() {
            self.publishers = fallback.publishers;
        }
        if self.genres.is_empty() {
            self.genres = fallback.genres;
        }
        if self.screenshots.is_empty() {
            self.screenshots = fallback.screenshots;
        }
    }
}
