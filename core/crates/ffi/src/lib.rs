//! Fachada UniFFI del core: lo único que ven las apps.
//!
//! Aquí no puede haber `unwrap`/`expect` (lo prohíben los lints del workspace):
//! un pánico que cruce la frontera tumba la app.

mod cancel;
mod core;
mod error;
mod functions;
mod link;
mod listener;
mod logging;
mod secrets;
mod sync;
mod types;

pub use cancel::CancelToken;
pub use core::{CoreConfig, LogrosCore};
pub use error::CoreError;
pub use functions::{
    build_stats_report, clean_npsso, format_duration_es, is_completed, mean_completion,
    psn_authorize_url, psn_code_from_redirect, psn_npsso_page_url, psn_redirect_uri,
    psn_web_login_url, rank, rarity,
};
pub use listener::{CoreListener, DataTopic};
pub use logging::{
    LogConfig, LogLevel, begin_session, end_session, flush_logs, init_logging, log_dir, log_event,
    redact_log_text, set_log_level,
};
pub use secrets::{FfiSecretStoreAdapter, SecretStore, SecretStoreError};
pub use types::{
    Account, Achievement, AchievementGroup, AchievementKey, ArtRunProgress, AwardCount,
    CategorySlice, CompletionBucket, CompletionBucketSlice, CompletionRecord, ConnectorFailure,
    CumulativePoint, CumulativeUnlockPoint, DatabaseStats, DayPeriod, DayPeriodSlice, Game,
    GameArt, GameArtEntry, GameDetailData, GameDetailInput, GameGroupProgress, GameKey,
    GameListEntry, GameWithProgress, GroupRaAward, HourlyActivityPoint, LinkResult,
    MonthlyActivityPoint, Platform, PlatformRunProgress, PlatformSlice, PlatformSpecificBreakdown,
    PlatformSyncError, PlatformSyncOutcome, PlatformSyncResult, PlatformTime, ProfileSnapshot,
    Progress, PsnLevel, PsnLevelMilestone, PsnLevelTimeline, RaAwardKind, RaGameAward, Rank,
    RankSlice, RareUnlockHighlight, Rarity, RarityBreakdown, RaritySlice, RecentUnlock,
    StatGameInput, StatUnlockInput, StatsHighlights, StatsReport, SyncError, SyncErrorKind,
    SyncInterval, SyncPhase, SyncProgress, SyncRunSnapshot, SyncState, Tier, TierCount, TierDraft,
    TierListGame, TierListImport, TierListSource, TierListSourceKind, TierListSummary,
    TierListTier, TierListView, TimeOfDayActivity, Unlock, UnlockStatRow, UserPreferences,
    XboxLinkStep, YearMonth,
};

uniffi::setup_scaffolding!();

/// Versión del core, para mostrarla en las apps y comprobar que la biblioteca carga.
#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_owned()
}
