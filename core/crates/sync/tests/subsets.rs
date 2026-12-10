#![allow(clippy::unwrap_used)]
//! El motor guarda los subsets de RA fundidos en su juego padre: borra la fila
//! independiente del subset y persiste los premios por grupo.

mod common;

use std::collections::BTreeMap;
use std::sync::Arc;

use async_trait::async_trait;
use common::{FakeClock, game, make_engine, new_store, ts};
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, ConnectorError,
    GameDetail, GameKey, GameSummary, Platform, PlatformConnector, RaAwardKind, RaGameAward,
    Unlock,
};
use logros_store::{GameDetailWrite, Store};

const PARENT: &str = "515";
const SUBSET: &str = "28036";

fn ra_key(id: &str) -> GameKey {
    GameKey {
        platform: Platform::RetroAchievements,
        external_id: id.into(),
    }
}

fn achievement(key: &GameKey, id: &str, group_id: &str) -> Achievement {
    Achievement {
        key: AchievementKey {
            game: key.clone(),
            external_id: id.into(),
        },
        group_id: group_id.into(),
        name: id.into(),
        description: String::new(),
        icon_url: None,
        tier: None,
        points: Some(5),
        global_rarity_percent: None,
        hidden: false,
        display_order: 0,
    }
}

fn group(key: &GameKey, id: &str, is_base: bool) -> AchievementGroup {
    AchievementGroup {
        game: key.clone(),
        group_id: id.into(),
        name: id.into(),
        is_base,
    }
}

fn mastered() -> RaGameAward {
    RaGameAward {
        kind: RaAwardKind::Mastered,
        at: ts(4_000),
    }
}

struct RaConnector;

#[async_trait]
impl PlatformConnector for RaConnector {
    fn platform(&self) -> Platform {
        Platform::RetroAchievements
    }

    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        Ok(Account {
            platform: Platform::RetroAchievements,
            external_id: "u".into(),
            username: "user".into(),
            avatar_url: None,
            native_stats: BTreeMap::new(),
        })
    }

    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        Ok(vec![GameSummary {
            game: game(Platform::RetroAchievements, PARENT),
            metadata: None,
            earned: Some(2),
            total: Some(3),
            last_activity_at: Some(ts(5_000)),
            ra_award: None,
            merged_external_ids: vec![SUBSET.into()],
        }])
    }

    async fn fetch_game_detail(&self, key: &GameKey) -> Result<GameDetail, ConnectorError> {
        Ok(GameDetail {
            game: game(Platform::RetroAchievements, &key.external_id),
            metadata: None,
            groups: vec![group(key, BASE_GROUP_ID, true), group(key, "set:21", false)],
            achievements: vec![
                achievement(key, "1", BASE_GROUP_ID),
                achievement(key, "2", "set:21"),
                achievement(key, "3", "set:21"),
            ],
            unlocks: ["1", "2"]
                .into_iter()
                .map(|id| Unlock {
                    achievement: AchievementKey {
                        game: key.clone(),
                        external_id: id.into(),
                    },
                    unlocked_at: ts(3_000),
                    hardcore_at: None,
                })
                .collect(),
            group_awards: BTreeMap::from([("set:21".to_owned(), mastered())]),
        })
    }
}

fn seed_standalone_subset(store: &Store) {
    let key = ra_key(SUBSET);
    store
        .save_game_summary(
            &game(Platform::RetroAchievements, SUBSET),
            Some(&mastered()),
            None,
            None,
        )
        .unwrap();
    store
        .save_game_detail(&GameDetailWrite {
            game: &game(Platform::RetroAchievements, SUBSET),
            metadata: None,
            groups: &[group(&key, BASE_GROUP_ID, true)],
            achievements: &[achievement(&key, "2", BASE_GROUP_ID)],
            unlocks: &[],
            synced_at: ts(1_000),
            activity_at: None,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

#[tokio::test]
async fn sync_replaces_standalone_subset_with_parent_group() {
    let store = Arc::new(new_store());
    seed_standalone_subset(&store);
    let clock = FakeClock::new(10_000);
    let engine = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::new(RaConnector) as Arc<dyn PlatformConnector>],
        Arc::clone(&clock) as _,
    );
    engine.sync_all().await;

    let list = store.game_list().unwrap();
    assert_eq!(list.len(), 1);
    let parent = &list[0];
    assert_eq!(parent.game.key, ra_key(PARENT));
    assert_eq!(parent.subset_ra_awards, [mastered()]);
    assert_eq!(parent.dlc_groups, 1);
    assert_eq!(store.game_detail(&ra_key(SUBSET)).unwrap(), None);

    let detail = store.game_detail(&ra_key(PARENT)).unwrap().unwrap();
    assert_eq!(
        detail.group_awards,
        BTreeMap::from([("set:21".to_owned(), mastered())])
    );
    assert_eq!(detail.unlocks.len(), 2);
    // Ningún logro del subset independiente sobrevive.
    let stats = store.database_stats().unwrap();
    assert_eq!((stats.games_total, stats.achievements_total), (1, 3));
}
