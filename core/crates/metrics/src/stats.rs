//! Cálculo del informe estadístico completo de forma pura y determinista.

use std::collections::{BTreeMap, BTreeSet, HashMap};

use chrono::{Datelike, NaiveDate, TimeDelta, TimeZone, Timelike};
use logros_model::{
    AchievementKey, GameKey, Platform, Progress, RaAwardKind, RaGameAward, Tier, Timestamp,
    UNKNOWN_UNLOCK_TIME,
};

use crate::metrics::{
    Rank, Rarity, is_completed, mean_completion, rank, rarity, time_to_completion,
};
use crate::psn_level::{PsnLevel, psn_level, psn_level_history, psn_trophy_points};

const OTHER_CATEGORY: &str = "Otras";
const RAREST_LIMIT: usize = 5;

/// Entrada mínima por juego para calcular estadísticas.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StatGameInput {
    pub key: GameKey,
    pub title: String,
    pub sub_platform: Option<String>,
    pub base: Progress,
    pub dlc: Progress,
    pub platinum_at: Option<Timestamp>,
    pub first_unlock_at: Option<Timestamp>,
    pub last_base_unlock_at: Option<Timestamp>,
    pub ra_award: Option<RaGameAward>,
    /// Premios de los subsets de RA. Solo cuentan en el desglose de premios (como en la web de RA);
    /// la media de compleción y los juegos superados siguen siendo solo del conjunto base.
    pub subset_ra_awards: Vec<RaGameAward>,
    pub cover_url: Option<String>,
}

/// Entrada mínima por desbloqueo para calcular estadísticas.
#[derive(Debug, Clone, PartialEq)]
pub struct StatUnlockInput {
    pub key: AchievementKey,
    pub game_title: String,
    pub achievement_name: String,
    pub tier: Option<Tier>,
    pub points: Option<i32>,
    pub global_rarity_percent: Option<f64>,
    pub unlocked_at: Timestamp,
    pub hardcore_at: Option<Timestamp>,
    pub icon_url: Option<String>,
}

/// Año y mes del calendario gregoriano (`month` en `1..=12`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct YearMonth {
    pub year: i32,
    pub month: u32,
}

impl YearMonth {
    /// Construye un [`YearMonth`] si `month` está en `1..=12`.
    pub const fn new(year: i32, month: u32) -> Option<Self> {
        if month >= 1 && month <= 12 {
            Some(Self { year, month })
        } else {
            None
        }
    }

    /// Devuelve el mes siguiente, avanzando de año tras diciembre.
    pub const fn next(self) -> Self {
        if self.month >= 12 {
            Self {
                year: self.year.saturating_add(1),
                month: 1,
            }
        } else {
            Self {
                year: self.year,
                month: self.month + 1,
            }
        }
    }
}

/// Porción de una distribución categórica.
#[derive(Debug, Clone, PartialEq)]
pub struct DistributionSlice<K> {
    pub key: K,
    pub count: i32,
    /// En `0.0..=1.0`; `0.0` si el total es 0.
    pub fraction: f64,
}

/// Tramos de porcentaje de completado del conjunto base de un juego.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum CompletionBucket {
    /// 0 %
    Zero,
    /// (0, 25)
    Low,
    /// [25, 50)
    MidLow,
    /// [50, 75)
    MidHigh,
    /// [75, 100)
    NearFull,
    /// 100 %
    Complete,
}

impl CompletionBucket {
    /// Todos los tramos de completado, en el mismo orden que en Kotlin (`Zero` a `Complete`).
    pub const ALL: [Self; 6] = [
        Self::Zero,
        Self::Low,
        Self::MidLow,
        Self::MidHigh,
        Self::NearFull,
        Self::Complete,
    ];
}

/// Distribución de desbloqueos por rareza global y conteo de logros sin dato.
#[derive(Debug, Clone, PartialEq)]
pub struct RarityBreakdown {
    pub slices: Vec<DistributionSlice<Rarity>>,
    pub unknown_count: i32,
}

/// Actividad agregada en un mes natural.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MonthlyActivityPoint {
    pub month: YearMonth,
    pub unlocks: i32,
    /// Juegos completados/platinados con fecha en ese mes (PSN: `platinum_at`; RA: `Completed`/`Mastered`; resto: base 100 % con `last_base_unlock_at`).
    pub completions: i32,
}

/// Desbloqueos acumulados hasta el final de un mes.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CumulativePoint {
    pub month: YearMonth,
    pub total_unlocks: i32,
}

/// Desbloqueos acumulados en un instante exacto (para la curva temporal con zoom).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CumulativeUnlockPoint {
    pub at: Timestamp,
    pub total_unlocks: i32,
}

/// Franja del día en bloques de 6 horas según la zona horaria local.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum DayPeriod {
    /// 00:00 – 05:59
    EarlyMorning,
    /// 06:00 – 11:59
    Morning,
    /// 12:00 – 17:59
    Afternoon,
    /// 18:00 – 23:59
    Night,
}

impl DayPeriod {
    /// Las cuatro franjas del día en orden cronológico (`EarlyMorning` a `Night`).
    pub const ALL: [Self; 4] = [
        Self::EarlyMorning,
        Self::Morning,
        Self::Afternoon,
        Self::Night,
    ];

    /// Clasifica una hora local (`0..=23`) en su franja del día.
    pub const fn from_hour(hour: u32) -> Self {
        match hour {
            0..=5 => Self::EarlyMorning,
            6..=11 => Self::Morning,
            12..=17 => Self::Afternoon,
            _ => Self::Night,
        }
    }
}

/// Actividad agregada en una hora concreta del día (`hour` en `0..=23`, hora local).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HourlyActivityPoint {
    pub hour: u32,
    pub unlocks: i32,
}

/// Distribución de desbloqueos con fecha a lo largo de las 24 horas del día (hora local).
#[derive(Debug, Clone, PartialEq)]
pub struct TimeOfDayActivity {
    /// 24 puntos (`0..=23`) cuando hay al menos un desbloqueo con fecha; vacío si no hay ninguno.
    pub hours: Vec<HourlyActivityPoint>,
    /// Las 4 franjas del día (`EarlyMorning`..`Night`); vacío si no hay desbloqueos con fecha.
    pub periods: Vec<DistributionSlice<DayPeriod>>,
    /// Hora con más desbloqueos (desempate: hora más temprana).
    pub peak_hour: Option<HourlyActivityPoint>,
    /// Franja del día con más desbloqueos (desempate: orden cronológico).
    pub peak_period: Option<DistributionSlice<DayPeriod>>,
}

/// Hito individual de subida de nivel de PSN enriquecido con título y nombre del trofeo.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PsnLevelMilestone {
    pub level: i32,
    pub at: Timestamp,
    pub trophy_key: AchievementKey,
    pub trophy_name: String,
    pub game_title: String,
}

/// Línea temporal de nivel de PSN, diferenciando trofeos con y sin fecha.
#[derive(Debug, Clone, PartialEq)]
pub struct PsnLevelTimeline {
    pub milestones: Vec<PsnLevelMilestone>,
    pub current_from_dated: PsnLevel,
    pub current_from_all: PsnLevel,
    pub undated_trophies: i32,
}

/// Registro de tiempo de completado de un juego (más rápido / más lento).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CompletionRecord {
    pub game: GameKey,
    pub title: String,
    pub duration: TimeDelta,
    pub cover_url: Option<String>,
}

/// Logro destacado entre los más raros desbloqueados.
#[derive(Debug, Clone, PartialEq)]
pub struct RareUnlockHighlight {
    pub key: AchievementKey,
    pub achievement_name: String,
    pub game_title: String,
    pub rarity_percent: f64,
    pub unlocked_at: Timestamp,
    pub icon_url: Option<String>,
}

/// Indicadores principales del informe de estadísticas.
#[derive(Debug, Clone, PartialEq)]
pub struct StatsHighlights {
    pub total_games: i32,
    pub started_games: i32,
    /// Juegos al 100 % completo (base + DLC; en RA según `Completed`/`Mastered`, nunca `Beaten*`).
    pub completed_games: i32,
    /// Juegos completados en base (platino, 100 % base o RA `Completed`/`Mastered`).
    pub platinum_or_full_games: i32,
    pub ra_beaten_games: i32,
    /// Incluye los que solo constan en el contador del juego; esos van también en `undated_unlocks`.
    pub total_unlocks: i32,
    pub dated_unlocks: i32,
    pub undated_unlocks: i32,
    pub mean_completion: Option<f64>,
    pub best_month: Option<MonthlyActivityPoint>,
    pub longest_streak_days: i32,
    pub fastest_completion: Option<CompletionRecord>,
    pub slowest_completion: Option<CompletionRecord>,
    pub rarest_unlocks: Vec<RareUnlockHighlight>,
}

/// Desglose específico por plataforma (PSN, RetroAchievements y Xbox).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PlatformSpecificBreakdown {
    pub psn_trophies: BTreeMap<Tier, i32>,
    pub psn_points: i64,
    pub ra_hardcore_unlocks: i32,
    pub ra_softcore_only_unlocks: i32,
    pub ra_hardcore_points: i64,
    pub ra_softcore_points: i64,
    pub ra_awards: BTreeMap<RaAwardKind, i32>,
    pub xbox_gamerscore_earned: i64,
}

/// Informe estadístico completo.
#[derive(Debug, Clone, PartialEq)]
pub struct StatsReport {
    pub filter: Option<Platform>,
    pub highlights: StatsHighlights,
    /// Si `filter == None`, claves = `Platform::as_str()`; si `filter.is_some()`, `sub_platform` recortado o `"Otras"`.
    pub games_by_category: Vec<DistributionSlice<String>>,
    pub unlocks_by_platform: Vec<DistributionSlice<Platform>>,
    pub rarity: RarityBreakdown,
    pub completion_buckets: Vec<DistributionSlice<CompletionBucket>>,
    pub ranks: Vec<DistributionSlice<Rank>>,
    pub monthly_activity: Vec<MonthlyActivityPoint>,
    pub cumulative_progression: Vec<CumulativePoint>,
    pub cumulative_timeline: Vec<CumulativeUnlockPoint>,
    pub time_of_day: TimeOfDayActivity,
    pub psn_level_timeline: Option<PsnLevelTimeline>,
    pub platform_breakdown: PlatformSpecificBreakdown,
}

/// Calcula el informe estadístico completo de forma pura y determinista.
pub fn build_stats_report<Tz: TimeZone>(
    filter: Option<Platform>,
    games: &[StatGameInput],
    unlocks: &[StatUnlockInput],
    now: Timestamp,
    zone: &Tz,
) -> StatsReport {
    let filtered_games: Vec<&StatGameInput> = match filter {
        None => games.iter().collect(),
        Some(platform) => games
            .iter()
            .filter(|g| g.key.platform == platform)
            .collect(),
    };
    let filtered_unlocks: Vec<&StatUnlockInput> = match filter {
        None => unlocks.iter().collect(),
        Some(platform) => unlocks
            .iter()
            .filter(|u| u.key.game.platform == platform)
            .collect(),
    };

    let dated_unlocks: Vec<&StatUnlockInput> = filtered_unlocks
        .iter()
        .copied()
        .filter(|u| u.unlocked_at != UNKNOWN_UNLOCK_TIME)
        .collect();
    let sin_detalle = unlocks_without_detail(&filtered_games, &filtered_unlocks);
    let total_unlocks = count_i32(filtered_unlocks.len()).saturating_add(
        sin_detalle
            .values()
            .fold(0, |suma, n| suma.saturating_add(*n)),
    );
    let dated_count = count_i32(dated_unlocks.len());

    let monthly_activity = build_monthly_activity(&filtered_games, &dated_unlocks, now, zone);
    let cumulative = build_cumulative_progression(&monthly_activity);
    let cumulative_timeline = build_cumulative_timeline(&dated_unlocks);
    let time_of_day = build_time_of_day_activity(&dated_unlocks, zone);
    let best_month = monthly_activity.iter().copied().max_by(|a, b| {
        a.unlocks
            .cmp(&b.unlocks)
            .then_with(|| a.month.cmp(&b.month))
    });
    let longest_streak = compute_longest_streak_days(&dated_unlocks, zone);

    let completion_records: Vec<CompletionRecord> = filtered_games
        .iter()
        .filter_map(|g| {
            let completed_at = completion_instant(g)?;
            let first_at = g.first_unlock_at.filter(|ts| *ts != UNKNOWN_UNLOCK_TIME)?;
            if completed_at < first_at {
                return None;
            }
            Some(CompletionRecord {
                game: g.key.clone(),
                title: g.title.clone(),
                duration: time_to_completion(first_at, completed_at),
                cover_url: g.cover_url.clone(),
            })
        })
        .collect();
    let fastest = completion_records
        .iter()
        .min_by(|a, b| {
            a.duration
                .cmp(&b.duration)
                .then_with(|| a.title.cmp(&b.title))
                .then_with(|| a.game.external_id.cmp(&b.game.external_id))
        })
        .cloned();
    let slowest = completion_records
        .iter()
        .min_by(|a, b| {
            b.duration
                .cmp(&a.duration)
                .then_with(|| a.title.cmp(&b.title))
                .then_with(|| a.game.external_id.cmp(&b.game.external_id))
        })
        .cloned();

    let mut rated_unlocks: Vec<(&StatUnlockInput, f64)> = filtered_unlocks
        .iter()
        .filter_map(|u| u.global_rarity_percent.map(|pct| (*u, pct)))
        .collect();
    rated_unlocks.sort_by(|(a, a_pct), (b, b_pct)| {
        a_pct
            .total_cmp(b_pct)
            .then_with(|| a.unlocked_at.cmp(&b.unlocked_at))
            .then_with(|| a.key.external_id.cmp(&b.key.external_id))
    });
    let rarest_unlocks: Vec<RareUnlockHighlight> = rated_unlocks
        .into_iter()
        .take(RAREST_LIMIT)
        .map(|(u, rarity_percent)| RareUnlockHighlight {
            key: u.key.clone(),
            achievement_name: u.achievement_name.clone(),
            game_title: u.game_title.clone(),
            rarity_percent,
            unlocked_at: u.unlocked_at,
            icon_url: u.icon_url.clone(),
        })
        .collect();

    let base_progresses: Vec<Progress> = filtered_games.iter().map(|g| g.base).collect();

    let highlights = StatsHighlights {
        total_games: count_i32(filtered_games.len()),
        started_games: count_i32(
            filtered_games
                .iter()
                .filter(|g| g.base.earned > 0 || g.dlc.earned > 0)
                .count(),
        ),
        completed_games: count_i32(
            filtered_games
                .iter()
                .filter(|g| is_fully_completed(g))
                .count(),
        ),
        platinum_or_full_games: count_i32(
            filtered_games
                .iter()
                .filter(|g| {
                    is_completed(
                        g.base,
                        g.platinum_at.is_some(),
                        g.ra_award.as_ref().map(|a| a.kind),
                    )
                })
                .count(),
        ),
        ra_beaten_games: count_i32(
            filtered_games
                .iter()
                .filter(|g| {
                    matches!(
                        g.ra_award.as_ref().map(|a| a.kind),
                        Some(RaAwardKind::BeatenSoftcore | RaAwardKind::BeatenHardcore)
                    )
                })
                .count(),
        ),
        total_unlocks,
        dated_unlocks: dated_count,
        undated_unlocks: total_unlocks.saturating_sub(dated_count),
        mean_completion: mean_completion(&base_progresses),
        best_month,
        longest_streak_days: longest_streak,
        fastest_completion: fastest,
        slowest_completion: slowest,
        rarest_unlocks,
    };

    StatsReport {
        filter,
        highlights,
        games_by_category: build_games_by_category(filter, &filtered_games),
        unlocks_by_platform: build_unlocks_by_platform(&filtered_unlocks, &sin_detalle),
        rarity: build_rarity_breakdown(&filtered_unlocks, &sin_detalle),
        completion_buckets: build_completion_buckets(&filtered_games),
        ranks: build_ranks(&filtered_games),
        monthly_activity,
        cumulative_progression: cumulative,
        cumulative_timeline,
        time_of_day,
        psn_level_timeline: build_psn_level_timeline(filter, &filtered_unlocks),
        platform_breakdown: build_platform_breakdown(&filtered_games, &filtered_unlocks),
    }
}

fn count_i32(n: usize) -> i32 {
    i32::try_from(n).unwrap_or(i32::MAX)
}

/// Logros ganados que solo constan en el contador del juego, por plataforma: la plataforma no siempre
/// deja leer su detalle. Cuentan en los totales, sin fecha ni rareza.
fn unlocks_without_detail(
    games: &[&StatGameInput],
    unlocks: &[&StatUnlockInput],
) -> BTreeMap<Platform, i32> {
    let mut stored: HashMap<&GameKey, i32> = HashMap::new();
    for u in unlocks {
        *stored.entry(&u.key.game).or_insert(0) += 1;
    }
    let mut missing: BTreeMap<Platform, i32> = BTreeMap::new();
    for g in games {
        let earned = g.base.earned.saturating_add(g.dlc.earned);
        let pending = earned.saturating_sub(stored.get(&g.key).copied().unwrap_or(0));
        if pending > 0 {
            let count = missing.entry(g.key.platform).or_insert(0);
            *count = count.saturating_add(pending);
        }
    }
    missing
}

fn is_fully_completed(g: &StatGameInput) -> bool {
    if let Some(award) = &g.ra_award {
        // En RA los grupos no base son subsets con su propio premio: no condicionan el del juego.
        return matches!(award.kind, RaAwardKind::Completed | RaAwardKind::Mastered)
            && (g.key.platform == Platform::RetroAchievements || g.dlc.earned == g.dlc.total);
    }
    g.base.total > 0 && g.base.earned == g.base.total && g.dlc.earned == g.dlc.total
}

fn completion_instant(g: &StatGameInput) -> Option<Timestamp> {
    if !is_completed(
        g.base,
        g.platinum_at.is_some(),
        g.ra_award.as_ref().map(|a| a.kind),
    ) {
        return None;
    }
    let at = if let Some(award) = &g.ra_award {
        matches!(award.kind, RaAwardKind::Completed | RaAwardKind::Mastered).then_some(award.at)
    } else if let Some(platinum_at) = g.platinum_at {
        Some(platinum_at)
    } else if g.base.total > 0 && g.base.earned == g.base.total {
        g.last_base_unlock_at
    } else {
        None
    };
    at.filter(|ts| *ts != UNKNOWN_UNLOCK_TIME)
}

fn year_month_in<Tz: TimeZone>(ts: Timestamp, zone: &Tz) -> YearMonth {
    let date = ts.with_timezone(zone).date_naive();
    YearMonth {
        year: date.year(),
        month: date.month(),
    }
}

fn build_monthly_activity<Tz: TimeZone>(
    games: &[&StatGameInput],
    dated_unlocks: &[&StatUnlockInput],
    now: Timestamp,
    zone: &Tz,
) -> Vec<MonthlyActivityPoint> {
    if dated_unlocks.is_empty() {
        return Vec::new();
    }

    let mut unlocks_by_month: HashMap<YearMonth, i32> = HashMap::new();
    let mut first_month: Option<YearMonth> = None;
    let mut last_month: Option<YearMonth> = None;
    for u in dated_unlocks {
        let ym = year_month_in(u.unlocked_at, zone);
        *unlocks_by_month.entry(ym).or_insert(0) += 1;
        first_month = Some(match first_month {
            Some(prev) => prev.min(ym),
            None => ym,
        });
        last_month = Some(match last_month {
            Some(prev) => prev.max(ym),
            None => ym,
        });
    }

    let mut completions_by_month: HashMap<YearMonth, i32> = HashMap::new();
    for g in games {
        let Some(at) = completion_instant(g) else {
            continue;
        };
        let ym = year_month_in(at, zone);
        *completions_by_month.entry(ym).or_insert(0) += 1;
    }

    let (Some(start), Some(last_unlock_month)) = (first_month, last_month) else {
        return Vec::new();
    };
    let end = last_unlock_month.max(year_month_in(now, zone));

    let mut result = Vec::new();
    let mut cursor = start;
    loop {
        result.push(MonthlyActivityPoint {
            month: cursor,
            unlocks: unlocks_by_month.get(&cursor).copied().unwrap_or(0),
            completions: completions_by_month.get(&cursor).copied().unwrap_or(0),
        });
        if cursor >= end {
            break;
        }
        cursor = cursor.next();
    }
    result
}

fn build_cumulative_progression(monthly: &[MonthlyActivityPoint]) -> Vec<CumulativePoint> {
    if monthly.is_empty() {
        return Vec::new();
    }
    let mut running = 0_i32;
    monthly
        .iter()
        .map(|point| {
            running += point.unlocks;
            CumulativePoint {
                month: point.month,
                total_unlocks: running,
            }
        })
        .collect()
}

fn build_cumulative_timeline(dated_unlocks: &[&StatUnlockInput]) -> Vec<CumulativeUnlockPoint> {
    if dated_unlocks.is_empty() {
        return Vec::new();
    }
    let mut times: Vec<Timestamp> = dated_unlocks.iter().map(|u| u.unlocked_at).collect();
    times.sort_unstable();

    let mut result: Vec<CumulativeUnlockPoint> = Vec::with_capacity(times.len());
    let mut running = 0_i32;
    for at in times {
        running = running.saturating_add(1);
        if let Some(last) = result.last_mut()
            && last.at == at
        {
            last.total_unlocks = running;
        } else {
            result.push(CumulativeUnlockPoint {
                at,
                total_unlocks: running,
            });
        }
    }
    result
}

fn build_time_of_day_activity<Tz: TimeZone>(
    dated_unlocks: &[&StatUnlockInput],
    zone: &Tz,
) -> TimeOfDayActivity {
    if dated_unlocks.is_empty() {
        return TimeOfDayActivity {
            hours: Vec::new(),
            periods: Vec::new(),
            peak_hour: None,
            peak_period: None,
        };
    }

    let mut hourly = [0_i32; 24];
    for u in dated_unlocks {
        let hour = u.unlocked_at.with_timezone(zone).hour() as usize;
        if let Some(slot) = hourly.get_mut(hour) {
            *slot = slot.saturating_add(1);
        }
    }

    let hours: Vec<HourlyActivityPoint> = hourly
        .iter()
        .enumerate()
        .map(|(hour, &unlocks)| HourlyActivityPoint {
            hour: hour as u32,
            unlocks,
        })
        .collect();

    let peak_hour = hours
        .iter()
        .copied()
        .max_by(|a, b| a.unlocks.cmp(&b.unlocks).then_with(|| b.hour.cmp(&a.hour)));

    let mut period_counts: BTreeMap<DayPeriod, i32> = BTreeMap::new();
    for point in &hours {
        let entry = period_counts
            .entry(DayPeriod::from_hour(point.hour))
            .or_insert(0);
        *entry = entry.saturating_add(point.unlocks);
    }

    let total = dated_unlocks.len() as f64;
    let periods: Vec<DistributionSlice<DayPeriod>> = DayPeriod::ALL
        .into_iter()
        .map(|period| {
            let count = period_counts.get(&period).copied().unwrap_or(0);
            DistributionSlice {
                key: period,
                count,
                fraction: f64::from(count) / total,
            }
        })
        .collect();

    let peak_period = periods
        .iter()
        .max_by(|a, b| a.count.cmp(&b.count).then_with(|| b.key.cmp(&a.key)))
        .cloned();

    TimeOfDayActivity {
        hours,
        periods,
        peak_hour,
        peak_period,
    }
}

fn compute_longest_streak_days<Tz: TimeZone>(dated_unlocks: &[&StatUnlockInput], zone: &Tz) -> i32 {
    if dated_unlocks.is_empty() {
        return 0;
    }
    let days: BTreeSet<NaiveDate> = dated_unlocks
        .iter()
        .map(|u| u.unlocked_at.with_timezone(zone).date_naive())
        .collect();
    let mut longest = 0_i32;
    let mut current = 0_i32;
    let mut prev: Option<NaiveDate> = None;
    for day in days {
        if prev.is_some_and(|p| p.succ_opt() == Some(day)) {
            current += 1;
        } else {
            current = 1;
        }
        if current > longest {
            longest = current;
        }
        prev = Some(day);
    }
    longest
}

fn build_games_by_category(
    filter: Option<Platform>,
    games: &[&StatGameInput],
) -> Vec<DistributionSlice<String>> {
    if games.is_empty() {
        return Vec::new();
    }
    let total = games.len() as f64;
    let mut counts: HashMap<&str, i32> = HashMap::new();
    for g in games {
        let key = if filter.is_none() {
            g.key.platform.as_str()
        } else {
            g.sub_platform
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .unwrap_or(OTHER_CATEGORY)
        };
        *counts.entry(key).or_insert(0) += 1;
    }
    let mut entries: Vec<(&str, i32)> = counts.into_iter().collect();
    entries.sort_by(|(a_key, a_count), (b_key, b_count)| {
        b_count.cmp(a_count).then_with(|| a_key.cmp(b_key))
    });
    entries
        .into_iter()
        .map(|(key, count)| DistributionSlice {
            key: key.to_owned(),
            count,
            fraction: f64::from(count) / total,
        })
        .collect()
}

fn build_unlocks_by_platform(
    unlocks: &[&StatUnlockInput],
    without_detail: &BTreeMap<Platform, i32>,
) -> Vec<DistributionSlice<Platform>> {
    let mut counts = without_detail.clone();
    for u in unlocks {
        *counts.entry(u.key.game.platform).or_insert(0) += 1;
    }
    let total: f64 = counts.values().copied().map(f64::from).sum();
    let mut entries: Vec<(Platform, i32)> = counts.into_iter().collect();
    entries.sort_by(|(a_platform, a_count), (b_platform, b_count)| {
        b_count
            .cmp(a_count)
            .then_with(|| a_platform.cmp(b_platform))
    });
    entries
        .into_iter()
        .map(|(platform, count)| DistributionSlice {
            key: platform,
            count,
            fraction: f64::from(count) / total,
        })
        .collect()
}

fn build_rarity_breakdown(
    unlocks: &[&StatUnlockInput],
    without_detail: &BTreeMap<Platform, i32>,
) -> RarityBreakdown {
    let mut unknown: i32 = without_detail.values().sum();
    let mut counts: BTreeMap<Rarity, i32> = BTreeMap::new();
    let mut known_total = 0_usize;
    for u in unlocks {
        match u.global_rarity_percent {
            None => unknown += 1,
            Some(pct) => {
                *counts.entry(rarity(pct)).or_insert(0) += 1;
                known_total += 1;
            }
        }
    }
    let slices = if known_total == 0 {
        Vec::new()
    } else {
        let total = known_total as f64;
        Rarity::ALL
            .into_iter()
            .map(|r| {
                let count = counts.get(&r).copied().unwrap_or(0);
                DistributionSlice {
                    key: r,
                    count,
                    fraction: f64::from(count) / total,
                }
            })
            .collect()
    };
    RarityBreakdown {
        slices,
        unknown_count: unknown,
    }
}

fn completion_bucket(percent: f64) -> CompletionBucket {
    if percent <= 0.0 {
        CompletionBucket::Zero
    } else if percent < 25.0 {
        CompletionBucket::Low
    } else if percent < 50.0 {
        CompletionBucket::MidLow
    } else if percent < 75.0 {
        CompletionBucket::MidHigh
    } else if percent < 100.0 {
        CompletionBucket::NearFull
    } else {
        CompletionBucket::Complete
    }
}

fn build_completion_buckets(games: &[&StatGameInput]) -> Vec<DistributionSlice<CompletionBucket>> {
    let eligible: Vec<&StatGameInput> =
        games.iter().copied().filter(|g| g.base.total > 0).collect();
    if eligible.is_empty() {
        return Vec::new();
    }
    let mut counts: BTreeMap<CompletionBucket, i32> = BTreeMap::new();
    for g in &eligible {
        if let Some(pct) = g.base.percent() {
            *counts.entry(completion_bucket(pct)).or_insert(0) += 1;
        }
    }
    let total = eligible.len() as f64;
    CompletionBucket::ALL
        .into_iter()
        .map(|bucket| {
            let count = counts.get(&bucket).copied().unwrap_or(0);
            DistributionSlice {
                key: bucket,
                count,
                fraction: f64::from(count) / total,
            }
        })
        .collect()
}

fn build_ranks(games: &[&StatGameInput]) -> Vec<DistributionSlice<Rank>> {
    let eligible: Vec<&StatGameInput> =
        games.iter().copied().filter(|g| g.base.total > 0).collect();
    if eligible.is_empty() {
        return Vec::new();
    }
    let mut counts: BTreeMap<Rank, i32> = BTreeMap::new();
    for g in &eligible {
        if let Some(pct) = g.base.percent() {
            *counts.entry(rank(pct)).or_insert(0) += 1;
        }
    }
    let total = eligible.len() as f64;
    Rank::ALL
        .into_iter()
        .map(|r| {
            let count = counts.get(&r).copied().unwrap_or(0);
            DistributionSlice {
                key: r,
                count,
                fraction: f64::from(count) / total,
            }
        })
        .collect()
}

fn build_psn_level_timeline(
    filter: Option<Platform>,
    unlocks: &[&StatUnlockInput],
) -> Option<PsnLevelTimeline> {
    if filter.is_some_and(|p| p != Platform::Psn) {
        return None;
    }
    let psn: Vec<(&StatUnlockInput, Tier)> = unlocks
        .iter()
        .filter_map(|u| {
            if u.key.game.platform == Platform::Psn {
                u.tier.map(|tier| (*u, tier))
            } else {
                None
            }
        })
        .collect();
    if psn.is_empty() {
        return None;
    }

    let mut all_points = 0_i64;
    let mut dated_points = 0_i64;
    let mut undated = 0_i32;
    let mut by_key: HashMap<&AchievementKey, &StatUnlockInput> = HashMap::with_capacity(psn.len());
    let mut history_input: Vec<(AchievementKey, Tier, Timestamp)> = Vec::with_capacity(psn.len());

    for (u, tier) in &psn {
        let pts = i64::from(psn_trophy_points(*tier));
        all_points += pts;
        if u.unlocked_at == UNKNOWN_UNLOCK_TIME {
            undated += 1;
        } else {
            dated_points += pts;
        }
        by_key.insert(&u.key, *u);
        history_input.push((u.key.clone(), *tier, u.unlocked_at));
    }

    let milestones = psn_level_history(&history_input)
        .into_iter()
        .map(|up| {
            let u = by_key.get(&up.trophy).copied();
            PsnLevelMilestone {
                level: up.level,
                at: up.at,
                trophy_key: up.trophy,
                trophy_name: u
                    .map(|item| item.achievement_name.clone())
                    .unwrap_or_default(),
                game_title: u.map(|item| item.game_title.clone()).unwrap_or_default(),
            }
        })
        .collect();

    Some(PsnLevelTimeline {
        milestones,
        current_from_dated: psn_level(dated_points),
        current_from_all: psn_level(all_points),
        undated_trophies: undated,
    })
}

fn build_platform_breakdown(
    games: &[&StatGameInput],
    unlocks: &[&StatUnlockInput],
) -> PlatformSpecificBreakdown {
    let mut psn_trophies: BTreeMap<Tier, i32> = BTreeMap::new();
    let mut psn_points = 0_i64;
    let mut ra_hardcore_unlocks = 0_i32;
    let mut ra_softcore_only_unlocks = 0_i32;
    let mut ra_hardcore_points = 0_i64;
    let mut ra_softcore_points = 0_i64;
    let mut xbox_gamerscore = 0_i64;

    for u in unlocks {
        match u.key.game.platform {
            Platform::Psn => {
                let Some(tier) = u.tier else {
                    continue;
                };
                *psn_trophies.entry(tier).or_insert(0) += 1;
                psn_points += i64::from(psn_trophy_points(tier));
            }
            Platform::RetroAchievements => {
                let pts = i64::from(u.points.unwrap_or(0));
                if u.hardcore_at.is_some() {
                    ra_hardcore_unlocks += 1;
                    ra_hardcore_points += pts;
                } else {
                    ra_softcore_only_unlocks += 1;
                    ra_softcore_points += pts;
                }
            }
            Platform::Xbox => {
                xbox_gamerscore += i64::from(u.points.unwrap_or(0));
            }
            Platform::Steam => {}
        }
    }

    // Como `GetUserProgressionStatusCountsAction` de RAWeb: cada conjunto (base o subset)
    // dominado o completado suma uno. Los subsets no se pueden «superar» (beaten).
    let mut ra_awards: BTreeMap<RaAwardKind, i32> = BTreeMap::new();
    for g in games {
        if g.key.platform == Platform::RetroAchievements {
            for award in g.ra_award.iter().chain(&g.subset_ra_awards) {
                *ra_awards.entry(award.kind).or_insert(0) += 1;
            }
        }
    }

    PlatformSpecificBreakdown {
        psn_trophies,
        psn_points,
        ra_hardcore_unlocks,
        ra_softcore_only_unlocks,
        ra_hardcore_points,
        ra_softcore_points,
        ra_awards,
        xbox_gamerscore_earned: xbox_gamerscore,
    }
}
