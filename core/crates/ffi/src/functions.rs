//! Funciones puras exportadas por la fachada: métricas, estadísticas y utilidades web de PSN.

use std::panic::{AssertUnwindSafe, catch_unwind};

use chrono::TimeDelta;
use chrono_tz::Tz;
use logros_metrics as metrics;
use logros_model as model;

use crate::types::{
    Platform, PlatformSpecificBreakdown, Progress, RaAwardKind, Rank, Rarity, RarityBreakdown,
    StatGameInput, StatUnlockInput, StatsHighlights, StatsReport, ms_to_ts_lossy,
};

fn ms_to_duration_saturating(duration_ms: i64) -> TimeDelta {
    let fallback = if duration_ms < 0 {
        TimeDelta::MIN
    } else {
        TimeDelta::MAX
    };
    TimeDelta::try_milliseconds(duration_ms).unwrap_or(fallback)
}

fn empty_stats_report(filter: Option<Platform>) -> StatsReport {
    StatsReport {
        filter,
        highlights: StatsHighlights {
            total_games: 0,
            started_games: 0,
            completed_games: 0,
            platinum_or_full_games: 0,
            ra_beaten_games: 0,
            total_unlocks: 0,
            dated_unlocks: 0,
            undated_unlocks: 0,
            mean_completion: None,
            best_month: None,
            longest_streak_days: 0,
            fastest_completion: None,
            slowest_completion: None,
            rarest_unlocks: Vec::new(),
        },
        games_by_category: Vec::new(),
        unlocks_by_platform: Vec::new(),
        rarity: RarityBreakdown {
            slices: Vec::new(),
            unknown_count: 0,
        },
        completion_buckets: Vec::new(),
        ranks: Vec::new(),
        monthly_activity: Vec::new(),
        cumulative_progression: Vec::new(),
        psn_level_timeline: None,
        platform_breakdown: PlatformSpecificBreakdown {
            psn_trophies: Vec::new(),
            psn_points: 0,
            ra_hardcore_unlocks: 0,
            ra_softcore_only_unlocks: 0,
            ra_hardcore_points: 0,
            ra_softcore_points: 0,
            ra_awards: Vec::new(),
            xbox_gamerscore_earned: 0,
        },
    }
}

#[uniffi::export]
pub fn rank(base_percent: f64) -> Rank {
    metrics::rank(base_percent).into()
}

#[uniffi::export]
pub fn rarity(global_percent: f64) -> Rarity {
    metrics::rarity(global_percent).into()
}

#[uniffi::export]
pub fn is_completed(base: Progress, platinum_earned: bool, ra_award: Option<RaAwardKind>) -> bool {
    metrics::is_completed(base.into(), platinum_earned, ra_award.map(Into::into))
}

#[uniffi::export]
pub fn mean_completion(progresses: Vec<Progress>) -> Option<f64> {
    let converted: Vec<model::Progress> = progresses.into_iter().map(Into::into).collect();
    metrics::mean_completion(&converted)
}

#[uniffi::export]
pub fn format_duration_es(duration_ms: i64) -> String {
    catch_unwind(AssertUnwindSafe(|| {
        metrics::format_duration_es(ms_to_duration_saturating(duration_ms))
    }))
    .unwrap_or_else(|_| "menos de 1 hora".to_owned())
}

#[uniffi::export]
pub fn build_stats_report(
    filter: Option<Platform>,
    games: Vec<StatGameInput>,
    unlocks: Vec<StatUnlockInput>,
    now_ms: i64,
    zone_id: String,
) -> StatsReport {
    catch_unwind(AssertUnwindSafe(move || {
        let zone = zone_id.parse::<Tz>().unwrap_or(chrono_tz::UTC);
        let converted_games: Vec<metrics::StatGameInput> =
            games.into_iter().map(Into::into).collect();
        let converted_unlocks: Vec<metrics::StatUnlockInput> =
            unlocks.into_iter().map(Into::into).collect();
        let now = ms_to_ts_lossy(now_ms);

        metrics::build_stats_report(
            filter.map(Into::into),
            &converted_games,
            &converted_unlocks,
            now,
            &zone,
        )
        .into()
    }))
    .unwrap_or_else(|_| empty_stats_report(filter))
}

#[uniffi::export]
pub fn psn_authorize_url() -> String {
    logros_app::psn_authorize_url()
}

#[uniffi::export]
pub fn psn_code_from_redirect(url: String) -> Option<String> {
    logros_app::psn_code_from_redirect(&url)
}

#[uniffi::export]
pub fn clean_npsso(input: String) -> String {
    logros_app::clean_npsso(&input)
}

#[uniffi::export]
pub fn psn_web_login_url() -> String {
    logros_app::PSN_WEB_LOGIN.to_owned()
}

#[uniffi::export]
pub fn psn_redirect_uri() -> String {
    logros_app::PSN_REDIRECT_URI.to_owned()
}

#[uniffi::export]
pub fn psn_npsso_page_url() -> String {
    logros_app::PSN_NPSSO_PAGE.to_owned()
}
