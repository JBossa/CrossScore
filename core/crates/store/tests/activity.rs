#![allow(clippy::unwrap_used)]
//! Actividad reciente y fechas de desbloqueo (port de `ActivityQueriesTest.kt`).

use std::collections::{BTreeMap, BTreeSet};

use chrono::{DateTime, Utc};
use logros_model::{
    Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameKey, Platform, Tier,
    Timestamp, UNKNOWN_UNLOCK_TIME, Unlock,
};
use logros_store::{GameDetailWrite, Store};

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

fn seed(store: &Store, platform: Platform, id: &str, title: &str, unlocks: &[(&str, Timestamp)]) {
    let g = GameKey {
        platform,
        external_id: id.into(),
    };
    let key = |ach: &str| AchievementKey {
        game: g.clone(),
        external_id: ach.into(),
    };
    let achievements: Vec<Achievement> = unlocks
        .iter()
        .map(|(ach, _)| Achievement {
            key: key(ach),
            group_id: BASE_GROUP_ID.into(),
            name: format!("Logro {ach}"),
            description: "d".into(),
            icon_url: Some(format!("icon-{ach}")),
            tier: Some(Tier::Gold),
            points: Some(25),
            global_rarity_percent: None,
            hidden: false,
            display_order: 0,
        })
        .collect();
    let unlocks: Vec<Unlock> = unlocks
        .iter()
        .map(|(ach, at)| Unlock {
            achievement: key(ach),
            unlocked_at: *at,
            hardcore_at: None,
        })
        .collect();
    let game = Game {
        key: g.clone(),
        title: title.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    };
    let groups = [AchievementGroup {
        game: g.clone(),
        group_id: BASE_GROUP_ID.into(),
        name: "Base".into(),
        is_base: true,
    }];
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &groups,
            achievements: &achievements,
            unlocks: &unlocks,
            synced_at: t3(),
            activity_at: Some(t3()),
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

#[test]
fn recent_unlocks_are_newest_first_across_platforms() {
    let store = Store::open_in_memory().unwrap();
    seed(
        &store,
        Platform::Steam,
        "1",
        "Hades",
        &[("a", t1()), ("b", t3())],
    );
    seed(&store, Platform::Psn, "2", "Astro", &[("c", t2())]);
    let r = store.recent_unlocks(10).unwrap();
    assert_eq!(
        r.iter().map(|u| u.name.as_str()).collect::<Vec<_>>(),
        ["Logro b", "Logro c", "Logro a"]
    );
    assert_eq!(
        r.iter().map(|u| u.game_title.as_str()).collect::<Vec<_>>(),
        ["Hades", "Astro", "Hades"]
    );
    assert_eq!(
        r.iter()
            .map(|u| u.key.external_id.as_str())
            .collect::<Vec<_>>(),
        ["b", "c", "a"]
    );
    assert!(r.iter().all(|u| u.key.game == u.game));
    assert_eq!(
        r.iter().map(|u| u.at).collect::<Vec<_>>(),
        [t3(), t2(), t1()]
    );
    assert_eq!(
        r[1].game,
        GameKey {
            platform: Platform::Psn,
            external_id: "2".into(),
        }
    );
    assert_eq!(r[0].tier, Some(Tier::Gold));
    assert_eq!(r[0].points, Some(25));
    assert_eq!(r[0].icon_url.as_deref(), Some("icon-b"));
    assert_eq!(store.recent_unlocks(2).unwrap().len(), 2);
}

#[test]
fn unknown_times_are_excluded() {
    let store = Store::open_in_memory().unwrap();
    seed(
        &store,
        Platform::Steam,
        "1",
        "Hades",
        &[("a", UNKNOWN_UNLOCK_TIME), ("b", t2())],
    );
    assert_eq!(
        store
            .recent_unlocks(10)
            .unwrap()
            .iter()
            .map(|u| u.name.as_str())
            .collect::<Vec<_>>(),
        ["Logro b"]
    );
    assert_eq!(
        store.unlock_times_since(UNKNOWN_UNLOCK_TIME).unwrap(),
        [t2()]
    );
}

#[test]
fn unlock_times_since_filters() {
    let store = Store::open_in_memory().unwrap();
    seed(
        &store,
        Platform::Steam,
        "1",
        "Hades",
        &[("a", t1()), ("b", t2()), ("c", t3())],
    );
    assert_eq!(store.unlock_times_since(t2()).unwrap(), [t3()]);
    assert_eq!(
        store
            .unlock_times_since(t1())
            .unwrap()
            .into_iter()
            .collect::<BTreeSet<_>>(),
        BTreeSet::from([t2(), t3()])
    );
}
