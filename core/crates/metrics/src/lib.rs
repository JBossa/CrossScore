//! Métricas y estadísticas puras calculadas a partir del modelo.
#![forbid(unsafe_code)]

mod duration;
mod metrics;
mod psn_level;

pub use duration::format_duration_es;
pub use metrics::{
    Rank, Rarity, group_progress, is_completed, mean_completion, rank, rarity, time_to_completion,
};
pub use psn_level::{
    PsnLevel, PsnLevelUp, psn_level, psn_level_history, psn_points_for_level, psn_trophy_points,
};
