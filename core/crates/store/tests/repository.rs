#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::collections::{BTreeMap, BTreeSet};

use chrono::{DateTime, Utc};
use logros_model::{
    Account, Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameArt, GameKey,
    Platform, Progress, RaAwardKind, RaGameAward, Tier, Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};
use logros_store::{
    ChangeTopic, DatabaseStats, DetailState, GameDetailWrite, GameSummaryRow, Store, SyncError,
    SyncErrorKind,
};
use rusqlite::Connection;
use tempfile::tempdir;

fn ts(ms: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp_millis(ms).unwrap()
}

fn t1() -> Timestamp {
    ts(1_000_000)
}
fn t2() -> Timestamp {
    ts(2_000_000)
}
fn t3() -> Timestamp {
    ts(3_000_000)
}

fn key(id: &str, platform: Platform) -> GameKey {
    GameKey {
        platform,
        external_id: id.into(),
    }
}

fn ra_key(id: &str) -> GameKey {
    key(id, Platform::RetroAchievements)
}

fn game_from_key(key: &GameKey) -> Game {
    Game {
        key: key.clone(),
        title: format!("Game {}", key.external_id),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn ra_game(id: &str) -> Game {
    game_from_key(&ra_key(id))
}

fn ach(game: &GameKey, id: &str, tier: Option<Tier>, group_id: &str) -> Achievement {
    Achievement {
        key: AchievementKey {
            game: game.clone(),
            external_id: id.into(),
        },
        group_id: group_id.into(),
        name: format!("A{id}"),
        description: "d".into(),
        icon_url: None,
        tier,
        points: None,
        global_rarity_percent: None,
        hidden: false,
        display_order: id.parse().unwrap_or(0),
    }
}

fn account(platform: Platform, id: &str) -> Account {
    Account {
        platform,
        external_id: id.into(),
        username: format!("user-{id}"),
        avatar_url: None,
        native_stats: BTreeMap::new(),
    }
}

fn seed_detail(
    store: &Store,
    game_key: &GameKey,
    total: usize,
    earned: usize,
    activity_at: Option<Timestamp>,
) {
    let groups = vec![AchievementGroup {
        game: game_key.clone(),
        group_id: BASE_GROUP_ID.into(),
        name: "Base".into(),
        is_base: true,
    }];
    let achs: Vec<Achievement> = (1..=total)
        .map(|i| ach(game_key, &i.to_string(), None, BASE_GROUP_ID))
        .collect();
    let unlocks: Vec<Unlock> = achs
        .iter()
        .take(earned)
        .map(|a| Unlock {
            achievement: a.key.clone(),
            unlocked_at: t1(),
            hardcore_at: None,
        })
        .collect();
    let g = game_from_key(game_key);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &g,
            groups: &groups,
            achievements: &achs,
            unlocks: &unlocks,
            synced_at: t2(),
            activity_at,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

#[test]
fn title_whitespace_is_cleaned_on_save() {
    // Caso real de PSN: "Overcooked! All You Can Eat" llega con un salto de línea al final.
    let store = Store::open_in_memory().unwrap();
    let k = key("1", Platform::Psn);
    let mut g1 = game_from_key(&k);
    g1.title = "Overcooked! All You Can Eat\n".into();
    store
        .save_game_summary(&g1, None, Some(t1()), None)
        .unwrap();
    assert_eq!(
        store.games(None, None).unwrap()[0].game.title,
        "Overcooked! All You Can Eat"
    );

    let mut g2 = game_from_key(&k);
    g2.title = "  Mafia:\r\n The\tOld   Country ".into();
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &g2,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    assert_eq!(
        store.games(None, None).unwrap()[0].game.title,
        "Mafia: The Old Country"
    );
}

#[test]
fn save_detail_twice_does_not_duplicate() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    seed_detail(&store, &g, 3, 2, Some(t1()));
    seed_detail(&store, &g, 3, 2, Some(t1()));
    let games = store.games(None, None).unwrap();
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].base, Progress::new(2, 3));
}

#[test]
fn progress_counts_unlocks() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    seed_detail(&store, &ra_key("1"), 3, 2, Some(t1()));
    assert_eq!(
        store.games(None, None).unwrap()[0].base,
        Progress::new(2, 3)
    );
}

#[test]
fn game_without_detail_has_empty_progress() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    let games = store.games(None, None).unwrap();
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].base, Progress::new(0, 0));
    assert!(!games[0].platinum_earned);
}

#[test]
fn ordered_by_last_activity() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("a"), None, Some(t1()), None)
        .unwrap();
    store
        .save_game_summary(&ra_game("b"), None, Some(t3()), None)
        .unwrap();
    store
        .save_game_summary(&ra_game("c"), None, Some(t2()), None)
        .unwrap();
    let ids: Vec<String> = store
        .games(None, None)
        .unwrap()
        .into_iter()
        .map(|g| g.game.key.external_id)
        .collect();
    assert_eq!(ids, vec!["b", "c", "a"]);

    let limited: Vec<String> = store
        .games(None, Some(1))
        .unwrap()
        .into_iter()
        .map(|g| g.game.key.external_id)
        .collect();
    assert_eq!(limited, vec!["b"]);
}

#[test]
fn filters_by_platform() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("a"), None, Some(t1()), None)
        .unwrap();
    store
        .save_game_summary(
            &game_from_key(&key("b", Platform::Steam)),
            None,
            Some(t2()),
            None,
        )
        .unwrap();
    let ra: Vec<String> = store
        .games(Some(Platform::RetroAchievements), None)
        .unwrap()
        .into_iter()
        .map(|g| g.game.key.external_id)
        .collect();
    assert_eq!(ra, vec!["a"]);
    assert_eq!(store.games(None, None).unwrap().len(), 2);
}

#[test]
fn summary_does_not_wipe_detail() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    seed_detail(&store, &g, 3, 2, Some(t1()));

    let mut updated = ra_game("1");
    updated.title = "New".into();
    let award = RaGameAward {
        kind: RaAwardKind::Mastered,
        at: t3(),
    };
    store
        .save_game_summary(&updated, Some(&award), Some(t3()), None)
        .unwrap();

    let r = &store.games(None, None).unwrap()[0];
    assert_eq!(r.base, Progress::new(2, 3));
    assert_eq!(r.game.title, "New");
    assert_eq!(r.ra_award, Some(award));
    assert_eq!(r.last_activity_at, Some(t3()));
    assert_eq!(store.detail_synced_at(&g).unwrap(), Some(t2()));
}

#[test]
fn stored_last_activity_reflects_detail_save_not_summary() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    assert_eq!(store.stored_last_activity(&g).unwrap(), None);
    assert_eq!(store.detail_synced_at(&g).unwrap(), None);
    seed_detail(&store, &g, 1, 0, Some(t1()));
    store
        .save_game_summary(&ra_game("1"), None, Some(t2()), None)
        .unwrap();
    assert_eq!(store.stored_last_activity(&g).unwrap(), Some(t1()));
}

#[test]
fn platinum_earned_when_platinum_unlocked() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    let a = ach(&g, "1", Some(Tier::Platinum), BASE_GROUP_ID);
    let b = ach(&g, "2", Some(Tier::Bronze), BASE_GROUP_ID);
    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[AchievementGroup {
                game: g.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Base".into(),
                is_base: true,
            }],
            achievements: &[a.clone(), b],
            unlocks: &[Unlock {
                achievement: a.key,
                unlocked_at: t1(),
                hardcore_at: Some(t1()),
            }],
            synced_at: t2(),
            activity_at: None,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    assert!(store.games(None, None).unwrap()[0].platinum_earned);
}

#[test]
fn only_base_group_counts_for_base_progress() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), None)
        .unwrap();
    let base = ach(&g, "1", None, BASE_GROUP_ID);
    let dlc = ach(&g, "2", None, "dlc1");
    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[
                AchievementGroup {
                    game: g.clone(),
                    group_id: BASE_GROUP_ID.into(),
                    name: "Base".into(),
                    is_base: true,
                },
                AchievementGroup {
                    game: g.clone(),
                    group_id: "dlc1".into(),
                    name: "DLC".into(),
                    is_base: false,
                },
            ],
            achievements: &[base, dlc.clone()],
            unlocks: &[Unlock {
                achievement: dlc.key,
                unlocked_at: t1(),
                hardcore_at: None,
            }],
            synced_at: t2(),
            activity_at: None,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    assert_eq!(
        store.games(None, None).unwrap()[0].base,
        Progress::new(0, 1)
    );
}

#[test]
fn game_without_detail_falls_back_to_summary_counts() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(4, 10)))
        .unwrap();
    assert_eq!(
        store.games(None, None).unwrap()[0].base,
        Progress::new(4, 10)
    );
}

#[test]
fn detail_counts_win_once_detail_is_synced() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(2, 3)))
        .unwrap();
    seed_detail(&store, &g, 3, 1, Some(t1()));
    assert_eq!(
        store.games(None, None).unwrap()[0].base,
        Progress::new(1, 3)
    );
}

#[test]
fn stored_detail_counts_reflect_detail_save_not_summary() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(1, 3)))
        .unwrap();
    assert_eq!(store.stored_detail_counts(&g).unwrap(), None);

    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: Some(Progress::new(1, 3)),
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(2, 5)))
        .unwrap();
    assert_eq!(
        store.stored_detail_counts(&g).unwrap(),
        Some(Progress::new(1, 3))
    );
}

#[test]
fn summary_without_award_clears_stored_award() {
    let store = Store::open_in_memory().unwrap();
    let award = RaGameAward {
        kind: RaAwardKind::Mastered,
        at: t1(),
    };
    store
        .save_game_summary(&ra_game("1"), Some(&award), Some(t1()), None)
        .unwrap();
    assert_eq!(store.games(None, None).unwrap()[0].ra_award, Some(award));

    store
        .save_game_summary(&ra_game("1"), None, Some(t2()), None)
        .unwrap();
    assert_eq!(store.games(None, None).unwrap()[0].ra_award, None);
}

#[test]
fn detail_persists_cover_and_metadata() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    let mut summary_game = ra_game("1");
    summary_game.icon_url = Some("icon".into());
    store
        .save_game_summary(&summary_game, None, Some(t1()), None)
        .unwrap();

    let mut detail_game = game_from_key(&g);
    detail_game.title = "Detalle".into();
    detail_game.cover_url = Some("cover".into());
    detail_game.sub_platform = Some("SNES".into());
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &detail_game,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let r = &store.games(None, None).unwrap()[0].game;
    assert_eq!(r.title, "Detalle");
    assert_eq!(r.cover_url.as_deref(), Some("cover"));
    assert_eq!(r.icon_url.as_deref(), Some("icon"));
    assert_eq!(r.sub_platform.as_deref(), Some("SNES"));
}

#[test]
fn summary_null_metadata_does_not_erase_known_values() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    let full = Game {
        key: g.clone(),
        title: "Game 1".into(),
        cover_url: Some("cover".into()),
        icon_url: Some("icon".into()),
        sub_platform: Some("SNES".into()),
        last_played_at: Some(t1()),
        playtime_minutes: Some(90),
    };
    store
        .save_game_summary(&full, None, Some(t1()), None)
        .unwrap();
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &full,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let mut minimal = game_from_key(&g);
    minimal.title = "Nuevo".into();
    store
        .save_game_summary(&minimal, None, Some(t3()), None)
        .unwrap();

    let r = &store.games(None, None).unwrap()[0].game;
    let mut expected = full;
    expected.title = "Nuevo".into();
    assert_eq!(*r, expected);
}

#[test]
fn detail_without_summary_inserts_game_row() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("9");
    seed_detail(&store, &g, 2, 1, Some(t1()));
    let r = &store.games(None, None).unwrap()[0];
    assert_eq!(r.game.title, "Game 9");
    assert_eq!(r.base, Progress::new(1, 2));
    assert_eq!(store.detail_synced_at(&g).unwrap(), Some(t2()));
}

#[test]
fn accounts_and_sync_state() {
    let store = Store::open_in_memory().unwrap();
    let mut acc = Account {
        platform: Platform::Steam,
        external_id: "7".into(),
        username: "bob".into(),
        avatar_url: None,
        native_stats: BTreeMap::from([("level".into(), "10".into())]),
    };
    store.upsert_account(&acc).unwrap();
    acc.username = "bob2".into();
    store.upsert_account(&acc).unwrap();
    assert_eq!(store.accounts().unwrap(), vec![acc]);
    assert_eq!(store.sync_state(Platform::Steam).unwrap(), None);
    store.set_sync_state(Platform::Steam, t1()).unwrap();
    store.set_sync_state(Platform::Steam, t2()).unwrap();
    assert_eq!(store.sync_state(Platform::Steam).unwrap(), Some(t2()));
}

#[test]
fn summaries_batch_saves_all_in_one_call() {
    let store = Store::open_in_memory().unwrap();
    let rows: Vec<GameSummaryRow> = (1..=500)
        .map(|i| GameSummaryRow {
            metadata: None,
            game: ra_game(&i.to_string()),
            ra_award: None,
            last_activity_at: Some(t1()),
            counts: Some(Progress::new(1, 2)),
            merged_external_ids: Vec::new(),
        })
        .collect();
    store.save_game_summaries(&rows).unwrap();
    assert_eq!(store.games(None, None).unwrap().len(), 500);
}

#[test]
fn detail_states_returns_stored_detail_info() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(2, 3)))
        .unwrap();
    store
        .save_game_summary(&ra_game("2"), None, Some(t1()), Some(Progress::new(0, 5)))
        .unwrap();
    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[AchievementGroup {
                game: g.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Base".into(),
                is_base: true,
            }],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: Some(Progress::new(2, 3)),
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let states = store.detail_states(Platform::RetroAchievements).unwrap();
    assert_eq!(
        states.get(&g),
        Some(&DetailState {
            has_metadata: false,
            synced_at: Some(t2()),
            activity_at: Some(t3()),
            counts: Some(Progress::new(2, 3)),
            earned: Some(2),
        })
    );
    assert_eq!(states.get(&ra_key("2")).and_then(|s| s.synced_at), None);
    assert_eq!(states.len(), 2);
}

#[test]
fn detail_earned_is_stored_when_summary_total_is_unknown() {
    // Xbox: titlehub da total 0 con logros ganados -> earned conocido, total desconocido (R7).
    let store = Store::open_in_memory().unwrap();
    let g1 = key("1", Platform::Xbox);
    let game1 = game_from_key(&g1);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game1,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: None,
            summary_earned: Some(4),
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    let states = store.detail_states(Platform::Xbox).unwrap();
    let s1 = states.get(&g1).unwrap();
    assert_eq!(s1.earned, Some(4));
    assert_eq!(s1.counts, None);
    assert_eq!(store.stored_detail_counts(&g1).unwrap(), None);

    // Con ambos contadores conocidos, earned es el del Progress.
    let g2 = key("2", Platform::Xbox);
    let game2 = game_from_key(&g2);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game2,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: Some(Progress::new(2, 5)),
            summary_earned: Some(99),
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    assert_eq!(
        store.detail_states(Platform::Xbox).unwrap()[&g2].earned,
        Some(2)
    );

    // Sin contadores (Steam), earned queda nulo.
    let g3 = key("3", Platform::Xbox);
    let game3 = game_from_key(&g3);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game3,
            groups: &[],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    assert_eq!(
        store.detail_states(Platform::Xbox).unwrap()[&g3].earned,
        None
    );
}

#[test]
fn null_summary_counts_do_not_erase_detail_counts() {
    let store = Store::open_in_memory().unwrap();
    let g = ra_key("1");
    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[AchievementGroup {
                game: g.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Base".into(),
                is_base: true,
            }],
            achievements: &[],
            unlocks: &[],
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: Some(Progress::new(2, 3)),
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    store
        .save_game_summaries(&[GameSummaryRow {
            metadata: None,
            game: ra_game("1"),
            ra_award: None,
            last_activity_at: Some(t3()),
            counts: None,
            merged_external_ids: Vec::new(),
        }])
        .unwrap();
    assert_eq!(
        store.stored_detail_counts(&g).unwrap(),
        Some(Progress::new(2, 3))
    );
    assert_eq!(
        store
            .detail_states(Platform::RetroAchievements)
            .unwrap()
            .get(&g)
            .and_then(|s| s.counts),
        Some(Progress::new(2, 3))
    );
}

#[test]
fn null_summary_counts_keep_known_summary_counts() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summaries(&[GameSummaryRow {
            metadata: None,
            game: ra_game("1"),
            ra_award: None,
            last_activity_at: Some(t1()),
            counts: Some(Progress::new(2, 3)),
            merged_external_ids: Vec::new(),
        }])
        .unwrap();
    store
        .save_game_summaries(&[GameSummaryRow {
            metadata: None,
            game: ra_game("1"),
            ra_award: None,
            last_activity_at: Some(t2()),
            counts: None,
            merged_external_ids: Vec::new(),
        }])
        .unwrap();
    // Sin detalle, base muestra los contadores del resumen.
    assert_eq!(
        store.games(None, None).unwrap()[0].base,
        Progress::new(2, 3)
    );
}

#[test]
fn sync_errors_round_trip() {
    let store = Store::open_in_memory().unwrap();
    let err = SyncError {
        kind: SyncErrorKind::Unauthorized,
        message: Some("clave invalida".into()),
        at: t1(),
    };
    store.set_sync_error(Platform::Steam, &err).unwrap();
    assert_eq!(
        store.sync_errors().unwrap(),
        BTreeMap::from([(Platform::Steam, err)])
    );
    store.clear_sync_error(Platform::Steam).unwrap();
    assert!(store.sync_errors().unwrap().is_empty());
}

#[test]
fn only_one_account_per_platform() {
    let store = Store::open_in_memory().unwrap();
    store
        .upsert_account(&account(Platform::Steam, "JBoss"))
        .unwrap();
    store
        .upsert_account(&account(Platform::Steam, "01HZZZZZZZZZZZZZZZZZZZZZZZ"))
        .unwrap();
    store
        .upsert_account(&account(Platform::RetroAchievements, "ra"))
        .unwrap();
    let accounts = store.accounts().unwrap();
    assert_eq!(accounts.len(), 2);
    assert_eq!(
        store
            .account_of(Platform::Steam)
            .unwrap()
            .map(|a| a.external_id),
        Some("01HZZZZZZZZZZZZZZZZZZZZZZZ".into())
    );
    assert_eq!(store.account_of(Platform::Psn).unwrap(), None);
}

#[test]
fn clear_platform_removes_only_that_platform() {
    let dir = tempdir().unwrap();
    let db_path = dir.path().join("clear-platform.db");
    let store = Store::open(&db_path).unwrap();

    for p in [Platform::RetroAchievements, Platform::Steam] {
        let g = key("1", p);
        let game = game_from_key(&g);
        let a = ach(&g, "a", None, BASE_GROUP_ID);
        store.upsert_account(&account(p, "u")).unwrap();
        store
            .save_game_summary(
                &game,
                Some(&RaGameAward {
                    kind: RaAwardKind::Mastered,
                    at: t1(),
                }),
                Some(t1()),
                Some(Progress::new(1, 1)),
            )
            .unwrap();
        store
            .save_game_detail(&GameDetailWrite {
                metadata: None,
                game: &game,
                groups: &[AchievementGroup {
                    game: g.clone(),
                    group_id: BASE_GROUP_ID.into(),
                    name: "Base".into(),
                    is_base: true,
                }],
                achievements: std::slice::from_ref(&a),
                unlocks: &[Unlock {
                    achievement: a.key.clone(),
                    unlocked_at: t1(),
                    hardcore_at: None,
                }],
                synced_at: t2(),
                activity_at: Some(t1()),
                summary_counts: Some(Progress::new(1, 1)),
                summary_earned: None,
                group_awards: &BTreeMap::new(),
            })
            .unwrap();
        store.set_sync_state(p, t1()).unwrap();
        store
            .set_sync_error(
                p,
                &SyncError {
                    kind: SyncErrorKind::Network,
                    message: None,
                    at: t1(),
                },
            )
            .unwrap();
    }

    let inspect = Connection::open(&db_path).unwrap();
    let rows = |table: &str, p: Platform| -> i64 {
        inspect
            .query_row(
                &format!("SELECT COUNT(*) FROM {table} WHERE platform = ?1"),
                [p.as_str()],
                |r| r.get(0),
            )
            .unwrap()
    };

    let tables = [
        "account",
        "game",
        "achievement_group",
        "achievement",
        "unlock",
        "ra_award",
        "sync_state",
        "sync_error",
    ];
    for table in tables {
        assert_eq!(rows(table, Platform::Steam), 1, "antes: {table} STEAM");
    }

    store.clear_platform(Platform::Steam).unwrap();

    for table in tables {
        assert_eq!(rows(table, Platform::Steam), 0, "despues: {table} STEAM");
        assert_eq!(
            rows(table, Platform::RetroAchievements),
            1,
            "despues: {table} RA"
        );
    }

    assert!(store.games(Some(Platform::Steam), None).unwrap().is_empty());
    assert_eq!(store.account_of(Platform::Steam).unwrap(), None);
    assert_eq!(store.sync_state(Platform::Steam).unwrap(), None);
    let err_keys: BTreeSet<Platform> = store.sync_errors().unwrap().keys().copied().collect();
    assert_eq!(err_keys, BTreeSet::from([Platform::RetroAchievements]));

    let ra = &store
        .games(Some(Platform::RetroAchievements), None)
        .unwrap()[0];
    assert_eq!(ra.base, Progress::new(1, 1));
    assert!(ra.ra_award.is_some());
    assert!(
        store
            .account_of(Platform::RetroAchievements)
            .unwrap()
            .is_some()
    );
    assert_eq!(
        store.sync_state(Platform::RetroAchievements).unwrap(),
        Some(t1())
    );
}

#[test]
fn game_list_counts_base_dlc_tiers_and_dates() {
    let store = Store::open_in_memory().unwrap();
    let k = key("1", Platform::Psn);
    let groups = vec![
        AchievementGroup {
            game: k.clone(),
            group_id: "001".into(),
            name: "DLC".into(),
            is_base: false,
        },
        AchievementGroup {
            game: k.clone(),
            group_id: BASE_GROUP_ID.into(),
            name: "Base".into(),
            is_base: true,
        },
    ];
    let achs = vec![
        ach(&k, "1", Some(Tier::Platinum), BASE_GROUP_ID),
        ach(&k, "2", Some(Tier::Gold), BASE_GROUP_ID),
        ach(&k, "3", Some(Tier::Bronze), BASE_GROUP_ID),
        ach(&k, "4", None, BASE_GROUP_ID),
        ach(&k, "d1", Some(Tier::Bronze), "001"),
        ach(&k, "d2", Some(Tier::Silver), "001"),
    ];
    let unlocks = vec![
        Unlock {
            achievement: achs[0].key.clone(),
            unlocked_at: t3(),
            hardcore_at: None,
        },
        Unlock {
            achievement: achs[1].key.clone(),
            unlocked_at: t2(),
            hardcore_at: None,
        },
        Unlock {
            achievement: achs[3].key.clone(),
            unlocked_at: UNKNOWN_UNLOCK_TIME,
            hardcore_at: None,
        },
        Unlock {
            achievement: achs[4].key.clone(),
            unlocked_at: t1(),
            hardcore_at: None,
        },
    ];
    let game = game_from_key(&k);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &groups,
            achievements: &achs,
            unlocks: &unlocks,
            synced_at: t2(),
            activity_at: Some(t3()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let e = &store.game_list().unwrap()[0];
    assert!(e.has_detail);
    assert_eq!(e.base, Progress::new(3, 4));
    assert_eq!(e.dlc, Progress::new(1, 2));
    assert_eq!(e.dlc_groups, 1);
    assert_eq!(
        e.earned_by_tier,
        BTreeMap::from([(Tier::Platinum, 1), (Tier::Gold, 1)])
    );
    assert_eq!(e.platinum_at, Some(t3()));
    assert_eq!(e.first_unlock_at, Some(t1()));
    assert_eq!(e.last_base_unlock_at, Some(t3()));

    let grupos = store.game_group_progress().unwrap();
    assert_eq!(grupos.len(), 2);
    assert_eq!(grupos[0].group_id, BASE_GROUP_ID);
    assert!(grupos[0].is_base);
    assert_eq!(grupos[0].progress, Progress::new(3, 4));
    assert_eq!(grupos[1].group_id, "001");
    assert!(!grupos[1].is_base);
    assert_eq!(grupos[1].progress, Progress::new(1, 2));
}

#[test]
fn game_list_reports_last_unlock_across_groups() {
    let store = Store::open_in_memory().unwrap();
    let juego_con_dlc = key("1", Platform::Psn);
    let juego_sin_fecha = key("2", Platform::Psn);

    for (juego, logros) in [
        (
            &juego_con_dlc,
            &[
                (BASE_GROUP_ID, ts(1_000)),
                (BASE_GROUP_ID, ts(2_000)),
                ("001", ts(5_000)),
                ("001", UNKNOWN_UNLOCK_TIME),
            ][..],
        ),
        (
            &juego_sin_fecha,
            &[(BASE_GROUP_ID, UNKNOWN_UNLOCK_TIME)][..],
        ),
    ] {
        let grupos: Vec<_> = logros
            .iter()
            .map(|(grupo, _)| *grupo)
            .collect::<BTreeSet<_>>()
            .into_iter()
            .map(|grupo| AchievementGroup {
                game: juego.clone(),
                group_id: grupo.into(),
                name: grupo.into(),
                is_base: grupo == BASE_GROUP_ID,
            })
            .collect();
        let (logros, desbloqueos): (Vec<_>, Vec<_>) = logros
            .iter()
            .enumerate()
            .map(|(indice, (grupo, fecha))| {
                let logro = ach(juego, &indice.to_string(), None, grupo);
                let desbloqueo = Unlock {
                    achievement: logro.key.clone(),
                    unlocked_at: *fecha,
                    hardcore_at: None,
                };
                (logro, desbloqueo)
            })
            .unzip();
        store
            .save_game_detail(&GameDetailWrite {
                metadata: None,
                game: &game_from_key(juego),
                groups: &grupos,
                achievements: &logros,
                unlocks: &desbloqueos,
                synced_at: t2(),
                activity_at: None,
                summary_counts: None,
                summary_earned: None,
                group_awards: &BTreeMap::new(),
            })
            .unwrap();
    }

    let listado = store.game_list().unwrap();
    let con_dlc = listado
        .iter()
        .find(|fila| fila.game.key == juego_con_dlc)
        .unwrap();
    assert_eq!(con_dlc.last_base_unlock_at, Some(ts(2_000)));
    assert_eq!(con_dlc.last_unlock_at, Some(ts(5_000)));

    let sin_fecha = listado
        .iter()
        .find(|fila| fila.game.key == juego_sin_fecha)
        .unwrap();
    assert_eq!(sin_fecha.last_unlock_at, None);
}

#[test]
fn game_list_points_only_when_achievements_have_points() {
    let store = Store::open_in_memory().unwrap();
    let x = key("x", Platform::Xbox);
    let s = key("s", Platform::Steam);
    let base_group = |g: &GameKey| {
        vec![AchievementGroup {
            game: g.clone(),
            group_id: BASE_GROUP_ID.into(),
            name: "Base".into(),
            is_base: true,
        }]
    };

    let mut xa1 = ach(&x, "1", None, BASE_GROUP_ID);
    xa1.points = Some(10);
    let mut xa2 = ach(&x, "2", None, BASE_GROUP_ID);
    xa2.points = Some(20);
    let xg = game_from_key(&x);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &xg,
            groups: &base_group(&x),
            achievements: &[xa1.clone(), xa2],
            unlocks: &[Unlock {
                achievement: xa1.key,
                unlocked_at: t1(),
                hardcore_at: None,
            }],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let sa1 = ach(&s, "1", None, BASE_GROUP_ID);
    let sa2 = ach(&s, "2", None, BASE_GROUP_ID);
    let sg = game_from_key(&s);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &sg,
            groups: &base_group(&s),
            achievements: &[sa1.clone(), sa2],
            unlocks: &[Unlock {
                achievement: sa1.key,
                unlocked_at: t1(),
                hardcore_at: None,
            }],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let list: BTreeMap<GameKey, _> = store
        .game_list()
        .unwrap()
        .into_iter()
        .map(|e| (e.game.key.clone(), e))
        .collect();
    assert_eq!(list[&x].points, Some(Progress::new(10, 30)));
    assert_eq!(list[&s].points, None);
}

#[test]
fn game_list_uses_summary_without_detail() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(4, 10)))
        .unwrap();
    let e = &store.game_list().unwrap()[0];
    assert!(!e.has_detail);
    assert_eq!(e.base, Progress::new(4, 10));
    assert_eq!(e.dlc, Progress::new(0, 0));
    assert_eq!(e.first_unlock_at, None);
}

#[test]
fn game_list_orders_by_activity_with_nulls_last() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("a"), None, Some(t2()), None)
        .unwrap();
    store
        .save_game_summary(&ra_game("b"), None, None, None)
        .unwrap();
    store
        .save_game_summary(&ra_game("c"), None, Some(t3()), None)
        .unwrap();
    let activities: Vec<Option<Timestamp>> = store
        .game_list()
        .unwrap()
        .into_iter()
        .map(|e| e.last_activity_at)
        .collect();
    assert_eq!(activities, vec![Some(t3()), Some(t2()), None]);
}

fn store_with_effective_activity_cases() -> Store {
    let store = Store::open_in_memory().unwrap();
    for (id, activity_at, unlocked_at) in [
        ("borrowed", None, ts(4_000_000)),
        ("newer-unlock", Some(t1()), t3()),
        ("newer-activity", Some(t2()), t1()),
        ("undated", None, UNKNOWN_UNLOCK_TIME),
    ] {
        let key = key(id, Platform::Steam);
        let mut game = game_from_key(&key);
        game.last_played_at = activity_at;
        store
            .save_game_summary(&game, None, activity_at, None)
            .unwrap();
        let achievement = ach(&key, "1", None, BASE_GROUP_ID);
        store
            .save_game_detail(&GameDetailWrite {
                metadata: None,
                game: &game,
                groups: &[AchievementGroup {
                    game: key,
                    group_id: BASE_GROUP_ID.into(),
                    name: "Base".into(),
                    is_base: true,
                }],
                unlocks: &[Unlock {
                    achievement: achievement.key.clone(),
                    unlocked_at,
                    hardcore_at: None,
                }],
                achievements: &[achievement],
                synced_at: ts(5_000_000),
                activity_at,
                summary_counts: None,
                summary_earned: None,
                group_awards: &BTreeMap::new(),
            })
            .unwrap();
    }
    store
        .save_game_summary(
            &game_from_key(&key("no-data", Platform::Steam)),
            None,
            None,
            None,
        )
        .unwrap();
    store
}

#[test]
fn game_list_orders_by_effective_activity() {
    let store = store_with_effective_activity_cases();
    let rows = store.game_list().unwrap();
    let activity: Vec<_> = rows
        .iter()
        .map(|row| (row.game.key.external_id.as_str(), row.last_activity_at))
        .collect();
    assert_eq!(
        activity,
        [
            ("borrowed", Some(ts(4_000_000))),
            ("newer-unlock", Some(t3())),
            ("newer-activity", Some(t2())),
            ("no-data", None),
            ("undated", None),
        ]
    );
    assert_eq!(rows[0].game.last_played_at, None);
    assert_eq!(rows[1].game.last_played_at, Some(t1()));
    let states = store.detail_states(Platform::Steam).unwrap();
    assert_eq!(states[&rows[0].game.key].activity_at, None);
    assert_eq!(states[&rows[1].game.key].activity_at, Some(t1()));
}

#[test]
fn games_limits_by_effective_activity() {
    let store = store_with_effective_activity_cases();
    let rows = store.games(Some(Platform::Steam), Some(2)).unwrap();
    let activity: Vec<_> = rows
        .iter()
        .map(|row| (row.game.key.external_id.as_str(), row.last_activity_at))
        .collect();
    assert_eq!(
        activity,
        [
            ("borrowed", Some(ts(4_000_000))),
            ("newer-unlock", Some(t3()))
        ]
    );
    assert_eq!(rows[0].game.last_played_at, None);
    assert_eq!(rows[1].game.last_played_at, Some(t1()));
}

#[test]
fn games_needing_art_limits_by_effective_activity() {
    let store = store_with_effective_activity_cases();
    let rows = store
        .games_needing_art(ts(5_000_000), logros_store::ART_RETRY_NOT_FOUND, 3)
        .unwrap();
    let ids: Vec<_> = rows
        .iter()
        .map(|row| row.key.external_id.as_str())
        .collect();
    assert_eq!(ids, ["borrowed", "newer-unlock", "newer-activity"]);
}

#[test]
fn game_detail_returns_groups_achievements_and_unlocks() {
    let store = Store::open_in_memory().unwrap();
    let k = key("1", Platform::Psn);
    store
        .upsert_account(&Account {
            platform: Platform::Psn,
            external_id: "acc".into(),
            username: "jugador".into(),
            avatar_url: None,
            native_stats: BTreeMap::new(),
        })
        .unwrap();
    let groups = vec![
        AchievementGroup {
            game: k.clone(),
            group_id: "001".into(),
            name: "DLC".into(),
            is_base: false,
        },
        AchievementGroup {
            game: k.clone(),
            group_id: BASE_GROUP_ID.into(),
            name: "Base".into(),
            is_base: true,
        },
    ];
    let mut ab = ach(&k, "b", None, BASE_GROUP_ID);
    ab.display_order = 2;
    let mut aa = ach(&k, "a", None, BASE_GROUP_ID);
    aa.display_order = 1;
    let mut ad = ach(&k, "d", None, "001");
    ad.display_order = 3;
    let u = Unlock {
        achievement: aa.key.clone(),
        unlocked_at: t1(),
        hardcore_at: None,
    };
    let game = game_from_key(&k);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &groups,
            achievements: &[ab, aa, ad],
            unlocks: std::slice::from_ref(&u),
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let d = store.game_detail(&k).unwrap().unwrap();
    assert_eq!(d.account_name.as_deref(), Some("jugador"));
    assert!(d.has_detail);
    let group_ids: Vec<&str> = d.groups.iter().map(|g| g.group_id.as_str()).collect();
    assert_eq!(group_ids, vec![BASE_GROUP_ID, "001"]);
    let ach_ids: Vec<&str> = d
        .achievements
        .iter()
        .map(|a| a.key.external_id.as_str())
        .collect();
    assert_eq!(ach_ids, vec!["a", "b", "d"]);
    assert_eq!(d.unlocks, BTreeMap::from([(u.achievement.clone(), u)]));
    assert_eq!(store.game_detail(&ra_key("no-existe")).unwrap(), None);
}

#[test]
fn game_detail_carries_summary_counts() {
    let store = Store::open_in_memory().unwrap();
    store
        .save_game_summary(&ra_game("1"), None, Some(t1()), Some(Progress::new(4, 10)))
        .unwrap();
    let d = store.game_detail(&ra_key("1")).unwrap().unwrap();
    assert!(!d.has_detail);
    assert_eq!(d.summary, Some(Progress::new(4, 10)));

    store
        .save_game_summary(&ra_game("2"), None, Some(t1()), None)
        .unwrap();
    let d2 = store.game_detail(&ra_key("2")).unwrap().unwrap();
    assert_eq!(d2.summary, None);
}

#[tokio::test]
async fn game_detail_reemits_after_detail_sync() {
    let store = Store::open_in_memory().unwrap();
    let k = ra_key("1");
    store
        .save_game_summary(&game_from_key(&k), None, Some(t1()), None)
        .unwrap();

    let mut rx = store.subscribe();
    let store_reader = store.clone();
    let key_reader = k.clone();
    let waiting = tokio::spawn(async move {
        loop {
            let topics = rx.recv().await.unwrap();
            if (topics.contains(&ChangeTopic::Games) || topics.contains(&ChangeTopic::Achievements))
                && let Some(detail) = store_reader.game_detail(&key_reader).unwrap()
                && detail.unlocks.len() == 1
            {
                return detail;
            }
        }
    });

    let a = ach(&k, "1", None, BASE_GROUP_ID);
    let game = game_from_key(&k);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[AchievementGroup {
                game: k.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Base".into(),
                is_base: true,
            }],
            achievements: std::slice::from_ref(&a),
            unlocks: &[Unlock {
                achievement: a.key.clone(),
                unlocked_at: t1(),
                hardcore_at: None,
            }],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let detail = waiting.await.unwrap();
    let keys: BTreeSet<AchievementKey> = detail.unlocks.keys().cloned().collect();
    assert_eq!(keys, BTreeSet::from([a.key]));
}

#[test]
fn game_list_counts_rare_earned_and_mean_rarity() {
    let store = Store::open_in_memory().unwrap();
    let g = key("1", Platform::Steam);
    let groups = vec![AchievementGroup {
        game: g.clone(),
        group_id: BASE_GROUP_ID.into(),
        name: "Base".into(),
        is_base: true,
    }];
    let rare = |id: &str, pct: Option<f64>| {
        let mut a = ach(&g, id, None, BASE_GROUP_ID);
        a.global_rarity_percent = pct;
        a
    };
    let achs = vec![
        rare("a", Some(4.0)),
        rare("b", Some(9.9)),
        rare("c", Some(10.0)),
        rare("d", None),
    ];
    let unlocks = vec![
        Unlock {
            achievement: achs[0].key.clone(),
            unlocked_at: t1(),
            hardcore_at: None,
        },
        Unlock {
            achievement: achs[2].key.clone(),
            unlocked_at: t1(),
            hardcore_at: None,
        },
    ];
    let game = game_from_key(&g);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &groups,
            achievements: &achs,
            unlocks: &unlocks,
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();

    let e = &store.game_list().unwrap()[0];
    assert_eq!(e.rare_earned, 1);
    let mean = e.mean_rarity.unwrap();
    assert!((mean - 7.97).abs() < 0.01, "mean_rarity={mean}");
}

#[test]
fn game_list_without_rarity_has_null_mean() {
    let store = Store::open_in_memory().unwrap();
    seed_detail(&store, &ra_key("1"), 2, 1, Some(t1()));
    let e = &store.game_list().unwrap()[0];
    assert_eq!(e.rare_earned, 0);
    assert_eq!(e.mean_rarity, None);
}

#[test]
fn observe_sync_states_reemits_after_set() {
    let store = Store::open_in_memory().unwrap();
    let mut rx = store.subscribe();
    assert!(store.sync_states().unwrap().is_empty());

    store.set_sync_state(Platform::Steam, t1()).unwrap();
    assert_eq!(
        rx.try_recv(),
        Some(BTreeSet::from([ChangeTopic::SyncState]))
    );
    assert_eq!(
        store.sync_states().unwrap(),
        BTreeMap::from([(Platform::Steam, t1())])
    );

    store.set_sync_state(Platform::Psn, t2()).unwrap();
    assert_eq!(
        rx.try_recv(),
        Some(BTreeSet::from([ChangeTopic::SyncState]))
    );
    assert_eq!(
        store.sync_states().unwrap(),
        BTreeMap::from([(Platform::Steam, t1()), (Platform::Psn, t2())])
    );
}

#[test]
fn observe_database_stats_counts_tables_and_undated_unlocks() {
    let store = Store::open_in_memory().unwrap();
    assert_eq!(
        store.database_stats().unwrap(),
        DatabaseStats {
            accounts: 0,
            games_total: 0,
            games_with_detail: 0,
            games_with_art: 0,
            achievements_total: 0,
            unlocks_total: 0,
            unlocks_undated: 0,
        }
    );

    store.upsert_account(&account(Platform::Psn, "p1")).unwrap();
    store
        .upsert_account(&account(Platform::Steam, "s1"))
        .unwrap();
    let g1 = key("1", Platform::Psn);
    let g2 = key("2", Platform::Steam);
    store
        .save_game_summary(
            &game_from_key(&g2),
            None,
            Some(t1()),
            Some(Progress::new(1, 5)),
        )
        .unwrap();
    let a1 = ach(&g1, "a1", None, BASE_GROUP_ID);
    let a2 = ach(&g1, "a2", None, BASE_GROUP_ID);
    let a3 = ach(&g1, "a3", None, BASE_GROUP_ID);
    let game1 = game_from_key(&g1);
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game1,
            groups: &[AchievementGroup {
                game: g1.clone(),
                group_id: BASE_GROUP_ID.into(),
                name: "Base".into(),
                is_base: true,
            }],
            achievements: &[a1.clone(), a2.clone(), a3],
            unlocks: &[
                Unlock {
                    achievement: a1.key,
                    unlocked_at: t1(),
                    hardcore_at: None,
                },
                Unlock {
                    achievement: a2.key,
                    unlocked_at: UNKNOWN_UNLOCK_TIME,
                    hardcore_at: None,
                },
            ],
            synced_at: t2(),
            activity_at: Some(t1()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
    store
        .save_art_found(
            &g1,
            &GameArt {
                sgdb_id: Some(1),
                hero_url: Some("h".into()),
                logo_url: Some("l".into()),
                portrait_url: Some("p".into()),
                portrait_thumb_url: Some("t".into()),
            },
            t2(),
        )
        .unwrap();
    store.save_art_not_found(&g2, t2()).unwrap();

    assert_eq!(
        store.database_stats().unwrap(),
        DatabaseStats {
            accounts: 2,
            games_total: 2,
            games_with_detail: 1,
            games_with_art: 1,
            achievements_total: 3,
            unlocks_total: 2,
            unlocks_undated: 1,
        }
    );

    store.clear_platform(Platform::Psn).unwrap();
    assert_eq!(
        store.database_stats().unwrap(),
        DatabaseStats {
            accounts: 1,
            games_total: 1,
            games_with_detail: 0,
            games_with_art: 0,
            achievements_total: 0,
            unlocks_total: 0,
            unlocks_undated: 0,
        }
    );
}
