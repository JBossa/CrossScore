//! Funciones puras exportadas por la fachada: métricas, estadísticas y utilidades web de PSN.

use chrono::TimeDelta;
use chrono_tz::Tz;
use logros_metrics as metrics;
use logros_model as model;

use crate::types::{
    Platform, Progress, RaAwardKind, Rank, Rarity, StatGameInput, StatUnlockInput, StatsReport,
    ms_to_ts_lossy,
};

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
    metrics::format_duration_es(TimeDelta::milliseconds(duration_ms))
}

#[uniffi::export]
pub fn build_stats_report(
    filter: Option<Platform>,
    games: Vec<StatGameInput>,
    unlocks: Vec<StatUnlockInput>,
    now_ms: i64,
    zone_id: String,
) -> StatsReport {
    let zone = zone_id.parse::<Tz>().unwrap_or(chrono_tz::UTC);
    let converted_games: Vec<metrics::StatGameInput> = games.into_iter().map(Into::into).collect();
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
