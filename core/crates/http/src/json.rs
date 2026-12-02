//! Decodificación de las respuestas JSON de los conectores.

use std::fmt;
use std::marker::PhantomData;

use logros_model::ConnectorError;
use serde::de::{DeserializeOwned, MapAccess, Visitor, value::MapAccessDeserializer};
use serde::{Deserialize, Deserializer};
use serde_json::Value;
use serde_json::value::RawValue;

pub fn decode_or_unexpected<T: DeserializeOwned>(
    service: &str,
    text: &str,
) -> Result<T, ConnectorError> {
    serde_json::from_str(text)
        .map_err(|_| ConnectorError::Unexpected(format!("Respuesta inesperada de {service}")))
}

pub fn lenient_i64<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<i64>, D::Error> {
    Ok(match Value::deserialize(deserializer)? {
        Value::Number(n) => n.as_i64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    })
}

pub fn lenient_f64<'de, D: Deserializer<'de>>(deserializer: D) -> Result<Option<f64>, D::Error> {
    Ok(match Value::deserialize(deserializer)? {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    })
}

/// Exige un objeto JSON para deserializar `T`, como kotlinx para las clases serializables.
/// Serde también admite un arreglo posicional al deserializar un struct directamente.
pub struct JsonObject<T>(pub T);

impl<'de, T: Deserialize<'de>> Deserialize<'de> for JsonObject<T> {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct ObjectVisitor<T>(PhantomData<T>);

        impl<'de, T: Deserialize<'de>> Visitor<'de> for ObjectVisitor<T> {
            type Value = JsonObject<T>;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("un objeto JSON")
            }

            fn visit_map<M: MapAccess<'de>>(self, map: M) -> Result<Self::Value, M::Error> {
                T::deserialize(MapAccessDeserializer::new(map)).map(JsonObject)
            }
        }

        deserializer.deserialize_map(ObjectVisitor(PhantomData))
    }
}

/// Deserializa un campo anulable como kotlinx. Acepta `null` o un objeto JSON.
pub fn deserialize_optional_object<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<Option<T>, D::Error> {
    let object = Option::<JsonObject<T>>::deserialize(deserializer)?;
    Ok(object.map(|object| object.0))
}

/// Deserializa un arreglo cuyos elementos deben ser objetos JSON, como en kotlinx.
pub fn deserialize_objects<'de, D: Deserializer<'de>, T: Deserialize<'de>>(
    deserializer: D,
) -> Result<Vec<T>, D::Error> {
    let objects = Vec::<JsonObject<T>>::deserialize(deserializer)?;
    Ok(objects.into_iter().map(|object| object.0).collect())
}

/// Lee un `Long` de kotlinx desde un número JSON o un literal numérico entre comillas.
/// Un valor que [`parse_long`] rechaza se convierte en un error de deserialización.
pub fn deserialize_long<'de, D: Deserializer<'de>>(deserializer: D) -> Result<i64, D::Error> {
    let raw = Box::<RawValue>::deserialize(deserializer)?;
    parse_long(raw.get().trim_matches('"'))
        .ok_or_else(|| serde::de::Error::custom("se esperaba un entero"))
}

/// Lee un literal numérico sin comillas con las reglas del lector de `Long` de kotlinx.
/// Admite exponentes y devuelve `None` si la sintaxis, la parte fraccionaria o el
/// rango impiden convertir el valor en un entero.
pub fn parse_long(literal: &str) -> Option<i64> {
    if literal.starts_with('+') {
        return None;
    }
    let Some((digits, exponent)) = literal.split_once(['e', 'E']) else {
        return literal.parse().ok();
    };
    let negative = digits.starts_with('-');
    // El lector de Kotlin acumula el coeficiente como un entero negativo.
    let coefficient = if negative {
        digits.parse::<i64>().ok()?
    } else {
        i64::try_from(-i128::from(digits.parse::<u64>().ok()?)).ok()?
    };
    let scale = 10.0_f64.powf(exponent.parse::<i64>().ok()? as f64);
    let value = coefficient as f64 * scale;
    if value.fract() != 0.0 || value < i64::MIN as f64 {
        return None;
    }
    let value = value as i64;
    if negative {
        Some(value)
    } else {
        value.checked_neg()
    }
}

#[cfg(test)]
mod tests {
    use super::{JsonObject, deserialize_long, parse_long};
    use serde::Deserialize;

    #[test]
    fn json_object_rejects_positional_array() {
        #[derive(Deserialize)]
        struct Example {
            a: i64,
        }

        assert!(serde_json::from_str::<JsonObject<Example>>("[1]").is_err());
        let JsonObject(example) =
            serde_json::from_str::<JsonObject<Example>>(r#"{"a":1}"#).unwrap();
        assert_eq!(example.a, 1);
    }

    #[derive(Deserialize)]
    struct Long(#[serde(deserialize_with = "deserialize_long")] i64);

    #[test]
    fn parse_long_accepts_quoted_and_exponent() {
        for (json, expected) in [(r#""12""#, 12), ("12", 12), ("5183999e0", 5_183_999)] {
            assert_eq!(serde_json::from_str::<Long>(json).unwrap().0, expected);
            assert_eq!(parse_long(json.trim_matches('"')), Some(expected));
        }
    }

    #[test]
    fn parse_long_rejects_fraction_and_overflow() {
        for json in ["5e-1", "1e19", "9223372036854775808e0"] {
            assert_eq!(parse_long(json), None);
            assert!(serde_json::from_str::<Long>(json).is_err(), "{json}");
        }
    }
}
