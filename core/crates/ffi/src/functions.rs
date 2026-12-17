//! Funciones puras exportadas por la fachada: métricas, estadísticas y utilidades web de PSN.

use std::panic::{AssertUnwindSafe, catch_unwind};

use chrono::{FixedOffset, TimeDelta};
use chrono_tz::Tz;
use logros_metrics as metrics;
use logros_model as model;

use crate::types::{
    Platform, PlatformSpecificBreakdown, Progress, RaAwardKind, Rank, Rarity, RarityBreakdown,
    StatGameInput, StatUnlockInput, StatsHighlights, StatsReport, TimeOfDayActivity,
    ms_to_ts_lossy,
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
        cumulative_timeline: Vec::new(),
        time_of_day: TimeOfDayActivity {
            hours: Vec::new(),
            periods: Vec::new(),
            peak_hour: None,
            peak_period: None,
        },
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

enum ParsedZone {
    Iana(Tz),
    Fixed(FixedOffset),
}

fn parse_two_ascii_digits(tens: u8, ones: u8) -> Option<u32> {
    if !tens.is_ascii_digit() || !ones.is_ascii_digit() {
        return None;
    }
    Some(u32::from(tens - b'0') * 10 + u32::from(ones - b'0'))
}

/// Interpreta desfases fijos (`Z`, `±HH:MM`, `±HHMM`, `±HH`, con prefijo opcional `GMT` o `UTC`)
/// dentro del rango ±18:00.
fn parse_fixed_offset(zone_id: &str) -> Option<FixedOffset> {
    if zone_id == "Z" {
        return FixedOffset::east_opt(0);
    }

    let without_prefix = zone_id
        .strip_prefix("GMT")
        .or_else(|| zone_id.strip_prefix("UTC"))
        .unwrap_or(zone_id);

    let (sign, digits) = match without_prefix.as_bytes() {
        [b'+', rest @ ..] => (1_i32, rest),
        [b'-', rest @ ..] => (-1_i32, rest),
        _ => return None,
    };

    let (hours, minutes) = match *digits {
        [h1, h2] => (parse_two_ascii_digits(h1, h2)?, 0),
        [h1, h2, m1, m2] => (
            parse_two_ascii_digits(h1, h2)?,
            parse_two_ascii_digits(m1, m2)?,
        ),
        [h1, h2, b':', m1, m2] => (
            parse_two_ascii_digits(h1, h2)?,
            parse_two_ascii_digits(m1, m2)?,
        ),
        _ => return None,
    };

    if minutes >= 60 || hours > 18 || (hours == 18 && minutes > 0) {
        return None;
    }

    let total_secs = i32::try_from(hours * 3600 + minutes * 60).ok()?;
    FixedOffset::east_opt(sign.checked_mul(total_secs)?)
}

fn parse_zone(zone_id: &str) -> ParsedZone {
    if let Ok(tz) = zone_id.parse::<Tz>() {
        return ParsedZone::Iana(tz);
    }
    if let Some(offset) = parse_fixed_offset(zone_id) {
        return ParsedZone::Fixed(offset);
    }
    ParsedZone::Iana(chrono_tz::UTC)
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
        let converted_games: Vec<metrics::StatGameInput> =
            games.into_iter().map(Into::into).collect();
        let converted_unlocks: Vec<metrics::StatUnlockInput> =
            unlocks.into_iter().map(Into::into).collect();
        let now = ms_to_ts_lossy(now_ms);

        match parse_zone(&zone_id) {
            ParsedZone::Iana(zone) => metrics::build_stats_report(
                filter.map(Into::into),
                &converted_games,
                &converted_unlocks,
                now,
                &zone,
            ),
            ParsedZone::Fixed(offset) => metrics::build_stats_report(
                filter.map(Into::into),
                &converted_games,
                &converted_unlocks,
                now,
                &offset,
            ),
        }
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
