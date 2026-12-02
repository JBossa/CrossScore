//! Métricas básicas de progreso, completado, rangos y rareza.

use std::collections::BTreeSet;

use chrono::TimeDelta;
use logros_model::{Achievement, AchievementKey, Progress, RaAwardKind, Timestamp};

/// Calcula cuántos logros de `achievements` están presentes en `unlocked`.
pub fn group_progress(
    achievements: &[Achievement],
    unlocked: &BTreeSet<AchievementKey>,
) -> Progress {
    let earned = achievements
        .iter()
        .filter(|achievement| unlocked.contains(&achievement.key))
        .count();
    Progress::new(
        i32::try_from(earned).unwrap_or(i32::MAX),
        i32::try_from(achievements.len()).unwrap_or(i32::MAX),
    )
}

/// Promedio de completado de los juegos con al menos un logro ganado y con logros.
/// Devuelve `None` si no queda ninguno.
pub fn mean_completion(progresses: &[Progress]) -> Option<f64> {
    let mut sum = 0.0;
    let mut count = 0_usize;
    for progress in progresses {
        if progress.earned >= 1
            && progress.total > 0
            && let Some(percent) = progress.percent()
        {
            sum += percent;
            count += 1;
        }
    }
    if count == 0 {
        None
    } else {
        Some(sum / count as f64)
    }
}

/// Si hay premio de RetroAchievements, solo ese decide: `Completed` y `Mastered` cuentan,
/// `Beaten*` no. Si no lo hay, decide el platino o tener todos los logros del juego.
pub fn is_completed(base: Progress, platinum_earned: bool, ra_award: Option<RaAwardKind>) -> bool {
    if let Some(award) = ra_award {
        return matches!(award, RaAwardKind::Completed | RaAwardKind::Mastered);
    }
    platinum_earned || (base.earned == base.total && base.total > 0)
}

/// Rango de completado del conjunto base de un juego.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum Rank {
    S,
    A,
    B,
    C,
    D,
    E,
    F,
}

impl Rank {
    /// Todos los rangos, en el mismo orden que en Kotlin (`S` a `F`).
    pub const ALL: [Self; 7] = [
        Self::S,
        Self::A,
        Self::B,
        Self::C,
        Self::D,
        Self::E,
        Self::F,
    ];
}

/// Clasifica un porcentaje de completado base en su [`Rank`].
pub fn rank(base_percent: f64) -> Rank {
    if base_percent >= 100.0 {
        Rank::S
    } else if base_percent >= 80.0 {
        Rank::A
    } else if base_percent >= 60.0 {
        Rank::B
    } else if base_percent >= 40.0 {
        Rank::C
    } else if base_percent >= 20.0 {
        Rank::D
    } else if base_percent > 0.0 {
        Rank::E
    } else {
        Rank::F
    }
}

/// Categoría de rareza global de un logro.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum Rarity {
    UltraRare,
    VeryRare,
    Rare,
    Uncommon,
    Common,
}

impl Rarity {
    /// Todas las rarezas, en el mismo orden que en Kotlin (`UltraRare` a `Common`).
    pub const ALL: [Self; 5] = [
        Self::UltraRare,
        Self::VeryRare,
        Self::Rare,
        Self::Uncommon,
        Self::Common,
    ];
}

/// Clasifica un porcentaje de rareza global en su [`Rarity`].
pub fn rarity(global_percent: f64) -> Rarity {
    if global_percent < 5.0 {
        Rarity::UltraRare
    } else if global_percent < 10.0 {
        Rarity::VeryRare
    } else if global_percent < 20.0 {
        Rarity::Rare
    } else if global_percent < 50.0 {
        Rarity::Uncommon
    } else {
        Rarity::Common
    }
}

/// Tiempo transcurrido entre el primer desbloqueo y la fecha de completado.
pub fn time_to_completion(first_unlock: Timestamp, completed_at: Timestamp) -> TimeDelta {
    completed_at - first_unlock
}
