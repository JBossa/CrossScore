use logros_http::json::{
    JsonObject, decode_lenient_or_unexpected, deserialize_lenient_string, deserialize_objects,
    deserialize_optional_object, lenient_f64, lenient_i64,
};
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Deserializer};

const STEAM_API_BASE: &str = "https://api.steampowered.com/";
const STEAM_SERVICE: &str = "Steam";

pub const STEAM_INVALID_KEY_MESSAGE: &str = "Clave de Steam Web API inválida";
pub const STEAM_NOT_FOUND_MESSAGE: &str = "No encontramos ese perfil de Steam";
pub const STEAM_PRIVATE_MESSAGE: &str = "Tu perfil de Steam es privado. En Steam → Editar perfil → Privacidad, pon «Detalles de juego» en Público.";

#[derive(Deserialize)]
#[serde(bound(deserialize = "T: Deserialize<'de> + Default"))]
struct SteamResponse<T> {
    #[serde(default, deserialize_with = "deserialize_object")]
    response: T,
}

#[derive(Default, Deserialize)]
pub(super) struct SteamResolveDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub steamid: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub success: Option<i64>,
}

#[derive(Default, Deserialize)]
struct SteamPlayersDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    players: Vec<SteamPlayerDto>,
}

#[derive(Deserialize)]
pub(super) struct SteamPlayerDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub steamid: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub communityvisibilitystate: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub personaname: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub avatarfull: Option<String>,
}

#[derive(Default, Deserialize)]
pub(super) struct SteamBadgesDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub badges: Vec<SteamBadgeDto>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub player_xp: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub player_level: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub player_xp_needed_to_level_up: Option<i64>,
}

#[derive(Deserialize)]
pub(super) struct SteamBadgeDto {
    #[serde(rename = "badgeid", default, deserialize_with = "lenient_i64")]
    _badge_id: Option<i64>,
}

#[derive(Default, Deserialize)]
pub(super) struct SteamItemsDto {
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub profile_background: Option<SteamBackgroundDto>,
}

#[derive(Deserialize)]
pub(super) struct SteamBackgroundDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub image_large: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub movie_webm: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub movie_mp4: Option<String>,
}

#[derive(Default, Deserialize)]
struct SteamOwnedDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    game_count: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_optional_objects")]
    games: Option<Vec<SteamOwnedGameDto>>,
}

#[derive(Deserialize)]
pub(super) struct SteamOwnedGameDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    pub appid: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub name: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub playtime_forever: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub rtime_last_played: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub img_icon_url: Option<String>,
}

#[derive(Default, Deserialize)]
struct SteamRecentDto {
    #[serde(default, deserialize_with = "deserialize_optional_objects")]
    games: Option<Vec<SteamRecentGameDto>>,
}

#[derive(Deserialize)]
pub(super) struct SteamRecentGameDto {
    #[serde(rename = "appid", default, deserialize_with = "lenient_i64")]
    _app_id: Option<i64>,
    #[serde(
        rename = "name",
        default,
        deserialize_with = "deserialize_lenient_string"
    )]
    _name: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub playtime_2weeks: Option<i64>,
}

#[derive(Deserialize)]
struct SteamSchemaEnvelope {
    #[serde(default, deserialize_with = "deserialize_object")]
    game: SteamSchemaGameDto,
}

#[derive(Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct SteamSchemaGameDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub game_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    pub available_game_stats: Option<SteamSchemaStatsDto>,
}

#[derive(Deserialize)]
pub(super) struct SteamSchemaStatsDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub achievements: Vec<SteamSchemaAchievementDto>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct SteamSchemaAchievementDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub display_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub description: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub hidden: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub icon: Option<String>,
}

#[derive(Deserialize)]
struct SteamPlayerStatsEnvelope {
    #[serde(default, deserialize_with = "deserialize_object")]
    playerstats: SteamPlayerStatsDto,
}

#[derive(Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct SteamPlayerStatsDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub game_name: Option<String>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    error: Option<String>,
    #[serde(default, deserialize_with = "deserialize_objects")]
    pub achievements: Vec<SteamPlayerAchievementDto>,
}

#[derive(Deserialize)]
pub(super) struct SteamPlayerAchievementDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub apiname: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub achieved: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub unlocktime: Option<i64>,
}

#[derive(Deserialize)]
struct SteamPercentagesEnvelope {
    #[serde(default, deserialize_with = "deserialize_object")]
    achievementpercentages: SteamPercentagesDto,
}

#[derive(Default, Deserialize)]
struct SteamPercentagesDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    achievements: Vec<SteamPercentDto>,
}

#[derive(Deserialize)]
pub(super) struct SteamPercentDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub name: Option<String>,
    #[serde(default, deserialize_with = "lenient_f64")]
    pub percent: Option<f64>,
}

fn deserialize_object<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<T, D::Error> {
    JsonObject::<T>::deserialize(deserializer).map(|object| object.0)
}

fn deserialize_optional_objects<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<Option<Vec<T>>, D::Error> {
    let objects = Option::<Vec<JsonObject<T>>>::deserialize(deserializer)?;
    Ok(objects.map(|objects| objects.into_iter().map(|object| object.0).collect()))
}

pub(super) struct SteamApi {
    http: ApiClient,
    api_key: String,
}

impl SteamApi {
    pub fn new(http: ApiClient, api_key: &str) -> Self {
        Self {
            http,
            api_key: api_key.into(),
        }
    }

    pub async fn resolve_vanity(&self, vanity: &str) -> Result<SteamResolveDto, ConnectorError> {
        let request = self
            .request("ISteamUser/ResolveVanityURL/v1/")
            .query("vanityurl", vanity);
        let reply: SteamResponse<_> = self.get(request, true).await?;
        Ok(reply.response)
    }

    pub async fn player_summary(
        &self,
        steam_id: &str,
    ) -> Result<Option<SteamPlayerDto>, ConnectorError> {
        let request = self
            .request("ISteamUser/GetPlayerSummaries/v2/")
            .query("steamids", steam_id);
        let reply: SteamResponse<SteamPlayersDto> = self.get(request, true).await?;
        Ok(reply.response.players.into_iter().next())
    }

    pub async fn badges(&self, steam_id: &str) -> Result<SteamBadgesDto, ConnectorError> {
        let request = self
            .request("IPlayerService/GetBadges/v1/")
            .query("steamid", steam_id);
        let reply: SteamResponse<_> = self.get(request, false).await?;
        Ok(reply.response)
    }

    pub async fn equipped_items(&self, steam_id: &str) -> Result<SteamItemsDto, ConnectorError> {
        let request = self
            .request("IPlayerService/GetProfileItemsEquipped/v1/")
            .query("steamid", steam_id);
        let reply: SteamResponse<_> = self.get(request, false).await?;
        Ok(reply.response)
    }

    pub async fn recently_played(
        &self,
        steam_id: &str,
    ) -> Result<Vec<SteamRecentGameDto>, ConnectorError> {
        let request = self
            .request("IPlayerService/GetRecentlyPlayedGames/v1/")
            .query("steamid", steam_id);
        let reply: SteamResponse<SteamRecentDto> = self.get(request, false).await?;
        Ok(reply.response.games.unwrap_or_default())
    }

    pub async fn owned_games(
        &self,
        steam_id: &str,
    ) -> Result<Vec<SteamOwnedGameDto>, ConnectorError> {
        let request = self
            .request("IPlayerService/GetOwnedGames/v1/")
            .query("steamid", steam_id)
            .query("include_appinfo", "1")
            .query("include_played_free_games", "1");
        let reply: SteamResponse<SteamOwnedDto> = self.get(request, false).await?;
        let owned = reply.response;
        if owned.games.is_none() && owned.game_count.is_none() {
            return Err(private_profile());
        }
        Ok(owned.games.unwrap_or_default())
    }

    pub async fn schema(&self, app_id: &str) -> Result<SteamSchemaGameDto, ConnectorError> {
        let request = self
            .request("ISteamUserStats/GetSchemaForGame/v2/")
            .query("appid", app_id)
            .query("l", "spanish");
        let reply: SteamSchemaEnvelope = self.get(request, false).await?;
        Ok(reply.game)
    }

    pub async fn player_achievements(
        &self,
        steam_id: &str,
        app_id: &str,
    ) -> Result<Option<SteamPlayerStatsDto>, ConnectorError> {
        let request = self
            .request("ISteamUserStats/GetPlayerAchievements/v1/")
            .query("steamid", steam_id)
            .query("appid", app_id);
        let reply = self.http.send(STEAM_SERVICE, request).await?;
        match reply.status {
            200..=299 => {
                let stats: SteamPlayerStatsEnvelope = decode(&reply.body)?;
                Ok(Some(stats.playerstats))
            }
            401 | 403 => Err(private_profile()),
            _ if reply.body.to_ascii_lowercase().contains("not public") => Err(private_profile()),
            400 if has_no_stats_error(&reply.body) => Ok(None),
            status => Err(unexpected_status(status)),
        }
    }

    pub async fn global_percentages(
        &self,
        app_id: &str,
    ) -> Result<Vec<SteamPercentDto>, ConnectorError> {
        let request = self
            .request("ISteamUserStats/GetGlobalAchievementPercentagesForApp/v2/")
            .query("gameid", app_id);
        let reply: SteamPercentagesEnvelope = self.get(request, false).await?;
        Ok(reply.achievementpercentages.achievements)
    }

    fn request(&self, endpoint: &str) -> HttpRequest {
        HttpRequest::get(&format!("{STEAM_API_BASE}{endpoint}"))
            .header("x-webapi-key", &self.api_key)
    }

    async fn get<T: DeserializeOwned>(
        &self,
        request: HttpRequest,
        auth_is_key: bool,
    ) -> Result<T, ConnectorError> {
        let reply = self.http.send(STEAM_SERVICE, request).await?;
        match reply.status {
            401 | 403 if auth_is_key => Err(ConnectorError::Unauthorized(
                STEAM_INVALID_KEY_MESSAGE.into(),
            )),
            200..=299 => decode(&reply.body),
            status => Err(unexpected_status(status)),
        }
    }
}

fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ConnectorError> {
    decode_lenient_or_unexpected::<JsonObject<T>>(STEAM_SERVICE, body).map(|object| object.0)
}

fn has_no_stats_error(body: &str) -> bool {
    match decode::<SteamPlayerStatsEnvelope>(body) {
        Ok(reply) => reply
            .playerstats
            .error
            .is_some_and(|error| error.to_ascii_lowercase().contains("no stats")),
        Err(_) => body.to_ascii_lowercase().contains("no stats"),
    }
}

fn unexpected_status(status: u16) -> ConnectorError {
    ConnectorError::Unexpected(format!("Steam respondió HTTP {status}"))
}

pub(super) fn private_profile() -> ConnectorError {
    ConnectorError::Unauthorized(STEAM_PRIVATE_MESSAGE.into())
}

pub(super) fn profile_not_found() -> ConnectorError {
    ConnectorError::Unauthorized(STEAM_NOT_FOUND_MESSAGE.into())
}
