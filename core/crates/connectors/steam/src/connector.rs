use std::collections::btree_map::Entry;
use std::collections::{BTreeMap, BTreeSet, HashMap, HashSet};
use std::fmt;
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use async_trait::async_trait;
use logros_http::{ApiClient, Clock};
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};

use crate::api::{SteamApi, private_profile, profile_not_found};
use crate::borrowed::{BorrowedCache, BorrowedGame, BorrowedProgress, SteamBorrowedStore};
use crate::mapper::{borrowed_summary, build_steam_detail};

pub const BORROWED_RESCAN_MS: i64 = 86_400_000;

struct Prestamos {
    almacen: Arc<dyn SteamBorrowedStore>,
    reloj: Arc<dyn Clock>,
}

/// Conector de Steam con cliente HTTP inyectado.
pub struct SteamConnector {
    api: SteamApi,
    steam_id: String,
    titles: Mutex<HashMap<String, String>>,
    prestamos: Option<Prestamos>,
}

impl SteamConnector {
    pub fn new(http: ApiClient, steam_id: &str, api_key: &str) -> Self {
        Self {
            api: SteamApi::new(http, api_key),
            steam_id: steam_id.into(),
            titles: Mutex::default(),
            prestamos: None,
        }
    }

    pub fn with_borrowed(self, store: Arc<dyn SteamBorrowedStore>, clock: Arc<dyn Clock>) -> Self {
        Self {
            prestamos: Some(Prestamos {
                almacen: store,
                reloj: clock,
            }),
            ..self
        }
    }

    /// Devuelve los candidatos y si el recorrido quedó completo. Un amigo privado se salta,
    /// pero un fallo de red o de límite deja el recorrido pendiente para la próxima vez.
    async fn candidatos_de_amigos(
        &self,
        propios: &HashSet<i64>,
    ) -> Result<(BTreeMap<i64, BorrowedGame>, bool), ConnectorError> {
        let mut candidatos = BTreeMap::new();
        let mut completo = true;
        for amigo in self.api.friend_ids(&self.steam_id).await? {
            let biblioteca = match self.api.owned_games(&amigo).await {
                Ok(biblioteca) => biblioteca,
                Err(ConnectorError::Network(_) | ConnectorError::RateLimited { .. }) => {
                    completo = false;
                    continue;
                }
                Err(_) => continue,
            };
            for juego in biblioteca {
                let Some(app_id) = juego.appid else { continue };
                if juego.has_community_visible_stats == Some(true) && !propios.contains(&app_id) {
                    sumar_prestado(
                        &mut candidatos,
                        BorrowedGame {
                            app_id,
                            name: juego.name,
                            icon_hash: juego.img_icon_url,
                        },
                    );
                }
            }
        }
        Ok((candidatos, completo))
    }

    async fn consultar_prestados(
        &self,
        prestamos: &Prestamos,
        propios: &HashSet<i64>,
        extras: &mut BTreeMap<i64, BorrowedGame>,
    ) -> Result<HashMap<i64, BorrowedProgress>, ConnectorError> {
        let cache = prestamos
            .almacen
            .load()
            .await
            .filter(|cache| cache.steam_id == self.steam_id);
        let ahora = prestamos.reloj.now_millis();
        let ultimo_recorrido = cache.as_ref().and_then(|cache| cache.scanned_at_ms);
        let toca_recorrer = ultimo_recorrido
            .is_none_or(|ultimo| ahora.saturating_sub(ultimo) >= BORROWED_RESCAN_MS);
        let mut consultar: BTreeSet<_> = extras.keys().copied().collect();
        for juego in cache.into_iter().flat_map(|cache| cache.games) {
            if !propios.contains(&juego.app_id) {
                consultar.insert(juego.app_id);
                sumar_prestado(extras, juego);
            }
        }

        // Si la lista de amigos falla, se consultan igual los recientes y la caché,
        // y el recorrido queda pendiente para la próxima sincronización.
        let (candidatos, recorrido_completo) = if toca_recorrer {
            self.candidatos_de_amigos(propios)
                .await
                .unwrap_or((BTreeMap::new(), false))
        } else {
            (BTreeMap::new(), false)
        };
        consultar.extend(candidatos.keys().copied());
        let consultar: Vec<_> = consultar.into_iter().collect();
        // La consulta en lote es accesoria: cualquier fallo conserva la caché sin tocarla.
        let Ok(progreso) = self.api.top_achievements(&self.steam_id, &consultar).await else {
            return Ok(HashMap::new());
        };

        for (app_id, candidato) in candidatos {
            if progreso
                .get(&app_id)
                .is_some_and(|logros| logros.earned > 0)
            {
                sumar_prestado(extras, candidato);
            }
        }
        prestamos
            .almacen
            .save(BorrowedCache {
                steam_id: self.steam_id.clone(),
                scanned_at_ms: if recorrido_completo {
                    Some(ahora)
                } else {
                    ultimo_recorrido
                },
                games: extras.values().cloned().collect(),
            })
            .await;
        Ok(progreso)
    }
}

fn sumar_prestado(juegos: &mut BTreeMap<i64, BorrowedGame>, mut juego: BorrowedGame) {
    juego.name = juego.name.filter(|nombre| !nombre.trim().is_empty());
    juego.icon_hash = juego.icon_hash.filter(|icono| !icono.trim().is_empty());
    match juegos.entry(juego.app_id) {
        Entry::Vacant(entrada) => {
            entrada.insert(juego);
        }
        Entry::Occupied(mut entrada) => {
            let existente = entrada.get_mut();
            existente.name = existente.name.take().or(juego.name);
            existente.icon_hash = existente.icon_hash.take().or(juego.icon_hash);
        }
    }
}

impl fmt::Debug for SteamConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SteamConnector").finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for SteamConnector {
    fn platform(&self) -> Platform {
        Platform::Steam
    }

    fn detail_pacing(&self) -> Duration {
        Duration::from_millis(200)
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let player = self
            .api
            .player_summary(&self.steam_id)
            .await?
            .ok_or_else(profile_not_found)?;
        if player.communityvisibilitystate != Some(3) {
            return Err(private_profile());
        }
        let badges = optional(self.api.badges(&self.steam_id).await)?;
        let items = optional(self.api.equipped_items(&self.steam_id).await)?;
        let recent = optional(self.api.recently_played(&self.steam_id).await)?;
        Ok(player.into_account(&self.steam_id, badges, items, recent.unwrap_or_default()))
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        let biblioteca = self.api.owned_games(&self.steam_id).await?;
        let mut summaries: Vec<_> = biblioteca
            .into_iter()
            .filter(|game| {
                game.playtime_forever.unwrap_or_default() > 0
                    || game.rtime_last_played.unwrap_or_default() > 0
            })
            .filter_map(|game| game.into_summary())
            .collect();
        // Solo cuentan como propios los jugados: uno comprado sin jugar pero con logros
        // (p. ej. prestado antes) sigue entrando como prestado.
        let propios: HashSet<i64> = summaries
            .iter()
            .filter_map(|summary| summary.game.key.external_id.parse().ok())
            .collect();

        let recientes = self
            .api
            .recently_played(&self.steam_id)
            .await
            .unwrap_or_default();
        let mut extras = BTreeMap::new();
        let mut minutos = HashMap::new();
        for juego in recientes {
            let Some(app_id) = juego.appid.filter(|id| !propios.contains(id)) else {
                continue;
            };
            sumar_prestado(
                &mut extras,
                BorrowedGame {
                    app_id,
                    name: juego.name,
                    icon_hash: juego.img_icon_url,
                },
            );
            if let Some(duracion) = juego.playtime_forever {
                minutos.insert(app_id, duracion);
            }
        }
        let progreso = match &self.prestamos {
            Some(prestamos) => {
                self.consultar_prestados(prestamos, &propios, &mut extras)
                    .await?
            }
            None => HashMap::new(),
        };
        summaries.extend(extras.into_values().map(|juego| {
            borrowed_summary(
                juego.app_id,
                juego.name,
                juego.icon_hash,
                minutos.get(&juego.app_id).copied(),
                progreso.get(&juego.app_id).copied(),
            )
        }));

        let titles = summaries
            .iter()
            .map(|summary| {
                (
                    summary.game.key.external_id.clone(),
                    summary.game.title.clone(),
                )
            })
            .collect();
        *self.titles.lock().unwrap_or_else(PoisonError::into_inner) = titles;
        Ok(summaries)
    }

    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let app_id = &game.external_id;
        let schema = self.api.schema(app_id).await?;
        let (stats, percents) = if schema
            .available_game_stats
            .as_ref()
            .is_none_or(|stats| stats.achievements.is_empty())
        {
            // Sin logros, el esquema basta para construir el detalle.
            (None, Vec::new())
        } else {
            let stats = self.api.player_achievements(&self.steam_id, app_id).await?;
            let percents = match self.api.global_percentages(app_id).await {
                Ok(percents) => percents,
                Err(ConnectorError::Unexpected(_)) => Vec::new(),
                Err(error) => return Err(error),
            };
            (stats, percents)
        };
        let cached_title = self
            .titles
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .get(app_id)
            .cloned();
        let title = cached_title
            .or_else(|| {
                stats
                    .as_ref()?
                    .game_name
                    .clone()
                    .filter(|name| !name.trim().is_empty())
            })
            .or_else(|| {
                schema
                    .game_name
                    .clone()
                    .filter(|name| !name.trim().is_empty())
            })
            .unwrap_or_else(|| app_id.clone());
        Ok(build_steam_detail(game, title, schema, stats, percents))
    }
}

/// Los datos accesorios pueden faltar. La cancelación descarta el future.
fn optional<T>(result: Result<T, ConnectorError>) -> Result<Option<T>, ConnectorError> {
    match result {
        Ok(value) => Ok(Some(value)),
        Err(error @ ConnectorError::Unauthorized(_)) => Err(error),
        Err(_) => Ok(None),
    }
}
