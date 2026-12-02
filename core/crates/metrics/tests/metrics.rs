//! Pruebas de métricas básicas (progreso, completado, rango, rareza y duración de completado).
//! Portadas de `MetricsTest.kt`.

#![allow(clippy::unwrap_used)]

use std::collections::BTreeSet;

use chrono::{DateTime, TimeDelta, Utc};
use logros_metrics::{
    Rank, Rarity, group_progress, is_completed, mean_completion, rank, rarity, time_to_completion,
};
use logros_model::{Achievement, AchievementKey, GameKey, Platform, Progress, RaAwardKind};

// --- Portadas de MetricsTest.kt ---

#[test]
fn juego_sin_logros_no_tiene_porcentaje() {
    assert_eq!(Progress::new(0, 0).percent(), None);
}

#[test]
fn mean_completion_ignora_ganados_cero_y_sin_logros() {
    assert_eq!(
        mean_completion(&[
            Progress::new(1, 2),
            Progress::new(5, 5),
            Progress::new(0, 10),
            Progress::new(0, 0),
        ]),
        Some(75.0),
    );
}

#[test]
fn mean_completion_sin_juegos_validos_es_null() {
    assert_eq!(mean_completion(&[Progress::new(0, 10)]), None);
}

#[test]
fn completado_con_todos_los_logros() {
    assert!(is_completed(Progress::new(10, 10), false, None));
}

#[test]
fn completado_con_platino() {
    assert!(is_completed(Progress::new(3, 10), true, None));
}

#[test]
fn completado_con_premio_mastered() {
    assert!(is_completed(
        Progress::new(8, 10),
        false,
        Some(RaAwardKind::Mastered),
    ));
}

#[test]
fn completado_con_premio_completed() {
    assert!(is_completed(
        Progress::new(8, 10),
        false,
        Some(RaAwardKind::Completed),
    ));
}

#[test]
fn beaten_no_cuenta_como_completado() {
    assert!(!is_completed(
        Progress::new(8, 10),
        false,
        Some(RaAwardKind::BeatenHardcore),
    ));
}

#[test]
fn rangos() {
    assert_eq!(rank(100.0), Rank::S);
    assert_eq!(rank(80.0), Rank::A);
    assert_eq!(rank(79.9), Rank::B);
    assert_eq!(rank(60.0), Rank::B);
    assert_eq!(rank(40.0), Rank::C);
    assert_eq!(rank(20.0), Rank::D);
    assert_eq!(rank(0.1), Rank::E);
    assert_eq!(rank(0.0), Rank::F);
}

#[test]
fn rarezas() {
    assert_eq!(rarity(4.99), Rarity::UltraRare);
    assert_eq!(rarity(5.0), Rarity::VeryRare);
    assert_eq!(rarity(10.0), Rarity::Rare);
    assert_eq!(rarity(20.0), Rarity::Uncommon);
    assert_eq!(rarity(50.0), Rarity::Common);
}

// --- Cobertura adicional de la interfaz pública ---

#[test]
fn group_progress_counts_unlocked_in_group() {
    let game = GameKey {
        platform: Platform::Steam,
        external_id: "400".into(),
    };
    let mk = |id: &str| Achievement {
        key: AchievementKey {
            game: game.clone(),
            external_id: id.into(),
        },
        group_id: "base".into(),
        name: id.into(),
        description: String::new(),
        icon_url: None,
        tier: None,
        points: None,
        global_rarity_percent: None,
        hidden: false,
        display_order: 0,
    };
    let achievements = vec![mk("a"), mk("b"), mk("c")];
    let unlocked = BTreeSet::from([
        achievements[0].key.clone(),
        AchievementKey {
            game: game.clone(),
            external_id: "other".into(),
        },
    ]);

    assert_eq!(
        group_progress(&achievements, &unlocked),
        Progress::new(1, 3)
    );
}

#[test]
fn time_to_completion_returns_elapsed_delta() {
    let first = DateTime::<Utc>::from_timestamp(1_000, 0).unwrap();
    let completed = DateTime::<Utc>::from_timestamp(4_600, 0).unwrap();
    assert_eq!(time_to_completion(first, completed), TimeDelta::hours(1));
}

#[test]
fn rank_and_rarity_all_preserve_kotlin_order() {
    assert_eq!(
        Rank::ALL,
        [
            Rank::S,
            Rank::A,
            Rank::B,
            Rank::C,
            Rank::D,
            Rank::E,
            Rank::F,
        ]
    );
    assert_eq!(
        Rarity::ALL,
        [
            Rarity::UltraRare,
            Rarity::VeryRare,
            Rarity::Rare,
            Rarity::Uncommon,
            Rarity::Common,
        ]
    );
}
