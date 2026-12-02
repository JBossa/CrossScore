//! Formato legible de duraciones en español.

use chrono::TimeDelta;

struct DurationUnit {
    amount: i64,
    singular: &'static str,
    plural: &'static str,
}

impl DurationUnit {
    fn format(&self) -> String {
        let label = if self.amount == 1 {
            self.singular
        } else {
            self.plural
        };
        format!("{} {label}", self.amount)
    }
}

/// Formatea una duración en español usando las dos unidades mayores no nulas
/// (mes de 30 días, semana, día, hora). Menos de una hora: `"menos de 1 hora"`.
pub fn format_duration_es(d: TimeDelta) -> String {
    let total_hours = d.num_hours();
    if total_hours < 1 {
        return "menos de 1 hora".to_owned();
    }

    let total_days = d.num_days();
    let months = total_days / 30;
    let after_months = total_days % 30;
    let weeks = after_months / 7;
    let days = after_months % 7;
    let hours = total_hours % 24;

    let units = [
        DurationUnit {
            amount: months,
            singular: "mes",
            plural: "meses",
        },
        DurationUnit {
            amount: weeks,
            singular: "semana",
            plural: "semanas",
        },
        DurationUnit {
            amount: days,
            singular: "día",
            plural: "días",
        },
        DurationUnit {
            amount: hours,
            singular: "hora",
            plural: "horas",
        },
    ];

    units
        .iter()
        .filter(|unit| unit.amount > 0)
        .take(2)
        .map(DurationUnit::format)
        .collect::<Vec<_>>()
        .join(", ")
}
