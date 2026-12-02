//! Pruebas del cálculo de nivel e historial de trofeos de PSN.
//! Portadas de `PsnLevelTest.kt`.

#![allow(clippy::unwrap_used)]

use chrono::{DateTime, Utc};
use logros_metrics::{
    PsnLevel, PsnLevelUp, psn_level, psn_level_history, psn_points_for_level, psn_trophy_points,
};
use logros_model::{AchievementKey, GameKey, Platform, Tier, Timestamp, UNKNOWN_UNLOCK_TIME};

fn key(id: &str) -> AchievementKey {
    AchievementKey {
        game: GameKey {
            platform: Platform::Psn,
            external_id: "NPWR1".into(),
        },
        external_id: id.into(),
    }
}

fn at(seconds: i64) -> Timestamp {
    DateTime::<Utc>::from_timestamp(seconds, 0).unwrap()
}

// --- Portadas de PsnLevelTest.kt ---

#[test]
fn points_per_tier() {
    assert_eq!(psn_trophy_points(Tier::Bronze), 15);
    assert_eq!(psn_trophy_points(Tier::Silver), 30);
    assert_eq!(psn_trophy_points(Tier::Gold), 90);
    assert_eq!(psn_trophy_points(Tier::Platinum), 300);
}

#[test]
fn level_one_starts_at_zero() {
    assert_eq!(
        psn_level(0),
        PsnLevel {
            level: 1,
            progress_percent: 0.0,
        }
    );
    let l = psn_level(59);
    assert_eq!(l.level, 1);
    assert!((l.progress_percent - 98.33).abs() <= 0.01);
}

#[test]
fn worked_examples() {
    assert_eq!(
        psn_level(3_000),
        PsnLevel {
            level: 51,
            progress_percent: 0.0,
        }
    );
    let l = psn_level(20_000);
    assert_eq!(l.level, 211);
    assert!((l.progress_percent - 24.44).abs() <= 0.01);
    assert_eq!(psn_level(5_940).level, 100);
    assert_eq!(psn_level(14_940).level, 200);
}

#[test]
fn max_level() {
    assert_eq!(psn_points_for_level(999), 1_631_340);
    assert_eq!(
        psn_level(1_631_340),
        PsnLevel {
            level: 999,
            progress_percent: 0.0,
        }
    );
    assert_eq!(psn_level(9_999_999).level, 999);
}

#[test]
fn points_for_level_matches_level() {
    assert_eq!(psn_points_for_level(1), 0);
    for n in [1, 2, 99, 100, 101, 199, 200, 300, 600, 900, 998, 999] {
        assert_eq!(psn_level(psn_points_for_level(n)).level, n, "level {n}");
    }
}

#[test]
fn history_lists_each_level_up_with_its_trophy() {
    let unlocks = vec![
        (key("p1"), Tier::Platinum, at(1_000)),
        (key("p2"), Tier::Platinum, at(2_000)),
        (key("p3"), Tier::Platinum, at(3_000)),
        (key("p4"), Tier::Platinum, at(4_000)),
    ];
    let history = psn_level_history(&unlocks);
    assert_eq!(history.len(), 20);
    assert_eq!(history.last().unwrap().level, 21);
    assert_eq!(
        history.iter().take(5).map(|u| u.level).collect::<Vec<_>>(),
        (2..=6).collect::<Vec<_>>(),
    );
    assert_eq!(
        history[0],
        PsnLevelUp {
            level: 2,
            at: at(1_000),
            trophy: key("p1"),
        }
    );
    assert!(
        history
            .iter()
            .take(5)
            .all(|u| u.trophy == key("p1") && u.at == at(1_000))
    );
    assert!(
        history
            .iter()
            .rev()
            .take(5)
            .all(|u| u.trophy == key("p4") && u.at == at(4_000))
    );
}

#[test]
fn history_sorts_by_date_then_key() {
    let unlocks = vec![
        (key("b"), Tier::Platinum, at(2_000)),
        (key("a"), Tier::Platinum, at(2_000)),
        (key("c"), Tier::Platinum, at(1_000)),
    ];
    let mut trophies = Vec::new();
    for up in psn_level_history(&unlocks) {
        if !trophies.contains(&up.trophy) {
            trophies.push(up.trophy);
        }
    }
    assert_eq!(trophies, vec![key("c"), key("a"), key("b")]);
}

#[test]
fn history_skips_unknown_dates() {
    let unlocks = vec![
        (key("x"), Tier::Platinum, UNKNOWN_UNLOCK_TIME),
        (key("y"), Tier::Platinum, at(1_000)),
    ];
    let history = psn_level_history(&unlocks);
    assert_eq!(
        history.iter().map(|u| u.level).collect::<Vec<_>>(),
        (2..=6).collect::<Vec<_>>(),
    );
    assert!(history.iter().all(|u| u.trophy != key("x")));
}

// --- Límites fuera de rango (Review Focus 5) ---

#[test]
fn psn_level_clamps_out_of_range_inputs() {
    assert_eq!(psn_points_for_level(0), 0);
    assert_eq!(psn_points_for_level(5000), 1_631_340);
    assert_eq!(
        psn_level(-10),
        PsnLevel {
            level: 1,
            progress_percent: 0.0,
        }
    );
}
