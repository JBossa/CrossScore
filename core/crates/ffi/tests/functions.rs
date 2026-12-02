//! Pruebas de las funciones puras exportadas por la fachada `logros-ffi`.
#![allow(clippy::unwrap_used, clippy::expect_used)]

use logros_ffi::{
    AchievementKey, GameKey, Platform, Progress, RaAwardKind, Rank, Rarity, StatGameInput,
    StatUnlockInput, YearMonth, build_stats_report, clean_npsso, format_duration_es, is_completed,
    mean_completion, psn_authorize_url, psn_code_from_redirect, psn_npsso_page_url,
    psn_redirect_uri, psn_web_login_url, rank, rarity,
};

#[test]
fn rank_matches_metrics_thresholds() {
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
fn rarity_matches_metrics_thresholds() {
    assert_eq!(rarity(4.99), Rarity::UltraRare);
    assert_eq!(rarity(5.0), Rarity::VeryRare);
    assert_eq!(rarity(10.0), Rarity::Rare);
    assert_eq!(rarity(20.0), Rarity::Uncommon);
    assert_eq!(rarity(50.0), Rarity::Common);
}

#[test]
fn format_duration_es_matches_metrics_cases() {
    let ms_hour = 3_600_000_i64;
    let ms_day = 24 * ms_hour;
    assert_eq!(format_duration_es(23 * ms_day), "3 semanas, 2 días");
    assert_eq!(format_duration_es(51 * ms_day), "1 mes, 3 semanas");
    assert_eq!(format_duration_es(ms_day), "1 día");
    assert_eq!(format_duration_es(5 * ms_hour), "5 horas");
    assert_eq!(format_duration_es(20 * 60_000), "menos de 1 hora");
}

#[test]
fn format_duration_es_extreme_values_do_not_panic() {
    assert_eq!(format_duration_es(i64::MIN), "menos de 1 hora");
    let max_formatted = format_duration_es(i64::MAX);
    assert!(!max_formatted.is_empty());
    assert_ne!(max_formatted, "menos de 1 hora");
}

#[test]
fn is_completed_and_mean_completion_delegate_to_metrics() {
    assert!(is_completed(
        Progress {
            earned: 10,
            total: 10
        },
        false,
        None
    ));
    assert!(is_completed(
        Progress {
            earned: 3,
            total: 10
        },
        true,
        None
    ));
    assert!(is_completed(
        Progress {
            earned: 8,
            total: 10
        },
        false,
        Some(RaAwardKind::Mastered),
    ));
    assert!(!is_completed(
        Progress {
            earned: 8,
            total: 10
        },
        false,
        Some(RaAwardKind::BeatenHardcore),
    ));

    assert_eq!(
        mean_completion(vec![
            Progress {
                earned: 1,
                total: 2
            },
            Progress {
                earned: 5,
                total: 5
            },
            Progress {
                earned: 0,
                total: 10
            },
            Progress {
                earned: 0,
                total: 0
            },
        ]),
        Some(75.0)
    );
    assert_eq!(
        mean_completion(vec![Progress {
            earned: 0,
            total: 10
        }]),
        None
    );
}

#[test]
fn unknown_zone_id_falls_back_to_utc() {
    // 2024-03-01T02:00:00Z -> en UTC es marzo 2024; en America/Bogota (UTC-5) sería febrero 2024.
    let ts_ms = 1_709_258_400_000_i64;
    let game_key = GameKey {
        platform: Platform::Steam,
        external_id: "620".to_owned(),
    };
    let games = vec![StatGameInput {
        key: game_key.clone(),
        title: "Portal 2".to_owned(),
        sub_platform: None,
        base: Progress {
            earned: 1,
            total: 10,
        },
        dlc: Progress {
            earned: 0,
            total: 0,
        },
        platinum_at_ms: None,
        first_unlock_at_ms: Some(ts_ms),
        last_base_unlock_at_ms: Some(ts_ms),
        ra_award: None,
        cover_url: None,
    }];
    let unlocks = vec![StatUnlockInput {
        key: AchievementKey {
            game: game_key,
            external_id: "a1".to_owned(),
        },
        game_title: "Portal 2".to_owned(),
        achievement_name: "Despertar".to_owned(),
        tier: None,
        points: None,
        global_rarity_percent: Some(40.0),
        unlocked_at_ms: ts_ms,
        hardcore_at_ms: None,
        icon_url: None,
    }];

    let report_unknown = build_stats_report(
        None,
        games.clone(),
        unlocks.clone(),
        ts_ms,
        "Zona/Inventada".to_owned(),
    );
    let report_utc = build_stats_report(
        None,
        games.clone(),
        unlocks.clone(),
        ts_ms,
        "UTC".to_owned(),
    );
    let report_bogota =
        build_stats_report(None, games, unlocks, ts_ms, "America/Bogota".to_owned());

    assert_eq!(report_unknown, report_utc);
    assert_eq!(
        report_unknown.highlights.best_month.unwrap().month,
        YearMonth {
            year: 2024,
            month: 3
        }
    );
    assert_eq!(
        report_bogota.highlights.best_month.unwrap().month,
        YearMonth {
            year: 2024,
            month: 2
        }
    );
}

#[test]
fn psn_web_helpers_delegate_to_psn_auth() {
    assert_eq!(psn_web_login_url(), "https://www.playstation.com");
    assert_eq!(
        psn_redirect_uri(),
        "com.scee.psxandroid.scecompcall://redirect"
    );
    assert_eq!(
        psn_npsso_page_url(),
        "https://ca.account.sony.com/api/v1/ssocookie"
    );
    assert!(
        psn_authorize_url()
            .starts_with("https://ca.account.sony.com/api/authz/v3/oauth/authorize?")
    );
    assert_eq!(
        psn_code_from_redirect(
            "com.scee.psxandroid.scecompcall://redirect?code=v3.abc%2B1&cid=xyz".to_owned()
        ),
        Some("v3.abc%2B1".to_owned())
    );
    assert_eq!(
        clean_npsso("  {\"npsso\":\"abc123\"}  ".to_owned()),
        "abc123"
    );
}
