use std::collections::HashMap;

use logros_http::json::{
    JsonObject, decode_lenient_or_unexpected, deserialize_lenient_string, deserialize_objects,
    deserialize_optional_object, lenient_f64, lenient_i64,
};
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Deserializer};

use crate::borrowed::BorrowedProgress;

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
    #[serde(default, deserialize_with = "lenient_bool")]
    pub has_community_visible_stats: Option<bool>,
}

#[derive(Default, Deserialize)]
struct SteamRecentDto {
    #[serde(default, deserialize_with = "deserialize_optional_objects")]
    games: Option<Vec<SteamRecentGameDto>>,
}

#[derive(Deserialize)]
pub(super) struct SteamRecentGameDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    pub appid: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub name: Option<String>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub playtime_2weeks: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    pub playtime_forever: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    pub img_icon_url: Option<String>,
}

#[derive(Deserialize)]
struct SteamFriendsEnvelope {
    #[serde(default, deserialize_with = "deserialize_optional_object")]
    friendslist: Option<SteamFriendsDto>,
}

#[derive(Deserialize)]
struct SteamFriendsDto {
    #[serde(default, deserialize_with = "deserialize_objects")]
    friends: Vec<SteamFriendDto>,
}

#[derive(Deserialize)]
struct SteamFriendDto {
    #[serde(default, deserialize_with = "deserialize_lenient_string")]
    steamid: Option<String>,
}

#[derive(Default, Deserialize)]
struct SteamTopGamesDto {
    #[serde(default, deserialize_with = "deserialize_optional_objects")]
    games: Option<Vec<SteamTopGameDto>>,
}

#[derive(Deserialize)]
struct SteamTopGameDto {
    #[serde(default, deserialize_with = "lenient_i64")]
    appid: Option<i64>,
    #[serde(default, deserialize_with = "lenient_i64")]
    total_achievements: Option<i64>,
    #[serde(default, deserialize_with = "deserialize_optional_objects")]
    achievements: Option<Vec<SteamTopAchievementDto>>,
}

#[derive(Deserialize)]
struct SteamTopAchievementDto {}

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

fn lenient_bool<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<bool>, D::Error> {
    #[derive(Deserialize)]
    #[serde(untagged)]
    enum Valor {
        Booleano(bool),
        Entero(i64),
        Otro(serde::de::IgnoredAny),
    }

    Ok(match Valor::deserialize(deserializer)? {
        Valor::Booleano(valor) => Some(valor),
        Valor::Entero(0) => Some(false),
        Valor::Entero(1) => Some(true),
        _ => None,
    })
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
        let reply: SteamResponse<_> = self.get(request, Some(STEAM_INVALID_KEY_MESSAGE)).await?;
        Ok(reply.response)
    }

    pub async fn player_summary(
        &self,
        steam_id: &str,
    ) -> Result<Option<SteamPlayerDto>, ConnectorError> {
        let request = self
            .request("ISteamUser/GetPlayerSummaries/v2/")
            .query("steamids", steam_id);
        let reply: SteamResponse<SteamPlayersDto> =
            self.get(request, Some(STEAM_INVALID_KEY_MESSAGE)).await?;
        Ok(reply.response.players.into_iter().next())
    }

    pub async fn badges(&self, steam_id: &str) -> Result<SteamBadgesDto, ConnectorError> {
        let request = self
            .request("IPlayerService/GetBadges/v1/")
            .query("steamid", steam_id);
        let reply: SteamResponse<_> = self.get(request, None).await?;
        Ok(reply.response)
    }

    pub async fn equipped_items(&self, steam_id: &str) -> Result<SteamItemsDto, ConnectorError> {
        let request = self
            .request("IPlayerService/GetProfileItemsEquipped/v1/")
            .query("steamid", steam_id);
        let reply: SteamResponse<_> = self.get(request, None).await?;
        Ok(reply.response)
    }

    pub async fn recently_played(
        &self,
        steam_id: &str,
    ) -> Result<Vec<SteamRecentGameDto>, ConnectorError> {
        let request = self
            .request("IPlayerService/GetRecentlyPlayedGames/v1/")
            .query("steamid", steam_id);
        // Endpoint accesorio: un 401/403 no significa perfil privado (eso lo decide GetOwnedGames).
        let reply: SteamResponse<SteamRecentDto> = self.get(request, None).await?;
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
        let reply: SteamResponse<SteamOwnedDto> = self.get(request, None).await?;
        let owned = reply.response;
        if owned.games.is_none() && owned.game_count.is_none() {
            return Err(private_profile());
        }
        Ok(owned.games.unwrap_or_default())
    }

    pub(super) async fn friend_ids(&self, steam_id: &str) -> Result<Vec<String>, ConnectorError> {
        let request = self
            .request("ISteamUser/GetFriendList/v1/")
            .query("steamid", steam_id)
            .query("relationship", "friend");
        let reply: SteamFriendsEnvelope = self.get(request, Some(STEAM_PRIVATE_MESSAGE)).await?;
        Ok(reply
            .friendslist
            .into_iter()
            .flat_map(|lista| lista.friends)
            .filter_map(|amigo| amigo.steamid)
            .collect())
    }

    pub(super) async fn top_achievements(
        &self,
        steam_id: &str,
        app_ids: &[i64],
    ) -> Result<HashMap<i64, BorrowedProgress>, ConnectorError> {
        let mut progreso = HashMap::new();
        for lote in app_ids.chunks(100) {
            let mut request = self
                .request("IPlayerService/GetTopAchievementsForGames/v1/")
                .query("steamid", steam_id)
                .query("max_achievements", "10000");
            for (indice, app_id) in lote.iter().enumerate() {
                request = request.query(format!("appids[{indice}]"), app_id.to_string());
            }
            let reply: SteamResponse<SteamTopGamesDto> = self.get(request, None).await?;
            progreso.extend(
                reply
                    .response
                    .games
                    .unwrap_or_default()
                    .into_iter()
                    .filter_map(|juego| {
                        let app_id = juego.appid?;
                        let total = juego.total_achievements.filter(|&total| total > 0)?;
                        let desbloqueados = juego.achievements.as_ref().map_or(0, Vec::len);
                        Some((
                            app_id,
                            BorrowedProgress {
                                earned: i32::try_from(desbloqueados).unwrap_or(i32::MAX),
                                total: i32::try_from(total).unwrap_or(i32::MAX),
                            },
                        ))
                    }),
            );
        }
        Ok(progreso)
    }

    pub async fn schema(&self, app_id: &str) -> Result<SteamSchemaGameDto, ConnectorError> {
        let request = self
            .request("ISteamUserStats/GetSchemaForGame/v2/")
            .query("appid", app_id)
            .query("l", "spanish");
        let reply: SteamSchemaEnvelope = self.get(request, None).await?;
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
            // Steam responde 403 «Profile is not public» a algunos juegos prestados aunque el
            // perfil sea público. GetOwnedGames ya detecta el perfil privado antes de pedir
            // detalles, así que aquí es un fallo de este juego: se omite y no tumba Steam.
            status @ (401 | 403) => Err(unexpected_status(status)),
            status if reply.body.to_ascii_lowercase().contains("not public") => {
                Err(unexpected_status(status))
            }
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
        let reply: SteamPercentagesEnvelope = self.get(request, None).await?;
        Ok(reply.achievementpercentages.achievements)
    }

    fn request(&self, endpoint: &str) -> HttpRequest {
        HttpRequest::get(&format!("{STEAM_API_BASE}{endpoint}"))
            .header("x-webapi-key", &self.api_key)
    }

    async fn get<T: DeserializeOwned>(
        &self,
        request: HttpRequest,
        mensaje_no_autorizado: Option<&str>,
    ) -> Result<T, ConnectorError> {
        let reply = self.http.send(STEAM_SERVICE, request).await?;
        match reply.status {
            401 | 403 => Err(mensaje_no_autorizado
                .map(|mensaje| ConnectorError::Unauthorized(mensaje.into()))
                .unwrap_or_else(|| unexpected_status(reply.status))),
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

#[cfg(test)]
#[path = "api/pruebas_prestados.rs"]
mod pruebas_prestados;
