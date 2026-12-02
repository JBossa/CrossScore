use logros_http::ApiClient;
use logros_model::ConnectorError;

use crate::api::{SteamApi, profile_not_found};

/// Acepta una URL de perfil, un SteamID64 o un nombre personalizado.
pub async fn resolve_steam_id(
    http: &ApiClient,
    api_key: &str,
    input: &str,
) -> Result<String, ConnectorError> {
    let trimmed = input.trim();
    if is_steam_id64(trimmed) {
        return Ok(trimmed.into());
    }
    let vanity =
        if trimmed.contains('/') || trimmed.to_ascii_lowercase().contains("steamcommunity.com") {
            let path = trimmed.split(['?', '#']).next().unwrap_or_default();
            let path = path
                .strip_prefix("https://")
                .or_else(|| path.strip_prefix("http://"))
                .unwrap_or(path);
            let mut segments = path
                .split('/')
                .filter(|segment| !segment.is_empty())
                .skip(1);
            let kind = segments.next().ok_or_else(profile_not_found)?;
            let value = segments.next().ok_or_else(profile_not_found)?;
            match kind.to_ascii_lowercase().as_str() {
                "profiles" if is_steam_id64(value) => return Ok(value.into()),
                "id" => value,
                _ => return Err(profile_not_found()),
            }
        } else {
            trimmed
        };
    if vanity.is_empty() {
        return Err(profile_not_found());
    }

    let resolved = SteamApi::new(http.clone(), api_key)
        .resolve_vanity(vanity)
        .await?;
    resolved
        .steamid
        .filter(|id| resolved.success == Some(1) && !id.trim().is_empty())
        .ok_or_else(profile_not_found)
}

fn is_steam_id64(input: &str) -> bool {
    input.strip_prefix("7656119").is_some_and(|suffix| {
        suffix.len() == 10 && suffix.bytes().all(|byte| byte.is_ascii_digit())
    })
}
