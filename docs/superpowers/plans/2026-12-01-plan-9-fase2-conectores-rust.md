# Plan 9 — Fase 2: cliente HTTP y conectores en Rust

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Portar a Rust `connectors/common` (cliente HTTP) y los 5 conectores (RetroAchievements, Steam, PSN, Xbox, SteamGridDB) con todas sus pruebas Kotlin (168 `@Test`) en verde sobre los mismos fixtures.

**Architecture:** `logros-http` define un transporte abstracto (`HttpTransport`) con una implementación real sobre `reqwest` y una de prueba (`MockTransport`, equivalente al `MockEngine` de Ktor) tras la feature `testing`. Encima, `ApiClient` reproduce `apiGet`/`apiPostForm`/`apiPostJson` (429 → `RateLimited`, fallos de transporte → `Network` saneado). Cada conector es un port 1:1 de su código Kotlin (DTOs con `serde`, mapeadores, reglas de estado HTTP) que implementa `PlatformConnector`/`ArtSource` de `logros-model`. El tiempo (`now` y `sleep`) se inyecta con un `Clock` para que las pruebas de tokens y sondeo sean deterministas.

**Tech Stack:** Rust 1.100 (edición 2024); reqwest 0.12.28 (`default-features = false`, features `rustls-tls-webpki-roots`, `charset`); url 2; serde 1 (`derive`); serde_json 1; tokio 1 (`macros`, `rt`, `time`, `sync`); regex 1; unicode-normalization 0.1; async-trait 0.1; thiserror 2.

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 2 de §8; §6.3 HTTP/JSON; §2 anti-objetivos). Lista de paridad: `docs/paridad-core-rust.md`.

## Global Constraints

- Fuente de verdad del comportamiento: el código Kotlin en `apps/android/shared/connectors/<plataforma>/src/commonMain/` y sus pruebas en `src/desktopTest/`. Mismas URLs, parámetros, encabezados, constantes, mensajes en español (byte a byte) y reglas de estado HTTP. No se “mejora” nada en esta fase.
- Cada `@Test` Kotlin tiene **una** prueba Rust con el mismo nombre en `snake_case` (p. ej. `mapsProfile` → `maps_profile`) y las mismas aserciones. Una prueba extra de Rust es libre; una Kotlin sin pareja es un hueco.
- HTTP: `reqwest` 0.12 con `rustls` + `webpki-roots` (ring). Prohibido OpenSSL, `native-tls`, `aws-lc-rs` y `rustls-platform-verifier` (necesitan CMake/JNI en Android). reqwest 0.13 queda descartado por eso.
- Tiempos del cliente real iguales a la app actual: petición 30 s, conexión 15 s.
- Ningún `Display`/`Debug` de un tipo que guarde una clave, token, cookie, código o URL con clave puede mostrarlos: `Debug` manual (como los `toString()` Kotlin) en vez de `#[derive(Debug)]`.
- Los errores de transporte nunca guardan el `reqwest::Error` (su texto incluye la URL con la clave): solo el tipo de fallo.
- Los `std::sync::Mutex` del estado interno (cachés de títulos, cookie de Xbox) se bloquean con `lock().unwrap_or_else(PoisonError::into_inner)` y nunca se mantienen a través de un `.await`. El cerrojo de renovación de tokens es `tokio::sync::Mutex`.
- Lints del workspace intactos (`unwrap_used`/`expect_used` denegados fuera de pruebas; `#![forbid(unsafe_code)]`). Solo `logros-ffi` conoce UniFFI; ningún conector conoce la BD.
- Fixtures JSON: se **copian** (no se mueven: el core Kotlin sigue vivo hasta la fase 5) a `core/fixtures/<plataforma>/`.
- Cada tarea termina con `cargo test --workspace`, `cargo clippy --workspace --all-targets -- -D warnings` y `cargo fmt --check` en verde (desde `core/`).
- Commits en español, sin líneas de atribución. Sin `push`.

## Review Focus

1. **Secretos en `Debug`:** un `{:?}` en un registro o en un `assert` fallido imprimiría tokens o claves si algún tipo deriva `Debug` → cada tarea añade una prueba `debug_hides_secrets` sobre todos sus tipos públicos que guardan secretos (tareas 1 a 7).
2. **Tokens guardados por la app Kotlin:** si el JSON de `PsnTokens`/`XboxTokens` cambia de forma, el usuario pierde sus cuentas vinculadas al actualizar (anti-objetivo del spec) → pruebas `reads_tokens_saved_by_kotlin` y `to_json_matches_kotlin` con la cadena exacta que produce Kotlin (tareas 4 y 5).
3. **Llamada abandonada durante la renovación** (la sincronización se cancela, fase 4): si el futuro se suelta después de rotar el refresh token y antes de guardarlo, la sesión se pierde. Kotlin usa `NonCancellable`; en Rust la renovación corre en `tokio::spawn` y el llamador espera el `JoinHandle` → prueba `dropping_the_call_during_renew_still_saves_tokens` (tareas 4 y 6).
4. **Transporte real distinto del simulado:** redirecciones (PSN necesita leer el 302 sin seguirlo), varios `Set-Cookie` (Xbox los reenvía), `Retry-After` y fallo de conexión saneado solo se prueban de verdad contra un servidor → pruebas de `ReqwestTransport` contra un servidor TCP local de una sola respuesta (tarea 1).
5. **TLS en Android:** el core ahora enlaza `ring` y `rustls`; si no compila para `aarch64/x86_64-linux-android` o no completa un handshake, la app no sincroniza → la tarea 8 compila el APK y ejecuta una prueba `#[ignore]` de handshake real.

---

### Task 1: `logros-http` — transporte, `ApiClient`, reloj y utilidades de prueba

**Files:**
- Modify: `core/Cargo.toml` (`[workspace.dependencies]`: `reqwest`, `url`, `serde`, `serde_json`, `regex`, `unicode-normalization` según el Tech Stack; `tokio` pasa a `features = ["macros", "rt", "time", "sync"]`). Todas las dependencias de la fase se declaran aquí para que las tareas 2–7 solo toquen el `Cargo.toml` de su crate.
- Modify: `core/crates/model/src/connector.rs` (`#[error("{0}")]` en `Unauthorized` y `Unexpected`: el texto es el mismo que `e.message` en Kotlin, se muestra en la interfaz y se guarda en la BD; nuevo `pub struct TokenSaveError;` con `thiserror` y mensaje fijo `"token save failed"`, que usan los almacenes de tokens de PSN y Xbox)
- Modify: `core/crates/http/Cargo.toml` (feature `testing = []`; deps `logros-model`, `reqwest`, `url`, `serde`, `serde_json`, `tokio`, `async-trait`)
- Create: `core/crates/http/src/{lib.rs,request.rs,transport.rs,reqwest_transport.rs,client.rs,json.rs,clock.rs,testing.rs}`
- Create: `core/crates/http/tests/{api_http.rs,reqwest_transport.rs}`
- Copy: `apps/android/shared/connectors/{retroachievements,steam,psn,xbox}/src/desktopTest/resources/<p>/*.json` → `core/fixtures/<p>/` (`ra`, `steam`, `psn`, `xbox`)
- Fuente: `connectors/common/…/ApiHttp.kt`, `core/…/connector/PlatformConnector.kt`; pruebas `ApiHttpTest.kt` (7), `ConnectorErrorTest.kt` (1)

**Interfaces:**
- Produces (reexportado desde la raíz de `logros_http`):
  - `HttpRequest`: `get(url: &str)`, `post_form(url: &str, form: &[(&str, &str)])`, `post_json(url: &str, json: String)`; encadenables `.query(k, v)`, `.header(k, v)`, `.no_redirects()`. Lectura: `method() -> &str`, `url() -> Option<url::Url>` (URL final con la query; `None` si no se puede parsear), `header(name) -> Option<&str>` (sin distinguir mayúsculas), `form() -> Option<&[(String, String)]>`, `json_body() -> Option<&str>`, `follows_redirects() -> bool`. `Debug` muestra solo método, host y ruta.
  - `RawResponse { status: u16, headers: Vec<(String, String)>, body: String }` (nombres de encabezado en minúsculas; un `Set-Cookie` por entrada).
  - `enum TransportError { Timeout, Connect, Io, Other }` (`Debug`, `Clone`, `PartialEq`; sin datos).
  - `#[async_trait] trait HttpTransport: Send + Sync { async fn send(&self, req: &HttpRequest) -> Result<RawResponse, TransportError>; }`
  - `ReqwestTransport::new() -> Result<Self, ConnectorError>`: dos `reqwest::Client` (con y sin redirecciones), tiempos 30 s / 15 s. Mapea `is_timeout` → `Timeout`, `is_connect` → `Connect`, `is_request`/`is_body`/`is_decode` → `Io`, resto → `Other`.
  - `#[derive(Clone)] ApiClient` con `new(transport: Arc<dyn HttpTransport>)` y `async fn send(&self, service: &str, req: HttpRequest) -> Result<ApiResponse, ConnectorError>`: URL no parseable u `Other` → `Unexpected(format!("Error inesperado al llamar a {service}"))`; `Timeout`/`Connect`/`Io` → `Network("Timeout"|"Connect"|"Io")`; 429 → `RateLimited { retry_after_seconds }`; cualquier otro estado se devuelve.
  - `ApiResponse { status: u16, body: String, retry_after_seconds: Option<u64>, location: Option<String>, set_cookies: Vec<String>, x_err: Option<String> }` con `PartialEq` y `Debug` manual idéntico al `toString` Kotlin: `ApiResponse(status=200, body=<13 chars>, location=present, retryAfterSeconds=null)`.
  - `json::decode_or_unexpected<T: DeserializeOwned>(service: &str, text: &str) -> Result<T, ConnectorError>` → `Unexpected(format!("Respuesta inesperada de {service}"))`, sin el error de serde.
  - `json::lenient_i64` / `json::lenient_f64` (`deserialize_with` para `Option<i64>`/`Option<f64>`: aceptan número, cadena numérica o `null`; cualquier otra cosa → `None`). Sustituyen los `LenientLongSerializer`/`LenientDoubleSerializer` de Steam y PSN.
  - `#[async_trait] trait Clock: Send + Sync { fn now_millis(&self) -> i64; async fn sleep(&self, d: Duration); }` y `SystemClock`.
  - Feature `testing` (módulo `logros_http::testing`, con `#[allow(clippy::expect_used, clippy::unwrap_used)]`): `MockTransport::new(f)` con `f: Fn(&HttpRequest) -> Result<MockReply, TransportError> + Send + Sync + 'static`, `Clone`, `requests() -> Vec<HttpRequest>`; `MockReply::new(status, body).header(k, v)`; `ManualClock::new(start_ms)` con `sleeps() -> Vec<Duration>` (cada `sleep` se anota y avanza el reloj) y `set(ms)`; `fixture(rel: &str) -> String` (lee `core/fixtures/<rel>` desde `env!("CARGO_MANIFEST_DIR")/../../fixtures`).

- [ ] **Step 1: Pruebas que fallan** — en `tests/api_http.rs`, el port de las 7 de `ApiHttpTest` y la de `ConnectorErrorTest`:

```rust
#[tokio::test] async fn io_exception_is_network_without_secrets() {
    let c = client(|_| Err(TransportError::Io));
    let e = c.send("Servicio", HttpRequest::get("https://x?key=SECRETO")).await.unwrap_err();
    assert_eq!(e, ConnectorError::Network("Io".into()));
    assert!(!format!("{e} {e:?}").contains("SECRETO"));
}
#[tokio::test] async fn status429_reads_retry_after()      // header "Retry-After: 12" → RateLimited { retry_after_seconds: Some(12) }
#[tokio::test] async fn other_statuses_are_returned()      // 403 "x" → ApiResponse { status: 403, body: "x", resto vacío/None }
#[tokio::test] async fn unexpected_exception_does_not_leak_message() // Err(Other) → Unexpected("Error inesperado al llamar a Servicio")
#[test] fn decode_failure_does_not_leak_body()             // "{\"a\": SECRETO" → Unexpected("Respuesta inesperada de Servicio")
#[test] fn decode_success()                                // {"a":3} → Sample { a: 3 }
#[test] fn api_response_to_string_hides_body_and_location() // Debug == "ApiResponse(status=200, body=<13 chars>, location=present, retryAfterSeconds=null)"
#[test] fn network_keeps_only_the_cause_class_name()       // ConnectorError::Network("Io") no contiene nada más
#[test] fn debug_hides_secrets()                           // format!("{:?}", HttpRequest::get("https://h/p?key=SECRETO").header("x-webapi-key", "SECRETO")) sin "SECRETO"
#[test] fn lenient_numbers()                               // {"n":"12"} y {"n":12} → Some(12); {"n":"x"} y {"n":null} → None
```

En `tests/reqwest_transport.rs`, contra un `tokio::net::TcpListener` en `127.0.0.1:0` que lee la petición y escribe una respuesta HTTP/1.1 cruda fija:
- `does_not_follow_redirects_when_asked`: respuesta `302` con `Location: app://redirect?code=abc` y `.no_redirects()` → `status == 302`, `location == Some("app://redirect?code=abc")`.
- `keeps_every_set_cookie`: dos `Set-Cookie` → `set_cookies.len() == 2`.
- `reads_retry_after_from_real_429`: `429` + `Retry-After: 7` → `RateLimited { retry_after_seconds: Some(7) }`.
- `connection_refused_is_sanitized_network`: `http://127.0.0.1:<puerto cerrado>/?key=SECRETO` → `Network("Connect")` y `format!("{e:?}")` sin `SECRETO`.
- `real_tls_handshake` con `#[ignore]`: `GET https://retroachievements.org/` → cualquier estado (prueba que rustls + webpki-roots valida un certificado real).

- [ ] **Step 2:** `cargo test -p logros-http --features testing` → FAIL (no compila).
- [ ] **Step 3:** Implementar los módulos según Interfaces; copiar los fixtures.
- [ ] **Step 4:** `cargo test -p logros-http --features testing` → PASS; `cargo tree -p logros-http -e normal | grep -E "openssl|native-tls|aws-lc|platform-verifier"` → sin resultados.
- [ ] **Step 5:** Verificación del workspace (Global Constraints) → PASS.
- [ ] **Step 6: Commit** — `feat(core): cliente HTTP con transporte simulable y errores saneados (logros-http)`

### Task 2: `logros-connector-ra` — RetroAchievements

**Files:**
- Modify: `core/crates/connectors/retroachievements/Cargo.toml` (deps `serde`, `serde_json`, `chrono`, `async-trait`, `tokio`; dev: `logros-http` con `features = ["testing"]`)
- Create: `core/crates/connectors/retroachievements/src/{lib.rs,api.rs,mapper.rs,connector.rs}`
- Test: `core/crates/connectors/retroachievements/tests/connector.rs`; `api_messages` y `dates_are_utc` como pruebas unitarias en `api.rs`/`mapper.rs`
- Fuente: `connectors/retroachievements/src/commonMain/…/ra/{RaApi,RaMapper,RetroAchievementsConnector}.kt`; pruebas `RetroAchievementsConnectorTest.kt` (24), `RaApiMessagesTest.kt` (1)

**Interfaces:**
- Consumes: `ApiClient`, `HttpRequest`, `decode_or_unexpected` (tarea 1); `PlatformConnector`, `ConnectorError` y modelo (`logros-model`).
- Produces: `RetroAchievementsConnector::new(http: ApiClient, username: &str, api_key: &str)` que implementa `PlatformConnector` (`platform() == Platform::RetroAchievements`, `detail_pacing()` por defecto); `pub const RA_UNAUTHORIZED_MESSAGE`. `Debug` sin la clave.

- [ ] **Step 1: Pruebas que fallan** — las 25 pruebas Kotlin portadas (nombres en `snake_case`), con un `fixture_connector()` que responde según el último segmento de la ruta y el parámetro `o`, igual que el `MockEngine` Kotlin; más `debug_hides_secrets` (`format!("{:?}", connector)` sin la clave). Notas de port: `Achievements: []` de PHP se acepta como mapa vacío (deserializador propio); `parse_ra_date` acepta ISO-8601 con zona y `yyyy-MM-dd HH:mm:ss` como UTC.
- [ ] **Step 2:** `cargo test -p logros-connector-ra` → FAIL.
- [ ] **Step 3:** Implementar el port (DTOs `#[serde(rename = "…")]` con los nombres PascalCase de la API; orden de logros por `DisplayOrder`).
- [ ] **Step 4:** `cargo test -p logros-connector-ra` → 26 PASS; verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): conector de RetroAchievements en Rust`

### Task 3: `logros-connector-steam` — Steam

**Files:**
- Modify: `core/crates/connectors/steam/Cargo.toml` (como la tarea 2)
- Create: `core/crates/connectors/steam/src/{lib.rs,api.rs,mapper.rs,connector.rs,id_resolver.rs}`
- Test: `core/crates/connectors/steam/tests/{games.rs,profile.rs}`
- Fuente: `connectors/steam/src/commonMain/…/steam/{SteamApi,SteamMapper,SteamConnector,SteamIdResolver}.kt`; pruebas `SteamGamesTest.kt` (17), `SteamProfileTest.kt` (10)

**Interfaces:**
- Consumes: tarea 1 (incl. `json::lenient_i64`/`lenient_f64`).
- Produces: `SteamConnector::new(http: ApiClient, steam_id: &str, api_key: &str)` (`PlatformConnector`, `detail_pacing() == Duration::from_millis(200)`; la caché de títulos de `fetch_games` es un `Mutex<HashMap<String, String>>`); `async fn resolve_steam_id(http: &ApiClient, api_key: &str, input: &str) -> Result<String, ConnectorError>`; `pub const STEAM_INVALID_KEY_MESSAGE, STEAM_NOT_FOUND_MESSAGE, STEAM_PRIVATE_MESSAGE`. La clave viaja solo en el encabezado `x-webapi-key`.

- [ ] **Step 1: Pruebas que fallan** — las 27 pruebas Kotlin portadas más `debug_hides_secrets`. Nota de port: el `Json { isLenient = true }` de Kotlin se cubre con `lenient_*` en los campos numéricos; si algún fixture necesita más tolerancia, se resuelve en el DTO, no relajando `serde_json`.
- [ ] **Step 2:** `cargo test -p logros-connector-steam` → FAIL.
- [ ] **Step 3:** Implementar el port.
- [ ] **Step 4:** `cargo test -p logros-connector-steam` → 28 PASS; verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): conector de Steam en Rust`

### Task 4: `logros-connector-psn` — PlayStation

**Files:**
- Modify: `core/crates/connectors/psn/Cargo.toml` (como la tarea 2)
- Create: `core/crates/connectors/psn/src/{lib.rs,tokens.rs,auth.rs,api.rs,mapper.rs,connector.rs}`
- Test: `core/crates/connectors/psn/tests/{auth.rs,games.rs,profile.rs}`
- Fuente: `connectors/psn/src/commonMain/…/psn/{PsnTokens,PsnAuth,PsnApi,PsnMapper,PsnConnector}.kt`; pruebas `PsnAuthTest.kt` (10), `PsnGamesTest.kt` (13), `PsnProfileTest.kt` (12)

**Interfaces:**
- Consumes: tarea 1 (`Clock`, `ManualClock`, `lenient_i64`).
- Produces:
  - `PsnTokens { access_token, access_expires_at: i64, refresh_token, refresh_expires_at: i64 }` (epoch ms) con `to_json() -> String` y `from_json(&str) -> Option<Self>`; serde `rename_all = "camelCase"`; `Debug` = `PsnTokens(***)`.
  - `#[async_trait] trait PsnTokenStore: Send + Sync { async fn load(&self) -> Option<PsnTokens>; async fn save(&self, t: PsnTokens) -> Result<(), TokenSaveError>; }` (`TokenSaveError` de `logros-model`, tarea 1); `MemoryPsnTokenStore::new(Option<PsnTokens>)`.
  - `PsnAuth::new(http: ApiClient, clock: Arc<dyn Clock>)` con `code_from_npsso(&str) -> Result<String, _>` (petición `.no_redirects()`), `tokens_from_code(&str)`, `refresh(&str) -> Result<PsnTokens, _>`; funciones libres `clean_npsso`, `psn_code_from_redirect`, `psn_authorize_url`; constantes `PSN_*` públicas del Kotlin (mensajes, `PSN_WEB_LOGIN`, `PSN_NPSSO_PAGE`, `PSN_REDIRECT_URI`).
  - `PsnConnector::new(http: ApiClient, tokens: Arc<dyn PsnTokenStore>, clock: Arc<dyn Clock>)` (`detail_pacing() == 3 s`).

- [ ] **Step 1: Pruebas que fallan** — las 35 pruebas Kotlin portadas, más:

```rust
#[test] fn reads_tokens_saved_by_kotlin() {
    let t = PsnTokens::from_json(r#"{"accessToken":"a","accessExpiresAt":1,"refreshToken":"r","refreshExpiresAt":2}"#).unwrap();
    assert_eq!((t.access_token.as_str(), t.access_expires_at, t.refresh_token.as_str(), t.refresh_expires_at), ("a", 1, "r", 2));
}
#[test] fn to_json_matches_kotlin()        // to_json() == la misma cadena exacta de arriba
#[test] fn debug_hides_secrets()           // PsnTokens, PsnAuth, PsnConnector y el DTO de respuesta de tokens
#[tokio::test] async fn dropping_the_call_during_renew_still_saves_tokens()
    // tokens vencidos; el store retiene `save` hasta un tokio::sync::Notify; se lanza fetch_profile,
    // se suelta su futuro mientras save espera, se notifica, y el store termina con los tokens nuevos.
```

La renovación (`renew`) corre en `tokio::spawn` con `Arc` de `ApiClient`, store y reloj; el llamador espera el `JoinHandle` (un `JoinError` → `Unexpected` sin detalle). Si `save` falla → `Unauthorized(PSN_SESSION_SAVE_MESSAGE)`.
- [ ] **Step 2:** `cargo test -p logros-connector-psn` → FAIL.
- [ ] **Step 3:** Implementar el port.
- [ ] **Step 4:** `cargo test -p logros-connector-psn` → 39 PASS; verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): conector de PlayStation en Rust`

### Task 5: `logros-connector-xbox` — tokens y autenticación

**Files:**
- Modify: `core/crates/connectors/xbox/Cargo.toml` (como la tarea 2)
- Create: `core/crates/connectors/xbox/src/{lib.rs,tokens.rs,auth.rs}`
- Test: `core/crates/connectors/xbox/tests/auth.rs`
- Fuente: `connectors/xbox/src/commonMain/…/xbox/{XboxTokens,XboxAuth}.kt`; pruebas `XboxAuthTest.kt` (18)

**Interfaces:**
- Consumes: tarea 1 (`Clock`, `ManualClock` — el `sleep` inyectado de Kotlin es `Clock::sleep`; las aserciones sobre `sleeps` usan `ManualClock::sleeps()`); `TokenSaveError` (tarea 1).
- Produces:
  - `XboxDeviceCode { user_code, verification_uri, device_code, expires_in_seconds: i32, interval_seconds: i32 }`, `Debug` = `XboxDeviceCode(userCode=…, verificationUri=…, deviceCode=***)`.
  - `XboxTokens { refresh_token, access_token, access_expires_at: i64, user_token: Option<String>, xsts: Option<String>, xsts_expires_at: i64, user_hash: Option<String>, xuid: Option<String> }`, `to_json`/`from_json`, camelCase, los `None` se escriben como `null` (igual que Kotlin); `Debug` = `XboxTokens(***)`.
  - `#[async_trait] trait XboxTokenStore` (misma forma que `PsnTokenStore`) y `MemoryXboxTokenStore`.
  - `XboxAuth::new(http: ApiClient, clock: Arc<dyn Clock>)` con `start_device_code()`, `await_tokens(&XboxDeviceCode)`, `refresh_access(&XboxTokens)`, `authorize_xsts(&XboxTokens) -> Result<XboxTokens, _>` y `pub(crate) authorize_xsts_or_none`; la cookie del código vive en un `Mutex<Option<String>>`. `pub fn xsts_error_message(xerr: i64) -> String`; constantes `XBOX_*` públicas del Kotlin.

- [ ] **Step 1: Pruebas que fallan** — las 18 pruebas Kotlin portadas, más `reads_tokens_saved_by_kotlin` y `to_json_matches_kotlin` con `{"refreshToken":"r","accessToken":"a","accessExpiresAt":1,"userToken":null,"xsts":null,"xstsExpiresAt":0,"userHash":null,"xuid":null}`, y `debug_hides_secrets` (tokens, código de dispositivo, `XboxAuth` tras `start_device_code` con cookie).
- [ ] **Step 2:** `cargo test -p logros-connector-xbox --test auth` → FAIL.
- [ ] **Step 3:** Implementar el port.
- [ ] **Step 4:** `cargo test -p logros-connector-xbox --test auth` → 21 PASS; verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): tokens y autenticación de Xbox en Rust`

### Task 6: `logros-connector-xbox` — API y conector

**Files:**
- Create: `core/crates/connectors/xbox/src/{api.rs,mapper.rs,connector.rs}`
- Test: `core/crates/connectors/xbox/tests/{games.rs,profile.rs}`
- Fuente: `connectors/xbox/src/commonMain/…/xbox/{XboxApi,XboxMapper,XboxConnector}.kt`; pruebas `XboxGamesTest.kt` (14), `XboxProfileTest.kt` (16)

**Interfaces:**
- Consumes: `XboxAuth`, `XboxTokens`, `XboxTokenStore` (tarea 5); tarea 1.
- Produces: `XboxConnector::new(http: ApiClient, tokens: Arc<dyn XboxTokenStore>, clock: Arc<dyn Clock>)` (`detail_pacing() == Duration::from_millis(1500)`; caché `known` de `fetch_games` en un `Mutex`).

- [ ] **Step 1: Pruebas que fallan** — las 30 pruebas Kotlin portadas; `cancellationWhileSavingIsNotTurnedIntoUnauthorized` se porta como `dropping_the_call_during_renew_still_saves_tokens` (en Rust no hay `CancellationException`: lo equivalente es soltar el futuro; misma técnica que la tarea 4). Más `debug_hides_secrets` sobre `XboxConnector`.
- [ ] **Step 2:** `cargo test -p logros-connector-xbox` → FAIL.
- [ ] **Step 3:** Implementar el port (renovación de la cadena en `tokio::spawn`, como PSN).
- [ ] **Step 4:** `cargo test -p logros-connector-xbox` → 52 PASS (21 + 31); verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): conector de Xbox en Rust`

### Task 7: `logros-connector-steamgriddb` — arte

**Files:**
- Modify: `core/crates/connectors/steamgriddb/Cargo.toml` (como la tarea 2, más `regex` y `unicode-normalization`)
- Create: `core/crates/connectors/steamgriddb/src/{lib.rs,api.rs,art_source.rs,title_cleaner.rs}`
- Test: `core/crates/connectors/steamgriddb/tests/{api.rs,art_source.rs,title_cleaner.rs}`
- Fuente: `connectors/steamgriddb/src/{commonMain,desktopMain}/…/steamgriddb/*.kt`; pruebas `SteamGridDbApiTest.kt` (15), `SteamGridDbArtSourceTest.kt` (9), `TitleCleanerTest.kt` (1)

**Interfaces:**
- Consumes: tarea 1; `ArtSource`, `GameArt`, `Game` (`logros-model`).
- Produces: `SgdbImage { url: String, thumb_url: Option<String> }`; `SteamGridDbApi::new(http: ApiClient, api_key: &str)` y `with_base_url(http, api_key, base_url: &str)` (por defecto `https://www.steamgriddb.com/api/v2`) con `game_id_for_steam_app`, `search_game_id`, `portrait`, `hero_url`, `logo_url`; `Debug` = `SteamGridDbApi(baseUrl=…)`; `SteamGridDbArtSource::new(api: SteamGridDbApi)` que implementa `ArtSource`; `pub fn clean_title_for_search(title: &str) -> String`. `strip_diacritics` = NFD (`unicode-normalization`) y quitar `\p{Mn}` (`regex`).

- [ ] **Step 1: Pruebas que fallan** — las 25 pruebas Kotlin portadas (el JSON en línea de las pruebas Kotlin se copia tal cual) más `debug_hides_secrets`.
- [ ] **Step 2:** `cargo test -p logros-connector-steamgriddb` → FAIL.
- [ ] **Step 3:** Implementar el port.
- [ ] **Step 4:** `cargo test -p logros-connector-steamgriddb` → 26 PASS; verificación del workspace → PASS.
- [ ] **Step 5: Commit** — `feat(core): fuente de arte de SteamGridDB en Rust`

### Task 8: Cierre de la fase — paridad y compilación en las apps

**Files:**
- Modify: `docs/paridad-core-rust.md` (filas de fase 2 → **Portada**, con su archivo de pruebas Rust; la nota de `ConnectorError` se reescribe: desde la fase 2 `to_string()` de `Unauthorized`/`Unexpected` es el texto tal cual; añadir que `cancellationWhileSavingIsNotTurnedIntoUnauthorized` queda **Sustituida** por `dropping_the_call_during_renew_still_saves_tokens`)
- Modify: `README.md` (estado de la migración: fase 2 de 8)

- [ ] **Step 1: Contar la paridad** — para cada suite, el número de pruebas Rust con nombre en `snake_case` del Kotlin debe ser igual al de la tabla. Run (desde `core`): `cargo test --workspace -- --list 2>/dev/null | grep -c ': test$'` → al menos 168 + las extras de este plan; revisar a mano los nombres que falten.
- [ ] **Step 2: Handshake real** — `cargo test -p logros-http --features testing -- --ignored real_tls_handshake` → PASS (requiere red; si no hay, anotarlo en el informe).
- [ ] **Step 3: Android** — Run (desde `apps/android`): `./gradlew :core-bindings:testDebugUnitTest :androidApp:assembleDebug` → `BUILD SUCCESSFUL` (compila `ring`/`rustls` para `arm64-v8a` y `x86_64`).
- [ ] **Step 4: Windows** — `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → PASS.
- [ ] **Step 5:** Actualizar `docs/paridad-core-rust.md` y `README.md`; `git status` sin archivos generados.
- [ ] **Step 6: Commit** — `docs: paridad de la fase 2 (conectores en Rust)`
