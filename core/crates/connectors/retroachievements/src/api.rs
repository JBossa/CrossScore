use std::collections::HashMap;
use std::fmt;

use logros_http::json::{
    JsonObject, decode_or_unexpected, deserialize_objects, lenient_f64, lenient_i64,
};
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;
use serde::de::{self, DeserializeOwned, IgnoredAny, MapAccess, SeqAccess, Visitor};
use serde::{Deserialize, Deserializer};
use serde_json::Value;

const RA_API_BASE: &str = "https://retroachievements.org/API/";
const RA_API_V2_BASE: &str = "https://api.retroachievements.org/v2/";
const RA_V2_PAGE_SIZE: usize = 100;
/// Tope de páginas por recurso de la API v2, por si el servidor nunca indica el final.
pub(super) const RA_V2_MAX_PAGES: i64 = 200;
pub(super) const RA_MEDIA_BASE: &str = "https://media.retroachievements.org";
const RA_SERVICE: &str = "RetroAchievements";
const RA_PAGE_SIZE: usize = 500;
pub(super) const RA_RECENT_PAGE_SIZE: usize = 50;
pub const RA_UNAUTHORIZED_MESSAGE: &str = "Usuario o clave de RetroAchievements inválidos";

#[derive(Deserialize)]
pub(super) struct RaProfileDto {
    #[serde(rename = "User")]
    pub user: Option<String>,
    #[serde(rename = "ULID")]
    pub ulid: Option<String>,
    #[serde(rename = "UserPic")]
    pub user_pic: Option<String>,
    #[serde(rename = "TotalPoints")]
    pub total_points: Option<i64>,
    #[serde(rename = "TotalSoftcorePoints")]
    pub total_softcore_points: Option<i64>,
}

#[derive(Deserialize)]
pub(super) struct RaCompletionPageDto {
    #[serde(rename = "Count", default)]
    _count: i32,
    #[serde(rename = "Total", default)]
    pub total: i32,
    #[serde(rename = "Results", default, deserialize_with = "deserialize_objects")]
    pub results: Vec<RaCompletionEntryDto>,
}

#[derive(Deserialize)]
pub(super) struct RaCompletionEntryDto {
    #[serde(rename = "GameID")]
    pub game_id: i64,
    #[serde(rename = "Title")]
    pub title: String,
    #[serde(rename = "ImageIcon")]
    pub image_icon: Option<String>,
    #[serde(rename = "ConsoleName")]
    pub console_name: Option<String>,
    #[serde(rename = "MaxPossible", default)]
    pub max_possible: i32,
    #[serde(rename = "NumAwarded", default)]
    pub num_awarded: i32,
    #[serde(rename = "MostRecentAwardedDate")]
    pub most_recent_awarded_date: Option<String>,
    #[serde(rename = "HighestAwardKind")]
    pub highest_award_kind: Option<String>,
    #[serde(rename = "HighestAwardDate")]
    pub highest_award_date: Option<String>,
}

#[derive(Deserialize)]
pub(super) struct RaRecentGameDto {
    #[serde(rename = "GameID")]
    pub game_id: i64,
    #[serde(rename = "Title")]
    pub title: String,
    #[serde(rename = "ImageIcon")]
    pub image_icon: Option<String>,
    #[serde(rename = "ConsoleName")]
    pub console_name: Option<String>,
    #[serde(rename = "LastPlayed")]
    pub last_played: Option<String>,
    #[serde(rename = "NumPossibleAchievements", default)]
    pub num_possible_achievements: i32,
    #[serde(rename = "NumAchieved", default)]
    pub num_achieved: i32,
}

#[derive(Deserialize)]
pub(super) struct RaGameProgressDto {
    #[serde(rename = "ID")]
    _id: Option<i64>,
    #[serde(rename = "Title")]
    pub title: String,
    #[serde(rename = "ConsoleName")]
    pub console_name: Option<String>,
    #[serde(rename = "ImageIcon")]
    pub image_icon: Option<String>,
    #[serde(rename = "ImageBoxArt")]
    pub image_box_art: Option<String>,
    #[serde(rename = "ImageTitle")]
    pub image_title: Option<String>,
    #[serde(rename = "ImageIngame")]
    pub image_ingame: Option<String>,
    #[serde(rename = "Developer")]
    pub developer: Option<String>,
    #[serde(rename = "Publisher")]
    pub publisher: Option<String>,
    #[serde(rename = "Genre")]
    pub genre: Option<String>,
    #[serde(rename = "Released")]
    pub released: Option<String>,
    #[serde(rename = "ReleasedAtGranularity")]
    pub release_precision: Option<String>,
    #[serde(rename = "UserTotalPlaytime")]
    pub playtime_seconds: Option<i64>,
    #[serde(rename = "NumDistinctPlayers", default)]
    pub num_distinct_players: i32,
    #[serde(rename = "ParentGameID", default, deserialize_with = "lenient_i64")]
    pub parent_game_id: Option<i64>,
    #[serde(rename = "NumAchievements", default, deserialize_with = "lenient_i32")]
    pub num_achievements: Option<i32>,
    #[serde(rename = "NumAwardedToUser", default, deserialize_with = "lenient_i32")]
    pub num_awarded_to_user: Option<i32>,
    #[serde(rename = "HighestAwardKind")]
    pub highest_award_kind: Option<String>,
    #[serde(rename = "HighestAwardDate")]
    pub highest_award_date: Option<String>,
    #[serde(
        rename = "Achievements",
        default,
        deserialize_with = "deserialize_achievement_map"
    )]
    pub achievements: Vec<RaAchievementDto>,
}

#[derive(Deserialize)]
pub(super) struct RaAchievementDto {
    #[serde(rename = "ID")]
    pub id: i64,
    #[serde(rename = "Title")]
    pub title: String,
    #[serde(rename = "Description", default)]
    pub description: String,
    #[serde(rename = "Points")]
    pub points: Option<i32>,
    #[serde(rename = "BadgeName")]
    pub badge_name: Option<String>,
    #[serde(rename = "NumAwarded", default)]
    pub num_awarded: i32,
    #[serde(rename = "DisplayOrder", default)]
    pub display_order: i32,
    #[serde(rename = "DateEarned")]
    pub date_earned: Option<String>,
    #[serde(rename = "DateEarnedHardcore")]
    pub date_earned_hardcore: Option<String>,
}

/// PHP codifica un mapa vacío como `[]`. Conserva el orden de las claves para los empates.
fn deserialize_achievement_map<'de, D>(deserializer: D) -> Result<Vec<RaAchievementDto>, D::Error>
where
    D: Deserializer<'de>,
{
    struct AchievementMapVisitor;

    impl<'de> Visitor<'de> for AchievementMapVisitor {
        type Value = Vec<RaAchievementDto>;

        fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
            formatter.write_str("un mapa de logros o un arreglo vacío")
        }

        fn visit_map<M: MapAccess<'de>>(self, mut map: M) -> Result<Self::Value, M::Error> {
            let mut achievements = Vec::new();
            let mut positions = HashMap::new();
            while let Some((key, JsonObject(achievement))) =
                map.next_entry::<String, JsonObject<RaAchievementDto>>()?
            {
                let position = *positions.entry(key).or_insert(achievements.len());
                if position == achievements.len() {
                    achievements.push(achievement);
                } else {
                    achievements[position] = achievement;
                }
            }
            Ok(achievements)
        }

        fn visit_seq<S: SeqAccess<'de>>(self, mut seq: S) -> Result<Self::Value, S::Error> {
            if seq.next_element::<IgnoredAny>()?.is_none() {
                Ok(Vec::new())
            } else {
                Err(de::Error::invalid_length(1, &self))
            }
        }
    }

    deserializer.deserialize_any(AchievementMapVisitor)
}

fn lenient_i32<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<i32>, D::Error> {
    Ok(lenient_i64(deserializer)?.and_then(|value| i32::try_from(value).ok()))
}

// ---------------------------------------------------------------------------
// API v2 (JSON:API)
// ---------------------------------------------------------------------------

/// Identificador JSON:API. Es texto, pero también se acepta un número.
fn deserialize_id<'de, D: Deserializer<'de>>(deserializer: D) -> Result<String, D::Error> {
    match Value::deserialize(deserializer)? {
        Value::String(id) => Ok(id),
        Value::Number(id) => Ok(id.to_string()),
        _ => Err(de::Error::custom("identificador JSON:API inválido")),
    }
}

#[derive(Deserialize)]
pub(super) struct V2Ref {
    #[serde(deserialize_with = "deserialize_id")]
    pub id: String,
}

#[derive(Deserialize)]
pub(super) struct V2ToOne {
    #[serde(default)]
    pub data: Option<V2Ref>,
}

impl V2ToOne {
    fn id(relation: Option<&Self>) -> Option<&str> {
        relation?
            .data
            .as_ref()
            .map(|reference| reference.id.as_str())
    }
}

#[derive(Deserialize)]
struct V2ToMany {
    #[serde(default)]
    data: Option<Vec<V2Ref>>,
}

#[derive(Deserialize)]
struct V2GameDocument {
    data: V2GameResource,
    #[serde(default)]
    included: Option<Vec<V2IncludedResource>>,
}

#[derive(Deserialize)]
struct V2GameResource {
    #[serde(default)]
    relationships: Option<V2GameRelationships>,
}

#[derive(Deserialize)]
struct V2GameRelationships {
    #[serde(rename = "achievementSets", default)]
    achievement_sets: Option<V2ToMany>,
}

#[derive(Deserialize)]
struct V2IncludedResource {
    #[serde(rename = "type", default)]
    kind: Option<String>,
    #[serde(deserialize_with = "deserialize_id")]
    id: String,
    #[serde(default)]
    attributes: Value,
}

#[derive(Deserialize)]
struct V2AchievementSetAttributes {
    #[serde(default)]
    title: Option<String>,
    #[serde(
        rename = "achievementsPublished",
        default,
        deserialize_with = "lenient_i32"
    )]
    achievements_published: Option<i32>,
    #[serde(default)]
    types: Option<Vec<V2SetTypeDto>>,
}

#[derive(Deserialize)]
struct V2SetTypeDto {
    #[serde(rename = "gameId", default, deserialize_with = "lenient_i64")]
    game_id: Option<i64>,
    #[serde(rename = "type", default)]
    kind: Option<String>,
}

/// Conjunto de logros (núcleo o subset) de un juego, según la API v2.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct RaAchievementSet {
    pub id: String,
    pub title: Option<String>,
    pub achievements_published: i32,
    /// `(gameId, tipo)`: `core`, `bonus`, `challenge`, `specialty` o `exclusive`.
    pub types: Vec<(Option<i64>, String)>,
}

impl V2GameDocument {
    /// Conjuntos en el orden de la relación `achievementSets` (o el de `included` si falta).
    fn into_sets(self) -> Vec<RaAchievementSet> {
        let mut by_id: HashMap<String, RaAchievementSet> = HashMap::new();
        let mut included_order = Vec::new();
        for resource in self.included.unwrap_or_default() {
            if resource.kind.as_deref() != Some("achievement-sets") {
                continue;
            }
            let Ok(attributes) =
                serde_json::from_value::<V2AchievementSetAttributes>(resource.attributes)
            else {
                continue;
            };
            let set = RaAchievementSet {
                id: resource.id.clone(),
                title: attributes.title,
                achievements_published: attributes.achievements_published.unwrap_or(0),
                types: attributes
                    .types
                    .unwrap_or_default()
                    .into_iter()
                    .filter_map(|entry| Some((entry.game_id, entry.kind?)))
                    .collect(),
            };
            if by_id.insert(resource.id.clone(), set).is_none() {
                included_order.push(resource.id);
            }
        }
        let order: Vec<String> = self
            .data
            .relationships
            .and_then(|relationships| relationships.achievement_sets)
            .and_then(|sets| sets.data)
            .map(|refs| refs.into_iter().map(|reference| reference.id).collect())
            .unwrap_or(included_order);
        order
            .into_iter()
            .filter_map(|id| by_id.remove(&id))
            .collect()
    }
}

#[derive(Deserialize)]
#[serde(bound(deserialize = "T: Deserialize<'de>"))]
pub(super) struct V2Page<T> {
    #[serde(default)]
    data: Option<Vec<T>>,
    #[serde(default)]
    meta: Option<V2Meta>,
    #[serde(default)]
    links: Option<V2Links>,
}

#[derive(Deserialize)]
struct V2Meta {
    #[serde(default)]
    page: Option<V2PageMeta>,
}

#[derive(Deserialize)]
struct V2PageMeta {
    #[serde(rename = "currentPage", default, deserialize_with = "lenient_i64")]
    current_page: Option<i64>,
    #[serde(rename = "lastPage", default, deserialize_with = "lenient_i64")]
    last_page: Option<i64>,
}

#[derive(Deserialize)]
struct V2Links {
    #[serde(default)]
    next: Option<String>,
}

impl<T> V2Page<T> {
    fn empty() -> Self {
        Self {
            data: None,
            meta: None,
            links: None,
        }
    }

    /// Indica si hay otra página después de esta.
    pub fn has_more(&self) -> bool {
        if self.data.as_ref().is_none_or(Vec::is_empty) {
            return false;
        }
        let page = self.meta.as_ref().and_then(|meta| meta.page.as_ref());
        if let Some(PageNumbers(current, last)) = page.and_then(PageNumbers::of) {
            return current < last;
        }
        self.links
            .as_ref()
            .and_then(|links| links.next.as_deref())
            .is_some_and(|next| !next.trim().is_empty())
    }

    pub fn into_data(self) -> Vec<T> {
        self.data.unwrap_or_default()
    }
}

struct PageNumbers(i64, i64);

impl PageNumbers {
    fn of(page: &V2PageMeta) -> Option<Self> {
        Some(Self(page.current_page?, page.last_page?))
    }
}

#[derive(Deserialize)]
pub(super) struct V2AchievementDto {
    #[serde(deserialize_with = "deserialize_id")]
    pub id: String,
    #[serde(default)]
    pub attributes: Option<V2AchievementAttributes>,
    #[serde(default)]
    pub relationships: Option<V2AchievementRelationships>,
}

#[derive(Deserialize)]
pub(super) struct V2AchievementAttributes {
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default, deserialize_with = "lenient_i32")]
    pub points: Option<i32>,
    #[serde(rename = "badgeUrl", default)]
    pub badge_url: Option<String>,
    /// Fracción `0..=1` de jugadores que lo desbloquearon (no un porcentaje).
    #[serde(rename = "unlockPercentage", default, deserialize_with = "lenient_f64")]
    pub unlock_percentage: Option<f64>,
    #[serde(rename = "orderColumn", default, deserialize_with = "lenient_i32")]
    pub order_column: Option<i32>,
}

#[derive(Deserialize)]
pub(super) struct V2AchievementRelationships {
    #[serde(rename = "achievementSet", default)]
    achievement_set: Option<V2ToOne>,
}

impl V2AchievementDto {
    pub fn set_id(&self) -> Option<&str> {
        V2ToOne::id(self.relationships.as_ref()?.achievement_set.as_ref())
    }
}

#[derive(Deserialize)]
pub(super) struct V2PlayerAchievementSetDto {
    #[serde(default)]
    pub attributes: Option<V2PlayerAchievementSetAttributes>,
    #[serde(default)]
    relationships: Option<V2PlayerAchievementSetRelationships>,
}

#[derive(Deserialize)]
pub(super) struct V2PlayerAchievementSetAttributes {
    #[serde(
        rename = "achievementsUnlocked",
        default,
        deserialize_with = "lenient_i64"
    )]
    pub achievements_unlocked: Option<i64>,
    #[serde(rename = "completedAt", default)]
    pub completed_at: Option<String>,
    #[serde(rename = "completedHardcoreAt", default)]
    pub completed_hardcore_at: Option<String>,
}

#[derive(Deserialize)]
struct V2PlayerAchievementSetRelationships {
    #[serde(rename = "achievementSet", default)]
    achievement_set: Option<V2ToOne>,
}

impl V2PlayerAchievementSetDto {
    pub fn set_id(&self) -> Option<&str> {
        V2ToOne::id(self.relationships.as_ref()?.achievement_set.as_ref())
    }
}

#[derive(Deserialize)]
pub(super) struct V2PlayerAchievementDto {
    #[serde(default)]
    pub attributes: Option<V2PlayerAchievementAttributes>,
    #[serde(default)]
    relationships: Option<V2PlayerAchievementRelationships>,
}

#[derive(Deserialize)]
pub(super) struct V2PlayerAchievementAttributes {
    #[serde(rename = "unlockedAt", default)]
    pub unlocked_at: Option<String>,
    #[serde(rename = "unlockedHardcoreAt", default)]
    pub unlocked_hardcore_at: Option<String>,
}

#[derive(Deserialize)]
struct V2PlayerAchievementRelationships {
    #[serde(default)]
    achievement: Option<V2ToOne>,
}

impl V2PlayerAchievementDto {
    pub fn achievement_id(&self) -> Option<&str> {
        V2ToOne::id(self.relationships.as_ref()?.achievement.as_ref())
    }
}

pub(super) struct RaApi {
    http: ApiClient,
    username: String,
    api_key: String,
}

impl RaApi {
    pub fn new(http: ApiClient, username: &str, api_key: &str) -> Self {
        Self {
            http,
            username: username.into(),
            api_key: api_key.into(),
        }
    }

    pub async fn profile(&self) -> Result<RaProfileDto, ConnectorError> {
        let request = self.request("API_GetUserProfile.php");
        let body = self.fetch_text(request, true).await?;
        if body.trim().is_empty() {
            return Err(unauthorized());
        }
        let element: Value = decode_or_unexpected(RA_SERVICE, &body)?;
        if element.is_array() || element.as_object().is_some_and(|fields| fields.is_empty()) {
            return Err(unauthorized());
        }
        let JsonObject(profile) = decode_or_unexpected(RA_SERVICE, &body)?;
        Ok(profile)
    }

    pub async fn completion_page(
        &self,
        offset: usize,
    ) -> Result<RaCompletionPageDto, ConnectorError> {
        let request = self
            .request("API_GetUserCompletionProgress.php")
            .query("c", RA_PAGE_SIZE.to_string())
            .query("o", offset.to_string());
        let JsonObject(page) = self.get(request).await?;
        Ok(page)
    }

    pub async fn recently_played_page(
        &self,
        offset: usize,
    ) -> Result<Vec<RaRecentGameDto>, ConnectorError> {
        let request = self
            .request("API_GetUserRecentlyPlayedGames.php")
            .query("c", RA_RECENT_PAGE_SIZE.to_string())
            .query("o", offset.to_string());
        let page: Vec<JsonObject<_>> = self.get(request).await?;
        Ok(page.into_iter().map(|object| object.0).collect())
    }

    pub async fn game_progress(&self, game_id: &str) -> Result<RaGameProgressDto, ConnectorError> {
        let request = self
            .request("API_GetGameInfoAndUserProgress.php")
            .query("g", game_id)
            .query("a", "1");
        let JsonObject(progress) = self.get(request).await?;
        Ok(progress)
    }

    /// Conjuntos de logros del juego. Un 404 equivale a «sin subsets».
    pub async fn game_achievement_sets(
        &self,
        game_id: &str,
    ) -> Result<Vec<RaAchievementSet>, ConnectorError> {
        let request = self
            .request_v2(&["games", game_id])
            .query("include", "achievementSets");
        let Some(body) = self.fetch_v2(request).await? else {
            return Ok(Vec::new());
        };
        let document: V2GameDocument = decode_or_unexpected(RA_SERVICE, &body)?;
        Ok(document.into_sets())
    }

    /// Una página de todos los logros del juego (núcleo y subsets).
    pub async fn game_achievements_page(
        &self,
        game_id: &str,
        page: i64,
    ) -> Result<V2Page<V2AchievementDto>, ConnectorError> {
        let request = self
            .request_v2(&["achievements"])
            .query("filter[gameId]", game_id)
            .query("include", "achievementSet");
        self.get_v2_page(request, page).await
    }

    /// Una página del progreso del usuario en cada conjunto del juego.
    pub async fn user_player_achievement_sets_page(
        &self,
        game_id: &str,
        page: i64,
    ) -> Result<V2Page<V2PlayerAchievementSetDto>, ConnectorError> {
        let request = self
            .request_v2(&["users", &self.username, "player-achievement-sets"])
            .query("filter[gameId]", game_id);
        self.get_v2_page(request, page).await
    }

    /// Una página de los desbloqueos del usuario en un conjunto.
    /// Filtra por conjunto: el filtro por juego de RAWeb solo mira el juego heredado del logro.
    pub async fn user_player_achievements_page(
        &self,
        set_id: &str,
        page: i64,
    ) -> Result<V2Page<V2PlayerAchievementDto>, ConnectorError> {
        let request = self
            .request_v2(&["users", &self.username, "player-achievements"])
            .query("filter[achievementSetId]", set_id);
        self.get_v2_page(request, page).await
    }

    fn request_v2(&self, segments: &[&str]) -> HttpRequest {
        let url = url::Url::parse(RA_API_V2_BASE).ok().and_then(|mut url| {
            url.path_segments_mut()
                .ok()?
                .pop_if_empty()
                .extend(segments);
            Some(url)
        });
        // Sin URL válida, `ApiClient` responde con un error saneado.
        HttpRequest::get(url.as_ref().map_or("", url::Url::as_str))
            .header("X-API-Key", &self.api_key)
            .header("Accept", "application/vnd.api+json")
    }

    async fn get_v2_page<T: DeserializeOwned>(
        &self,
        request: HttpRequest,
        page: i64,
    ) -> Result<V2Page<T>, ConnectorError> {
        let request = request
            .query("page[size]", RA_V2_PAGE_SIZE.to_string())
            .query("page[number]", page.to_string());
        match self.fetch_v2(request).await? {
            Some(body) => decode_or_unexpected(RA_SERVICE, &body),
            None => Ok(V2Page::empty()),
        }
    }

    /// `None` ante un 404: el recurso no existe en la API v2 y no debe tumbar el juego base.
    async fn fetch_v2(&self, request: HttpRequest) -> Result<Option<String>, ConnectorError> {
        let response = self.http.send(RA_SERVICE, request).await?;
        match response.status {
            401 | 403 => Err(unauthorized()),
            404 => Ok(None),
            200..=299 => Ok(Some(response.body)),
            status => Err(ConnectorError::Unexpected(format!(
                "RetroAchievements respondió HTTP {status}"
            ))),
        }
    }

    fn request(&self, endpoint: &str) -> HttpRequest {
        HttpRequest::get(&format!("{RA_API_BASE}{endpoint}"))
            .query("u", &self.username)
            .query("y", &self.api_key)
    }

    async fn get<T: DeserializeOwned>(&self, request: HttpRequest) -> Result<T, ConnectorError> {
        let body = self.fetch_text(request, false).await?;
        decode_or_unexpected(RA_SERVICE, &body)
    }

    async fn fetch_text(
        &self,
        request: HttpRequest,
        not_found_is_unauthorized: bool,
    ) -> Result<String, ConnectorError> {
        let response = self.http.send(RA_SERVICE, request).await?;
        match response.status {
            401 | 403 => Err(unauthorized()),
            404 if not_found_is_unauthorized => Err(unauthorized()),
            200..=299 => Ok(response.body),
            status => Err(ConnectorError::Unexpected(format!(
                "RetroAchievements respondió HTTP {status}"
            ))),
        }
    }
}

pub(super) fn unauthorized() -> ConnectorError {
    ConnectorError::Unauthorized(RA_UNAUTHORIZED_MESSAGE.into())
}

#[cfg(test)]
mod api_messages {
    #![allow(clippy::unwrap_used)]

    use std::sync::Arc;

    use logros_http::testing::{MockReply, MockTransport};

    use super::*;

    #[tokio::test]
    async fn http500_message_is_exact_utf8() {
        let transport = MockTransport::new(|_| Ok(MockReply::new(500, "x")));
        let api = RaApi::new(ApiClient::new(Arc::new(transport)), "u", "k");
        let err = api.completion_page(0).await.err().unwrap();
        assert_eq!(
            err,
            ConnectorError::Unexpected("RetroAchievements respondió HTTP 500".into())
        );
        assert_eq!(err.to_string(), "RetroAchievements respondió HTTP 500");
    }
}
