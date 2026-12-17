//! Pruebas del informe de estadísticas (`build_stats_report`).
//! Portadas de `StatsTest.kt`.

#![allow(clippy::unwrap_used)]

use std::collections::BTreeMap;

use chrono::{DateTime, FixedOffset, TimeDelta, Utc};
use logros_metrics::{
    CompletionBucket, CompletionRecord, CumulativePoint, CumulativeUnlockPoint, DayPeriod,
    DistributionSlice, HourlyActivityPoint, MonthlyActivityPoint, Rank, Rarity, RarityBreakdown,
    StatGameInput, StatUnlockInput, YearMonth, build_stats_report, psn_level, psn_level_history,
};
use logros_model::{
    AchievementKey, GameKey, Platform, Progress, RaAwardKind, RaGameAward, Tier, Timestamp,
    UNKNOWN_UNLOCK_TIME,
};

fn parse_ts(s: &str) -> Timestamp {
    DateTime::parse_from_rfc3339(s).unwrap().with_timezone(&Utc)
}

fn now() -> Timestamp {
    parse_ts("2026-03-15T12:00:00Z")
}

fn ym(year: i32, month: u32) -> YearMonth {
    YearMonth::new(year, month).unwrap()
}

fn game(id: &str) -> StatGameInput {
    StatGameInput {
        key: GameKey {
            platform: Platform::Steam,
            external_id: id.into(),
        },
        title: format!("Game {id}"),
        sub_platform: None,
        base: Progress::new(0, 10),
        dlc: Progress::new(0, 0),
        platinum_at: None,
        first_unlock_at: None,
        last_base_unlock_at: None,
        ra_award: None,
        subset_ra_awards: Vec::new(),
        cover_url: None,
    }
}

fn unlock(game_id: &str, ach_id: &str) -> StatUnlockInput {
    StatUnlockInput {
        key: AchievementKey {
            game: GameKey {
                platform: Platform::Steam,
                external_id: game_id.into(),
            },
            external_id: ach_id.into(),
        },
        game_title: format!("Game {game_id}"),
        achievement_name: format!("Ach {ach_id}"),
        tier: None,
        points: None,
        global_rarity_percent: None,
        unlocked_at: now(),
        hardcore_at: None,
        icon_url: None,
    }
}

// --- Portadas de StatsTest.kt ---

#[test]
fn empty_library_produces_empty_lists_and_nulls() {
    let r = build_stats_report(None, &[], &[], now(), &Utc);
    assert_eq!(r.filter, None);
    assert_eq!(r.highlights.total_games, 0);
    assert_eq!(r.highlights.started_games, 0);
    assert_eq!(r.highlights.completed_games, 0);
    assert_eq!(r.highlights.platinum_or_full_games, 0);
    assert_eq!(r.highlights.ra_beaten_games, 0);
    assert_eq!(r.highlights.total_unlocks, 0);
    assert_eq!(r.highlights.dated_unlocks, 0);
    assert_eq!(r.highlights.undated_unlocks, 0);
    assert_eq!(r.highlights.mean_completion, None);
    assert_eq!(r.highlights.best_month, None);
    assert_eq!(r.highlights.longest_streak_days, 0);
    assert_eq!(r.highlights.fastest_completion, None);
    assert_eq!(r.highlights.slowest_completion, None);
    assert!(r.highlights.rarest_unlocks.is_empty());
    assert!(r.games_by_category.is_empty());
    assert!(r.unlocks_by_platform.is_empty());
    assert_eq!(
        r.rarity,
        RarityBreakdown {
            slices: Vec::new(),
            unknown_count: 0,
        }
    );
    assert!(r.completion_buckets.is_empty());
    assert!(r.ranks.is_empty());
    assert!(r.monthly_activity.is_empty());
    assert!(r.cumulative_progression.is_empty());
    assert!(r.cumulative_timeline.is_empty());
    assert!(r.time_of_day.hours.is_empty());
    assert!(r.time_of_day.periods.is_empty());
    assert_eq!(r.time_of_day.peak_hour, None);
    assert_eq!(r.time_of_day.peak_period, None);
    assert_eq!(r.psn_level_timeline, None);
}

#[test]
fn rarity_breakdown_separates_five_tiers_and_counts_unknown_without_inflating_common() {
    let mk = |ach_id: &str, rarity: Option<f64>| StatUnlockInput {
        global_rarity_percent: rarity,
        ..unlock("1", ach_id)
    };
    let unlocks = vec![
        mk("u1", Some(1.2)),
        mk("u2", Some(4.99)),
        mk("vr", Some(5.0)),
        mk("r", Some(15.0)),
        mk("unc", Some(49.9)),
        mk("com", Some(50.0)),
        mk("unk1", None),
        mk("unk2", None),
    ];
    let report = build_stats_report(None, &[], &unlocks, now(), &Utc);
    assert_eq!(report.rarity.unknown_count, 2);
    assert_eq!(
        report
            .rarity
            .slices
            .iter()
            .map(|s| s.key)
            .collect::<Vec<_>>(),
        Rarity::ALL.to_vec(),
    );
    let by_rarity: BTreeMap<Rarity, i32> = report
        .rarity
        .slices
        .iter()
        .map(|s| (s.key, s.count))
        .collect();
    assert_eq!(
        by_rarity,
        BTreeMap::from([
            (Rarity::UltraRare, 2),
            (Rarity::VeryRare, 1),
            (Rarity::Rare, 1),
            (Rarity::Uncommon, 1),
            (Rarity::Common, 1),
        ]),
    );
    let sum_fraction: f64 = report.rarity.slices.iter().map(|s| s.fraction).sum();
    assert!((sum_fraction - 1.0).abs() <= 1e-9);
    assert_eq!(
        report
            .highlights
            .rarest_unlocks
            .iter()
            .map(|u| u.key.external_id.as_str())
            .collect::<Vec<_>>(),
        vec!["u1", "u2", "vr", "r", "unc"],
    );
}

#[test]
fn completion_buckets_and_ranks_exclude_zero_total_games_and_handle_boundaries() {
    let mk = |id: &str, earned: i32, total: i32| StatGameInput {
        base: Progress::new(earned, total),
        ..game(id)
    };
    let games = vec![
        mk("no-ach", 0, 0),
        mk("zero", 0, 100),
        mk("low", 1, 100),
        mk("midlow", 25, 100),
        mk("midhigh", 50, 100),
        mk("nearfull", 75, 100),
        mk("complete", 100, 100),
    ];
    let report = build_stats_report(None, &games, &[], now(), &Utc);

    let buckets: BTreeMap<CompletionBucket, i32> = report
        .completion_buckets
        .iter()
        .map(|s| (s.key, s.count))
        .collect();
    assert_eq!(
        buckets,
        BTreeMap::from([
            (CompletionBucket::Zero, 1),
            (CompletionBucket::Low, 1),
            (CompletionBucket::MidLow, 1),
            (CompletionBucket::MidHigh, 1),
            (CompletionBucket::NearFull, 1),
            (CompletionBucket::Complete, 1),
        ]),
    );
    let bucket_sum: f64 = report.completion_buckets.iter().map(|s| s.fraction).sum();
    assert!((bucket_sum - 1.0).abs() <= 1e-9);

    let ranks: BTreeMap<Rank, i32> = report.ranks.iter().map(|s| (s.key, s.count)).collect();
    assert_eq!(
        ranks,
        BTreeMap::from([
            (Rank::S, 1), // 100
            (Rank::A, 0),
            (Rank::B, 1), // 75
            (Rank::C, 1), // 50
            (Rank::D, 1), // 25
            (Rank::E, 1), // 1
            (Rank::F, 1), // 0
        ]),
    );
    let rank_sum: f64 = report.ranks.iter().map(|s| s.fraction).sum();
    assert!((rank_sum - 1.0).abs() <= 1e-9);
}

#[test]
fn monthly_activity_fills_empty_months_across_year_boundary_ignores_unknown_and_matches_cumulative()
{
    let dec = parse_ts("2025-12-10T10:00:00Z");
    let feb1 = parse_ts("2026-02-05T10:00:00Z");
    let feb2 = parse_ts("2026-02-20T10:00:00Z");

    let games = vec![
        StatGameInput {
            key: GameKey {
                platform: Platform::Psn,
                external_id: "1".into(),
            },
            base: Progress::new(4, 4),
            platinum_at: Some(feb2),
            first_unlock_at: Some(dec),
            ..game("1")
        },
        StatGameInput {
            key: GameKey {
                platform: Platform::RetroAchievements,
                external_id: "2".into(),
            },
            base: Progress::new(0, 10),
            ra_award: Some(RaGameAward {
                kind: RaAwardKind::BeatenHardcore,
                at: feb1,
            }),
            ..game("2")
        },
    ];
    let mk_psn_unlock = |ach_id: &str, at: Timestamp| StatUnlockInput {
        key: AchievementKey {
            game: GameKey {
                platform: Platform::Psn,
                external_id: "1".into(),
            },
            external_id: ach_id.into(),
        },
        unlocked_at: at,
        ..unlock("1", ach_id)
    };
    let unlocks = vec![
        mk_psn_unlock("a", dec),
        mk_psn_unlock("b", feb1),
        mk_psn_unlock("c", feb2),
        mk_psn_unlock("undated", UNKNOWN_UNLOCK_TIME),
    ];
    let report = build_stats_report(
        None,
        &games,
        &unlocks,
        parse_ts("2026-03-10T00:00:00Z"),
        &Utc,
    );

    assert_eq!(
        report.monthly_activity,
        vec![
            MonthlyActivityPoint {
                month: ym(2025, 12),
                unlocks: 1,
                completions: 0,
            },
            MonthlyActivityPoint {
                month: ym(2026, 1),
                unlocks: 0,
                completions: 0,
            },
            MonthlyActivityPoint {
                month: ym(2026, 2),
                unlocks: 2,
                completions: 1,
            },
            MonthlyActivityPoint {
                month: ym(2026, 3),
                unlocks: 0,
                completions: 0,
            },
        ],
    );
    assert_eq!(
        report.cumulative_progression,
        vec![
            CumulativePoint {
                month: ym(2025, 12),
                total_unlocks: 1,
            },
            CumulativePoint {
                month: ym(2026, 1),
                total_unlocks: 1,
            },
            CumulativePoint {
                month: ym(2026, 2),
                total_unlocks: 3,
            },
            CumulativePoint {
                month: ym(2026, 3),
                total_unlocks: 3,
            },
        ],
    );
    assert_eq!(
        report.highlights.dated_unlocks,
        report.cumulative_progression.last().unwrap().total_unlocks,
    );
    assert_eq!(report.highlights.total_unlocks, 4);
    assert_eq!(report.highlights.dated_unlocks, 3);
    assert_eq!(report.highlights.undated_unlocks, 1);
    assert_eq!(
        report.highlights.best_month.map(|m| m.month),
        Some(ym(2026, 2)),
    );
}

#[test]
fn longest_streak_deduplicates_same_day_crosses_year_and_handles_gaps() {
    let mk = |ach_id: &str, at: Timestamp| StatUnlockInput {
        unlocked_at: at,
        ..unlock("1", ach_id)
    };
    let unlocks = vec![
        // Racha de 3 días cruzando año (con varios logros el mismo día)
        mk("1", parse_ts("2025-12-30T08:00:00Z")),
        mk("2", parse_ts("2025-12-30T22:00:00Z")),
        mk("3", parse_ts("2025-12-31T12:00:00Z")),
        mk("4", parse_ts("2026-01-01T00:01:00Z")),
        // Hueco de 2 días (01-02 vacío) -> nueva racha de 2 días
        mk("5", parse_ts("2026-01-03T10:00:00Z")),
        mk("6", parse_ts("2026-01-04T10:00:00Z")),
        // Sin fecha: ignorado
        mk("7", UNKNOWN_UNLOCK_TIME),
    ];
    let report = build_stats_report(None, &[], &unlocks, now(), &Utc);
    assert_eq!(report.highlights.longest_streak_days, 3);
}

#[test]
fn fastest_and_slowest_completion_ignore_incomplete_unknown_and_inverted_dates() {
    let t0 = parse_ts("2026-01-01T00:00:00Z");
    let games = vec![
        StatGameInput {
            title: "Fast".into(),
            base: Progress::new(10, 10),
            first_unlock_at: Some(t0),
            last_base_unlock_at: Some(t0 + TimeDelta::hours(3)),
            ..game("fast")
        },
        StatGameInput {
            key: GameKey {
                platform: Platform::Psn,
                external_id: "slow".into(),
            },
            title: "Slow".into(),
            base: Progress::new(10, 10),
            first_unlock_at: Some(t0),
            platinum_at: Some(t0 + TimeDelta::days(10)),
            ..game("slow")
        },
        StatGameInput {
            title: "Inc".into(),
            base: Progress::new(5, 10),
            first_unlock_at: Some(t0),
            last_base_unlock_at: Some(t0 + TimeDelta::hours(1)),
            ..game("incomplete")
        },
        StatGameInput {
            title: "Unk".into(),
            base: Progress::new(10, 10),
            first_unlock_at: Some(UNKNOWN_UNLOCK_TIME),
            last_base_unlock_at: Some(t0 + TimeDelta::hours(1)),
            ..game("unknown")
        },
        StatGameInput {
            title: "Inv".into(),
            base: Progress::new(10, 10),
            first_unlock_at: Some(t0 + TimeDelta::hours(5)),
            last_base_unlock_at: Some(t0 + TimeDelta::hours(1)),
            ..game("inverted")
        },
        StatGameInput {
            key: GameKey {
                platform: Platform::RetroAchievements,
                external_id: "beaten".into(),
            },
            title: "Beaten".into(),
            base: Progress::new(8, 10),
            first_unlock_at: Some(t0),
            ra_award: Some(RaGameAward {
                kind: RaAwardKind::BeatenHardcore,
                at: t0 + TimeDelta::hours(2),
            }),
            ..game("beaten")
        },
    ];
    let report = build_stats_report(None, &games, &[], now(), &Utc);
    assert_eq!(
        report.highlights.fastest_completion,
        Some(CompletionRecord {
            game: GameKey {
                platform: Platform::Steam,
                external_id: "fast".into(),
            },
            title: "Fast".into(),
            duration: TimeDelta::hours(3),
            cover_url: None,
        }),
    );
    assert_eq!(
        report.highlights.slowest_completion,
        Some(CompletionRecord {
            game: GameKey {
                platform: Platform::Psn,
                external_id: "slow".into(),
            },
            title: "Slow".into(),
            duration: TimeDelta::days(10),
            cover_url: None,
        }),
    );
}

#[test]
fn psn_level_timeline_matches_psn_level_history_and_tracks_undated() {
    let t1 = parse_ts("2026-01-01T10:00:00Z");
    let t2 = parse_ts("2026-01-02T10:00:00Z");
    let mk_psn = |game_id: &str, ach_id: &str, game_title: &str, ach_name: &str, at: Timestamp| {
        StatUnlockInput {
            key: AchievementKey {
                game: GameKey {
                    platform: Platform::Psn,
                    external_id: game_id.into(),
                },
                external_id: ach_id.into(),
            },
            game_title: game_title.into(),
            achievement_name: ach_name.into(),
            tier: Some(Tier::Platinum),
            unlocked_at: at,
            ..unlock(game_id, ach_id)
        }
    };
    let unlocks = vec![
        mk_psn("g1", "p1", "Astro", "Platino 1", t1),
        mk_psn("g1", "p2", "Astro", "Platino 2", t2),
        mk_psn("g2", "p3", "Viejo", "Sin fecha", UNKNOWN_UNLOCK_TIME),
    ];
    let report = build_stats_report(Some(Platform::Psn), &[], &unlocks, now(), &Utc);
    let timeline = report.psn_level_timeline.unwrap();

    let history_input: Vec<_> = unlocks
        .iter()
        .map(|u| (u.key.clone(), u.tier.unwrap(), u.unlocked_at))
        .collect();
    let expected_history = psn_level_history(&history_input);
    assert_eq!(
        timeline
            .milestones
            .iter()
            .map(|m| m.level)
            .collect::<Vec<_>>(),
        expected_history.iter().map(|u| u.level).collect::<Vec<_>>(),
    );
    assert_eq!(timeline.milestones[0].trophy_name, "Platino 1");
    assert_eq!(timeline.milestones[0].game_title, "Astro");
    assert_eq!(timeline.undated_trophies, 1);
    assert_eq!(timeline.current_from_dated, psn_level(600));
    assert_eq!(timeline.current_from_all, psn_level(900));
    assert!(timeline.current_from_all.level > timeline.current_from_dated.level);

    // Al filtrar por Steam, psn_level_timeline es None.
    assert_eq!(
        build_stats_report(Some(Platform::Steam), &[], &unlocks, now(), &Utc).psn_level_timeline,
        None,
    );
}

#[test]
fn platform_specific_breakdown_counts_psn_ra_hardcore_softcore_awards_and_xbox_gamerscore() {
    let mk_ra_game = |id: &str, earned: i32, kind: RaAwardKind| StatGameInput {
        key: GameKey {
            platform: Platform::RetroAchievements,
            external_id: id.into(),
        },
        base: Progress::new(earned, 10),
        ra_award: Some(RaGameAward { kind, at: now() }),
        ..game(id)
    };
    let games = vec![
        mk_ra_game("r1", 10, RaAwardKind::Mastered),
        mk_ra_game("r2", 10, RaAwardKind::Completed),
        mk_ra_game("r3", 6, RaAwardKind::BeatenHardcore),
        mk_ra_game("r4", 5, RaAwardKind::BeatenSoftcore),
    ];
    let mk_unlock = |game_id: &str,
                     ach_id: &str,
                     platform: Platform,
                     tier: Option<Tier>,
                     points: Option<i32>,
                     hardcore_at: Option<Timestamp>| StatUnlockInput {
        key: AchievementKey {
            game: GameKey {
                platform,
                external_id: game_id.into(),
            },
            external_id: ach_id.into(),
        },
        tier,
        points,
        hardcore_at,
        ..unlock(game_id, ach_id)
    };
    let unlocks = vec![
        mk_unlock("p1", "1", Platform::Psn, Some(Tier::Platinum), None, None),
        mk_unlock("p1", "2", Platform::Psn, Some(Tier::Gold), None, None),
        mk_unlock("p1", "3", Platform::Psn, Some(Tier::Bronze), None, None),
        mk_unlock(
            "r1",
            "1",
            Platform::RetroAchievements,
            None,
            Some(25),
            Some(now()),
        ),
        mk_unlock(
            "r1",
            "2",
            Platform::RetroAchievements,
            None,
            Some(10),
            Some(now()),
        ),
        mk_unlock("r2", "1", Platform::RetroAchievements, None, Some(15), None),
        mk_unlock("x1", "1", Platform::Xbox, None, Some(50), None),
        mk_unlock("x1", "2", Platform::Xbox, None, Some(100), None),
    ];
    let report = build_stats_report(None, &games, &unlocks, now(), &Utc);
    let b = &report.platform_breakdown;

    assert_eq!(
        b.psn_trophies,
        BTreeMap::from([(Tier::Platinum, 1), (Tier::Gold, 1), (Tier::Bronze, 1)]),
    );
    assert_eq!(b.psn_points, 300 + 90 + 15);
    assert_eq!(b.ra_hardcore_unlocks, 2);
    assert_eq!(b.ra_softcore_only_unlocks, 1);
    assert_eq!(b.ra_hardcore_points, 35);
    assert_eq!(b.ra_softcore_points, 15);
    assert_eq!(
        b.ra_awards,
        BTreeMap::from([
            (RaAwardKind::Mastered, 1),
            (RaAwardKind::Completed, 1),
            (RaAwardKind::BeatenHardcore, 1),
            (RaAwardKind::BeatenSoftcore, 1),
        ]),
    );
    assert_eq!(b.xbox_gamerscore_earned, 150);
    assert_eq!(report.highlights.completed_games, 2);
    assert_eq!(report.highlights.platinum_or_full_games, 2);
    assert_eq!(report.highlights.ra_beaten_games, 2);
}

/// Como la web de RA (`GetUserProgressionStatusCountsAction`): cada conjunto dominado o
/// completado suma uno, sea base o subset; superados y media de compleción solo cuentan el base.
#[test]
fn ra_awards_count_subsets_but_beaten_and_mean_completion_stay_base_only() {
    let award = |kind| RaGameAward { kind, at: now() };
    let ra_game = |id: &str, base: Progress, dlc: Progress, ra_award, subsets: Vec<RaGameAward>| {
        StatGameInput {
            key: GameKey {
                platform: Platform::RetroAchievements,
                external_id: id.into(),
            },
            base,
            dlc,
            ra_award,
            subset_ra_awards: subsets,
            ..game(id)
        }
    };
    let games = vec![
        // Base dominado y dos subsets: uno dominado y otro sin terminar.
        ra_game(
            "emerald",
            Progress::new(10, 10),
            Progress::new(6, 12),
            Some(award(RaAwardKind::Mastered)),
            vec![award(RaAwardKind::Mastered)],
        ),
        // Base solo superado; subsets dominado y completado.
        ra_game(
            "kirby",
            Progress::new(5, 10),
            Progress::new(12, 12),
            Some(award(RaAwardKind::BeatenHardcore)),
            vec![award(RaAwardKind::Completed), award(RaAwardKind::Mastered)],
        ),
        // Sin premio base pero con un subset completado.
        ra_game(
            "sonic",
            Progress::new(0, 10),
            Progress::new(6, 6),
            None,
            vec![award(RaAwardKind::Completed)],
        ),
        // Los premios de otras plataformas se ignoran.
        StatGameInput {
            subset_ra_awards: vec![award(RaAwardKind::Mastered)],
            ..game("steam")
        },
    ];
    let report = build_stats_report(None, &games, &[], now(), &Utc);
    assert_eq!(
        report.platform_breakdown.ra_awards,
        BTreeMap::from([
            (RaAwardKind::Mastered, 3),
            (RaAwardKind::Completed, 2),
            (RaAwardKind::BeatenHardcore, 1),
        ]),
    );
    assert_eq!(report.highlights.ra_beaten_games, 1);
    // Media de las compleciones base de los juegos empezados en el base: (100 + 50) / 2.
    // «sonic» solo tiene progreso en un subset y no entra.
    assert_eq!(report.highlights.mean_completion, Some(75.0));
    // El subset sin terminar no quita la compleción del juego base dominado.
    assert_eq!(report.highlights.completed_games, 1);
    assert_eq!(report.highlights.platinum_or_full_games, 1);
}

#[test]
fn games_by_category_groups_by_platform_when_unfiltered_and_by_sub_platform_when_filtered() {
    let mk = |id: &str, platform: Platform, sub_platform: Option<&str>| StatGameInput {
        key: GameKey {
            platform,
            external_id: id.into(),
        },
        sub_platform: sub_platform.map(str::to_owned),
        ..game(id)
    };
    let games = vec![
        mk("p1", Platform::Psn, Some("PS5")),
        mk("p2", Platform::Psn, Some("PS5")),
        mk("p3", Platform::Psn, Some("PS4")),
        mk("p4", Platform::Psn, None),
        mk("s1", Platform::Steam, None),
    ];

    let all = build_stats_report(None, &games, &[], now(), &Utc);
    assert_eq!(
        all.games_by_category,
        vec![
            DistributionSlice {
                key: "PSN".into(),
                count: 4,
                fraction: 0.8,
            },
            DistributionSlice {
                key: "STEAM".into(),
                count: 1,
                fraction: 0.2,
            },
        ],
    );

    let psn = build_stats_report(Some(Platform::Psn), &games, &[], now(), &Utc);
    assert_eq!(
        psn.games_by_category,
        vec![
            DistributionSlice {
                key: "PS5".into(),
                count: 2,
                fraction: 0.5,
            },
            DistributionSlice {
                key: "Otras".into(),
                count: 1,
                fraction: 0.25,
            },
            DistributionSlice {
                key: "PS4".into(),
                count: 1,
                fraction: 0.25,
            },
        ],
    );
}

// --- Zona horaria no UTC (Review Focus 2) ---

#[test]
fn non_utc_zone_buckets_by_local_month_and_day() {
    let zone = FixedOffset::west_opt(5 * 3600).unwrap();
    let unlocks = vec![
        StatUnlockInput {
            unlocked_at: parse_ts("2026-03-01T03:00:00Z"),
            ..unlock("1", "a")
        },
        StatUnlockInput {
            unlocked_at: parse_ts("2026-03-01T06:00:00Z"),
            ..unlock("1", "b")
        },
    ];
    let report = build_stats_report(None, &[], &unlocks, parse_ts("2026-03-15T00:00:00Z"), &zone);
    assert_eq!(
        report.monthly_activity,
        vec![
            MonthlyActivityPoint {
                month: ym(2026, 2),
                unlocks: 1,
                completions: 0,
            },
            MonthlyActivityPoint {
                month: ym(2026, 3),
                unlocks: 1,
                completions: 0,
            },
        ],
    );
    assert_eq!(report.highlights.longest_streak_days, 2);
}

// --- Validación de YearMonth ---

#[test]
fn year_month_validates_month_range_and_advances_across_years() {
    assert_eq!(YearMonth::new(2026, 0), None);
    assert_eq!(YearMonth::new(2026, 13), None);
    assert_eq!(ym(2025, 12).next(), ym(2026, 1));
    assert_eq!(ym(2026, 1).next(), ym(2026, 2));
    assert!(ym(2025, 12) < ym(2026, 1));
    assert!(ym(2026, 1) < ym(2026, 2));
}

#[test]
fn unlocks_known_only_by_the_game_counter_count_in_the_totals() {
    // Hay juegos de los que la plataforma solo da el contador (Steam no deja leer el detalle de
    // algunos prestados): suman en los totales igual que en Inicio, sin fecha ni rareza.
    let con_detalle = StatGameInput {
        base: Progress::new(2, 10),
        ..game("detalle")
    };
    let solo_contador = StatGameInput {
        key: GameKey {
            platform: Platform::Xbox,
            external_id: "contador".into(),
        },
        base: Progress::new(2, 20),
        dlc: Progress::new(1, 5),
        ..game("contador")
    };
    let unlocks = vec![
        StatUnlockInput {
            global_rarity_percent: Some(3.0),
            ..unlock("detalle", "a")
        },
        StatUnlockInput {
            unlocked_at: UNKNOWN_UNLOCK_TIME,
            ..unlock("detalle", "b")
        },
    ];
    let games = [con_detalle, solo_contador];

    let todas = build_stats_report(None, &games, &unlocks, now(), &Utc);
    assert_eq!(todas.highlights.total_unlocks, 5);
    assert_eq!(todas.highlights.dated_unlocks, 1);
    assert_eq!(todas.highlights.undated_unlocks, 4);
    assert_eq!(todas.rarity.unknown_count, 4);
    assert_eq!(
        todas.unlocks_by_platform,
        vec![
            DistributionSlice {
                key: Platform::Xbox,
                count: 3,
                fraction: 0.6,
            },
            DistributionSlice {
                key: Platform::Steam,
                count: 2,
                fraction: 0.4,
            },
        ]
    );
    assert_eq!(
        todas.cumulative_progression,
        vec![CumulativePoint {
            month: ym(2026, 3),
            total_unlocks: 1,
        }]
    );

    let steam = build_stats_report(Some(Platform::Steam), &games, &unlocks, now(), &Utc);
    assert_eq!(steam.highlights.total_unlocks, 2);
}

#[test]
fn time_of_day_buckets_by_local_hour_and_period_and_excludes_undated() {
    // UTC-5 (p. ej. Colombia/Perú):
    // 2026-03-01T03:30Z -> 22:30 (Noche, hora 22)
    // 2026-03-02T03:45Z -> 22:45 (Noche, hora 22)
    // 2026-03-02T04:10Z -> 23:10 (Noche, hora 23)
    // 2026-03-02T15:00Z -> 10:00 (Mañana, hora 10)
    // 2026-03-02T19:15Z -> 14:15 (Tarde, hora 14)
    // 2026-03-03T06:00Z -> 01:00 (Madrugada, hora 1)
    let zone = FixedOffset::west_opt(5 * 3600).unwrap();
    let mk = |ach_id: &str, at: Timestamp| StatUnlockInput {
        unlocked_at: at,
        ..unlock("1", ach_id)
    };
    let unlocks = vec![
        mk("n1", parse_ts("2026-03-01T03:30:00Z")),
        mk("n2", parse_ts("2026-03-02T03:45:00Z")),
        mk("n3", parse_ts("2026-03-02T04:10:00Z")),
        mk("m1", parse_ts("2026-03-02T15:00:00Z")),
        mk("t1", parse_ts("2026-03-02T19:15:00Z")),
        mk("e1", parse_ts("2026-03-03T06:00:00Z")),
        mk("undated", UNKNOWN_UNLOCK_TIME),
    ];

    let report = build_stats_report(None, &[], &unlocks, now(), &zone);
    let tod = &report.time_of_day;

    assert_eq!(tod.hours.len(), 24);
    assert_eq!(
        tod.hours[1],
        HourlyActivityPoint {
            hour: 1,
            unlocks: 1
        }
    );
    assert_eq!(
        tod.hours[10],
        HourlyActivityPoint {
            hour: 10,
            unlocks: 1
        }
    );
    assert_eq!(
        tod.hours[14],
        HourlyActivityPoint {
            hour: 14,
            unlocks: 1
        }
    );
    assert_eq!(
        tod.hours[22],
        HourlyActivityPoint {
            hour: 22,
            unlocks: 2
        }
    );
    assert_eq!(
        tod.hours[23],
        HourlyActivityPoint {
            hour: 23,
            unlocks: 1
        }
    );
    assert_eq!(tod.hours[0].unlocks, 0);
    assert_eq!(
        tod.peak_hour,
        Some(HourlyActivityPoint {
            hour: 22,
            unlocks: 2,
        })
    );

    let by_period: BTreeMap<DayPeriod, i32> =
        tod.periods.iter().map(|s| (s.key, s.count)).collect();
    assert_eq!(
        by_period,
        BTreeMap::from([
            (DayPeriod::EarlyMorning, 1),
            (DayPeriod::Morning, 1),
            (DayPeriod::Afternoon, 1),
            (DayPeriod::Night, 3),
        ]),
    );
    let sum_fraction: f64 = tod.periods.iter().map(|s| s.fraction).sum();
    assert!((sum_fraction - 1.0).abs() <= 1e-9);
    assert_eq!(
        tod.peak_period,
        Some(DistributionSlice {
            key: DayPeriod::Night,
            count: 3,
            fraction: 0.5,
        })
    );
}

#[test]
fn time_of_day_breaks_ties_deterministically_toward_earliest_hour_and_period() {
    let mk = |ach_id: &str, at: Timestamp| StatUnlockInput {
        unlocked_at: at,
        ..unlock("1", ach_id)
    };
    let unlocks = vec![
        mk("a", parse_ts("2026-03-01T21:00:00Z")),
        mk("b", parse_ts("2026-03-01T09:00:00Z")),
    ];
    let report = build_stats_report(None, &[], &unlocks, now(), &Utc);
    assert_eq!(
        report.time_of_day.peak_hour,
        Some(HourlyActivityPoint {
            hour: 9,
            unlocks: 1,
        })
    );
    assert_eq!(
        report.time_of_day.peak_period.as_ref().map(|p| p.key),
        Some(DayPeriod::Morning),
    );
}

#[test]
fn cumulative_timeline_preserves_exact_timestamps_and_coalesces_identical_instants() {
    let t1 = parse_ts("2026-03-01T10:15:30Z");
    let t2 = parse_ts("2026-03-01T10:45:00Z");
    let t3 = parse_ts("2026-03-01T22:05:12Z");
    let mk = |ach_id: &str, at: Timestamp| StatUnlockInput {
        unlocked_at: at,
        ..unlock("1", ach_id)
    };
    // Desordenados y con dos logros en el mismo instante exacto t1, más uno sin fecha.
    let unlocks = vec![
        mk("c", t3),
        mk("a1", t1),
        mk("undated", UNKNOWN_UNLOCK_TIME),
        mk("b", t2),
        mk("a2", t1),
    ];
    let report = build_stats_report(None, &[], &unlocks, now(), &Utc);
    assert_eq!(
        report.cumulative_timeline,
        vec![
            CumulativeUnlockPoint {
                at: t1,
                total_unlocks: 2,
            },
            CumulativeUnlockPoint {
                at: t2,
                total_unlocks: 3,
            },
            CumulativeUnlockPoint {
                at: t3,
                total_unlocks: 4,
            },
        ]
    );
}
