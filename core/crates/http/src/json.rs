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

/// Reintenta la lectura con claves y textos entrecomillados como con isLenient de kotlinx.
pub fn decode_lenient_or_unexpected<T: DeserializeOwned>(
    service: &str,
    body: &str,
) -> Result<T, ConnectorError> {
    decode_or_unexpected(service, body).or_else(|error| {
        let json = quote_bare_json_tokens(body).ok_or(error)?;
        decode_or_unexpected(service, &json)
    })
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

/// Deserializa los objetos válidos de un arreglo y descarta las entradas mal formadas.
pub fn deserialize_tolerant_objects<'de, D, T>(deserializer: D) -> Result<Vec<T>, D::Error>
where
    D: Deserializer<'de>,
    T: DeserializeOwned,
{
    let raw = Box::<RawValue>::deserialize(deserializer)?;
    let items = serde_json::from_str::<Vec<&RawValue>>(raw.get()).unwrap_or_default();
    Ok(items
        .into_iter()
        .filter_map(|item| serde_json::from_str::<JsonObject<T>>(item.get()).ok())
        .map(|object| object.0)
        .collect())
}

/// Lee el contenido de un primitivo como texto, como las cadenas con isLenient de kotlinx.
/// Conserva la grafía de los números y booleanos y descarta null, objetos y arreglos.
pub fn primitive_content(raw: &RawValue) -> Option<String> {
    let literal = raw.get();
    match literal.as_bytes().first()? {
        b'"' => serde_json::from_str(literal).ok(),
        b'[' | b'{' | b'n' => None,
        _ => Some(literal.into()),
    }
}

/// Lee una cadena anulable con isLenient de kotlinx. Acepta texto, números, booleanos y null.
pub fn deserialize_lenient_string<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<Option<String>, D::Error> {
    let raw = Option::<Box<RawValue>>::deserialize(deserializer)?;
    raw.map(|raw| {
        primitive_content(&raw).ok_or_else(|| serde::de::Error::custom("se esperaba una cadena"))
    })
    .transpose()
}

/// Lee un booleano obligatorio como con isLenient de kotlinx. Acepta true y false
/// entre comillas o sin ellas, sin distinguir mayúsculas y sin interpretar escapes.
pub fn deserialize_lenient_bool<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<bool, D::Error> {
    deserialize_optional_lenient_bool(deserializer)?
        .ok_or_else(|| serde::de::Error::custom("se esperaba un booleano"))
}

/// Lee un booleano anulable con las mismas reglas de isLenient de kotlinx.
pub fn deserialize_optional_lenient_bool<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> Result<Option<bool>, D::Error> {
    let Some(raw) = Option::<Box<RawValue>>::deserialize(deserializer)? else {
        return Ok(None);
    };
    let literal = raw.get().trim_matches('"');
    if literal.eq_ignore_ascii_case("true") {
        Ok(Some(true))
    } else if literal.eq_ignore_ascii_case("false") {
        Ok(Some(false))
    } else {
        Err(serde::de::Error::custom("se esperaba un booleano"))
    }
}

/// Entrecomilla claves y textos sin comillas, admitidos por isLenient de kotlinx.
/// Conserva los literales JSON válidos y devuelve None si no hubo cambios o si
/// Serde rechaza una cadena entrecomillada. El llamador valida el JSON resultante.
pub fn quote_bare_json_tokens(mut input: &str) -> Option<String> {
    const WHITESPACE: [char; 4] = [' ', '\t', '\r', '\n'];
    let is_delimiter =
        |ch| matches!(ch, '"' | '{' | '}' | '[' | ']' | ':' | ',') || WHITESPACE.contains(&ch);
    let mut output = String::with_capacity(input.len());
    let mut changed = false;
    while let Some(first) = input.chars().next() {
        if first == '"' {
            let mut quoted = serde_json::Deserializer::from_str(input).into_iter::<&RawValue>();
            quoted.next()?.ok()?;
            let (literal, rest) = input.split_at(quoted.byte_offset());
            output.push_str(literal);
            input = rest;
        } else if is_delimiter(first) {
            output.push(first);
            input = &input[1..];
        } else {
            let (literal, rest) = input.split_at(input.find(is_delimiter).unwrap_or(input.len()));
            let is_key = rest.trim_start_matches(WHITESPACE).starts_with(':');
            if is_key || serde_json::from_str::<&RawValue>(literal).is_err() {
                output.push_str(&serde_json::to_string(literal).ok()?);
                changed = true;
            } else {
                output.push_str(literal);
            }
            input = rest;
        }
    }
    changed.then_some(output)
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
    use super::{
        JsonObject, decode_lenient_or_unexpected, deserialize_lenient_bool,
        deserialize_lenient_string, deserialize_long, deserialize_optional_lenient_bool,
        parse_long, primitive_content, quote_bare_json_tokens,
    };
    use logros_model::ConnectorError;
    use serde::Deserialize;
    use serde_json::value::RawValue;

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

    #[test]
    fn quotes_bare_keys_and_text_preserving_json_literals() {
        let input = r#"{null : niño, values:[1e+02,true,false,null,"a\"{b"]}"#;
        let expected = r#"{"null" : "niño", "values":[1e+02,true,false,null,"a\"{b"]}"#;
        assert_eq!(quote_bare_json_tokens(input).as_deref(), Some(expected));
        assert_eq!(quote_bare_json_tokens(expected), None);
    }

    #[test]
    fn quoting_rejects_malformed_quoted_text() {
        for input in [r#"{name:"unterminated}"#, r#"{name:"bad\q"}"#] {
            assert_eq!(quote_bare_json_tokens(input), None, "{input}");
        }
    }

    #[test]
    fn lenient_decode_accepts_bare_tokens() {
        let decoded =
            decode_lenient_or_unexpected::<serde_json::Value>("Servicio", "{name:jugador}")
                .unwrap();
        assert_eq!(decoded, serde_json::json!({"name": "jugador"}));
    }

    #[test]
    fn lenient_decode_hides_a_malformed_body() {
        let error = decode_lenient_or_unexpected::<serde_json::Value>("Servicio", "{name:SECRETO")
            .unwrap_err();
        assert_eq!(
            error,
            ConnectorError::Unexpected("Respuesta inesperada de Servicio".into())
        );
        assert!(!error.to_string().contains("SECRETO"));
        assert!(!format!("{error:?}").contains("SECRETO"));
    }

    #[derive(Deserialize)]
    struct OptionalString(#[serde(deserialize_with = "deserialize_lenient_string")] Option<String>);

    #[test]
    fn reads_primitive_content_and_nullable_strings() {
        for (json, expected) in [
            (r#""a\u0062""#, Some("ab")),
            ("1e+02", Some("1e+02")),
            ("true", Some("true")),
            ("null", None),
        ] {
            let raw = serde_json::from_str::<&RawValue>(json).unwrap();
            assert_eq!(primitive_content(raw).as_deref(), expected);
            let string = serde_json::from_str::<OptionalString>(json).unwrap();
            assert_eq!(string.0.as_deref(), expected);
        }
    }

    #[test]
    fn primitive_content_and_nullable_strings_reject_composites() {
        for json in ["{}", "[]"] {
            let raw = serde_json::from_str::<&RawValue>(json).unwrap();
            assert_eq!(primitive_content(raw), None);
            assert!(serde_json::from_str::<OptionalString>(json).is_err());
        }
    }

    #[derive(Deserialize)]
    struct Bool(#[serde(deserialize_with = "deserialize_lenient_bool")] bool);

    #[derive(Deserialize)]
    struct OptionalBool(
        #[serde(deserialize_with = "deserialize_optional_lenient_bool")] Option<bool>,
    );

    #[test]
    fn reads_boolean_literals_with_or_without_quotes() {
        for (json, expected) in [("true", true), ("false", false), (r#""FaLsE""#, false)] {
            assert_eq!(serde_json::from_str::<Bool>(json).unwrap().0, expected);
            assert_eq!(
                serde_json::from_str::<OptionalBool>(json).unwrap().0,
                Some(expected)
            );
        }
        assert_eq!(
            serde_json::from_str::<OptionalBool>("null").unwrap().0,
            None
        );
        assert!(serde_json::from_str::<Bool>("null").is_err());
    }

    #[test]
    fn booleans_reject_non_literals_and_unicode_escapes() {
        for json in ["[]", "1", r#""yes""#, r#""\u0074rue""#] {
            assert!(serde_json::from_str::<Bool>(json).is_err(), "{json}");
            assert!(
                serde_json::from_str::<OptionalBool>(json).is_err(),
                "{json}"
            );
        }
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
