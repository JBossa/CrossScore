use std::collections::HashMap;
use std::fmt;

use logros_http::json::{JsonObject, decode_or_unexpected, deserialize_lenient_bool, parse_long};
use logros_http::{ApiClient, HttpRequest};
use logros_model::ConnectorError;
use serde::Deserialize;
use serde_json::value::RawValue;

use crate::title_cleaner::normalize_for_match;

const SGDB_SERVICE: &str = "SteamGridDB";
const SGDB_BASE_URL: &str = "https://www.steamgriddb.com/api/v2";
const PORTRAIT_DIMENSIONS: &str = "600x900,342x482,660x930";
const HERO_DIMENSIONS: &str = "1920x620";
const LOGO_STYLES: &str = "official,white";

pub const SGDB_INVALID_KEY_MESSAGE: &str = "Clave de SteamGridDB inválida";

/// Imagen de SteamGridDB con su miniatura, si está disponible.
#[derive(Debug, PartialEq, Eq)]
pub struct SgdbImage {
    pub url: String,
    pub thumb_url: Option<String>,
}

/// Cliente de la API v2 de SteamGridDB.
pub struct SteamGridDbApi {
    http: ApiClient,
    api_key: String,
    base_url: String,
}

impl SteamGridDbApi {
    pub fn new(http: ApiClient, api_key: &str) -> Self {
        Self::with_base_url(http, api_key, SGDB_BASE_URL)
    }

    pub fn with_base_url(http: ApiClient, api_key: &str, base_url: &str) -> Self {
        Self {
            http,
            api_key: api_key.into(),
            base_url: base_url.into(),
        }
    }

    pub async fn game_id_for_steam_app(&self, app_id: &str) -> Result<Option<i64>, ConnectorError> {
        let request = self.request(&format!("/games/steam/{}", encode_path_part(app_id)));
        let Some(envelope) = self.envelope(request).await? else {
            return Ok(None);
        };
        Ok(envelope.single()?.and_then(|item| item.id))
    }

    /// Prefiere una coincidencia de nombre normalizado y recurre al primer resultado.
    pub async fn search_game_id(&self, term: &str) -> Result<Option<i64>, ConnectorError> {
        let request = self.request(&format!("/search/autocomplete/{}", encode_path_part(term)));
        let Some(envelope) = self.envelope(request).await? else {
            return Ok(None);
        };

        let wanted = normalize_for_match(term);
        let elements = envelope.elements()?;
        let exact_id = elements.iter().find_map(|element| {
            let item = SgdbItem::from(element).ok()?;
            item.name
                .filter(|name| normalize_for_match(name) == wanted)?;
            item.id
        });
        if exact_id.is_some() {
            return Ok(exact_id);
        }
        Ok(SgdbEnvelope::first(&elements)?.and_then(|item| item.id))
    }

    pub async fn portrait(&self, game_id: i64) -> Result<Option<SgdbImage>, ConnectorError> {
        let request = self
            .request(&format!("/grids/game/{game_id}"))
            .query("dimensions", PORTRAIT_DIMENSIONS);
        self.first_image(request).await
    }

    pub async fn hero_url(&self, game_id: i64) -> Result<Option<String>, ConnectorError> {
        let request = self
            .request(&format!("/heroes/game/{game_id}"))
            .query("dimensions", HERO_DIMENSIONS);
        Ok(self.first_image(request).await?.map(|image| image.url))
    }

    pub async fn logo_url(&self, game_id: i64) -> Result<Option<String>, ConnectorError> {
        let request = self
            .request(&format!("/logos/game/{game_id}"))
            .query("styles", LOGO_STYLES);
        Ok(self.first_image(request).await?.map(|image| image.url))
    }

    async fn first_image(&self, request: HttpRequest) -> Result<Option<SgdbImage>, ConnectorError> {
        let request = request
            .query("types", "static")
            .query("nsfw", "false")
            .query("humor", "false")
            .query("epilepsy", "false");
        let Some(envelope) = self.envelope(request).await? else {
            return Ok(None);
        };

        Ok(
            SgdbEnvelope::first(&envelope.elements()?)?.and_then(|item| {
                item.url.map(|url| SgdbImage {
                    url,
                    thumb_url: item.thumb,
                })
            }),
        )
    }

    fn request(&self, path: &str) -> HttpRequest {
        HttpRequest::get(&format!("{}{path}", self.base_url.trim_end_matches('/')))
            .header("Authorization", format!("Bearer {}", self.api_key))
    }

    async fn envelope(&self, request: HttpRequest) -> Result<Option<SgdbEnvelope>, ConnectorError> {
        let response = self.http.send(SGDB_SERVICE, request).await?;
        match response.status {
            200..=299 => {
                let JsonObject(envelope) =
                    decode_or_unexpected::<JsonObject<SgdbEnvelope>>(SGDB_SERVICE, &response.body)?;
                Ok(envelope.success.then_some(envelope))
            }
            404 => Ok(None),
            401 | 403 => Err(ConnectorError::Unauthorized(
                SGDB_INVALID_KEY_MESSAGE.into(),
            )),
            status => Err(ConnectorError::Unexpected(format!(
                "Respuesta inesperada de SteamGridDB ({status})"
            ))),
        }
    }
}

impl fmt::Display for SteamGridDbApi {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "SteamGridDbApi(baseUrl={})", self.base_url)
    }
}

impl fmt::Debug for SteamGridDbApi {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        fmt::Display::fmt(self, f)
    }
}

#[derive(Deserialize)]
struct SgdbEnvelope {
    #[serde(default, deserialize_with = "deserialize_lenient_bool")]
    success: bool,
    data: Option<Box<RawValue>>,
}

impl SgdbEnvelope {
    fn single(&self) -> Result<Option<SgdbItem>, ConnectorError> {
        let Some(data) = &self.data else {
            return Ok(None);
        };
        match data.get().as_bytes().first() {
            Some(b'{') => SgdbItem::from(data).map(Some),
            Some(b'[') if self.elements()?.is_empty() => Ok(None),
            _ => Err(unexpected_format()),
        }
    }

    /// Conserva los elementos sin interpretar hasta que se necesitan.
    fn elements(&self) -> Result<Vec<&RawValue>, ConnectorError> {
        match &self.data {
            None => Ok(Vec::new()),
            Some(data) => serde_json::from_str(data.get()).map_err(|_| unexpected_format()),
        }
    }

    fn first(elements: &[&RawValue]) -> Result<Option<SgdbItem>, ConnectorError> {
        elements
            .first()
            .map(|element| SgdbItem::from(element))
            .transpose()
    }
}

struct SgdbItem {
    id: Option<i64>,
    name: Option<String>,
    url: Option<String>,
    thumb: Option<String>,
}

impl SgdbItem {
    fn from(element: &RawValue) -> Result<Self, ConnectorError> {
        let fields: HashMap<String, &RawValue> =
            serde_json::from_str(element.get()).map_err(|_| unexpected_format())?;
        let field = |key| {
            fields
                .get(key)
                .copied()
                .filter(|value| value.get() != "null")
        };
        let id = field("id")
            .map(|value| parse_long(value.get()).ok_or_else(unexpected_format))
            .transpose()?;
        let string = |key| {
            field(key)
                .map(|value| serde_json::from_str(value.get()).map_err(|_| unexpected_format()))
                .transpose()
        };
        Ok(Self {
            id,
            name: string("name")?,
            url: string("url")?,
            thumb: string("thumb")?,
        })
    }
}

fn unexpected_format() -> ConnectorError {
    ConnectorError::Unexpected("Respuesta de SteamGridDB con un formato inesperado".into())
}

/// Equivale a encodeURLPathPart de Ktor, incluida la codificación del signo de porcentaje.
fn encode_path_part(part: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut encoded = String::with_capacity(part.len());
    for byte in part.bytes() {
        if byte.is_ascii_alphanumeric() || b":@!$&'()*+,;=-._~".contains(&byte) {
            encoded.push(char::from(byte));
        } else {
            encoded.push('%');
            encoded.push(char::from(HEX[usize::from(byte >> 4)]));
            encoded.push(char::from(HEX[usize::from(byte & 0x0F)]));
        }
    }
    encoded
}
