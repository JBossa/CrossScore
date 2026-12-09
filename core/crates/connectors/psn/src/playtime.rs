use std::collections::HashMap;

use crate::api::PsnPlayedTitleDto;

/// Convierte una duración de PSN en minutos enteros, redondeando hacia abajo.
pub fn parse_play_duration(raw: &str) -> Option<i32> {
    let (days, mut time) = raw.strip_prefix('P')?.split_once('T')?;
    if time.is_empty() {
        return None;
    }
    let mut minutes = if days.is_empty() {
        0
    } else {
        parse_amount(days.strip_suffix('D')?)?.saturating_mul(24 * 60)
    };
    for unit in ['H', 'M', 'S'] {
        if let Some((amount, rest)) = time.split_once(unit) {
            let amount = parse_amount(amount)?;
            let component = match unit {
                'H' => amount.saturating_mul(60),
                'S' => amount / 60,
                _ => amount,
            };
            minutes = minutes.saturating_add(component);
            time = rest;
        }
    }
    time.is_empty()
        .then(|| i32::try_from(minutes).unwrap_or(i32::MAX))
}

fn parse_amount(raw: &str) -> Option<i64> {
    if raw.is_empty() {
        return None;
    }
    raw.bytes().try_fold(0_i64, |amount, digit| {
        digit.is_ascii_digit().then(|| {
            amount
                .saturating_mul(10)
                .saturating_add(i64::from(digit - b'0'))
        })
    })
}

pub(super) fn playtime_by_list(
    played: &[PsnPlayedTitleDto],
    title_map: &HashMap<String, Vec<String>>,
) -> HashMap<String, i32> {
    let mut playtime = HashMap::new();
    for title in played {
        let Some([list]) = title_map.get(&title.title_id).map(Vec::as_slice) else {
            continue;
        };
        if let Some(minutes) = title.play_duration.as_deref().and_then(parse_play_duration) {
            let total = playtime.entry(list.clone()).or_insert(0_i32);
            *total = total.saturating_add(minutes);
        }
    }
    playtime
}

#[cfg(test)]
mod tests {
    use super::parse_play_duration;

    #[test]
    fn convierte_duraciones_de_psn_a_minutos() {
        for (raw, expected) in [
            ("PT37H46M13S", 2266),
            ("PT36M29S", 36),
            ("PT59M", 59),
            ("PT1H19S", 60),
            ("PT6S", 0),
            ("PT0S", 0),
            ("P1DT2H", 1560),
            ("PT128849018820S", i32::MAX),
            ("PT999999999999999999999999999999H", i32::MAX),
        ] {
            assert_eq!(parse_play_duration(raw), Some(expected), "{raw}");
        }
    }

    #[test]
    fn rechaza_duraciones_mal_formadas() {
        for raw in ["", "37:46", "PT", "P1DT", "PT1M2H", "PT1H2H", "PT-1H"] {
            assert_eq!(parse_play_duration(raw), None, "{raw}");
        }
    }
}
