//! Cálculo de nivel e historial de subidas de PSN (sistema 2020, niveles 1..=999).

use logros_model::{AchievementKey, Tier, Timestamp, UNKNOWN_UNLOCK_TIME};

const PSN_MAX_LEVEL: i32 = 999;

/// Puntos por trofeo en el sistema de nivel de PSN de 2020.
pub fn psn_trophy_points(tier: Tier) -> i32 {
    match tier {
        Tier::Bronze => 15,
        Tier::Silver => 30,
        Tier::Gold => 90,
        Tier::Platinum => 300,
    }
}

/// Progreso hacia el siguiente nivel; `0.0` en el nivel máximo (999).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PsnLevel {
    pub level: i32,
    pub progress_percent: f64,
}

/// Rango de niveles `[from, to]` cuyo paso al siguiente cuesta `cost` puntos.
#[derive(Clone, Copy)]
struct Band {
    from: i32,
    to: i32,
    cost: i32,
}

const BANDS: [Band; 10] = [
    Band {
        from: 1,
        to: 99,
        cost: 60,
    },
    Band {
        from: 100,
        to: 199,
        cost: 90,
    },
    Band {
        from: 200,
        to: 299,
        cost: 450,
    },
    Band {
        from: 300,
        to: 399,
        cost: 900,
    },
    Band {
        from: 400,
        to: 499,
        cost: 1350,
    },
    Band {
        from: 500,
        to: 599,
        cost: 1800,
    },
    Band {
        from: 600,
        to: 699,
        cost: 2250,
    },
    Band {
        from: 700,
        to: 799,
        cost: 2700,
    },
    Band {
        from: 800,
        to: 899,
        cost: 3150,
    },
    Band {
        from: 900,
        to: 998,
        cost: 3600,
    },
];

/// Puntos acumulados para alcanzar `level` (`1` -> `0`, `999` -> `1_631_340`).
pub fn psn_points_for_level(level: i32) -> i64 {
    let target = level.clamp(1, PSN_MAX_LEVEL);
    let mut total = 0_i64;
    for band in BANDS {
        if target <= band.from {
            break;
        }
        let steps = target.min(band.to + 1) - band.from;
        total += i64::from(steps) * i64::from(band.cost);
    }
    total
}

/// Calcula el nivel de PSN y el porcentaje hacia el siguiente a partir del total de puntos.
pub fn psn_level(points: i64) -> PsnLevel {
    let p = points.max(0);
    let mut base = 0_i64;
    for band in BANDS {
        let cost = i64::from(band.cost);
        let band_span = i64::from(band.to - band.from + 1) * cost;
        if p < base + band_span {
            let into = p - base;
            let steps = (into / cost) as i32;
            let remainder = into % cost;
            return PsnLevel {
                level: band.from + steps,
                progress_percent: (remainder as f64) * 100.0 / f64::from(band.cost),
            };
        }
        base += band_span;
    }
    PsnLevel {
        level: PSN_MAX_LEVEL,
        progress_percent: 0.0,
    }
}

/// Hito individual de subida de nivel en el historial de PSN.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PsnLevelUp {
    pub level: i32,
    pub at: Timestamp,
    pub trophy: AchievementKey,
}

/// Recorre los trofeos ganados en orden de fecha (empates por clave: plataforma en el orden de
/// `Platform::ALL`, `game.external_id`, `external_id`) y devuelve cada nivel alcanzado con el
/// trofeo que lo subió; un trofeo que sube varios niveles genera una entrada por nivel.
///
/// Los trofeos con fecha [`UNKNOWN_UNLOCK_TIME`] se excluyen del recorrido por completo: no generan
/// entradas ni suman puntos dentro del historial. Por eso el último nivel del historial puede ser
/// menor que el nivel calculado con el total de puntos de todos los trofeos.
pub fn psn_level_history(unlocks: &[(AchievementKey, Tier, Timestamp)]) -> Vec<PsnLevelUp> {
    let mut ordered: Vec<&(AchievementKey, Tier, Timestamp)> = unlocks
        .iter()
        .filter(|(_, _, at)| *at != UNKNOWN_UNLOCK_TIME)
        .collect();
    ordered.sort_by(|(a_key, _, a_at), (b_key, _, b_at)| {
        a_at.cmp(b_at)
            .then_with(|| a_key.game.platform.cmp(&b_key.game.platform))
            .then_with(|| a_key.game.external_id.cmp(&b_key.game.external_id))
            .then_with(|| a_key.external_id.cmp(&b_key.external_id))
    });

    let mut history = Vec::new();
    let mut points = 0_i64;
    let mut level = 1_i32;
    for (key, tier, at) in ordered {
        points += i64::from(psn_trophy_points(*tier));
        let reached = psn_level(points).level;
        while level < reached {
            level += 1;
            history.push(PsnLevelUp {
                level,
                at: *at,
                trophy: key.clone(),
            });
        }
    }
    history
}
