//! Pruebas de las tier lists a través de la fachada pública.
#![allow(clippy::unwrap_used)]

mod common;

use std::time::Duration;

use common::open_test_core;
use logros_ffi::{
    CoreError, DataTopic, Game, GameKey, Platform, Progress, TierDraft, TierListSource,
    TierListSourceKind,
};

const SOURCE: TierListSource = TierListSource {
    kind: TierListSourceKind::Played,
    platform: Some(Platform::Steam),
};

fn game() -> Game {
    Game {
        key: GameKey {
            platform: Platform::Steam,
            external_id: "620".into(),
        },
        title: "Portal 2".into(),
        cover_url: Some("https://example.org/620.png".into()),
        icon_url: None,
        sub_platform: None,
        last_played_at_ms: Some(1_700_000_000_123),
        playtime_minutes: Some(60),
    }
}

#[test]
fn create_place_and_read_back() {
    let (_dir, core, _) = open_test_core();
    core.save_game_summary(
        game(),
        None,
        None,
        Some(Progress {
            earned: 5,
            total: 5,
        }),
    )
    .unwrap();
    let id = core.create_tier_list("Favoritos".into(), SOURCE).unwrap();
    let list = core.tier_list(id).unwrap().unwrap();
    assert_eq!(list.source, SOURCE);
    assert_eq!(list.unranked[0].game, game());
    assert!(list.unranked[0].completed);
    let tier_id = list.tiers[0].id;
    core.place_tier_list_game(id, game().key, Some(tier_id), 0)
        .unwrap();
    let ranked = core.tier_list(id).unwrap().unwrap();
    assert_eq!(ranked.tiers[0].games, list.unranked);
    assert!(ranked.unranked.is_empty());
    let summaries = core.tier_lists().unwrap();
    assert_eq!(summaries[0].id, id);
    assert_eq!(summaries[0].name, "Favoritos");
    assert_eq!(summaries[0].source, SOURCE);
    assert_eq!((summaries[0].ranked, summaries[0].total), (1, 1));
    assert_eq!(summaries[0].preview, list.unranked);
}

#[test]
fn edit_and_round_trip_manual_list() {
    let (_dir, core, _) = open_test_core();
    core.save_game_summary(game(), None, None, None).unwrap();
    let id = core.create_tier_list("Jugados".into(), SOURCE).unwrap();
    let manual = TierListSource {
        kind: TierListSourceKind::Manual,
        platform: None,
    };
    core.update_tier_list(id, "Manual".into(), manual).unwrap();
    core.set_tier_list_tiers(
        id,
        vec![TierDraft {
            id: None,
            name: "Top".into(),
            color: "#ABCDEF".into(),
        }],
    )
    .unwrap();
    core.add_tier_list_game(id, game().key).unwrap();
    let json = core.export_tier_list(id).unwrap();
    let imported = core.import_tier_list(json).unwrap();
    assert_ne!(imported.list_id, id);
    assert_eq!(imported.skipped, 0);
    let copy = core.tier_list(imported.list_id).unwrap().unwrap();
    assert_eq!(copy.source, manual);
    assert_eq!(copy.tiers[0].name, "Top");
    assert_eq!(copy.tiers[0].color, "#ABCDEF");
    assert_eq!(copy.unranked[0].game, game());
    core.remove_tier_list_game(copy.id, game().key).unwrap();
    assert!(
        core.tier_list(copy.id)
            .unwrap()
            .unwrap()
            .unranked
            .is_empty()
    );
    core.delete_tier_list(id).unwrap();
    assert_eq!(core.tier_list(id).unwrap(), None);
    assert_eq!(core.delete_tier_list(id), Err(CoreError::NotFound));
}

#[test]
fn place_with_unknown_tier_returns_not_found() {
    let (_dir, core, _) = open_test_core();
    let id = core.create_tier_list("Jugados".into(), SOURCE).unwrap();
    assert_eq!(
        core.place_tier_list_game(id, game().key, Some(-1), 0),
        Err(CoreError::NotFound)
    );
}

#[test]
fn invalid_tiers_return_invalid_input_with_message() {
    let (_dir, core, _) = open_test_core();
    let id = core.create_tier_list("Jugados".into(), SOURCE).unwrap();
    assert_eq!(
        core.set_tier_list_tiers(id, vec![]),
        Err(CoreError::InvalidInput {
            message: "Una tier list necesita entre 1 y 20 niveles.".into(),
        })
    );
}

#[test]
fn import_invalid_file_returns_spanish_message() {
    let (_dir, core, _) = open_test_core();
    assert_eq!(
        core.import_tier_list("{".into()),
        Err(CoreError::InvalidInput {
            message: "El archivo no es una tier list válida.".into(),
        })
    );
}

#[test]
fn writes_emit_tier_lists_data_topic() {
    let (_dir, core, listener) = open_test_core();
    core.create_tier_list("Jugados".into(), SOURCE).unwrap();
    assert_eq!(
        listener.wait_for_topic(DataTopic::TierLists, Duration::from_secs(5)),
        Some(vec![DataTopic::TierLists])
    );
}
