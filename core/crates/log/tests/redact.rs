use logros_log::{add_known_secret, redact};

#[test]
fn redacts_query_params() {
    assert_eq!(
        redact("https://ra.org/API?y=ABCDEF123456&u=pepe"),
        "https://ra.org/API?y=***&u=pepe"
    );
    for key in [
        "key",
        "APIKEY",
        "api_key",
        "y",
        "token",
        "access_token",
        "refresh_token",
        "id_token",
        "code",
        "npsso",
        "password",
        "secret",
    ] {
        assert_eq!(
            redact(&format!("https://example.test/?u=pepe&{key}=a%2Bb%3D#next")),
            format!("https://example.test/?u=pepe&{key}=***#next")
        );
        assert_eq!(
            redact(&format!("{key}: \"con espacios\" ok")),
            format!("{key}: \"***\" ok")
        );
    }
    assert_eq!(redact(r#"{"Token":"a\"b c"}"#), r#"{"Token":"***"}"#);
    assert_eq!(redact("token=abc=def sigue"), "token=*** sigue");
    assert_eq!(
        redact("https://example.test/?password=ab)c]d'e&u=pepe"),
        "https://example.test/?password=***&u=pepe"
    );
}

#[test]
fn redacts_debug_option_values() {
    assert_eq!(
        redact(r#"Tokens { access_token: Some("3a1b2c3d-1111-2222-3333-444455556666") }"#),
        r#"Tokens { access_token: Some("***") }"#
    );
}

#[test]
fn redacts_json_and_debug_escaped_json() {
    let json = r#"{"access_token":"3a1b2c3d-1111-2222-3333-444455556666"}"#;
    let masked = r#"{"access_token":"***"}"#;
    assert_eq!(redact(json), masked);
    assert_eq!(
        redact(&format!("body={json:?}")),
        format!("body={masked:?}")
    );

    let masked = r#"{"access_token":"***","ok":true}"#;
    for json in [
        r#"{"access_token":"a\"b con espacios","ok":true}"#,
        r#"{"access_token":"a\\","ok":true}"#,
    ] {
        assert_eq!(
            redact(&format!("body={json:?}")),
            format!("body={masked:?}")
        );
    }
}

#[test]
fn redacts_hyphenated_api_key_header() {
    assert_eq!(
        redact("X-Api-Key: 3a1b2c3d-1111-2222-3333"),
        "X-Api-Key: ***"
    );
}

#[test]
fn redacts_authorization_and_cookie_headers() {
    assert_eq!(
        redact(concat!(
            "Authorization: Bearer demo value\r\n",
            "Cookie: u=pepe; sid=abc\n",
            "Set-Cookie: sid=def; Secure\n",
            "x-authorization: Basic dXNlcg==\n",
            "Content-Type: text/plain"
        )),
        concat!(
            "Authorization: ***\r\n",
            "Cookie: ***\n",
            "Set-Cookie: ***\n",
            "x-authorization: ***\n",
            "Content-Type: text/plain"
        )
    );
    assert_eq!(redact("authorization=Bearer abc,def"), "authorization=***");
}

#[test]
fn redacts_jwt_and_xbl3() {
    assert_eq!(redact("JWT eyJhbGciOi.eyJzdWIi.sig"), "JWT ***");
    assert_eq!(redact("JWT eyJhbGciOi.eyJzdWIi."), "JWT ***");
    assert_eq!(redact("XBL3.0 x=123;eyJhbGciOi.eyJzdWIi.sig"), "***");
    assert_eq!(redact("token=XBL3.0 x=123;otro"), "token=***");
}

#[test]
fn redacts_long_alnum_runs() {
    let npsso = "Ae1b".repeat(16);
    let hex = "0123456789abcdef0123456789abcdef";
    assert_eq!(
        redact(&format!("NPSSO {npsso} API {hex}")),
        "NPSSO *** API ***"
    );
    assert_eq!(redact(&hex[..31]), &hex[..31]);
}

#[test]
fn keeps_ordinary_text() {
    let text = "sync PSN ok juegos=12 nuevos=3 en 1520 ms";
    assert_eq!(redact(text), text);
    let text = "monkey=banana error_code=503 days=1";
    assert_eq!(redact(text), text);
}

#[test]
fn redacts_known_secrets_exactly() {
    add_known_secret("  pepito-clave  ");
    add_known_secret(" abc ");
    add_known_secret("ñáéíó");
    assert_eq!(redact("[pepito-clave] abc ñáéíó"), "[***] abc ñáéíó");
    assert_eq!(redact("PEPITO-CLAVE"), "PEPITO-CLAVE");
    add_known_secret("parte\"privada");
    assert_eq!(redact(r#"dato="parte\"privada""#), r#"dato="***""#);
}

#[test]
fn overlapping_rules_redact_the_whole_secret() {
    add_known_secret("prefijo token=parte de mi valor");
    add_known_secret("primero-segundo");
    add_known_secret("segundo-tercero");
    assert_eq!(redact("[prefijo token=parte de mi valor]"), "[***]");
    assert_eq!(redact("primero-segundo-tercero"), "***");
}
