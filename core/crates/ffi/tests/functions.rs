//! Pruebas de las funciones puras exportadas por la fachada `logros-ffi`.
#![allow(clippy::unwrap_used, clippy::expect_used)]

use chrono::DateTime;
use logros_ffi::{
    AchievementKey, AwardCount, DayPeriod, GameKey, HourlyActivityPoint, Platform, Progress,
    RaAwardKind, RaGameAward, Rank, Rarity, StatGameInput, StatUnlockInput, YearMonth,
    build_stats_report, clean_npsso, format_duration_es, is_completed, mean_completion,
    psn_authorize_url, psn_code_from_redirect, psn_npsso_page_url, psn_redirect_uri,
    psn_web_login_url, rank, rarity,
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
        subset_ra_awards: Vec::new(),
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

fn rfc3339_ms(iso: &str) -> i64 {
    DateTime::parse_from_rfc3339(iso)
        .unwrap()
        .timestamp_millis()
}

fn sample_two_unlocks(first_ms: i64, second_ms: i64) -> (Vec<StatGameInput>, Vec<StatUnlockInput>) {
    let game_key = GameKey {
        platform: Platform::Steam,
        external_id: "620".to_owned(),
    };
    let games = vec![StatGameInput {
        subset_ra_awards: Vec::new(),
        key: game_key.clone(),
        title: "Portal 2".to_owned(),
        sub_platform: None,
        base: Progress {
            earned: 2,
            total: 10,
        },
        dlc: Progress {
            earned: 0,
            total: 0,
        },
        platinum_at_ms: None,
        first_unlock_at_ms: Some(first_ms),
        last_base_unlock_at_ms: Some(second_ms),
        ra_award: None,
        cover_url: None,
    }];
    let unlocks = vec![
        StatUnlockInput {
            key: AchievementKey {
                game: game_key.clone(),
                external_id: "a1".to_owned(),
            },
            game_title: "Portal 2".to_owned(),
            achievement_name: "Despertar".to_owned(),
            tier: None,
            points: None,
            global_rarity_percent: Some(40.0),
            unlocked_at_ms: first_ms,
            hardcore_at_ms: None,
            icon_url: None,
        },
        StatUnlockInput {
            key: AchievementKey {
                game: game_key,
                external_id: "a2".to_owned(),
            },
            game_title: "Portal 2".to_owned(),
            achievement_name: "Portal".to_owned(),
            tier: None,
            points: None,
            global_rarity_percent: Some(30.0),
            unlocked_at_ms: second_ms,
            hardcore_at_ms: None,
            icon_url: None,
        },
    ];
    (games, unlocks)
}

#[test]
fn fixed_offset_zones_group_by_local_day_like_equivalent_iana_zones() {
    let now_ms = rfc3339_ms("2024-04-01T12:00:00Z");

    // 2024-03-31T21:30Z y 22:30Z: mismo día en UTC; días consecutivos (31 mar y 1 abr) en UTC+02:00.
    let (games_plus2, unlocks_plus2) = sample_two_unlocks(
        rfc3339_ms("2024-03-31T21:30:00Z"),
        rfc3339_ms("2024-03-31T22:30:00Z"),
    );
    let report_utc_2 = build_stats_report(
        None,
        games_plus2.clone(),
        unlocks_plus2.clone(),
        now_ms,
        "UTC".to_owned(),
    );
    let report_johannesburg = build_stats_report(
        None,
        games_plus2.clone(),
        unlocks_plus2.clone(),
        now_ms,
        "Africa/Johannesburg".to_owned(),
    );
    assert_eq!(report_utc_2.highlights.longest_streak_days, 1);
    assert_eq!(report_johannesburg.highlights.longest_streak_days, 2);

    for zone in ["GMT+02:00", "UTC+02:00", "+02:00", "+0200", "+02", "GMT+02"] {
        let report = build_stats_report(
            None,
            games_plus2.clone(),
            unlocks_plus2.clone(),
            now_ms,
            zone.to_owned(),
        );
        assert_eq!(report, report_johannesburg, "zona fija {zone}");
    }

    // 2024-03-31T18:00Z y 18:45Z: mismo día en UTC y en +05:00; días consecutivos en +05:30.
    let (games_530, unlocks_530) = sample_two_unlocks(
        rfc3339_ms("2024-03-31T18:00:00Z"),
        rfc3339_ms("2024-03-31T18:45:00Z"),
    );
    let report_utc_530 = build_stats_report(
        None,
        games_530.clone(),
        unlocks_530.clone(),
        now_ms,
        "UTC".to_owned(),
    );
    let report_kolkata = build_stats_report(
        None,
        games_530.clone(),
        unlocks_530.clone(),
        now_ms,
        "Asia/Kolkata".to_owned(),
    );
    assert_eq!(report_utc_530.highlights.longest_streak_days, 1);
    assert_eq!(report_kolkata.highlights.longest_streak_days, 2);

    for zone in ["+05:30", "+0530", "UTC+05:30", "GMT+05:30"] {
        let report = build_stats_report(
            None,
            games_530.clone(),
            unlocks_530.clone(),
            now_ms,
            zone.to_owned(),
        );
        assert_eq!(report, report_kolkata, "zona fija {zone}");
    }

    // Desfase negativo: UTC-05:00 coincide con America/Bogota.
    let (games_minus5, unlocks_minus5) = sample_two_unlocks(
        rfc3339_ms("2024-03-01T02:00:00Z"),
        rfc3339_ms("2024-03-01T06:00:00Z"),
    );
    let report_bogota = build_stats_report(
        None,
        games_minus5.clone(),
        unlocks_minus5.clone(),
        now_ms,
        "America/Bogota".to_owned(),
    );
    assert_eq!(report_bogota.highlights.longest_streak_days, 2);
    for zone in ["UTC-05:00", "GMT-05:00", "-05:00", "-0500", "-05"] {
        let report = build_stats_report(
            None,
            games_minus5.clone(),
            unlocks_minus5.clone(),
            now_ms,
            zone.to_owned(),
        );
        assert_eq!(report, report_bogota, "zona fija {zone}");
    }

    // Z y límites válidos (±18:00).
    let report_z = build_stats_report(
        None,
        games_plus2.clone(),
        unlocks_plus2.clone(),
        now_ms,
        "Z".to_owned(),
    );
    assert_eq!(report_z, report_utc_2);

    let (games_18, unlocks_18) = sample_two_unlocks(
        rfc3339_ms("2024-03-31T05:30:00Z"),
        rfc3339_ms("2024-03-31T06:30:00Z"),
    );
    let report_plus_18 = build_stats_report(
        None,
        games_18.clone(),
        unlocks_18.clone(),
        now_ms,
        "+18:00".to_owned(),
    );
    assert_eq!(report_plus_18.highlights.longest_streak_days, 2);

    // Identificadores inválidos o fuera de rango (±18:00) siguen cayendo a UTC.
    for invalid in [
        "Zona/Inventada",
        "+18:01",
        "-18:01",
        "+19:00",
        "+05:60",
        "GMTZ",
        "UTC+5",
        "",
    ] {
        let report = build_stats_report(
            None,
            games_plus2.clone(),
            unlocks_plus2.clone(),
            now_ms,
            invalid.to_owned(),
        );
        assert_eq!(report, report_utc_2, "identificador inválido {invalid}");
    }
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

#[test]
fn stats_report_counts_ra_subset_awards_like_the_website() {
    let award = |kind| RaGameAward {
        kind,
        at_ms: 1_700_000_000_000,
    };
    let games = vec![StatGameInput {
        key: GameKey {
            platform: Platform::RetroAchievements,
            external_id: "515".to_owned(),
        },
        title: "Pokémon Emerald".to_owned(),
        sub_platform: None,
        base: Progress {
            earned: 5,
            total: 10,
        },
        dlc: Progress {
            earned: 12,
            total: 12,
        },
        platinum_at_ms: None,
        first_unlock_at_ms: None,
        last_base_unlock_at_ms: None,
        ra_award: Some(award(RaAwardKind::BeatenHardcore)),
        subset_ra_awards: vec![award(RaAwardKind::Mastered), award(RaAwardKind::Completed)],
        cover_url: None,
    }];
    let report = build_stats_report(None, games, Vec::new(), 1_700_000_000_000, "UTC".to_owned());
    let awards = report.platform_breakdown.ra_awards;
    assert_eq!(awards.len(), 3);
    for kind in [
        RaAwardKind::Mastered,
        RaAwardKind::Completed,
        RaAwardKind::BeatenHardcore,
    ] {
        assert!(awards.contains(&AwardCount { kind, count: 1 }), "{kind:?}");
    }
    assert_eq!(report.highlights.ra_beaten_games, 1);
    assert_eq!(report.highlights.mean_completion, Some(50.0));
}

#[test]
fn stats_report_exposes_time_of_day_and_cumulative_timeline_in_local_zone() {
    // 2024-03-01T02:30Z -> 21:30 en America/Bogota (UTC-5), 02:30 en UTC.
    let first_ms = rfc3339_ms("2024-03-01T02:30:00Z");
    let second_ms = rfc3339_ms("2024-03-01T02:50:00Z");
    let (games, unlocks) = sample_two_unlocks(first_ms, second_ms);

    let bogota = build_stats_report(
        None,
        games.clone(),
        unlocks.clone(),
        second_ms,
        "America/Bogota".to_owned(),
    );
    assert_eq!(bogota.time_of_day.hours.len(), 24);
    assert_eq!(
        bogota.time_of_day.peak_hour,
        Some(HourlyActivityPoint {
            hour: 21,
            unlocks: 2,
        })
    );
    assert_eq!(
        bogota.time_of_day.peak_period.as_ref().map(|p| p.key),
        Some(DayPeriod::Night)
    );
    assert_eq!(bogota.cumulative_timeline.len(), 2);
    assert_eq!(bogota.cumulative_timeline[0].at_ms, first_ms);
    assert_eq!(bogota.cumulative_timeline[0].total_unlocks, 1);
    assert_eq!(bogota.cumulative_timeline[1].at_ms, second_ms);
    assert_eq!(bogota.cumulative_timeline[1].total_unlocks, 2);

    let utc = build_stats_report(None, games, unlocks, second_ms, "UTC".to_owned());
    assert_eq!(
        utc.time_of_day.peak_hour,
        Some(HourlyActivityPoint {
            hour: 2,
            unlocks: 2,
        })
    );
    assert_eq!(
        utc.time_of_day.peak_period.as_ref().map(|p| p.key),
        Some(DayPeriod::EarlyMorning)
    );
}
