#![allow(clippy::unwrap_used)]
//! Pruebas de la fase de arte de SteamGridDB en el motor de sincronización
//! (port de `SyncEngineArtTest.kt`: 13 pruebas portadas + `anyOtherExceptionIsAPoisonedGame`
//! sustituida por `one_poisoned_game_is_marked_and_the_rest_continue`, más pruebas específicas
//! de Rust: fallo de guardado en `ArtRepository`, límites de `sync_art_only`, drop-como-cancelación
//! y `Send`).

mod common;

use std::collections::{BTreeMap, BTreeSet};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock, Weak};
use std::time::Duration;

use async_trait::async_trait;
use common::{
    FakeArtRepo, FakeClock, FakeConnector, FakeSettings, Gate, StaticSources, game, new_store, ts,
};
use logros_model::{
    ArtSource, ConnectorError, Game, GameArt, GameKey, Platform, PlatformConnector,
};
use logros_store::{ART_RETRY_NOT_FOUND, ArtStatus};
use logros_sync::{
    ArtRepository, ArtRunProgress, PlatformSyncResult, SettingsWriter, SyncEngine, SyncEngineDeps,
    SyncProgress,
};

fn steam_game(id: &str) -> Game {
    game(Platform::Steam, id)
}

fn key(id: &str) -> GameKey {
    GameKey {
        platform: Platform::Steam,
        external_id: id.to_owned(),
    }
}

fn sample_art() -> GameArt {
    GameArt {
        sgdb_id: Some(1),
        hero_url: Some("h".to_owned()),
        logo_url: Some("l".to_owned()),
        portrait_url: Some("p".to_owned()),
        portrait_thumb_url: None,
    }
}

fn ok_platforms() -> BTreeMap<Platform, PlatformSyncResult> {
    BTreeMap::from([(
        Platform::Steam,
        PlatformSyncResult::Ok {
            games_updated: 0,
            skipped: 0,
        },
    )])
}

fn make_art_engine(
    source: Option<Arc<dyn ArtSource>>,
    art_repo: Option<Arc<dyn ArtRepository>>,
    settings: Option<Arc<dyn SettingsWriter>>,
    clock: Arc<FakeClock>,
) -> Arc<SyncEngine> {
    let connector: Arc<dyn PlatformConnector> = FakeConnector::new(Platform::Steam, Vec::new());
    Arc::new(SyncEngine::new(SyncEngineDeps {
        sources: StaticSources::with_art_source(vec![connector], source),
        repo: Arc::new(new_store()),
        clock,
        art_repo,
        settings,
    }))
}

type FindFn = Box<dyn Fn(&Game) -> Result<Option<GameArt>, ConnectorError> + Send + Sync>;

struct FnArtSource {
    f: FindFn,
}

fn art_source(
    f: impl Fn(&Game) -> Result<Option<GameArt>, ConnectorError> + Send + Sync + 'static,
) -> Arc<dyn ArtSource> {
    Arc::new(FnArtSource { f: Box::new(f) })
}

#[async_trait]
impl ArtSource for FnArtSource {
    async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError> {
        (self.f)(game)
    }
}

#[tokio::test]
async fn refresh_game_art_saves_found_art_for_that_game() {
    let repo = FakeArtRepo::new(vec![steam_game("2")]);
    let mut game = steam_game("1");
    game.title = "Título de la ficha de IGDB".to_owned();
    repo.insert_game(game.clone());
    let source = art_source(move |requested| {
        assert_eq!(requested, &game);
        Ok(Some(sample_art()))
    });
    let engine = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        None,
        FakeClock::fixed(),
    );
    let progress = engine.subscribe_progress();
    let snapshot = engine.subscribe_run_snapshot();

    assert_eq!(engine.refresh_game_art(&key("1")).await, Ok(true));
    assert_eq!(repo.found(), BTreeMap::from([(key("1"), sample_art())]));
    assert_eq!(repo.asked(), None);
    assert!(!progress.has_changed().unwrap());
    assert!(!snapshot.has_changed().unwrap());
}

#[tokio::test]
async fn refresh_game_art_saves_not_found() {
    let repo = FakeArtRepo::new(vec![steam_game("1")]);
    let engine = make_art_engine(
        Some(art_source(|_| Ok(None))),
        Some(Arc::clone(&repo) as _),
        None,
        FakeClock::fixed(),
    );

    assert_eq!(engine.refresh_game_art(&key("1")).await, Ok(false));
    assert_eq!(repo.not_found(), vec![key("1")]);
}

async fn refresh_game_art_preserves_find_error_without_marking(error: ConnectorError) {
    let repo = FakeArtRepo::new(vec![steam_game("1")]);
    let source_error = error.clone();
    let engine = make_art_engine(
        Some(art_source(move |_| Err(source_error.clone()))),
        Some(Arc::clone(&repo) as _),
        None,
        FakeClock::fixed(),
    );

    assert_eq!(engine.refresh_game_art(&key("1")).await, Err(error));
    assert!(repo.failed().is_empty());
    assert!(repo.found().is_empty());
    assert!(repo.not_found().is_empty());
}

#[tokio::test]
async fn refresh_game_art_returns_network_error_without_marking() {
    refresh_game_art_preserves_find_error_without_marking(ConnectorError::Network(
        "Timeout".to_owned(),
    ))
    .await;
}

#[tokio::test]
async fn refresh_game_art_returns_unexpected_find_error_without_marking() {
    refresh_game_art_preserves_find_error_without_marking(ConnectorError::Unexpected(
        "formato".to_owned(),
    ))
    .await;
}

#[tokio::test]
async fn refresh_game_art_unauthorized_stores_invalid_key() {
    let repo = FakeArtRepo::new(vec![steam_game("1")]);
    let settings = FakeSettings::new();
    let error = ConnectorError::Unauthorized("clave".to_owned());
    let source_error = error.clone();
    let engine = make_art_engine(
        Some(art_source(move |_| Err(source_error.clone()))),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    );

    assert_eq!(engine.refresh_game_art(&key("1")).await, Err(error));
    assert_eq!(
        settings.get(ArtStatus::SETTING_KEY).as_deref(),
        Some(ArtStatus::InvalidKey.as_str())
    );
    assert!(repo.failed().is_empty());
}

#[tokio::test]
async fn refresh_game_art_success_clears_invalid_key() {
    for art in [Some(sample_art()), None] {
        let repo = FakeArtRepo::new(vec![steam_game("1")]);
        let settings = FakeSettings::new();
        settings
            .put_setting(ArtStatus::SETTING_KEY, Some(ArtStatus::InvalidKey.as_str()))
            .unwrap();
        let is_found = art.is_some();
        let engine = make_art_engine(
            Some(art_source(move |_| Ok(art.clone()))),
            Some(repo),
            Some(Arc::clone(&settings) as _),
            FakeClock::fixed(),
        );

        assert_eq!(engine.refresh_game_art(&key("1")).await, Ok(is_found));
        assert_eq!(
            settings.get(ArtStatus::SETTING_KEY).as_deref(),
            Some(ArtStatus::Ok.as_str())
        );
    }
}

#[tokio::test]
async fn refresh_game_art_without_source_or_game_is_false() {
    let repo = FakeArtRepo::new(vec![steam_game("1")]);
    let no_source = make_art_engine(None, Some(repo.clone()), None, FakeClock::fixed());
    assert_eq!(no_source.refresh_game_art(&key("1")).await, Ok(false));

    let source = art_source(|_| panic!("La fuente no debe buscar un juego ausente"));
    let no_repo = make_art_engine(Some(source.clone()), None, None, FakeClock::fixed());
    assert_eq!(no_repo.refresh_game_art(&key("1")).await, Ok(false));

    let no_game = make_art_engine(Some(source), Some(repo), None, FakeClock::fixed());
    assert_eq!(no_game.refresh_game_art(&key("2")).await, Ok(false));
}

#[tokio::test]
async fn refresh_game_art_returns_unexpected_when_saving_fails() {
    for art in [Some(sample_art()), None] {
        let repo = FakeArtRepo::new(vec![steam_game("1")]);
        repo.set_fail_on_save(true);
        let engine = make_art_engine(
            Some(art_source(move |_| Ok(art.clone()))),
            Some(repo),
            None,
            FakeClock::fixed(),
        );

        assert!(matches!(
            engine.refresh_game_art(&key("1")).await,
            Err(ConnectorError::Unexpected(_))
        ));
    }
}

/// Fuente que devuelve `error` para los juegos de `failing` y encuentra arte para los demás.
fn failing_for(
    failing: BTreeSet<String>,
    error: ConnectorError,
    calls: Arc<Mutex<Vec<String>>>,
) -> Arc<dyn ArtSource> {
    art_source(move |g| {
        calls.lock().unwrap().push(g.key.external_id.clone());
        if failing.contains(&g.key.external_id) {
            Err(error.clone())
        } else {
            Ok(Some(sample_art()))
        }
    })
}

async fn failure_leaves_platforms_and_marks_nothing(error: ConnectorError) {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    let settings = FakeSettings::new();
    let calls = Arc::new(AtomicUsize::new(0));
    let source = art_source({
        let calls = Arc::clone(&calls);
        move |_| {
            calls.fetch_add(1, Ordering::SeqCst);
            Err(error.clone())
        }
    });
    let result = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(result, ok_platforms());
    assert_eq!(calls.load(Ordering::SeqCst), 1);
    assert_eq!(
        repo.found().len() + repo.not_found().len() + repo.failed().len(),
        0
    );
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), None);
}

#[tokio::test]
async fn art_phase_saves_found_and_not_found() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    let settings = FakeSettings::new();
    let source = art_source(|g| {
        if g.key.external_id == "1" {
            Ok(Some(sample_art()))
        } else {
            Ok(None)
        }
    });
    let result = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(result, ok_platforms());
    assert_eq!(repo.found(), BTreeMap::from([(key("1"), sample_art())]));
    assert_eq!(repo.not_found(), vec![key("2")]);
    assert!(repo.failed().is_empty());
    assert_eq!(
        repo.asked(),
        Some((ts(10_000_000), Duration::from_secs(30 * 86_400), 40))
    );
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), Some("OK".to_owned()));
}

#[tokio::test]
async fn no_art_source_does_nothing() {
    let repo = FakeArtRepo::new(vec![steam_game("1")]);
    let settings = FakeSettings::new();
    let result = make_art_engine(
        None,
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(result, ok_platforms());
    assert_eq!(repo.asked(), None);
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), None);
}

#[tokio::test]
async fn invalid_key_stops_art_phase_and_records_status() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    let settings = FakeSettings::new();
    let calls = Arc::new(AtomicUsize::new(0));
    let source = art_source({
        let calls = Arc::clone(&calls);
        move |_| {
            calls.fetch_add(1, Ordering::SeqCst);
            Err(ConnectorError::Unauthorized("clave".to_owned()))
        }
    });
    make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(calls.load(Ordering::SeqCst), 1);
    assert_eq!(
        settings.get(ArtStatus::SETTING_KEY),
        Some("INVALID_KEY".to_owned())
    );
    assert_eq!(
        repo.found().len() + repo.not_found().len() + repo.failed().len(),
        0
    );
}

#[tokio::test]
async fn invalid_key_after_some_successes_records_invalid_key() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2"), steam_game("3")]);
    let settings = FakeSettings::new();
    let source = art_source(|g| {
        if g.key.external_id == "3" {
            Err(ConnectorError::Unauthorized("clave".to_owned()))
        } else {
            Ok(Some(sample_art()))
        }
    });
    make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(repo.found().len(), 2);
    assert_eq!(
        settings.get(ArtStatus::SETTING_KEY),
        Some("INVALID_KEY".to_owned())
    );
}

#[tokio::test]
async fn art_failure_does_not_change_platform_results() {
    failure_leaves_platforms_and_marks_nothing(ConnectorError::Network("x".to_owned())).await;
}

#[tokio::test]
async fn rate_limited_ends_phase_without_marking() {
    failure_leaves_platforms_and_marks_nothing(ConnectorError::RateLimited {
        retry_after_seconds: None,
    })
    .await;
}

/// Un juego «envenenado» (respuesta rara solo para él) se marca como fallido y los demás siguen.
/// Sustituye también a `anyOtherExceptionIsAPoisonedGame` (en Rust `ArtSource` solo devuelve `ConnectorError`).
#[tokio::test]
async fn one_poisoned_game_is_marked_and_the_rest_continue() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2"), steam_game("3")]);
    let settings = FakeSettings::new();
    let calls = Arc::new(Mutex::new(Vec::new()));
    let clock = FakeClock::fixed();
    let source = failing_for(
        BTreeSet::from(["1".to_owned()]),
        ConnectorError::Unexpected("formato".to_owned()),
        Arc::clone(&calls),
    );
    let result = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        Arc::clone(&clock),
    )
    .sync_all()
    .await;

    assert_eq!(result, ok_platforms());
    assert_eq!(*calls.lock().unwrap(), vec!["1", "2", "3"]);
    assert_eq!(repo.failed(), vec![key("1")]);
    assert!(repo.not_found().is_empty());
    assert_eq!(
        repo.found().keys().cloned().collect::<BTreeSet<_>>(),
        BTreeSet::from([key("2"), key("3")])
    );
    assert_eq!(clock.sleeps().len(), 3);
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), Some("OK".to_owned()));
}

/// Tres fallos seguidos: el que falla es SteamGridDB; se corta la fase sin marcar el tercero ni los siguientes.
#[tokio::test]
async fn three_unexpected_in_a_row_end_phase() {
    let repo = FakeArtRepo::new((1..=5).map(|i| steam_game(&i.to_string())).collect());
    let settings = FakeSettings::new();
    let calls = Arc::new(Mutex::new(Vec::new()));
    let failing: BTreeSet<String> = (1..=5).map(|i| i.to_string()).collect();
    let source = failing_for(
        failing,
        ConnectorError::Unexpected("5xx".to_owned()),
        Arc::clone(&calls),
    );
    let result = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(result, ok_platforms());
    assert_eq!(*calls.lock().unwrap(), vec!["1", "2", "3"]);
    assert_eq!(repo.failed(), vec![key("1"), key("2")]);
    assert!(repo.not_found().is_empty());
    assert!(repo.found().is_empty());
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), None);
}

/// La cuenta de fallos seguidos vuelve a cero con cada juego que responde bien.
#[tokio::test]
async fn failures_in_a_row_reset_after_a_success() {
    let repo = FakeArtRepo::new((1..=6).map(|i| steam_game(&i.to_string())).collect());
    let calls = Arc::new(Mutex::new(Vec::new()));
    let failing: BTreeSet<String> = ["1", "2", "4", "5"]
        .into_iter()
        .map(str::to_owned)
        .collect();
    let source = failing_for(
        failing,
        ConnectorError::Unexpected("formato".to_owned()),
        Arc::clone(&calls),
    );
    make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(FakeSettings::new() as _),
        FakeClock::fixed(),
    )
    .sync_all()
    .await;

    assert_eq!(*calls.lock().unwrap(), vec!["1", "2", "3", "4", "5", "6"]);
    assert_eq!(repo.failed(), vec![key("1"), key("2"), key("4"), key("5")]);
    assert_eq!(
        repo.found().keys().cloned().collect::<BTreeSet<_>>(),
        BTreeSet::from([key("3"), key("6")])
    );
}

#[tokio::test]
async fn stop_request_halts_art_phase() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2"), steam_game("3")]);
    let settings = FakeSettings::new();
    let calls = Arc::new(Mutex::new(Vec::new()));
    let entered = Gate::new();
    let release = Gate::new();

    struct GatedArtSource {
        calls: Arc<Mutex<Vec<String>>>,
        entered: Gate,
        release: Gate,
    }

    #[async_trait]
    impl ArtSource for GatedArtSource {
        async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError> {
            self.calls
                .lock()
                .unwrap()
                .push(game.key.external_id.clone());
            self.entered.complete();
            self.release.wait().await;
            Ok(Some(sample_art()))
        }
    }

    let source: Arc<dyn ArtSource> = Arc::new(GatedArtSource {
        calls: Arc::clone(&calls),
        entered: entered.clone(),
        release: release.clone(),
    });
    let engine = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        FakeClock::fixed(),
    );

    let sync = tokio::spawn({
        let engine = Arc::clone(&engine);
        async move { engine.sync_all().await }
    });
    entered.wait().await;

    // Registra la petición exclusiva (incrementa el contador) y queda esperando el mutex.
    let exclusive = tokio::spawn({
        let engine = Arc::clone(&engine);
        async move { engine.run_exclusive(|| async {}).await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    release.complete();

    assert_eq!(sync.await.unwrap(), ok_platforms());
    exclusive.await.unwrap();
    assert_eq!(*calls.lock().unwrap(), vec!["1"]);
    assert_eq!(repo.found().len(), 1);
}

#[tokio::test]
async fn respects_limit_and_pacing() {
    let repo = FakeArtRepo::new((1..=50).map(|i| steam_game(&i.to_string())).collect());
    let calls = Arc::new(AtomicUsize::new(0));
    let source = art_source({
        let calls = Arc::clone(&calls);
        move |_| {
            calls.fetch_add(1, Ordering::SeqCst);
            Ok(Some(sample_art()))
        }
    });
    let clock = FakeClock::fixed();
    make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(FakeSettings::new() as _),
        Arc::clone(&clock),
    )
    .sync_all()
    .await;

    assert_eq!(calls.load(Ordering::SeqCst), 40);
    assert_eq!(clock.sleeps().len(), 40);
    assert_eq!(clock.sleeps(), vec![Duration::from_millis(250); 40]);
}

#[tokio::test]
async fn run_snapshot_tracks_art_progress() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    let observed_art = Arc::new(Mutex::new(Vec::new()));
    let engine_slot: Arc<OnceLock<Weak<SyncEngine>>> = Arc::new(OnceLock::new());

    let source = art_source({
        let observed_art = Arc::clone(&observed_art);
        let engine_slot = Arc::clone(&engine_slot);
        move |_| {
            let e = engine_slot.get().unwrap().upgrade().unwrap();
            observed_art.lock().unwrap().push(e.run_snapshot().art);
            Ok(Some(sample_art()))
        }
    });

    let e = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(FakeSettings::new() as _),
        FakeClock::fixed(),
    );
    let _ = engine_slot.set(Arc::downgrade(&e));
    e.sync_all().await;

    assert_eq!(
        *observed_art.lock().unwrap(),
        vec![
            ArtRunProgress {
                active: true,
                done: 0,
                total: 2,
            },
            ArtRunProgress {
                active: true,
                done: 1,
                total: 2,
            },
        ]
    );
    assert_eq!(
        e.run_snapshot().art,
        ArtRunProgress {
            active: false,
            done: 2,
            total: 2,
        }
    );
    assert!(!e.run_snapshot().running);
}

#[tokio::test]
async fn sync_art_only_downloads_all_pending_without_running_connectors() {
    let repo = FakeArtRepo::new((1..=55).map(|i| steam_game(&i.to_string())).collect());
    let source = art_source(|_| Ok(Some(sample_art())));
    let settings = FakeSettings::new();
    let connector: Arc<dyn PlatformConnector> = FakeConnector::new(Platform::Steam, Vec::new());
    let sources = StaticSources::with_art_source(vec![connector], Some(source));
    let e = Arc::new(SyncEngine::new(SyncEngineDeps {
        sources: Arc::clone(&sources) as _,
        repo: Arc::new(new_store()),
        clock: FakeClock::fixed(),
        art_repo: Some(Arc::clone(&repo) as _),
        settings: Some(Arc::clone(&settings) as _),
    }));

    e.sync_art_only(None).await;

    assert_eq!(sources.connector_calls(), 0);
    assert_eq!(repo.found().len(), 55);
    assert_eq!(
        e.run_snapshot().art,
        ArtRunProgress {
            active: false,
            done: 55,
            total: 55,
        }
    );
    assert!(!e.run_snapshot().running);
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), Some("OK".to_owned()));
}

#[tokio::test]
async fn sync_art_rechecks_games_after_the_queue_was_loaded() {
    let repo = Arc::new(new_store());
    let now = ts(10_000_000);
    for (id, last_activity) in [("1", ts(3)), ("2", ts(2)), ("3", ts(1))] {
        repo.save_game_summary(&steam_game(id), None, Some(last_activity), None)
            .unwrap();
    }
    let corrected_art = GameArt {
        sgdb_id: Some(42),
        ..sample_art()
    };
    let calls = Arc::new(Mutex::new(Vec::new()));
    let source = art_source({
        let repo = Arc::clone(&repo);
        let calls = Arc::clone(&calls);
        let corrected_art = corrected_art.clone();
        move |game| {
            calls.lock().unwrap().push(game.title.clone());
            match game.key.external_id.as_str() {
                "1" => {
                    repo.set_art_search_title(&key("2"), Some("Ficha 2"))
                        .unwrap();
                    repo.save_art_found(&key("2"), &corrected_art, now).unwrap();
                    repo.set_art_search_title(&key("3"), Some("Ficha 3"))
                        .unwrap();
                    Ok(None)
                }
                "3" if game.title == "Ficha 3" => Ok(Some(sample_art())),
                _ => Ok(None),
            }
        }
    });
    let clock = FakeClock::fixed();
    let engine = make_art_engine(Some(source), Some(repo.clone()), None, clock.clone());

    engine.sync_art_only(None).await;

    assert_eq!(*calls.lock().unwrap(), ["Game 1", "Ficha 3"]);
    assert_eq!(
        repo.found_art().unwrap(),
        BTreeMap::from([(key("2"), corrected_art), (key("3"), sample_art())])
    );
    assert_eq!(clock.sleeps(), [Duration::from_millis(250); 2]);
    assert_eq!(engine.run_snapshot().art.done, 3);
    assert!(
        repo.games_needing_art(now, ART_RETRY_NOT_FOUND, 10)
            .unwrap()
            .is_empty()
    );
}

/// Un fallo de `ArtRepository` al guardar termina la fase en silencio, sin marcar ni afectar a plataformas.
#[tokio::test]
async fn art_repo_save_failure_ends_phase_quietly() {
    // 1. Fallo al guardar arte encontrado (`save_art_found`).
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    repo.set_fail_on_save(true);
    let settings = FakeSettings::new();
    let calls = Arc::new(Mutex::new(Vec::new()));
    let clock = FakeClock::fixed();
    let source = art_source({
        let calls = Arc::clone(&calls);
        move |g| {
            calls.lock().unwrap().push(g.key.external_id.clone());
            Ok(Some(sample_art()))
        }
    });
    let e = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        Arc::clone(&clock),
    );
    let result = e.sync_all().await;

    assert_eq!(result, ok_platforms());
    assert_eq!(*calls.lock().unwrap(), vec!["1"]);
    assert_eq!(
        repo.found().len() + repo.not_found().len() + repo.failed().len(),
        0
    );
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), None);
    assert!(clock.sleeps().is_empty());
    assert!(!e.run_snapshot().art.active);
    assert!(!e.run_snapshot().running);

    // 2. Fallo al guardar un juego envenenado (`save_art_failed`).
    let repo2 = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    repo2.set_fail_on_save(true);
    let settings2 = FakeSettings::new();
    let calls2 = Arc::new(Mutex::new(Vec::new()));
    let source2 = failing_for(
        BTreeSet::from(["1".to_owned()]),
        ConnectorError::Unexpected("formato".to_owned()),
        Arc::clone(&calls2),
    );
    let e2 = make_art_engine(
        Some(source2),
        Some(Arc::clone(&repo2) as _),
        Some(Arc::clone(&settings2) as _),
        FakeClock::fixed(),
    );
    let result2 = e2.sync_all().await;

    assert_eq!(result2, ok_platforms());
    assert_eq!(*calls2.lock().unwrap(), vec!["1"]);
    assert_eq!(
        repo2.found().len() + repo2.not_found().len() + repo2.failed().len(),
        0
    );
    assert_eq!(settings2.get(ArtStatus::SETTING_KEY), None);
    assert!(!e2.run_snapshot().art.active);
}

/// Si el primer juego se guarda bien y el guardado del segundo falla, la fase se corta
/// sin marcar más juegos pero `sgdb.status` queda en `"OK"` porque ya hubo un éxito.
#[tokio::test]
async fn art_save_failure_after_a_success_still_records_ok() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2"), steam_game("3")]);
    repo.set_fail_on_save_when(|k| k.external_id == "2");
    let settings = FakeSettings::new();
    let calls = Arc::new(Mutex::new(Vec::new()));
    let clock = FakeClock::fixed();
    let source = art_source({
        let calls = Arc::clone(&calls);
        move |g| {
            calls.lock().unwrap().push(g.key.external_id.clone());
            Ok(Some(sample_art()))
        }
    });
    let e = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(Arc::clone(&settings) as _),
        Arc::clone(&clock),
    );
    let result = e.sync_all().await;

    assert_eq!(result, ok_platforms());
    assert_eq!(*calls.lock().unwrap(), vec!["1", "2"]);
    assert_eq!(repo.found(), BTreeMap::from([(key("1"), sample_art())]));
    assert!(repo.not_found().is_empty());
    assert!(repo.failed().is_empty());
    assert_eq!(settings.get(ArtStatus::SETTING_KEY), Some("OK".to_owned()));
    assert_eq!(clock.sleeps(), vec![Duration::from_millis(250)]);
    assert!(!e.run_snapshot().art.active);
    assert_eq!(e.run_snapshot().art.done, 1);
    assert!(!e.run_snapshot().running);
}

#[tokio::test]
async fn sync_art_only_respects_explicit_and_saturating_limit() {
    let repo = FakeArtRepo::new((1..=25).map(|i| steam_game(&i.to_string())).collect());
    let source = art_source(|_| Ok(Some(sample_art())));
    let e = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(FakeSettings::new() as _),
        FakeClock::fixed(),
    );

    e.sync_art_only(Some(10)).await;
    assert_eq!(
        repo.asked(),
        Some((ts(10_000_000), Duration::from_secs(30 * 86_400), 10))
    );
    assert_eq!(repo.found().len(), 10);

    // Límite por encima de `i32::MAX` satura a `i32::MAX`.
    e.sync_art_only(Some(usize::MAX)).await;
    assert_eq!(
        repo.asked(),
        Some((ts(10_000_000), Duration::from_secs(30 * 86_400), i32::MAX))
    );
    assert_eq!(repo.found().len(), 25);
}

#[tokio::test]
async fn dropping_sync_art_only_resets_snapshot_and_releases_lock() {
    let repo = FakeArtRepo::new(vec![steam_game("1"), steam_game("2")]);
    let entered = Gate::new();
    let gate: Arc<Mutex<Option<Gate>>> = Arc::new(Mutex::new(Some(Gate::new())));

    struct BlockingArtSource {
        entered: Gate,
        gate: Arc<Mutex<Option<Gate>>>,
    }

    #[async_trait]
    impl ArtSource for BlockingArtSource {
        async fn find(&self, _game: &Game) -> Result<Option<GameArt>, ConnectorError> {
            self.entered.complete();
            let maybe_gate = self.gate.lock().unwrap().clone();
            if let Some(g) = maybe_gate {
                g.wait().await;
            }
            Ok(Some(sample_art()))
        }
    }

    let source: Arc<dyn ArtSource> = Arc::new(BlockingArtSource {
        entered: entered.clone(),
        gate: Arc::clone(&gate),
    });
    let e = make_art_engine(
        Some(source),
        Some(Arc::clone(&repo) as _),
        Some(FakeSettings::new() as _),
        FakeClock::fixed(),
    );
    let mut sub_syncing = e.subscribe_is_syncing();
    let mut sub_snapshot = e.subscribe_run_snapshot();
    let sub_progress = e.subscribe_progress();

    {
        let mut fut = Box::pin(e.sync_art_only(None));
        tokio::select! {
            _ = &mut fut => panic!("sync_art_only should remain blocked on gate"),
            _ = entered.wait() => {}
        }
        assert!(e.is_syncing());
        assert!(*sub_syncing.borrow_and_update());
        let snap = sub_snapshot.borrow_and_update().clone();
        assert!(snap.running);
        assert_eq!(snap.active_platform, None);
        assert_eq!(
            snap.art,
            ArtRunProgress {
                active: true,
                done: 0,
                total: 2,
            }
        );
        assert_eq!(
            *sub_progress.borrow(),
            SyncProgress {
                platform: None,
                done: 0,
                total: 2,
            }
        );
        drop(fut);
    }

    assert!(!e.is_syncing());
    assert!(!*sub_syncing.borrow());
    let snap = e.run_snapshot();
    assert!(!snap.running);
    assert_eq!(snap.active_platform, None);
    assert!(!snap.art.active);
    assert_eq!(e.progress(), SyncProgress::default());

    // El cerrojo quedó libre: una corrida posterior completa con normalidad.
    *gate.lock().unwrap() = None;
    e.sync_art_only(None).await;
    assert_eq!(repo.found().len(), 2);
}

#[test]
fn sync_art_only_future_is_send() {
    fn assert_send<T: Send>(_: &T) {}

    let e = make_art_engine(None, None, None, FakeClock::fixed());
    let fut = e.sync_art_only(None);
    assert_send(&fut);
}
