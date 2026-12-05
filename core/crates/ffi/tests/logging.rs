//! Pruebas de integración de la fachada de registros, redacción de secretos e instrumentación.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};

use logros_app::{HttpConnectorFactory, secret_keys};
use logros_connector_psn::PsnTokens;
use logros_ffi::{CancelToken, CoreConfig, FfiSecretStoreAdapter, LogConfig, LogLevel, LogrosCore};
use logros_http::testing::{ManualClock, MockReply, MockTransport};
use logros_http::{ApiClient, HttpRequest};
use logros_model::{ConnectorError, GameArt};
use tempfile::TempDir;

use common::{
    FakeConnectorFactory, Gate, HoldingPsnTransport, MemoryFfiSecretStore, NoopListener,
    copy_db_fixture, open_test_core_with_parts, temp_db_path,
};

static LOG_DIR: OnceLock<TempDir> = OnceLock::new();
static LEVEL_LOCK: Mutex<()> = Mutex::new(());

fn ensure_logging() -> PathBuf {
    let dir = LOG_DIR.get_or_init(|| {
        let dir = tempfile::tempdir().unwrap();
        let ok = logros_ffi::init_logging(LogConfig {
            dir: dir.path().to_string_lossy().into_owned(),
            level: LogLevel::Info,
            max_files: 7,
            platform_tag: "test".to_owned(),
            also_stderr: false,
        });
        assert!(ok, "init_logging debe devolver true la primera vez");
        dir
    });
    dir.path().to_path_buf()
}

fn read_all_logs(dir: &Path) -> String {
    logros_ffi::flush_logs();
    let mut files: Vec<PathBuf> = fs::read_dir(dir)
        .unwrap()
        .flatten()
        .map(|entry| entry.path())
        .filter(|path| {
            path.file_name()
                .and_then(|name| name.to_str())
                .is_some_and(|name| name.starts_with("logros.") && name.ends_with(".log"))
        })
        .collect();
    files.sort();
    files
        .into_iter()
        .map(|path| fs::read_to_string(path).unwrap())
        .collect::<Vec<_>>()
        .join("\n")
}

#[test]
fn log_event_reaches_file_redacted() {
    let dir = ensure_logging();
    assert_eq!(
        logros_ffi::log_dir().map(PathBuf::from),
        Some(dir.clone()),
        "log_dir debe devolver la carpeta inicializada"
    );

    logros_ffi::log_event(
        LogLevel::Info,
        "ui.test".to_owned(),
        "peticion https://api.example/x?key=SECRETO1234567890123456789012345678&ok=1".to_owned(),
    );

    let content = read_all_logs(&dir);
    assert!(
        content.contains("[ui.test] peticion https://api.example/x?key=***&ok=1"),
        "la línea redactada debe llegar al archivo; contenido:\n{content}"
    );
    assert!(
        !content.contains("SECRETO1234567890123456789012345678"),
        "el secreto nunca debe aparecer en el archivo"
    );
}

#[test]
fn begin_end_session_roundtrip() {
    let _dir = ensure_logging();

    assert!(
        !logros_ffi::begin_session(),
        "la primera sesión sin marcador previo no debe indicar cierre inesperado"
    );
    assert!(
        logros_ffi::begin_session(),
        "una segunda sesión sin cerrar la anterior debe detectar el marcador"
    );
    logros_ffi::end_session();
    assert!(
        !logros_ffi::begin_session(),
        "tras end_session no debe quedar marcador"
    );
    logros_ffi::end_session();
}

#[test]
fn set_log_level_enables_debug_events_dynamically() {
    let dir = ensure_logging();
    let _guard = LEVEL_LOCK.lock().unwrap();

    logros_ffi::log_event(
        LogLevel::Debug,
        "ui.debug".to_owned(),
        "mensaje-debug-oculto-en-info".to_owned(),
    );
    let before = read_all_logs(&dir);
    assert!(
        !before.contains("mensaje-debug-oculto-en-info"),
        "a nivel Info los mensajes Debug no deben escribirse"
    );

    logros_ffi::set_log_level(LogLevel::Debug);
    logros_ffi::log_event(
        LogLevel::Debug,
        "ui.debug".to_owned(),
        "mensaje-debug-visible-en-debug".to_owned(),
    );
    logros_ffi::set_log_level(LogLevel::Info);

    let after = read_all_logs(&dir);
    assert!(
        after.contains("[ui.debug] mensaje-debug-visible-en-debug"),
        "al subir a Debug los mensajes Debug deben escribirse; contenido:\n{after}"
    );
}

#[test]
fn sync_with_failures_never_logs_known_secrets() {
    let dir = ensure_logging();
    let steam_key = "STEAMKEY0123456789ABCDEF0123456789";
    let psn_access = "eyJhbGciOi.eyJzdWIi.firma";
    let psn_refresh = "psn-ref-unico-99";

    let secrets: Arc<dyn logros_app::SecretStore> = Arc::new(FfiSecretStoreAdapter::new(Box::new(
        MemoryFfiSecretStore::default(),
    )));
    secrets
        .put(secret_keys::STEAM_ID, "76561198000000000")
        .unwrap();
    secrets.put(secret_keys::STEAM_API_KEY, steam_key).unwrap();
    let psn_tokens = PsnTokens {
        access_token: psn_access.to_owned(),
        access_expires_at: 9_000_000,
        refresh_token: psn_refresh.to_owned(),
        refresh_expires_at: 99_000_000,
    };
    secrets
        .put(secret_keys::PSN_TOKENS, &psn_tokens.to_json())
        .unwrap();

    let factory = FakeConnectorFactory::new();
    factory
        .steam()
        .set_profile_result(Err(ConnectorError::Unexpected(format!(
            "fallo interno con {steam_key}"
        ))));
    factory
        .psn()
        .set_profile_result(Err(ConnectorError::Unauthorized(format!(
            "HTTP 401 con {psn_access}"
        ))));

    let clock = Arc::new(ManualClock::new(1_700_000_000_000));
    let (_db_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);

    let outcomes = core.sync_all(CancelToken::new()).unwrap();
    assert_eq!(outcomes.len(), 2);

    // Verifica que una cadena interior del JSON escrita con `put` (que no coincide con regex)
    // también queda registrada como secreto conocido.
    logros_ffi::log_event(
        LogLevel::Info,
        "secret.check".to_owned(),
        format!("valor-interno {psn_refresh}"),
    );

    core.shutdown();

    let content = read_all_logs(&dir);
    assert!(
        content.contains("sync STEAM inicio"),
        "debe registrar inicio de sync Steam; contenido:\n{content}"
    );
    assert!(
        content.contains("sync STEAM error Unexpected"),
        "debe registrar error de sync Steam solo por variante; contenido:\n{content}"
    );
    assert!(
        content.contains("sync PSN inicio"),
        "debe registrar inicio de sync PSN; contenido:\n{content}"
    );
    assert!(
        content.contains("sync PSN error Unauthorized"),
        "debe registrar error de sync PSN solo por variante; contenido:\n{content}"
    );
    assert!(
        content.contains("[secret.check] valor-interno ***"),
        "la cadena interior del JSON guardada por put debe redactarse; contenido:\n{content}"
    );
    assert!(!content.contains(steam_key));
    assert!(!content.contains(psn_access));
    assert!(!content.contains("eyJ"));
    assert!(!content.contains(psn_refresh));
    assert!(!content.contains("fallo interno con"));
    assert!(!content.contains("HTTP 401 con"));
}

#[test]
fn opening_core_logs_schema_line() {
    let dir = ensure_logging();
    let (_db_dir, db_path) = temp_db_path();

    let core = LogrosCore::new(
        CoreConfig {
            database_path: db_path.to_string_lossy().into_owned(),
        },
        Box::new(MemoryFfiSecretStore::default()),
        Box::new(NoopListener),
    )
    .unwrap();
    core.shutdown();

    let (_mig_dir, mig_path) = copy_db_fixture(1);
    rusqlite::Connection::open(&mig_path)
        .unwrap()
        .execute_batch("PRAGMA user_version = 1;")
        .unwrap();
    let migrated_core = LogrosCore::new(
        CoreConfig {
            database_path: mig_path.to_string_lossy().into_owned(),
        },
        Box::new(MemoryFfiSecretStore::default()),
        Box::new(NoopListener),
    )
    .unwrap();
    migrated_core.shutdown();

    let content = read_all_logs(&dir);
    let version = logros_store::SCHEMA_VERSION;
    assert!(
        content.contains(&format!(
            "[logros_store] BD abierta esquema={version} migraciones=0 en "
        )),
        "debe registrar la apertura de BD nueva; contenido:\n{content}"
    );
    assert!(
        content.contains(&format!(
            "[logros_store] BD abierta esquema={version} migraciones={} en ",
            version - 1
        )),
        "debe registrar las migraciones aplicadas desde v1; contenido:\n{content}"
    );
    assert!(
        content.contains("[logros_ffi] core abierto"),
        "debe registrar la apertura del core; contenido:\n{content}"
    );
    assert!(
        content.contains("[logros_ffi] core cerrado drenaje="),
        "debe registrar el cierre del core con duración de drenaje; contenido:\n{content}"
    );
}

#[test]
fn psn_token_renewal_registers_rotated_secrets_and_logs_events() {
    let dir = ensure_logging();

    let secrets: Arc<dyn logros_app::SecretStore> = Arc::new(FfiSecretStoreAdapter::new(Box::new(
        MemoryFfiSecretStore::default(),
    )));
    let expired = PsnTokens {
        access_token: "OLD-ACCESS-TOKEN".to_owned(),
        access_expires_at: 999_999,
        refresh_token: "OLD-REFRESH-TOKEN".to_owned(),
        refresh_expires_at: 99_000_000,
    };
    secrets
        .put(secret_keys::PSN_TOKENS, &expired.to_json())
        .unwrap();

    let token_started = Gate::new();
    let release_token = Gate::new();
    release_token.open();
    let transport = HoldingPsnTransport::new(token_started, release_token);
    let clock = Arc::new(ManualClock::new(1_000_000));
    let factory = Arc::new(HttpConnectorFactory::new(
        ApiClient::new(transport),
        Arc::clone(&clock) as _,
    ));

    let (_db_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);
    let outcomes = core.sync_all(CancelToken::new()).unwrap();
    assert_eq!(outcomes.len(), 1);

    // El fixture psn/tokens.json rota a ACCESS-TOKEN-1 y REFRESH-TOKEN-1,
    // que no coinciden con las expresiones regulares del redactor: solo se ocultan
    // porque FfiSecretStoreAdapter::put registró las cadenas interiores del JSON.
    logros_ffi::log_event(
        LogLevel::Info,
        "renewal.check".to_owned(),
        "rotado REFRESH-TOKEN-1 y ACCESS-TOKEN-1".to_owned(),
    );

    core.shutdown();

    let content = read_all_logs(&dir);
    assert!(
        content.contains("[logros_connector_psn] tokens renovados"),
        "debe registrar la renovación de tokens PSN; contenido:\n{content}"
    );
    assert!(
        content.contains("[logros_sync] sync PSN fin juegos=0 actualizados=0 omitidos=0 en "),
        "debe registrar fin de sync PSN con contadores; contenido:\n{content}"
    );
    assert!(
        content.contains("[renewal.check] rotado *** y ***"),
        "los tokens renovados deben redactarse al guardarse por put; contenido:\n{content}"
    );
    assert!(!content.contains("REFRESH-TOKEN-1"));
    assert!(!content.contains("ACCESS-TOKEN-1"));
}

#[test]
fn art_phase_and_http_503_are_logged_with_expected_format() {
    let dir = ensure_logging();

    let secrets: Arc<dyn logros_app::SecretStore> = Arc::new(FfiSecretStoreAdapter::new(Box::new(
        MemoryFfiSecretStore::default(),
    )));
    secrets
        .put(secret_keys::SGDB_API_KEY, "sgdb-key-solo-test")
        .unwrap();
    let factory = FakeConnectorFactory::new();
    factory.art().set_find_result(Ok(Some(GameArt {
        sgdb_id: Some(7),
        hero_url: Some("https://cdn.sgdb/hero.png".to_owned()),
        logo_url: None,
        portrait_url: None,
        portrait_thumb_url: None,
    })));
    let clock = Arc::new(ManualClock::new(1_700_007_000_000));
    let (_db_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);

    core.save_game_summary(
        logros_ffi::Game {
            key: logros_ffi::GameKey {
                platform: logros_ffi::Platform::Steam,
                external_id: "10".to_owned(),
            },
            title: "Juego Arte".to_owned(),
            cover_url: None,
            icon_url: None,
            sub_platform: None,
            last_played_at_ms: None,
            playtime_minutes: None,
        },
        None,
        Some(1_700_000_000_000),
        None,
    )
    .unwrap();
    core.sync_art_only(Some(1), CancelToken::new()).unwrap();
    core.shutdown();

    // Comprueba también que un estado HTTP 503 se registra como `estado=503` (sin ser redactado).
    let rt = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .unwrap();
    let client = ApiClient::new(Arc::new(MockTransport::new(|_| {
        Ok(MockReply::new(503, ""))
    })));
    let resp = rt
        .block_on(client.send("Test", HttpRequest::get("https://example.test/status")))
        .unwrap();
    assert_eq!(resp.status, 503);

    let content = read_all_logs(&dir);
    assert!(
        content.contains("[logros_sync] arte fin encontrados=1 sin_arte=0 en "),
        "debe registrar el resumen de la fase de arte; contenido:\n{content}"
    );
    assert!(
        content.contains("WARN  [logros_http] error de transporte Http estado=503"),
        "debe registrar 503 como estado=503 sin redactar el código; contenido:\n{content}"
    );
}

#[test]
fn redact_log_text_masks_known_patterns() {
    let redacted = logros_ffi::redact_log_text("https://x/API?y=ABCDEF123456&u=pepe".to_owned());
    assert!(
        redacted.contains("y=***"),
        "debe enmascarar el parámetro sensible y=; resultado: {redacted}"
    );
    assert!(
        !redacted.contains("ABCDEF123456"),
        "el valor del parámetro sensible no debe aparecer; resultado: {redacted}"
    );
}
