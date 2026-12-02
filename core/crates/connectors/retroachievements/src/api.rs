use std::collections::HashMap;
use std::fmt;
use std::marker::PhantomData;

use logros_http::json::decode_or_unexpected;
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;
use serde::de::{
    self, DeserializeOwned, IgnoredAny, MapAccess, SeqAccess, Visitor, value::MapAccessDeserializer,
};
use serde::{Deserialize, Deserializer};
use serde_json::Value;

const RA_API_BASE: &str = "https://retroachievements.org/API/";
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
    #[serde(rename = "NumDistinctPlayers", default)]
    pub num_distinct_players: i32,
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

// Serde admite arreglos posicionales para structs. Estas respuestas de RA requieren objetos.
struct JsonObject<T>(T);

impl<'de, T: Deserialize<'de>> Deserialize<'de> for JsonObject<T> {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct ObjectVisitor<T>(PhantomData<T>);

        impl<'de, T: Deserialize<'de>> Visitor<'de> for ObjectVisitor<T> {
            type Value = JsonObject<T>;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("un objeto JSON")
            }

            fn visit_map<M: MapAccess<'de>>(self, map: M) -> Result<Self::Value, M::Error> {
                T::deserialize(MapAccessDeserializer::new(map)).map(JsonObject)
            }
        }

        deserializer.deserialize_map(ObjectVisitor(PhantomData))
    }
}

fn deserialize_objects<'de, D, T>(deserializer: D) -> Result<Vec<T>, D::Error>
where
    D: Deserializer<'de>,
    T: Deserialize<'de>,
{
    let objects = Vec::<JsonObject<T>>::deserialize(deserializer)?;
    Ok(objects.into_iter().map(|object| object.0).collect())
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
