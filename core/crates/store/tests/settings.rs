#![allow(clippy::unwrap_used)]
//! Ajustes clave/valor y preferencias de usuario (port de `SqlSettingsStoreTest.kt`
//! y `UserPreferencesRepositoryTest.kt`, más verificación de avisos de cambio).

use std::collections::BTreeSet;
use std::path::Path;
use std::sync::{Arc, Mutex};

use logros_model::Platform;
use logros_store::{
    ChangeTopic, KEY_PRIMARY_PLATFORM, KEY_STEAM_SHOWCASE, KEY_SYNC_INTERVAL, MAX_STEAM_SHOWCASE,
    SCHEMA_VERSION, Store, SyncInterval, UserPreferences,
};
use rusqlite::Connection;

fn count(path: &Path, sql: &str) -> i64 {
    Connection::open(path)
        .unwrap()
        .query_row(sql, [], |r| r.get(0))
        .unwrap()
}

#[test]
fn put_observe_and_delete() {
    let store = Store::open_in_memory().unwrap();
    assert_eq!(store.setting("a").unwrap(), None);
    store.put_setting("a", Some("1")).unwrap();
    assert_eq!(store.setting("a").unwrap().as_deref(), Some("1"));
    store.put_setting("a", Some("2")).unwrap();
    assert_eq!(store.setting("a").unwrap().as_deref(), Some("2"));
    store.put_setting("a", None).unwrap();
    assert_eq!(store.setting("a").unwrap(), None);
}

#[test]
fn migration_from_version_2_keeps_data() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("logros.db");
    std::fs::copy(
        Path::new(env!("CARGO_MANIFEST_DIR")).join("../../fixtures/db/2.db"),
        &path,
    )
    .unwrap();
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(
            "PRAGMA user_version = 2;
             INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('STEAM', '1', 'ana', NULL, '{}');",
        )
        .unwrap();
    }
    let store = Store::open(&path).unwrap();
    assert_eq!(SCHEMA_VERSION, 11);
    assert_eq!(store.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(
        count(
            &path,
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'app_setting'"
        ),
        1
    );
    assert_eq!(count(&path, "SELECT COUNT(*) FROM account"), 1);
}

#[test]
fn defaults_when_store_is_empty() {
    let store = Store::open_in_memory().unwrap();
    assert_eq!(store.sync_interval().unwrap(), SyncInterval::Hours2);
    assert_eq!(store.primary_platform().unwrap(), None);
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );
    assert_eq!(
        store.user_preferences().unwrap(),
        UserPreferences::default()
    );
}

#[test]
fn persists_and_reads_each_preference() {
    let store = Store::open_in_memory().unwrap();

    store.set_sync_interval(SyncInterval::Minutes30).unwrap();
    store.set_primary_platform(Some(Platform::Xbox)).unwrap();
    store
        .set_steam_showcase(&["620".into(), "400".into()])
        .unwrap();

    assert_eq!(store.sync_interval().unwrap(), SyncInterval::Minutes30);
    assert_eq!(store.primary_platform().unwrap(), Some(Platform::Xbox));
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        vec!["620".to_owned(), "400".to_owned()]
    );
    assert_eq!(
        store.setting(KEY_STEAM_SHOWCASE).unwrap().as_deref(),
        Some(r#"["620","400"]"#)
    );
    assert_eq!(
        store.user_preferences().unwrap(),
        UserPreferences {
            sync_interval: SyncInterval::Minutes30,
            primary_platform: Some(Platform::Xbox),
            steam_showcase_game_ids: vec!["620".into(), "400".into()],
        }
    );

    store.set_sync_interval(SyncInterval::Manual).unwrap();
    assert_eq!(store.sync_interval().unwrap(), SyncInterval::Manual);
    assert_eq!(store.sync_interval().unwrap().minutes(), None);

    store.set_primary_platform(None).unwrap();
    assert_eq!(store.primary_platform().unwrap(), None);
    assert_eq!(store.setting(KEY_PRIMARY_PLATFORM).unwrap(), None);

    store.clear_steam_showcase().unwrap();
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );
    assert_eq!(store.setting(KEY_STEAM_SHOWCASE).unwrap(), None);
}

#[test]
fn set_steam_showcase_normalizes_deduplicates_and_caps_to_four() {
    let store = Store::open_in_memory().unwrap();

    let raw = [" 10 ", "", "   ", "20", "10", "30", "40", "50"].map(String::from);
    store.set_steam_showcase(&raw).unwrap();
    let saved = store.steam_showcase_game_ids().unwrap();
    assert_eq!(saved.len(), MAX_STEAM_SHOWCASE);
    assert_eq!(saved, vec!["10", "20", "30", "40"]);

    let blanks = ["", "   "].map(String::from);
    store.set_steam_showcase(&blanks).unwrap();
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );
    assert_eq!(store.setting(KEY_STEAM_SHOWCASE).unwrap(), None);
}

#[test]
fn tolerates_corrupt_values_in_settings_store() {
    let store = Store::open_in_memory().unwrap();
    store
        .put_setting(KEY_SYNC_INTERVAL, Some("EVERY_SECOND"))
        .unwrap();
    store
        .put_setting(KEY_PRIMARY_PLATFORM, Some("NINTENDO"))
        .unwrap();
    store
        .put_setting(KEY_STEAM_SHOWCASE, Some("{not-a-json-array"))
        .unwrap();

    assert_eq!(store.sync_interval().unwrap(), SyncInterval::Hours2);
    assert_eq!(store.primary_platform().unwrap(), None);
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );
    assert_eq!(
        store.user_preferences().unwrap(),
        UserPreferences::default()
    );

    // JSON válido pero de tipo incorrecto
    store
        .put_setting(KEY_STEAM_SHOWCASE, Some(r#"{"a":1}"#))
        .unwrap();
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );

    // JSON válido pero lista con elementos que no son cadenas
    store
        .put_setting(KEY_STEAM_SHOWCASE, Some("[1,2]"))
        .unwrap();
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        Vec::<String>::new()
    );

    // JSON con duplicados, espacios y más de 4 elementos
    store
        .put_setting(
            KEY_STEAM_SHOWCASE,
            Some(r#"[" 1 ","","1","2","3","4","5"]"#),
        )
        .unwrap();
    assert_eq!(
        store.steam_showcase_game_ids().unwrap(),
        vec!["1", "2", "3", "4"]
    );
}

type SeenSetting = (BTreeSet<ChangeTopic>, Option<String>);

#[test]
fn put_setting_emits_settings_only_when_something_changed() {
    let store = Store::open_in_memory().unwrap();
    let mut rx = store.subscribe();
    let observed: Arc<Mutex<Vec<SeenSetting>>> = Arc::default();

    let reader = store.clone();
    let sink = Arc::clone(&observed);
    let listener_id = store.add_listener(Arc::new(move |topics| {
        // Reconsulta desde el callback: verifica que el aviso ocurre fuera del cerrojo y tras confirmar.
        let value = reader.setting("k").unwrap();
        sink.lock().unwrap().push((topics.clone(), value));
    }));

    // Borrar una clave inexistente no cambia filas ni emite aviso.
    store.put_setting("missing", None).unwrap();
    assert_eq!(rx.try_recv(), None);
    assert!(observed.lock().unwrap().is_empty());

    // Escribir sí emite `ChangeTopic::Settings`.
    store.put_setting("k", Some("v1")).unwrap();
    assert_eq!(rx.try_recv(), Some(BTreeSet::from([ChangeTopic::Settings])));

    // Sobrescribir también emite aviso.
    store.put_setting("k", Some("v2")).unwrap();
    assert_eq!(rx.try_recv(), Some(BTreeSet::from([ChangeTopic::Settings])));

    // Borrar una clave existente emite aviso.
    store.put_setting("k", None).unwrap();
    assert_eq!(rx.try_recv(), Some(BTreeSet::from([ChangeTopic::Settings])));

    // Volver a borrar la misma clave ya ausente no emite aviso.
    store.put_setting("k", None).unwrap();
    assert_eq!(rx.try_recv(), None);

    assert_eq!(
        *observed.lock().unwrap(),
        vec![
            (BTreeSet::from([ChangeTopic::Settings]), Some("v1".into())),
            (BTreeSet::from([ChangeTopic::Settings]), Some("v2".into())),
            (BTreeSet::from([ChangeTopic::Settings]), None),
        ]
    );
    assert!(store.remove_listener(listener_id));
}

#[test]
fn sync_interval_all_variants_and_round_trip() {
    let expected = [
        (SyncInterval::Minutes30, "MINUTES_30", Some(30)),
        (SyncInterval::Hours1, "HOURS_1", Some(60)),
        (SyncInterval::Hours2, "HOURS_2", Some(120)),
        (SyncInterval::Hours6, "HOURS_6", Some(360)),
        (SyncInterval::Hours12, "HOURS_12", Some(720)),
        (SyncInterval::Manual, "MANUAL", None),
    ];
    assert_eq!(SyncInterval::ALL.len(), expected.len());
    assert_eq!(SyncInterval::default(), SyncInterval::Hours2);

    for (variant, (exp_variant, exp_str, exp_minutes)) in
        SyncInterval::ALL.into_iter().zip(expected)
    {
        assert_eq!(variant, exp_variant);
        assert_eq!(variant.as_str(), exp_str);
        assert_eq!(variant.to_string(), exp_str);
        assert_eq!(variant.minutes(), exp_minutes);
        assert_eq!(exp_str.parse::<SyncInterval>().unwrap(), variant);
    }
    assert!("UNKNOWN".parse::<SyncInterval>().is_err());
}
