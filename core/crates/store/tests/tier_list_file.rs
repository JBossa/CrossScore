#![allow(clippy::unwrap_used)]

use std::collections::BTreeSet;
use std::sync::{Arc, Mutex};

use logros_model::{Game, GameKey, Platform, Progress, Timestamp};
use logros_store::{ChangeTopic, Store, StoreError, TierDraft, TierListSource, TierListSourceKind};
use serde_json::{Value, json};

fn now() -> Timestamp {
    Timestamp::from_timestamp_millis(1234).unwrap()
}

fn seed(store: &Store, platform: Platform, id: &str) -> GameKey {
    let game = Game {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        title: format!("Juego {id}"),
        cover_url: None,
        icon_url: None,
        sub_platform: None,
        last_played_at: None,
        playtime_minutes: None,
    };
    store
        .save_game_summary(&game, None, None, Some(Progress::new(1, 1)))
        .unwrap();
    game.key
}

fn library() -> Store {
    let store = Store::open_in_memory().unwrap();
    for id in ["A", "B", "C", "D", "E"] {
        seed(&store, Platform::Psn, id);
    }
    seed(&store, Platform::Steam, "A");
    store
}

fn file() -> Value {
    json!({
        "format": "logros.tierlist",
        "version": 1,
        "name": "Mis platinos",
        "source": {"kind": "PLAYED", "platform": "PSN"},
        "tiers": [
            {"name": "Genial", "color": "#112233", "games": [
                {"platform": "PSN", "id": "B", "title": "Juego B"},
                {"platform": "PSN", "id": "A", "title": "Juego A"}
            ]},
            {"name": "Bien", "color": "#ABCDEF", "games": [
                {"platform": "PSN", "id": "C", "title": "Juego C"}
            ]}
        ],
        "added": [{"platform": "STEAM", "id": "A", "title": "Juego A"}],
        "excluded": [{"platform": "PSN", "id": "D", "title": "Juego D"}]
    })
}

#[test]
fn export_then_import_roundtrip_in_other_db() {
    let a = library();
    let source = TierListSource {
        kind: TierListSourceKind::Played,
        platform: Some(Platform::Psn),
    };
    let id = a.create_tier_list("Mis platinos", &source, now()).unwrap();
    let drafts = [("Genial", "#112233"), ("Bien", "#abcdef")].map(|(name, color)| TierDraft {
        id: None,
        name: name.into(),
        color: color.into(),
    });
    a.set_tier_list_tiers(id, &drafts, now()).unwrap();
    let tiers = a.tier_list(id).unwrap().unwrap().tiers;
    let key = |platform, id: &str| GameKey {
        platform,
        external_id: id.into(),
    };
    for (game, tier) in [("A", 0), ("B", 0), ("C", 1)] {
        a.place_tier_list_game(
            id,
            &key(Platform::Psn, game),
            Some(tiers[tier].id),
            0,
            now(),
        )
        .unwrap();
    }
    a.add_tier_list_game(id, &key(Platform::Steam, "A"), now())
        .unwrap();
    a.remove_tier_list_game(id, &key(Platform::Psn, "D"), now())
        .unwrap();
    let json = a.export_tier_list(id).unwrap();
    assert!(json.contains("\n  \""));
    assert_eq!(serde_json::from_str::<Value>(&json).unwrap(), file());

    let b = library();
    b.create_tier_list("Otra", &source, now()).unwrap();
    let result = b.import_tier_list(&json, now()).unwrap();
    assert_eq!(result.skipped, 0);
    let mut expected = a.tier_list(id).unwrap().unwrap();
    let actual = b.tier_list(result.list_id).unwrap().unwrap();
    expected.id = actual.id;
    for (old, new) in expected.tiers.iter_mut().zip(&actual.tiers) {
        old.id = new.id;
    }
    assert_eq!(actual, expected);
    assert_eq!(
        serde_json::from_str::<Value>(&b.export_tier_list(result.list_id).unwrap()).unwrap(),
        file()
    );
    assert!(matches!(
        a.export_tier_list(999),
        Err(StoreError::TierListNotFound(999))
    ));
}

#[test]
fn roundtrip_keeps_ranked_manual_game_outside_filter_when_unranked() {
    let a = library();
    let id = a
        .import_tier_list(&file().to_string(), now())
        .unwrap()
        .list_id;
    let tier = a.tier_list(id).unwrap().unwrap().tiers[0].id;
    let steam = GameKey {
        platform: Platform::Steam,
        external_id: "A".into(),
    };
    a.place_tier_list_game(id, &steam, Some(tier), 0, now())
        .unwrap();
    let json = a.export_tier_list(id).unwrap();

    let b = library();
    let imported = b.import_tier_list(&json, now()).unwrap().list_id;
    b.place_tier_list_game(imported, &steam, None, 0, now())
        .unwrap();
    let list = b.tier_list(imported).unwrap().unwrap();
    assert!(list.unranked.iter().any(|g| g.game.key == steam));

    let data: Value = serde_json::from_str(&json).unwrap();
    assert_eq!(data["tiers"][0]["games"][0]["manual"], true);
    assert!(data["tiers"][0]["games"][1].get("manual").is_none());
    assert_eq!(data["added"], json!([]));
}

#[test]
fn import_accepts_utf8_bom() {
    let store = library();
    let json = format!("\u{feff}{}", file());
    let result = store.import_tier_list(&json, now()).unwrap();
    assert_eq!(result.skipped, 0);
}

#[test]
fn import_counts_only_missing_ranked_and_added_games() {
    let store = Store::open_in_memory().unwrap();
    let a = seed(&store, Platform::Psn, "A");
    seed(&store, Platform::Psn, "C");
    let mut data = file();
    data["tiers"][0]["games"][1]["title"] = json!("Título ajeno");
    let result = store.import_tier_list(&data.to_string(), now()).unwrap();
    assert_eq!(result.skipped, 2);
    let list = store.tier_list(result.list_id).unwrap().unwrap();
    assert_eq!(list.tiers[0].games[0].game.key, a);
    assert_eq!(list.tiers[0].games[0].game.title, "Juego A");
    assert_eq!(list.tiers[1].games[0].game.title, "Juego C");
    assert!(list.unranked.is_empty());
    let new = seed(&store, Platform::Psn, "F");
    store
        .place_tier_list_game(list.id, &new, Some(list.tiers[0].id), 1, now())
        .unwrap();
    let updated = store.tier_list(list.id).unwrap().unwrap();
    assert_eq!(updated.tiers[0].games[1].game.key, new);
}

#[test]
fn import_never_overwrites_and_suffixes_name() {
    let store = library();
    let json = file().to_string();
    let original = store.import_tier_list(&json, now()).unwrap();
    let first = store.import_tier_list(&json, now()).unwrap();
    let second = store.import_tier_list(&json, now()).unwrap();
    let lists = store.tier_lists().unwrap();
    assert_eq!(
        lists
            .iter()
            .map(|l| (l.id, l.name.as_str()))
            .collect::<Vec<_>>(),
        [
            (second.list_id, "Mis platinos (importada)"),
            (first.list_id, "Mis platinos (importada)"),
            (original.list_id, "Mis platinos"),
        ]
    );
}

#[test]
fn import_reserves_space_for_suffix_in_long_unicode_names() {
    let store = library();
    let mut data = file();
    data["name"] = json!("á".repeat(80));
    let json = data.to_string();
    store.import_tier_list(&json, now()).unwrap();
    let result = store.import_tier_list(&json, now()).unwrap();
    let list = store.tier_list(result.list_id).unwrap().unwrap();
    assert_eq!(list.name.chars().count(), 80);
    assert!(list.name.ends_with(" (importada)"));
}

#[test]
fn manual_import_keeps_games_when_unranked() {
    let store = library();
    let mut data = file();
    data["source"] = json!({"kind": "MANUAL", "platform": null});
    let id = store
        .import_tier_list(&data.to_string(), now())
        .unwrap()
        .list_id;
    let list = store.tier_list(id).unwrap().unwrap();
    assert_eq!(list.source.platform, None);
    let key = &list.tiers[0].games[0].game.key;
    store.place_tier_list_game(id, key, None, 0, now()).unwrap();
    let updated = store.tier_list(id).unwrap().unwrap();
    assert!(updated.unranked.iter().any(|game| game.game.key == *key));
}

#[test]
fn import_rejects_invalid_files() {
    let store = library();
    let mut invalid = vec!["sin JSON".into()];
    for value in [json!("true"), Value::Null] {
        let mut data = file();
        data["tiers"][1]["games"][0]["manual"] = value;
        invalid.push(data.to_string());
    }
    for (pointer, value) in [
        ("/format", json!("otro")),
        ("/version", json!(2)),
        ("/name", json!(" ")),
        ("/source/kind", json!("OTRO")),
        ("/source/platform", json!("OTRA")),
        ("/tiers/1/color", json!("rojo")),
        ("/tiers/1/name", json!("a".repeat(25))),
        ("/tiers", json!([])),
        ("/tiers", json!(vec![file()["tiers"][0].clone(); 21])),
        ("/tiers/1/games/0/id", json!(1)),
        ("/added", Value::Null),
        ("/excluded/0/platform", json!("OTRA")),
    ] {
        let mut data = file();
        *data.pointer_mut(pointer).unwrap() = value;
        invalid.push(data.to_string());
    }
    for json in invalid {
        assert!(
            matches!(
                store.import_tier_list(&json, now()),
                Err(StoreError::InvalidTierListFile(_))
            ),
            "{json}"
        );
        assert!(store.tier_lists().unwrap().is_empty());
    }
}

#[test]
fn import_keeps_first_occurrence_even_for_missing_games() {
    let store = library();
    let mut data = file();
    let b = data["tiers"][0]["games"][0].clone();
    let missing = json!({"platform":"XBOX", "id":"B", "title":"Ausente"});
    data["tiers"][1]["games"] = json!([b, missing]);
    data["added"] = json!([b, missing]);
    data["excluded"] = json!([missing, b]);
    let result = store.import_tier_list(&data.to_string(), now()).unwrap();
    assert_eq!(result.skipped, 1);
    let list = store.tier_list(result.list_id).unwrap().unwrap();
    assert_eq!(list.tiers[0].games[0].game.title, "Juego B");
    assert!(list.tiers[1].games.is_empty());
}

#[test]
fn import_notifies_only_after_commit() {
    let store = library();
    let seen = Arc::new(Mutex::new(Vec::new()));
    let sink = Arc::clone(&seen);
    let reader = store.clone();
    let listener = store.add_listener(Arc::new(move |topics| {
        sink.lock()
            .unwrap()
            .push((topics.clone(), reader.tier_lists().unwrap().len()));
    }));
    let mut data = file();
    data["excluded"][0]["platform"] = json!("OTRA");
    assert!(store.import_tier_list(&data.to_string(), now()).is_err());
    store.import_tier_list(&file().to_string(), now()).unwrap();
    store.remove_listener(listener);
    assert_eq!(
        *seen.lock().unwrap(),
        [(BTreeSet::from([ChangeTopic::TierLists]), 1)]
    );
}
