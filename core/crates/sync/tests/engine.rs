#![allow(clippy::unwrap_used)]
//! Pruebas del motor de sincronización de plataformas (port de `SyncEngineTest.kt`, 31 pruebas,
//! más 3 pruebas específicas de Rust: drop-como-cancelación, tope sin desbordamiento y `Send`).

mod common;

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex, OnceLock, Weak};
use std::time::Duration;

use async_trait::async_trait;
use common::{
    FakeClock, FakeConnector, FaultyStore, Gate, default_summaries, make_engine, new_store, ts,
};
use logros_model::{
    Account, ConnectorError, GameDetail, GameKey, GameSummary, Platform, PlatformConnector,
};
use logros_store::SyncErrorKind;
use logros_sync::{PlatformRunProgress, PlatformSyncResult, SyncEngine, SyncPhase, SyncProgress};

#[tokio::test]
async fn one_failing_connector_does_not_stop_others() {
    let store = Arc::new(new_store());
    let bad = FakeConnector::new(Platform::Psn, Vec::new());
    bad.set_profile_error(Some(ConnectorError::Network("x".to_owned())));
    let good = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    let result = make_engine(Arc::clone(&store) as _, vec![bad, good], FakeClock::fixed())
        .sync_all()
        .await;

    assert!(matches!(
        result.get(&Platform::Psn),
        Some(PlatformSyncResult::Failed(ConnectorError::Network(_)))
    ));
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
    assert_eq!(
        store
            .games(Some(Platform::RetroAchievements), None)
            .unwrap()
            .len(),
        2
    );
    assert_eq!(store.sync_state(Platform::Psn).unwrap(), None);
    assert!(
        store
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_some()
    );
}

#[tokio::test]
async fn resumes_after_interruption() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 5),
    );
    // Un error de red a mitad de la descarga corta la plataforma (como cerrar la app).
    c.set_detail_failure(|id| {
        if id == "3" {
            Some(ConnectorError::Network("boom".to_owned()))
        } else {
            None
        }
    });
    let first = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(matches!(
        first.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(ConnectorError::Network(_)))
    ));

    c.clear_detail_calls();
    c.clear_detail_failure();
    let second = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(
        second.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 3,
            skipped: 0,
        })
    );
    assert_eq!(c.detail_calls(), vec!["3", "4", "5"]);
    assert_eq!(store.games(None, None).unwrap().len(), 5);
}

#[tokio::test]
async fn poison_game_is_skipped_counted_and_retried_next_run() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 5),
    );
    c.set_detail_failure(|id| {
        if id == "3" {
            Some(ConnectorError::Unexpected(
                "Respuesta inesperada".to_owned(),
            ))
        } else {
            None
        }
    });
    let first = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(
        first.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 4,
            skipped: 1,
        })
    );
    assert_eq!(c.detail_calls(), vec!["1", "2", "3", "4", "5"]);
    for id in ["1", "2", "4", "5"] {
        assert!(
            store
                .detail_synced_at(&GameKey {
                    platform: Platform::RetroAchievements,
                    external_id: id.to_owned(),
                })
                .unwrap()
                .is_some(),
            "{id}"
        );
    }
    assert!(
        store
            .detail_synced_at(&GameKey {
                platform: Platform::RetroAchievements,
                external_id: "3".to_owned(),
            })
            .unwrap()
            .is_none()
    );
    assert!(
        store
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_some()
    );

    c.clear_detail_calls();
    c.clear_detail_failure();
    let second = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["3"]);
    assert_eq!(
        second.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 1,
            skipped: 0,
        })
    );
}

#[tokio::test]
async fn non_connector_exception_in_one_game_is_skipped() {
    // En Rust un conector solo devuelve `ConnectorError`; inyectamos `StoreError`
    // en `save_game_detail` para ejercer el fallo no-`ConnectorError` aislado de un juego.
    let faulty = FaultyStore::new(new_store());
    faulty.fail_save_game_detail_when(|key| {
        if key.external_id == "1" {
            Some("key=SECRET".to_owned())
        } else {
            None
        }
    });
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    let result = make_engine(Arc::clone(&faulty) as _, vec![c], FakeClock::fixed())
        .sync_all()
        .await;
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 0,
            skipped: 1,
        })
    );
    // Aunque solo haya omitidos, la sincronización de la plataforma terminó.
    assert!(
        faulty
            .inner()
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_some()
    );
}

#[tokio::test]
async fn unauthorized_or_exhausted_rate_limit_during_detail_still_aborts_platform() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
    );
    c.set_detail_failure(|id| {
        if id == "2" {
            Some(ConnectorError::Unauthorized("bad".to_owned()))
        } else {
            None
        }
    });
    let unauthorized = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(matches!(
        unauthorized.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(ConnectorError::Unauthorized(_)))
    ));
    assert_eq!(c.detail_calls(), vec!["1", "2"]);
    assert!(
        store
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_none()
    );

    c.clear_detail_calls();
    c.set_detail_failure(|id| {
        if id == "2" {
            Some(ConnectorError::RateLimited {
                retry_after_seconds: Some(1),
            })
        } else {
            None
        }
    });
    let limited = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(matches!(
        limited.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(
            ConnectorError::RateLimited { .. }
        ))
    ));
    assert_eq!(c.detail_calls(), vec!["2", "2", "2", "2"]);
    assert!(
        store
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_none()
    );
}

#[tokio::test]
async fn skips_unchanged_games() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
    );
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    c.clear_detail_calls();
    let second = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(c.detail_calls().is_empty());
    assert_eq!(
        second.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 0,
            skipped: 0,
        })
    );
}

#[tokio::test]
async fn activity_below_the_stored_millisecond_does_not_refetch_detail() {
    // Xbox envía fechas con décimas de microsegundo y la BD guarda milisegundos.
    let store = Arc::new(new_store());
    let mut initial = default_summaries(Platform::Xbox, 1);
    for s in &mut initial {
        s.last_activity_at = Some(ts(5_000_000) + Duration::from_nanos(463_900));
    }
    let c = FakeConnector::new(Platform::Xbox, initial);
    for expected in [vec!["1"], Vec::new()] {
        c.clear_detail_calls();
        make_engine(
            Arc::clone(&store) as _,
            vec![Arc::clone(&c) as _],
            FakeClock::fixed(),
        )
        .sync_all()
        .await;
        assert_eq!(c.detail_calls(), expected);
    }
}

#[tokio::test]
async fn refetches_when_activity_advances() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    c.clear_detail_calls();
    c.update_games(|games| {
        for s in games {
            if s.game.key.external_id == "2" {
                s.last_activity_at = Some(ts(6_000_000));
            }
        }
    });
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["2"]);
}

#[tokio::test]
async fn refetches_when_summary_counts_change_without_new_activity() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
    );
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    c.clear_detail_calls();
    // El set del juego 2 gana logros nuevos (total) y el 3 recupera uno (earned) sin cambiar la fecha.
    c.update_games(|games| {
        for s in games {
            match s.game.key.external_id.as_str() {
                "2" => s.total = Some(12),
                "3" => s.earned = Some(1),
                _ => {}
            }
        }
    });
    let second = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["2", "3"]);
    assert_eq!(
        second.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
    c.clear_detail_calls();
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(c.detail_calls().is_empty());
}

#[tokio::test]
async fn detail_cover_is_persisted_and_survives_next_summary() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    let games = store.games(None, None).unwrap();
    assert_eq!(games.len(), 1);
    assert_eq!(games[0].game.cover_url.as_deref(), Some("box/1"));
}

#[tokio::test]
async fn retries_on_rate_limit() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![
        ConnectorError::RateLimited {
            retry_after_seconds: Some(1),
        },
        ConnectorError::RateLimited {
            retry_after_seconds: Some(1),
        },
    ]);
    let clock = FakeClock::fixed();
    let result = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 1,
            skipped: 0,
        })
    );
    assert_eq!(
        clock.sleeps(),
        vec![Duration::from_secs(1), Duration::from_secs(1)]
    );
}

#[tokio::test]
async fn rate_limit_without_header_backs_off_exponentially_then_fails() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(Platform::RetroAchievements, Vec::new());
    c.set_games_failures(vec![
        ConnectorError::RateLimited {
            retry_after_seconds: None,
        };
        4
    ]);
    let clock = FakeClock::fixed();
    let result = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert!(matches!(
        result.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(ConnectorError::RateLimited {
            retry_after_seconds: None,
        }))
    ));
    assert_eq!(
        clock.sleeps(),
        vec![
            Duration::from_secs(2),
            Duration::from_secs(4),
            Duration::from_secs(8),
        ]
    );
}

#[tokio::test]
async fn unauthorized_is_reported_not_thrown() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(Platform::RetroAchievements, Vec::new());
    c.set_profile_error(Some(ConnectorError::Unauthorized("bad".to_owned())));
    let result = make_engine(Arc::clone(&store) as _, vec![c], FakeClock::fixed())
        .sync_all()
        .await;
    assert!(matches!(
        result.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(ConnectorError::Unauthorized(_)))
    ));
}

#[tokio::test]
async fn unexpected_exception_message_is_not_leaked() {
    // Inyectamos un `StoreError` con secreto en `upsert_account`; el motor debe
    // reportar solo `Unexpected("StoreError")` sin filtrar el texto del error subyacente.
    let faulty = FaultyStore::new(new_store());
    faulty.fail_upsert_account_with("key=SECRET");
    let c = FakeConnector::new(Platform::RetroAchievements, Vec::new());
    let engine = make_engine(Arc::clone(&faulty) as _, vec![c], FakeClock::fixed());
    let result = engine.sync_all().await;
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Failed(ConnectorError::Unexpected(
            "StoreError".to_owned()
        )))
    );
    let errors = faulty.inner().sync_errors().unwrap();
    assert_eq!(errors.len(), 1);
    let saved = errors.get(&Platform::RetroAchievements).unwrap();
    assert_eq!(saved.kind, SyncErrorKind::Unexpected);
    assert_eq!(saved.message, None);
    assert!(!format!("{errors:?}").contains("SECRET"));
    assert!(!format!("{:?}", engine.run_snapshot()).contains("SECRET"));
}

#[tokio::test]
async fn concurrent_sync_all_calls_do_not_overlap() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    let gate = Gate::new();
    c.set_gate(Some(gate.clone()));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );

    let call1 = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    c.entered_detail().wait().await;
    let call2 = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    gate.complete();

    let r1 = call1.await.unwrap();
    let r2 = call2.await.unwrap();
    assert_eq!(c.max_in_flight(), 1);
    assert_eq!(
        r1.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
    assert_eq!(
        r2.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 0,
            skipped: 0,
        })
    );
    assert_eq!(c.detail_calls(), vec!["1", "2"]);
}

#[tokio::test]
async fn null_counts_use_activity_only() {
    let store = Arc::new(new_store());
    let mut initial = default_summaries(Platform::RetroAchievements, 1);
    for s in &mut initial {
        s.earned = None;
        s.total = None;
    }
    let c = FakeConnector::new(Platform::RetroAchievements, initial);
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    c.clear_detail_calls();
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(c.detail_calls().is_empty());

    c.update_games(|games| {
        for s in games {
            s.last_activity_at = Some(ts(6_000_000));
        }
    });
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["1"]);
}

#[tokio::test]
async fn earned_change_with_unknown_total_refetches_detail() {
    // Xbox (R7): earned conocido y total desconocido; un logro nuevo sin cambiar la actividad pide detalle.
    let store = Arc::new(new_store());
    let mut initial = default_summaries(Platform::Xbox, 2);
    for s in &mut initial {
        s.earned = Some(4);
        s.total = None;
    }
    let c = FakeConnector::new(Platform::Xbox, initial);
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["1", "2"]);

    c.clear_detail_calls();
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(c.detail_calls().is_empty());

    c.update_games(|games| {
        for s in games {
            if s.game.key.external_id == "2" {
                s.earned = Some(5);
            }
        }
    });
    let third = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert_eq!(c.detail_calls(), vec!["2"]);
    assert_eq!(
        third.get(&Platform::Xbox),
        Some(&PlatformSyncResult::Ok {
            games_updated: 1,
            skipped: 0,
        })
    );

    c.clear_detail_calls();
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(c.detail_calls().is_empty());
}

#[tokio::test]
async fn paces_between_details_only() {
    let store = Arc::new(new_store());
    let c = FakeConnector::with_pacing(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
        Duration::from_millis(200),
    );
    let clock = FakeClock::fixed();
    make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert_eq!(
        clock.sleeps(),
        vec![Duration::from_millis(200), Duration::from_millis(200)]
    );
}

#[tokio::test]
async fn retry_after_is_capped_at_60s() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![ConnectorError::RateLimited {
        retry_after_seconds: Some(3600),
    }]);
    let clock = FakeClock::fixed();
    make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert_eq!(clock.sleeps(), vec![Duration::from_secs(60)]);
}

#[tokio::test]
async fn failure_persists_sync_error_and_success_clears_it() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(Platform::RetroAchievements, Vec::new());
    c.set_profile_error(Some(ConnectorError::Unauthorized(
        "Perfil privado".to_owned(),
    )));
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    let errors = store.sync_errors().unwrap();
    let err = errors.get(&Platform::RetroAchievements).unwrap();
    assert_eq!(err.kind, SyncErrorKind::Unauthorized);
    assert_eq!(err.message.as_deref(), Some("Perfil privado"));

    c.set_profile_error(None);
    make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(store.sync_errors().unwrap().is_empty());
}

#[tokio::test]
async fn is_syncing_true_only_during_sync() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    let gate = Gate::new();
    c.set_gate(Some(gate.clone()));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );
    assert!(!e.is_syncing());
    let call = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    c.entered_detail().wait().await;
    assert!(e.is_syncing());
    gate.complete();
    call.await.unwrap();
    assert!(!e.is_syncing());
}

#[tokio::test]
async fn is_syncing_resets_after_connector_throws_and_after_cancellation() {
    let faulty = FaultyStore::new(new_store());
    faulty.fail_upsert_account_with("x");
    let bad = FakeConnector::new(Platform::RetroAchievements, Vec::new());
    let e1 = make_engine(Arc::clone(&faulty) as _, vec![bad], FakeClock::fixed());
    e1.sync_all().await;
    assert!(!e1.is_syncing());

    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_gate(Some(Gate::new()));
    let e2 = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );
    let job = tokio::spawn({
        let e2 = Arc::clone(&e2);
        async move { e2.sync_all().await }
    });
    c.entered_detail().wait().await;
    assert!(e2.is_syncing());
    job.abort();
    let _ = job.await;
    assert!(!e2.is_syncing());
}

#[tokio::test]
async fn run_exclusive_stops_sync_between_games_and_nothing_is_written_afterwards() {
    let store = Arc::new(new_store());
    let ra = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
    );
    let psn = FakeConnector::new(Platform::Psn, default_summaries(Platform::Psn, 1));
    let gate = Gate::new();
    ra.set_gate(Some(gate.clone()));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&ra) as _, Arc::clone(&psn) as _],
        FakeClock::fixed(),
    );

    let sync = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    ra.entered_detail().wait().await;
    assert_eq!(ra.detail_calls(), vec!["1"]); // detenido dentro del detalle del juego 1

    let ran_while_syncing: Arc<Mutex<Option<bool>>> = Arc::new(Mutex::new(None));
    let exclusive = tokio::spawn({
        let e = Arc::clone(&e);
        let store = Arc::clone(&store);
        let ran_while_syncing = Arc::clone(&ran_while_syncing);
        async move {
            e.run_exclusive(|| async {
                *ran_while_syncing.lock().unwrap() = Some(e.is_syncing());
                store.clear_platform(Platform::RetroAchievements).unwrap();
                "hecho"
            })
            .await
        }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    assert!(ran_while_syncing.lock().unwrap().is_none()); // espera a que termine el detalle en curso
    gate.complete();

    let results = sync.await.unwrap();
    assert_eq!(exclusive.await.unwrap(), "hecho");
    assert_eq!(*ran_while_syncing.lock().unwrap(), Some(false));
    assert_eq!(ra.detail_calls(), vec!["1"]); // no pide más detalles
    assert_eq!(
        results.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Stopped)
    );
    assert_eq!(
        results.get(&Platform::Psn),
        Some(&PlatformSyncResult::Stopped)
    ); // no empieza la siguiente plataforma
    assert!(psn.detail_calls().is_empty());
    assert_eq!(store.games(None, None).unwrap().len(), 0);
    assert_eq!(store.account_of(Platform::RetroAchievements).unwrap(), None);
    assert_eq!(store.account_of(Platform::Psn).unwrap(), None);
    assert_eq!(store.sync_state(Platform::RetroAchievements).unwrap(), None);
    assert!(store.sync_errors().unwrap().is_empty());
}

#[tokio::test]
async fn run_exclusive_when_idle_runs_and_later_syncs_are_not_stopped() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );
    assert_eq!(e.run_exclusive(|| async { 7 }).await, 7);
    assert_eq!(
        e.sync_all().await.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );

    // También se limpia la petición si el bloque falla (Result::Err) o se cancela (drop).
    let err_res: Result<(), &'static str> = e.run_exclusive(|| async { Err("x") }).await;
    assert_eq!(err_res, Err("x"));

    let entered = Gate::new();
    let never = Gate::new();
    {
        let entered_clone = entered.clone();
        let never_clone = never.clone();
        let mut fut = Box::pin(e.run_exclusive(|| async move {
            entered_clone.complete();
            never_clone.wait().await;
        }));
        tokio::select! {
            _ = &mut fut => panic!("run_exclusive should stay blocked"),
            _ = entered.wait() => {}
        }
        drop(fut);
    }

    c.update_games(|games| {
        for s in games {
            s.last_activity_at = Some(ts(6_000_000));
        }
    });
    assert_eq!(
        e.sync_all().await.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
}

#[tokio::test]
async fn run_exclusive_stops_during_retry_backoff() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![
        ConnectorError::RateLimited {
            retry_after_seconds: Some(60),
        };
        3
    ]);
    let clock = FakeClock::fixed();
    let sleep_gate = Gate::new();
    clock.set_sleep_gate(sleep_gate.clone());
    let e = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _);

    let sync = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    clock.sleep_entered().wait().await;

    let exclusive_ran = Arc::new(Mutex::new(false));
    let exclusive = tokio::spawn({
        let e = Arc::clone(&e);
        let exclusive_ran = Arc::clone(&exclusive_ran);
        async move {
            e.run_exclusive(|| async {
                *exclusive_ran.lock().unwrap() = true;
            })
            .await;
        }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    sleep_gate.complete();

    assert_eq!(
        sync.await.unwrap().get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Stopped)
    );
    exclusive.await.unwrap();
    assert!(*exclusive_ran.lock().unwrap());
    assert_eq!(clock.sleeps(), vec![Duration::from_secs(60)]); // no sigue esperando reintentos
    assert!(
        store
            .sync_state(Platform::RetroAchievements)
            .unwrap()
            .is_none()
    );
    assert!(store.sync_errors().unwrap().is_empty()); // detenida no es fallida
}

#[tokio::test]
async fn failure_while_stop_is_requested_is_reported_as_stopped_without_saving_error() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    c.set_detail_failure(|_| {
        Some(ConnectorError::Unauthorized(
            "clave vieja revocada".to_owned(),
        ))
    });
    let gate = Gate::new();
    c.set_gate(Some(gate.clone()));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );

    let sync = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    c.entered_detail().wait().await;
    let exclusive = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.run_exclusive(|| async {}).await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    gate.complete();

    assert_eq!(
        sync.await.unwrap().get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Stopped)
    );
    exclusive.await.unwrap();
    assert!(store.sync_errors().unwrap().is_empty());
}

#[tokio::test]
async fn network_error_is_retried_twice_with_backoff() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![
        ConnectorError::Network("timeout".to_owned()),
        ConnectorError::Network("timeout".to_owned()),
    ]);
    let clock = FakeClock::fixed();
    let result = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 1,
            skipped: 0,
        })
    );
    assert_eq!(
        clock.sleeps(),
        vec![Duration::from_secs(2), Duration::from_secs(4)]
    );
}

#[tokio::test]
async fn network_error_three_times_fails() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![
        ConnectorError::Network("timeout".to_owned()),
        ConnectorError::Network("timeout".to_owned()),
        ConnectorError::Network("timeout".to_owned()),
    ]);
    let clock = FakeClock::fixed();
    let result = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert!(matches!(
        result.get(&Platform::RetroAchievements),
        Some(PlatformSyncResult::Failed(ConnectorError::Network(_)))
    ));
    assert_eq!(
        clock.sleeps(),
        vec![Duration::from_secs(2), Duration::from_secs(4)]
    );
}

#[tokio::test]
async fn sync_error_persistence_failure_does_not_stop_other_platforms() {
    let faulty = FaultyStore::new(new_store());
    faulty.fail_set_sync_error(true);
    let bad = FakeConnector::new(Platform::Psn, Vec::new());
    bad.set_profile_error(Some(ConnectorError::Network("x".to_owned())));
    let good = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    let result = make_engine(
        Arc::clone(&faulty) as _,
        vec![bad, good],
        FakeClock::fixed(),
    )
    .sync_all()
    .await;
    assert!(matches!(
        result.get(&Platform::Psn),
        Some(PlatformSyncResult::Failed(_))
    ));
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
}

#[tokio::test]
async fn run_snapshot_tracks_phases_across_two_platforms() {
    let store = Arc::new(new_store());
    let engine_slot: Arc<OnceLock<Weak<SyncEngine>>> = Arc::new(OnceLock::new());
    let observed: Arc<Mutex<Vec<(Platform, PlatformRunProgress)>>> =
        Arc::new(Mutex::new(Vec::new()));
    let psn_initial_phases: Arc<Mutex<Vec<Option<SyncPhase>>>> = Arc::new(Mutex::new(Vec::new()));

    struct ObservingConnector {
        platform: Platform,
        game_summaries: Vec<GameSummary>,
        engine: Arc<OnceLock<Weak<SyncEngine>>>,
        observed: Arc<Mutex<Vec<(Platform, PlatformRunProgress)>>>,
        psn_initial_phases: Arc<Mutex<Vec<Option<SyncPhase>>>>,
    }

    #[async_trait]
    impl PlatformConnector for ObservingConnector {
        fn platform(&self) -> Platform {
            self.platform
        }

        async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
            let engine = self.engine.get().unwrap().upgrade().unwrap();
            let snap = engine.run_snapshot();
            self.observed
                .lock()
                .unwrap()
                .push((self.platform, snap.platform(self.platform).unwrap().clone()));
            if self.platform == Platform::RetroAchievements {
                self.psn_initial_phases
                    .lock()
                    .unwrap()
                    .push(snap.platform(Platform::Psn).map(|p| p.phase));
            }
            assert_eq!(snap.active_platform, Some(self.platform));
            assert!(snap.running);
            Ok(Account {
                platform: self.platform,
                external_id: "u".to_owned(),
                username: "user".to_owned(),
                avatar_url: None,
                native_stats: BTreeMap::new(),
            })
        }

        async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
            let engine = self.engine.get().unwrap().upgrade().unwrap();
            let snap = engine.run_snapshot();
            self.observed
                .lock()
                .unwrap()
                .push((self.platform, snap.platform(self.platform).unwrap().clone()));
            Ok(self.game_summaries.clone())
        }

        async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError> {
            let engine = self.engine.get().unwrap().upgrade().unwrap();
            let snap = engine.run_snapshot();
            self.observed
                .lock()
                .unwrap()
                .push((self.platform, snap.platform(self.platform).unwrap().clone()));
            let g = self
                .game_summaries
                .iter()
                .find(|s| s.game.key == *game)
                .unwrap()
                .game
                .clone();
            Ok(GameDetail {
                group_awards: Default::default(),
                metadata: None,
                game: g,
                groups: Vec::new(),
                achievements: Vec::new(),
                unlocks: Vec::new(),
            })
        }
    }

    let ra: Arc<dyn PlatformConnector> = Arc::new(ObservingConnector {
        platform: Platform::RetroAchievements,
        game_summaries: default_summaries(Platform::RetroAchievements, 2),
        engine: Arc::clone(&engine_slot),
        observed: Arc::clone(&observed),
        psn_initial_phases: Arc::clone(&psn_initial_phases),
    });
    let psn: Arc<dyn PlatformConnector> = Arc::new(ObservingConnector {
        platform: Platform::Psn,
        game_summaries: default_summaries(Platform::Psn, 1),
        engine: Arc::clone(&engine_slot),
        observed: Arc::clone(&observed),
        psn_initial_phases: Arc::clone(&psn_initial_phases),
    });

    let e = make_engine(Arc::clone(&store) as _, vec![ra, psn], FakeClock::fixed());
    let _ = engine_slot.set(Arc::downgrade(&e));

    e.sync_all().await;

    // Mientras RA está en PROFILE, PSN ya existe en el snapshot en PENDING.
    assert_eq!(
        *psn_initial_phases.lock().unwrap(),
        vec![Some(SyncPhase::Pending)]
    );

    let all_observed = observed.lock().unwrap();
    let ra_phases: Vec<&PlatformRunProgress> = all_observed
        .iter()
        .filter(|(p, _)| *p == Platform::RetroAchievements)
        .map(|(_, progress)| progress)
        .collect();
    assert_eq!(
        ra_phases.iter().map(|p| p.phase).collect::<Vec<_>>(),
        vec![
            SyncPhase::Profile,
            SyncPhase::Games,
            SyncPhase::Details,
            SyncPhase::Details,
        ]
    );
    assert_eq!(ra_phases[2].done, 0);
    assert_eq!(ra_phases[2].total, 2);
    assert_eq!(ra_phases[3].done, 1);
    assert_eq!(ra_phases[3].games_updated, 1);

    let psn_phases: Vec<&PlatformRunProgress> = all_observed
        .iter()
        .filter(|(p, _)| *p == Platform::Psn)
        .map(|(_, progress)| progress)
        .collect();
    assert_eq!(
        psn_phases.iter().map(|p| p.phase).collect::<Vec<_>>(),
        vec![SyncPhase::Profile, SyncPhase::Games, SyncPhase::Details]
    );
    assert_eq!(psn_phases[2].done, 0);
    assert_eq!(psn_phases[2].total, 1);

    let final_snap = e.run_snapshot();
    assert!(!final_snap.running);
    assert_eq!(final_snap.active_platform, None);
    assert_eq!(
        final_snap
            .platforms
            .iter()
            .map(|p| p.platform)
            .collect::<Vec<_>>(),
        vec![Platform::RetroAchievements, Platform::Psn]
    );
    assert_eq!(
        final_snap.platform(Platform::RetroAchievements),
        Some(&PlatformRunProgress {
            platform: Platform::RetroAchievements,
            phase: SyncPhase::Done,
            done: 2,
            total: 2,
            games_updated: 2,
            skipped: 0,
            error: None,
        })
    );
    assert_eq!(
        final_snap.platform(Platform::Psn),
        Some(&PlatformRunProgress {
            platform: Platform::Psn,
            phase: SyncPhase::Done,
            done: 1,
            total: 1,
            games_updated: 1,
            skipped: 0,
            error: None,
        })
    );
}

#[tokio::test]
async fn run_snapshot_marks_failed_platform_while_second_completes() {
    let store = Arc::new(new_store());
    let auth_error = ConnectorError::Unauthorized("Token vencido".to_owned());
    let bad = FakeConnector::new(Platform::Psn, Vec::new());
    bad.set_profile_error(Some(auth_error.clone()));
    let good = FakeConnector::new(Platform::Steam, default_summaries(Platform::Steam, 2));
    let e = make_engine(Arc::clone(&store) as _, vec![bad, good], FakeClock::fixed());

    e.sync_all().await;

    let snap = e.run_snapshot();
    assert!(!snap.running);
    assert_eq!(snap.active_platform, None);
    let psn_snap = snap.platform(Platform::Psn).unwrap();
    assert_eq!(psn_snap.phase, SyncPhase::Failed);
    assert_eq!(psn_snap.error.as_ref(), Some(&auth_error));
    let steam_snap = snap.platform(Platform::Steam).unwrap();
    assert_eq!(steam_snap.phase, SyncPhase::Done);
    assert_eq!(steam_snap.games_updated, 2);
    assert_eq!(steam_snap.error, None);
}

#[tokio::test]
async fn run_snapshot_marks_active_and_pending_platforms_stopped_on_run_exclusive() {
    let store = Arc::new(new_store());
    let ra = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 3),
    );
    let psn = FakeConnector::new(Platform::Psn, default_summaries(Platform::Psn, 1));
    let gate = Gate::new();
    ra.set_gate(Some(gate.clone()));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&ra) as _, Arc::clone(&psn) as _],
        FakeClock::fixed(),
    );

    let sync = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.sync_all().await }
    });
    ra.entered_detail().wait().await;
    let exclusive = tokio::spawn({
        let e = Arc::clone(&e);
        async move { e.run_exclusive(|| async {}).await }
    });
    for _ in 0..10 {
        tokio::task::yield_now().await;
    }
    gate.complete();

    sync.await.unwrap();
    exclusive.await.unwrap();

    let snap = e.run_snapshot();
    assert!(!snap.running);
    assert_eq!(snap.active_platform, None);
    assert_eq!(
        snap.platform(Platform::RetroAchievements).map(|p| p.phase),
        Some(SyncPhase::Stopped)
    );
    assert_eq!(
        snap.platform(Platform::Psn).map(|p| p.phase),
        Some(SyncPhase::Stopped)
    );
    assert_eq!(
        snap.platform(Platform::RetroAchievements)
            .and_then(|p| p.error.as_ref()),
        None
    );
    assert_eq!(
        snap.platform(Platform::Psn).and_then(|p| p.error.as_ref()),
        None
    );
}

#[tokio::test]
async fn dropping_sync_all_resets_snapshot_and_releases_lock() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 2),
    );
    let gate = Gate::new();
    c.set_gate(Some(gate));
    let e = make_engine(
        Arc::clone(&store) as _,
        vec![Arc::clone(&c) as _],
        FakeClock::fixed(),
    );
    let mut sub_syncing = e.subscribe_is_syncing();
    let mut sub_snapshot = e.subscribe_run_snapshot();
    let sub_progress = e.subscribe_progress();

    {
        let mut sync_fut = Box::pin(e.sync_all());
        tokio::select! {
            _ = &mut sync_fut => panic!("sync_all should remain blocked on gate"),
            _ = c.entered_detail().wait() => {}
        }
        assert!(e.is_syncing());
        assert!(*sub_syncing.borrow_and_update());
        assert!(sub_snapshot.borrow_and_update().running);
        assert_eq!(
            *sub_progress.borrow(),
            SyncProgress {
                platform: Some(Platform::RetroAchievements),
                done: 0,
                total: 2,
            }
        );
        // Soltar el futuro cancela la sincronización y ejecuta el guardia `Drop`.
        drop(sync_fut);
    }

    assert!(!e.is_syncing());
    assert!(!*sub_syncing.borrow());
    let snap = e.run_snapshot();
    assert!(!snap.running);
    assert_eq!(snap.active_platform, None);
    assert!(!snap.art.active);
    assert_eq!(e.progress(), SyncProgress::default());

    // El cerrojo quedó libre: una sincronización posterior termina `Ok`.
    c.set_gate(None);
    let result = e.sync_all().await;
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Ok {
            games_updated: 2,
            skipped: 0,
        })
    );
}

#[tokio::test]
async fn huge_retry_after_is_capped_without_overflow() {
    let store = Arc::new(new_store());
    let c = FakeConnector::new(
        Platform::RetroAchievements,
        default_summaries(Platform::RetroAchievements, 1),
    );
    c.set_games_failures(vec![
        ConnectorError::RateLimited {
            retry_after_seconds: Some(u64::MAX),
        };
        4
    ]);
    let clock = FakeClock::fixed();
    let result = make_engine(Arc::clone(&store) as _, vec![c], Arc::clone(&clock) as _)
        .sync_all()
        .await;
    assert_eq!(
        clock.sleeps(),
        vec![
            Duration::from_secs(60),
            Duration::from_secs(60),
            Duration::from_secs(60),
        ]
    );
    assert_eq!(
        result.get(&Platform::RetroAchievements),
        Some(&PlatformSyncResult::Failed(ConnectorError::RateLimited {
            retry_after_seconds: Some(u64::MAX),
        }))
    );
}

#[test]
fn sync_all_future_is_send() {
    fn assert_send<T: Send>(_: &T) {}
    fn assert_send_sync<T: Send + Sync>() {}

    assert_send_sync::<SyncEngine>();
    let store = Arc::new(new_store());
    let e = make_engine(store, Vec::new(), FakeClock::fixed());
    let fut = e.sync_all();
    assert_send(&fut);
}
