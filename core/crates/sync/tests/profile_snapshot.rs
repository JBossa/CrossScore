#![allow(clippy::unwrap_used)]
//! Instantáneas de perfil generadas por el motor de sincronización
//! (port de `syncEngineSavesProfileSnapshotWithoutDuplicatesWhenUnchanged` en `StatsQueriesTest.kt`).

mod common;

use std::collections::BTreeMap;
use std::sync::Arc;
use std::sync::atomic::{AtomicI32, Ordering};

use async_trait::async_trait;
use common::{FakeClock, make_engine, new_store, ts};
use logros_http::Clock;
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, ConnectorError, Game,
    GameDetail, GameKey, GameSummary, Platform, PlatformConnector, Unlock,
};

#[tokio::test]
async fn sync_engine_saves_profile_snapshot_without_duplicates_when_unchanged() {
    let store = Arc::new(new_store());
    let t1_ms = 1_000_000;
    let t2_ms = 2_000_000;
    let t3_ms = 3_000_000;
    let clock = FakeClock::new(t1_ms);

    let game_key = GameKey {
        platform: Platform::Xbox,
        external_id: "x1".to_owned(),
    };
    let ach_key = AchievementKey {
        game: game_key.clone(),
        external_id: "a1".to_owned(),
    };
    let earned = Arc::new(AtomicI32::new(1));
    let gamerscore = Arc::new(AtomicI32::new(100));

    struct XboxConnector {
        game_key: GameKey,
        ach_key: AchievementKey,
        earned: Arc<AtomicI32>,
        gamerscore: Arc<AtomicI32>,
        clock: Arc<FakeClock>,
        t1_ms: i64,
    }

    #[async_trait]
    impl PlatformConnector for XboxConnector {
        fn platform(&self) -> Platform {
            Platform::Xbox
        }

        async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
            let mut native_stats = BTreeMap::new();
            native_stats.insert(
                "gamerscore".to_owned(),
                self.gamerscore.load(Ordering::SeqCst).to_string(),
            );
            Ok(Account {
                platform: Platform::Xbox,
                external_id: "u".to_owned(),
                username: "user".to_owned(),
                avatar_url: None,
                native_stats,
            })
        }

        async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
            Ok(vec![GameSummary {
                merged_external_ids: Vec::new(),
                metadata: None,
                game: Game {
                    key: self.game_key.clone(),
                    title: "Halo".to_owned(),
                    cover_url: None,
                    icon_url: None,
                    sub_platform: None,
                    last_played_at: None,
                    playtime_minutes: None,
                },
                earned: Some(self.earned.load(Ordering::SeqCst)),
                total: Some(2),
                last_activity_at: Some(ts(self.clock.now_millis())),
                ra_award: None,
            }])
        }

        async fn fetch_game_detail(&self, _game: &GameKey) -> Result<GameDetail, ConnectorError> {
            Ok(GameDetail {
                group_awards: Default::default(),
                metadata: None,
                game: Game {
                    key: self.game_key.clone(),
                    title: "Halo".to_owned(),
                    cover_url: None,
                    icon_url: None,
                    sub_platform: None,
                    last_played_at: None,
                    playtime_minutes: None,
                },
                groups: vec![AchievementGroup {
                    game: self.game_key.clone(),
                    group_id: BASE_GROUP_ID.to_owned(),
                    name: "Base".to_owned(),
                    is_base: true,
                }],
                achievements: vec![
                    Achievement {
                        key: self.ach_key.clone(),
                        group_id: BASE_GROUP_ID.to_owned(),
                        name: "Uno".to_owned(),
                        description: "d".to_owned(),
                        icon_url: None,
                        tier: None,
                        points: Some(100),
                        global_rarity_percent: None,
                        hidden: false,
                        display_order: 1,
                    },
                    Achievement {
                        key: AchievementKey {
                            game: self.game_key.clone(),
                            external_id: "a2".to_owned(),
                        },
                        group_id: BASE_GROUP_ID.to_owned(),
                        name: "Dos".to_owned(),
                        description: "d".to_owned(),
                        icon_url: None,
                        tier: None,
                        points: Some(100),
                        global_rarity_percent: None,
                        hidden: false,
                        display_order: 2,
                    },
                ],
                unlocks: vec![Unlock {
                    achievement: self.ach_key.clone(),
                    unlocked_at: ts(self.t1_ms),
                    hardcore_at: None,
                }],
            })
        }
    }

    let connector: Arc<dyn PlatformConnector> = Arc::new(XboxConnector {
        game_key,
        ach_key,
        earned,
        gamerscore: Arc::clone(&gamerscore),
        clock: Arc::clone(&clock),
        t1_ms,
    });

    let engine = make_engine(
        Arc::clone(&store) as _,
        vec![connector],
        Arc::clone(&clock) as _,
    );
    engine.sync_all().await;

    let first = store.profile_snapshots(Some(Platform::Xbox)).unwrap();
    assert_eq!(first.len(), 1);
    assert_eq!(first[0].games_count, 1);
    assert_eq!(first[0].completed_count, 0);
    assert_eq!(first[0].unlocks_count, 1);
    assert_eq!(first[0].mean_completion, Some(50.0));
    assert_eq!(first[0].native_points, Some(100));

    // Segunda sincronización sin cambios numéricos: no duplica la fila.
    clock.set_millis(t2_ms);
    engine.sync_all().await;
    assert_eq!(
        store.profile_snapshots(Some(Platform::Xbox)).unwrap().len(),
        1
    );

    // Cambio en gamerscore: guarda segunda instantánea.
    clock.set_millis(t3_ms);
    gamerscore.store(200, Ordering::SeqCst);
    engine.sync_all().await;
    let after = store.profile_snapshots(Some(Platform::Xbox)).unwrap();
    assert_eq!(after.len(), 2);
    assert_eq!(after[1].native_points, Some(200));
}
