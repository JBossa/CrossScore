use std::collections::{HashMap, HashSet, hash_map::Entry};
use std::fmt;
use std::future::Future;
use std::sync::{Mutex, PoisonError};

use async_trait::async_trait;
use logros_http::ApiClient;
use logros_model::{
    Account, AchievementKey, ConnectorError, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector, RaAwardKind, RaGameAward,
};

use crate::api::{RA_RECENT_PAGE_SIZE, RA_V2_MAX_PAGES, RaApi, V2Page, unauthorized};
use crate::mapper::{
    RaSubset, derive_subset_award, is_subset_title, merge_subset_summary, normalize_subset_name,
    parse_ra_date, select_subsets, subset_group, subset_name, update_last_played,
};

/// Premios oficiales (API v1) de subsets: id del juego padre → nombre normalizado → premio.
type SubsetAwards = HashMap<i64, HashMap<String, RaGameAward>>;

/// Conector de RetroAchievements con cliente HTTP inyectado.
pub struct RetroAchievementsConnector {
    api: RaApi,
    /// Se rellena en `fetch_games` y se consulta en `fetch_game_detail`: conserva las
    /// maestrías revisadas que la API v2 ya no reflejaría como conjunto completado.
    subset_awards: Mutex<SubsetAwards>,
}

impl RetroAchievementsConnector {
    pub fn new(http: ApiClient, username: &str, api_key: &str) -> Self {
        Self {
            api: RaApi::new(http, username, api_key),
            subset_awards: Mutex::new(HashMap::new()),
        }
    }

    fn set_subset_awards(&self, awards: SubsetAwards) {
        *self
            .subset_awards
            .lock()
            .unwrap_or_else(PoisonError::into_inner) = awards;
    }

    fn cached_subset_award(&self, parent_id: i64, name: &str) -> Option<RaGameAward> {
        self.subset_awards
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .get(&parent_id)?
            .get(&normalize_subset_name(name))
            .cloned()
    }

    /// `None` si la respuesta es inesperada: el subset se conserva como juego independiente.
    async fn optional_progress(
        &self,
        game_id: i64,
    ) -> Result<Option<crate::api::RaGameProgressDto>, ConnectorError> {
        match self.api.game_progress(&game_id.to_string()).await {
            Ok(progress) => Ok(Some(progress)),
            Err(ConnectorError::Unexpected(_)) => Ok(None),
            Err(err) => Err(err),
        }
    }

    /// Funde los juegos «respaldo» de subsets en su juego padre (creándolo si hace falta).
    async fn fold_subsets(
        &self,
        mut games: Vec<GameSummary>,
        mut positions: HashMap<i64, usize>,
    ) -> Result<Vec<GameSummary>, ConnectorError> {
        let mut awards = SubsetAwards::new();
        let mut removed = HashSet::new();
        let subset_positions: Vec<usize> = games
            .iter()
            .enumerate()
            .filter(|(_, summary)| is_subset_title(&summary.game.title))
            .map(|(position, _)| position)
            .collect();
        for position in subset_positions {
            let Ok(id) = games[position].game.key.external_id.parse::<i64>() else {
                continue;
            };
            let Some(progress) = self.optional_progress(id).await? else {
                continue;
            };
            let Some(parent_id) = progress
                .parent_game_id
                .filter(|parent| *parent > 0 && *parent != id)
            else {
                continue;
            };
            let parent_position = match positions.get(&parent_id) {
                Some(&parent_position) => parent_position,
                None => {
                    let Some(parent) = self.optional_progress(parent_id).await? else {
                        continue;
                    };
                    positions.insert(parent_id, games.len());
                    games.push(parent.into_parent_summary(parent_id));
                    games.len() - 1
                }
            };
            if removed.contains(&parent_position) {
                continue;
            }
            let subset = games[position].clone();
            if let Some(name) = subset_name(&subset.game.title)
                && let Some(award) = subset.ra_award.clone().filter(|award| {
                    matches!(award.kind, RaAwardKind::Mastered | RaAwardKind::Completed)
                })
            {
                awards
                    .entry(parent_id)
                    .or_default()
                    .insert(normalize_subset_name(&name), award);
            }
            merge_subset_summary(&mut games[parent_position], &subset);
            removed.insert(position);
        }
        self.set_subset_awards(awards);
        Ok(games
            .into_iter()
            .enumerate()
            .filter(|(position, _)| !removed.contains(position))
            .map(|(_, summary)| summary)
            .collect())
    }

    /// Añade al detalle los grupos, logros, desbloqueos y premios de los subsets.
    async fn append_subsets(
        &self,
        detail: &mut GameDetail,
        key: &GameKey,
        game_id: i64,
        subsets: &[RaSubset],
    ) -> Result<(), ConnectorError> {
        let external_id = key.external_id.as_str();
        let subset_index: HashMap<&str, usize> = subsets
            .iter()
            .enumerate()
            .map(|(index, subset)| (subset.set_id.as_str(), index))
            .collect();

        let catalog = collect_pages(
            |page| self.api.game_achievements_page(external_id, page),
            |dto| Some(dto.id.clone()),
        )
        .await?;
        let mut known: HashSet<String> = detail
            .achievements
            .iter()
            .map(|achievement| achievement.key.external_id.clone())
            .collect();
        let mut per_subset = vec![Vec::new(); subsets.len()];
        let mut achievement_subset = HashMap::new();
        for dto in catalog {
            let Some(&index) = dto.set_id().and_then(|set| subset_index.get(set)) else {
                continue;
            };
            if !known.insert(dto.id.clone()) {
                continue;
            }
            achievement_subset.insert(dto.id.clone(), index);
            per_subset[index].push(dto.into_achievement(key, &subsets[index]));
        }

        let player_sets = collect_pages(
            |page| {
                self.api
                    .user_player_achievement_sets_page(external_id, page)
            },
            |dto| dto.set_id().map(str::to_owned),
        )
        .await?;
        let mut progress_by_set = HashMap::new();
        for dto in player_sets {
            if let (Some(set_id), Some(attributes)) =
                (dto.set_id().map(str::to_owned), dto.attributes)
            {
                progress_by_set.insert(set_id, attributes);
            }
        }

        let mut unlocked = HashSet::new();
        for (index, subset) in subsets.iter().enumerate() {
            detail.groups.push(subset_group(key, subset));
            let mut achievements = std::mem::take(&mut per_subset[index]);
            achievements.sort_by_key(|achievement| achievement.display_order);
            detail.achievements.extend(achievements);

            let progress = progress_by_set.get(&subset.set_id);
            let unlocked_count = progress
                .and_then(|attributes| attributes.achievements_unlocked)
                .unwrap_or(0);
            if unlocked_count > 0 {
                let unlocks = collect_pages(
                    |page| self.api.user_player_achievements_page(&subset.set_id, page),
                    |dto| dto.achievement_id().map(str::to_owned),
                )
                .await?;
                for dto in unlocks {
                    let Some(achievement_id) = dto.achievement_id().map(str::to_owned) else {
                        continue;
                    };
                    if achievement_subset.get(&achievement_id) != Some(&index)
                        || !unlocked.insert(achievement_id.clone())
                    {
                        continue;
                    }
                    detail.unlocks.push(dto.into_unlock(AchievementKey {
                        game: key.clone(),
                        external_id: achievement_id,
                    }));
                }
            }

            let award = self
                .cached_subset_award(game_id, &subset.name)
                .or_else(|| derive_subset_award(subset, progress));
            if let Some(award) = award {
                detail.group_awards.insert(subset.group_id.clone(), award);
            }
        }
        Ok(())
    }
}

/// Recorre las páginas de un recurso de la API v2 descartando repetidos y elementos sin clave.
/// Se detiene si una página no aporta nada nuevo (servidor que ignora `page[number]`).
async fn collect_pages<T, F, Fut>(
    mut fetch: F,
    key: impl Fn(&T) -> Option<String>,
) -> Result<Vec<T>, ConnectorError>
where
    F: FnMut(i64) -> Fut,
    Fut: Future<Output = Result<V2Page<T>, ConnectorError>>,
{
    let mut items = Vec::new();
    let mut seen = HashSet::new();
    for page_number in 1..=RA_V2_MAX_PAGES {
        let page = fetch(page_number).await?;
        let has_more = page.has_more();
        let mut fresh = false;
        for item in page.into_data() {
            if key(&item).is_some_and(|id| seen.insert(id)) {
                fresh = true;
                items.push(item);
            }
        }
        if !has_more || !fresh {
            break;
        }
    }
    Ok(items)
}

impl fmt::Debug for RetroAchievementsConnector {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RetroAchievementsConnector")
            .finish_non_exhaustive()
    }
}

#[async_trait]
impl PlatformConnector for RetroAchievementsConnector {
    fn platform(&self) -> Platform {
        Platform::RetroAchievements
    }

    fn detail_includes_metadata(&self) -> bool {
        true
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        let mut profile = self.api.profile().await?;
        let username = profile
            .user
            .take()
            .filter(|user| !user.trim().is_empty())
            .ok_or_else(unauthorized)?;
        Ok(profile.into_account(username))
    }

    /// Combina el progreso de compleción con los juegos recientes, que incluyen juegos sin desbloqueos.
    /// Los subsets con progreso se funden en su juego padre (ver `fold_subsets`).
    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        self.set_subset_awards(SubsetAwards::new());
        let mut games = Vec::new();
        let mut positions = HashMap::new();
        let mut offset = 0;
        loop {
            let page = self.api.completion_page(offset).await?;
            if page.results.is_empty() {
                break;
            }
            offset += page.results.len();
            for entry in page.results {
                let position = *positions.entry(entry.game_id).or_insert(games.len());
                if position == games.len() {
                    games.push(entry.into_summary());
                } else {
                    games[position] = entry.into_summary();
                }
            }
            if offset >= usize::try_from(page.total).unwrap_or_default() {
                break;
            }
        }

        offset = 0;
        let mut seen_recent = HashSet::new();
        loop {
            let page = self.api.recently_played_page(offset).await?;
            let seen_before = seen_recent.len();
            seen_recent.extend(page.iter().map(|recent| recent.game_id));
            // Si RA ignora el offset y repite una página, termina la paginación.
            if seen_recent.len() == seen_before {
                break;
            }
            let page_len = page.len();
            for recent in page {
                match positions.entry(recent.game_id) {
                    Entry::Occupied(position) => update_last_played(
                        &mut games[*position.get()],
                        parse_ra_date(recent.last_played.as_deref()),
                    ),
                    Entry::Vacant(position) => {
                        position.insert(games.len());
                        games.push(recent.into_summary());
                    }
                }
            }
            if page_len < RA_RECENT_PAGE_SIZE {
                break;
            }
            offset += page_len;
        }
        self.fold_subsets(games, positions).await
    }

    /// Detalle del conjunto base (API v1) más los subsets del juego (API v2).
    async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
        let mut detail = self
            .api
            .game_progress(&game.external_id)
            .await?
            .into_detail(game);
        let Ok(game_id) = game.external_id.parse::<i64>() else {
            return Ok(detail);
        };
        let sets = self.api.game_achievement_sets(&game.external_id).await?;
        let subsets = select_subsets(game_id, sets);
        if !subsets.is_empty() {
            self.append_subsets(&mut detail, game, game_id, &subsets)
                .await?;
        }
        Ok(detail)
    }
}
