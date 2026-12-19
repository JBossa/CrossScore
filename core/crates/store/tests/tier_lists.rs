#![allow(clippy::unwrap_used)]

use std::collections::{BTreeMap, BTreeSet};
use std::sync::{Arc, Mutex};

use logros_model::{
    Achievement, AchievementGroup, AchievementKey, BASE_GROUP_ID, Game, GameKey, Platform,
    Progress, RaAwardKind, RaGameAward, Tier, Timestamp, Unlock,
};
use logros_store::{
    ChangeTopic, GameDetailWrite, Store, StoreError, TierDraft, TierListGame, TierListSource,
    TierListSourceKind as Kind, TierListView,
};
use rusqlite::Connection;

fn ts(ms: i64) -> Timestamp {
    Timestamp::from_timestamp_millis(ms).unwrap()
}

fn game(id: &str, platform: Platform) -> Game {
    Game {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        title: id.into(),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    }
}

fn seed(store: &Store, id: &str) -> GameKey {
    let game = game(id, Platform::Steam);
    store
        .save_game_summary(&game, None, None, Some(Progress::new(1, 1)))
        .unwrap();
    game.key
}

fn seed_platinum(store: &Store, id: &str, at: Timestamp) {
    let game = game(id, Platform::Psn);
    let group = AchievementGroup {
        game: game.key.clone(),
        group_id: BASE_GROUP_ID.into(),
        name: "Base".into(),
        is_base: true,
    };
    let achievements: Vec<_> = (0..10)
        .map(|i| Achievement {
            key: AchievementKey {
                game: game.key.clone(),
                external_id: i.to_string(),
            },
            group_id: BASE_GROUP_ID.into(),
            name: format!("A{i}"),
            description: String::new(),
            icon_url: None,
            tier: (i == 0).then_some(Tier::Platinum),
            points: None,
            global_rarity_percent: None,
            hidden: false,
            display_order: i,
        })
        .collect();
    let unlocks: Vec<_> = achievements
        .iter()
        .take(9)
        .map(|a| Unlock {
            achievement: a.key.clone(),
            unlocked_at: at,
            hardcore_at: None,
        })
        .collect();
    store
        .save_game_detail(&GameDetailWrite {
            metadata: None,
            game: &game,
            groups: &[group],
            achievements: &achievements,
            unlocks: &unlocks,
            synced_at: at,
            activity_at: None,
            summary_counts: None,
            summary_earned: None,
            group_awards: &BTreeMap::new(),
        })
        .unwrap();
}

fn source(kind: Kind) -> TierListSource {
    TierListSource {
        kind,
        platform: None,
    }
}

fn create(store: &Store, kind: Kind) -> i64 {
    store
        .create_tier_list("Lista", &source(kind), ts(1))
        .unwrap()
}

fn view(store: &Store, id: i64) -> TierListView {
    store.tier_list(id).unwrap().unwrap()
}

fn titles(games: &[TierListGame]) -> Vec<&str> {
    games.iter().map(|g| g.game.title.as_str()).collect()
}

fn draft(id: Option<i64>, name: &str, color: &str) -> TierDraft {
    TierDraft {
        id,
        name: name.into(),
        color: color.into(),
    }
}

#[test]
fn source_kinds_round_trip_with_storage_names() {
    for (kind, name) in [
        (Kind::Played, "PLAYED"),
        (Kind::Completed, "COMPLETED"),
        (Kind::Platinum, "PLATINUM"),
        (Kind::Manual, "MANUAL"),
    ] {
        assert_eq!(kind.as_str(), name);
        assert_eq!(name.parse::<Kind>().unwrap(), kind);
    }
    assert!("UNKNOWN".parse::<Kind>().is_err());
}

#[test]
fn create_uses_default_tiers_and_goes_first() {
    let store = Store::open_in_memory().unwrap();
    store
        .create_tier_list("A", &source(Kind::Played), ts(1))
        .unwrap();
    let id = store
        .create_tier_list(" B ", &source(Kind::Manual), ts(2))
        .unwrap();
    let lists = store.tier_lists().unwrap();
    assert_eq!(
        lists.iter().map(|l| l.name.as_str()).collect::<Vec<_>>(),
        ["B", "A"]
    );
    let list = view(&store, id);
    assert_eq!(
        list.tiers
            .iter()
            .map(|t| (t.name.as_str(), t.color.as_str()))
            .collect::<Vec<_>>(),
        [
            ("S", "#FF7F7F"),
            ("A", "#FFBF7F"),
            ("B", "#FFDF7F"),
            ("C", "#BFFF7F"),
            ("D", "#7FBFFF")
        ]
    );
}

#[test]
fn platinum_source_fills_unranked_newest_first() {
    let store = Store::open_in_memory().unwrap();
    seed_platinum(&store, "A", ts(1000));
    seed_platinum(&store, "B", ts(2000));
    store
        .save_game_summary(
            &game("C", Platform::Psn),
            None,
            None,
            Some(Progress::new(1, 1)),
        )
        .unwrap();
    let id = create(&store, Kind::Platinum);
    assert_eq!(titles(&view(&store, id).unranked), ["B", "A"]);
}

#[test]
fn played_source_uses_unlocks_or_playtime() {
    let store = Store::open_in_memory().unwrap();
    for (id, minutes, earned) in [("z", 30, 0), ("a", 0, 1), ("B", 0, 1), ("x", 0, 0)] {
        let mut g = game(id, Platform::Steam);
        g.playtime_minutes = Some(minutes);
        g.last_played_at = (minutes > 0).then_some(ts(3000));
        store
            .save_game_summary(&g, None, None, Some(Progress::new(earned, 2)))
            .unwrap();
    }
    let id = create(&store, Kind::Played);
    let list = view(&store, id);
    assert_eq!(titles(&list.unranked), ["z", "a", "B"]);
    assert!(list.unranked.iter().all(|g| !g.completed));
}

#[test]
fn completed_source_uses_is_completed() {
    let store = Store::open_in_memory().unwrap();
    seed(&store, "base");
    seed_platinum(&store, "platino", ts(1000));
    let award = RaGameAward {
        kind: RaAwardKind::Mastered,
        at: ts(2000),
    };
    store
        .save_game_summary(
            &game("RA", Platform::RetroAchievements),
            Some(&award),
            None,
            Some(Progress::new(2, 3)),
        )
        .unwrap();
    store
        .save_game_summary(
            &game("otro", Platform::Steam),
            None,
            None,
            Some(Progress::new(2, 3)),
        )
        .unwrap();
    let list = view(&store, create(&store, Kind::Completed));
    assert_eq!(titles(&list.unranked), ["platino", "base", "RA"]);
    assert!(list.unranked.iter().all(|g| g.completed));
}

#[test]
fn platform_filter_restricts_source() {
    let store = Store::open_in_memory().unwrap();
    let steam = seed(&store, "x");
    seed_platinum(&store, "x", ts(1000));
    let id = create(&store, Kind::Manual);
    assert!(view(&store, id).unranked.is_empty());
    let filter = TierListSource {
        kind: Kind::Played,
        platform: Some(Platform::Steam),
    };
    store
        .update_tier_list(id, " Steam ", &filter, ts(2))
        .unwrap();
    let list = view(&store, id);
    assert_eq!(list.name, "Steam");
    assert_eq!(list.source, filter);
    assert_eq!(list.unranked.len(), 1);
    assert_eq!(list.unranked[0].game.key, steam);
}

#[test]
fn place_moves_between_tiers_and_keeps_positions_compact() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let id = create(&store, Kind::Played);
    let tiers = view(&store, id).tiers;
    let (s, a) = (Some(tiers[0].id), Some(tiers[1].id));
    let [x, y, z] = ["x", "y", "z"].map(|name| seed(&store, name));
    for (key, tier, index) in [(&x, s, 0), (&y, s, 1), (&z, s, 2), (&y, a, 0), (&z, s, 0)] {
        store
            .place_tier_list_game(id, key, tier, index, ts(2))
            .unwrap();
    }
    drop(store);
    let list = view(&Store::open(&path).unwrap(), id);
    assert_eq!(titles(&list.tiers[0].games), ["z", "x"]);
    assert_eq!(titles(&list.tiers[1].games), ["y"]);
    assert!(list.unranked.is_empty());
    let conn = Connection::open(&path).unwrap();
    let mut stmt = conn
        .prepare("SELECT position FROM tier_list_entry ORDER BY tier_id, position")
        .unwrap();
    let positions = stmt
        .query_map([], |r| r.get::<_, i64>(0))
        .unwrap()
        .collect::<Result<Vec<_>, _>>()
        .unwrap();
    assert_eq!(positions, [0, 1, 0]);
}

#[test]
fn place_uses_visible_index_after_clearing_platform() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let tier = Some(view(&store, id).tiers[0].id);
    let a = game("A", Platform::Psn);
    store.save_game_summary(&a, None, None, None).unwrap();
    for key in [a.key, seed(&store, "B"), seed(&store, "C")] {
        store
            .place_tier_list_game(id, &key, tier, u32::MAX, ts(2))
            .unwrap();
    }
    store.clear_platform(Platform::Psn).unwrap();
    let x = seed(&store, "X");
    store.place_tier_list_game(id, &x, tier, 1, ts(3)).unwrap();
    assert_eq!(titles(&view(&store, id).tiers[0].games), ["B", "X", "C"]);
    store.place_tier_list_game(id, &x, tier, 2, ts(4)).unwrap();
    assert_eq!(titles(&view(&store, id).tiers[0].games), ["B", "C", "X"]);
}

#[test]
fn place_clamps_index_and_rejects_foreign_tier() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let s = view(&store, id).tiers[0].id;
    let other = view(&store, create(&store, Kind::Manual)).tiers[0].id;
    let x = seed(&store, "x");
    store
        .place_tier_list_game(id, &seed(&store, "y"), Some(s), 0, ts(2))
        .unwrap();
    store
        .place_tier_list_game(id, &x, Some(s), 99, ts(2))
        .unwrap();
    let result = store.place_tier_list_game(id, &x, Some(other), 0, ts(3));
    assert!(matches!(result, Err(StoreError::TierNotFound(t)) if t == other));
    assert_eq!(titles(&view(&store, id).tiers[0].games), ["y", "x"]);
}

#[test]
fn place_none_returns_to_unranked() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let id = create(&store, Kind::Played);
    let x = seed(&store, "x");
    let s = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &x, Some(s), 0, ts(2))
        .unwrap();
    store.place_tier_list_game(id, &x, None, 0, ts(3)).unwrap();
    assert_eq!(titles(&view(&store, id).unranked), ["x"]);
    let count: i64 = Connection::open(path)
        .unwrap()
        .query_row("SELECT COUNT(*) FROM tier_list_entry", [], |r| r.get(0))
        .unwrap();
    assert_eq!(count, 0);
}

#[test]
fn ranked_game_stays_when_filter_no_longer_matches() {
    let store = Store::open_in_memory().unwrap();
    let x = seed(&store, "x");
    let id = create(&store, Kind::Completed);
    let s = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &x, Some(s), 0, ts(2))
        .unwrap();
    store
        .save_game_summary(
            &game("x", Platform::Steam),
            None,
            None,
            Some(Progress::new(1, 2)),
        )
        .unwrap();
    let list = view(&store, id);
    assert_eq!(titles(&list.tiers[0].games), ["x"]);
    assert!(!list.tiers[0].games[0].completed);
    assert!(list.unranked.is_empty());
}

#[test]
fn entries_of_missing_games_are_hidden_not_deleted() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let s = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &seed(&store, "x"), Some(s), 0, ts(2))
        .unwrap();
    store.clear_platform(Platform::Steam).unwrap();
    assert!(view(&store, id).tiers[0].games.is_empty());
    assert_eq!(store.tier_lists().unwrap()[0].total, 0);
    seed(&store, "x");
    assert_eq!(titles(&view(&store, id).tiers[0].games), ["x"]);
}

#[test]
fn manual_add_includes_game_outside_filter() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Platinum);
    let x = seed(&store, "x");
    store.add_tier_list_game(id, &x, ts(2)).unwrap();
    let list = view(&store, id);
    assert_eq!(titles(&list.unranked), ["x"]);
    store
        .place_tier_list_game(id, &x, Some(list.tiers[0].id), 0, ts(3))
        .unwrap();
    store.place_tier_list_game(id, &x, None, 0, ts(4)).unwrap();
    assert_eq!(titles(&view(&store, id).unranked), ["x"]);
}

#[test]
fn remove_excludes_game_even_if_filter_matches() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let x = seed(&store, "x");
    let s = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &x, Some(s), 0, ts(2))
        .unwrap();
    store.remove_tier_list_game(id, &x, ts(3)).unwrap();
    assert_eq!(store.tier_lists().unwrap()[0].total, 0);
    store.add_tier_list_game(id, &x, ts(4)).unwrap();
    assert_eq!(titles(&view(&store, id).unranked), ["x"]);
}

#[test]
fn set_tiers_renames_reorders_adds_and_deletes() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let tiers = view(&store, id).tiers;
    store
        .place_tier_list_game(id, &seed(&store, "x"), Some(tiers[3].id), 0, ts(2))
        .unwrap();
    let mut drafts = [4, 0, 1, 2]
        .map(|i| draft(Some(tiers[i].id), &tiers[i].name, &tiers[i].color))
        .to_vec();
    drafts[1].name = " Obra maestra ".into();
    drafts.push(draft(None, "F", "#aabbcc"));
    store.set_tier_list_tiers(id, &drafts, ts(3)).unwrap();
    let list = view(&store, id);
    assert_eq!(
        list.tiers
            .iter()
            .map(|t| t.name.as_str())
            .collect::<Vec<_>>(),
        ["D", "Obra maestra", "A", "B", "F"]
    );
    assert_eq!(list.tiers[1].id, tiers[0].id);
    assert_eq!(list.tiers[4].color, "#AABBCC");
    assert_eq!(titles(&list.unranked), ["x"]);
}

#[test]
fn deleting_tier_drops_plain_entries_keeps_manual() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let id = create(&store, Kind::Played);
    let tier = view(&store, id).tiers[0].id;
    let plain = seed(&store, "plain");
    let manual = seed(&store, "manual");
    store.add_tier_list_game(id, &manual, ts(2)).unwrap();
    for (index, key) in (0..).zip([&plain, &manual]) {
        store
            .place_tier_list_game(id, key, Some(tier), index, ts(3))
            .unwrap();
    }
    store
        .set_tier_list_tiers(id, &[draft(None, "X", "#123456")], ts(4))
        .unwrap();

    let conn = Connection::open(path).unwrap();
    let mut stmt = conn
        .prepare(
            "SELECT external_id, tier_id, position, manual, excluded
             FROM tier_list_entry WHERE list_id = ?1",
        )
        .unwrap();
    let rows = stmt
        .query_map([id], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, Option<i64>>(1)?,
                r.get::<_, i64>(2)?,
                r.get::<_, bool>(3)?,
                r.get::<_, bool>(4)?,
            ))
        })
        .unwrap()
        .collect::<Result<Vec<_>, _>>()
        .unwrap();
    assert_eq!(rows, [("manual".to_owned(), None, 0, true, false)]);
}

#[test]
fn set_tiers_validates() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let original = view(&store, id);
    let other = view(&store, create(&store, Kind::Played)).tiers[0].id;
    let first = draft(Some(original.tiers[0].id), "X", "#123456");
    for drafts in [
        vec![],
        vec![draft(None, "X", "#123456"); 21],
        vec![draft(None, "   ", "#123456")],
        vec![draft(None, &"á".repeat(25), "#123456")],
        vec![draft(None, "X", "rojo")],
        vec![draft(None, "X", "#FFFFFG")],
        vec![first.clone(), first.clone()],
    ] {
        assert!(matches!(
            store.set_tier_list_tiers(id, &drafts, ts(2)),
            Err(StoreError::InvalidTierList(_))
        ));
    }
    let drafts = [first, draft(Some(other), "Y", "#123456")];
    let result = store.set_tier_list_tiers(id, &drafts, ts(3));
    assert!(matches!(result, Err(StoreError::TierNotFound(t)) if t == other));
    assert_eq!(view(&store, id), original);
}

#[test]
fn list_names_and_missing_ids_are_validated() {
    let store = Store::open_in_memory().unwrap();
    let filter = source(Kind::Manual);
    let name = "á".repeat(80);
    let id = store.create_tier_list(&name, &filter, ts(1)).unwrap();
    for invalid in ["   ", &"á".repeat(81)] {
        assert!(matches!(
            store.create_tier_list(invalid, &filter, ts(1)),
            Err(StoreError::InvalidTierList(message)) if message == "El nombre de la lista debe tener entre 1 y 80 caracteres."
        ));
        assert!(matches!(
            store.update_tier_list(id, invalid, &filter, ts(2)),
            Err(StoreError::InvalidTierList(_))
        ));
    }
    assert_eq!(view(&store, id).name, name);
    assert!(matches!(
        store.delete_tier_list(999),
        Err(StoreError::TierListNotFound(999))
    ));
    assert!(matches!(
        store.add_tier_list_game(999, &seed(&store, "x"), ts(2)),
        Err(StoreError::TierListNotFound(999))
    ));
}

#[test]
fn delete_removes_tiers_and_entries() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    let store = Store::open(&path).unwrap();
    let id = create(&store, Kind::Played);
    let s = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &seed(&store, "x"), Some(s), 0, ts(2))
        .unwrap();
    store.delete_tier_list(id).unwrap();
    assert!(store.tier_list(id).unwrap().is_none());
    let conn = Connection::open(path).unwrap();
    for table in ["tier_list_entry", "tier_list_tier"] {
        let count: i64 = conn
            .query_row(
                &format!("SELECT COUNT(*) FROM {table} WHERE list_id = ?1"),
                [id],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(count, 0);
    }
}

#[test]
fn summary_counts_and_preview() {
    let store = Store::open_in_memory().unwrap();
    let id = create(&store, Kind::Played);
    let tiers = view(&store, id).tiers;
    for i in 0..10 {
        let key = seed(&store, &i.to_string());
        if i < 7 {
            let tier = if i < 4 { tiers[1].id } else { tiers[0].id };
            store
                .place_tier_list_game(id, &key, Some(tier), 0, ts(2))
                .unwrap();
        }
    }
    let summary = store.tier_lists().unwrap().remove(0);
    assert_eq!((summary.ranked, summary.total), (7, 10));
    assert_eq!(titles(&summary.preview), ["6", "5", "4", "3", "2"]);
    assert!(summary.preview.iter().all(|g| g.completed));
}

#[test]
fn writes_notify_tier_lists_topic() {
    let store = Store::open_in_memory().unwrap();
    let x = seed(&store, "x");
    let seen = Arc::new(Mutex::new(Vec::new()));
    let sink = Arc::clone(&seen);
    let reader = store.clone();
    let listener = store.add_listener(Arc::new(move |topics| {
        let count = reader.tier_lists().unwrap().len();
        sink.lock().unwrap().push((topics.clone(), count));
    }));
    let id = create(&store, Kind::Played);
    store
        .update_tier_list(id, "X", &source(Kind::Manual), ts(2))
        .unwrap();
    store
        .set_tier_list_tiers(id, &[draft(None, "X", "#112233")], ts(3))
        .unwrap();
    store.add_tier_list_game(id, &x, ts(4)).unwrap();
    let tier = view(&store, id).tiers[0].id;
    store
        .place_tier_list_game(id, &x, Some(tier), 0, ts(5))
        .unwrap();
    store.remove_tier_list_game(id, &x, ts(6)).unwrap();
    assert!(store.set_tier_list_tiers(id, &[], ts(7)).is_err());
    store.delete_tier_list(id).unwrap();
    store.remove_listener(listener);
    let topic = BTreeSet::from([ChangeTopic::TierLists]);
    let mut expected = vec![(topic.clone(), 1); 6];
    expected.push((topic, 0));
    assert_eq!(*seen.lock().unwrap(), expected);
}
