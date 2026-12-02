//! Pruebas del formato de duración en español.
//! Portadas de `DurationFormatTest.kt`.

use chrono::TimeDelta;
use logros_metrics::format_duration_es;

#[test]
fn semanas_y_dias() {
    assert_eq!(format_duration_es(TimeDelta::days(23)), "3 semanas, 2 días");
}

#[test]
fn mes_y_semanas() {
    assert_eq!(format_duration_es(TimeDelta::days(51)), "1 mes, 3 semanas");
}

#[test]
fn un_dia() {
    assert_eq!(format_duration_es(TimeDelta::days(1)), "1 día");
}

#[test]
fn horas() {
    assert_eq!(format_duration_es(TimeDelta::hours(5)), "5 horas");
}

#[test]
fn menos_de_una_hora() {
    assert_eq!(
        format_duration_es(TimeDelta::minutes(20)),
        "menos de 1 hora"
    );
}
