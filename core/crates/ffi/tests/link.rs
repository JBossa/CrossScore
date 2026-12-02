//! Pruebas de integración de vinculación, desvinculación, cancelación y cierre completo en `LogrosCore`.
#![allow(clippy::unwrap_used, clippy::expect_used)]

mod common;

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Barrier};
use std::thread;
use std::time::{Duration, Instant};

use logros_app::{HttpConnectorFactory, MemorySecretStore, SecretStore as _, secret_keys};
use logros_connector_psn::PsnTokens;
use logros_ffi::{CancelToken, CoreError, LinkResult, Platform, XboxLinkStep};
use logros_http::ApiClient;
use logros_http::testing::ManualClock;

use common::{
    FakeConnectorFactory, Gate, HoldingPsnTransport, NotifyingSecretStore,
    open_test_core_with_parts,
};

#[test]
fn link_retroachievements_through_facade_returns_ok_and_saves_secrets() {
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = FakeConnectorFactory::new();
    let clock = Arc::new(ManualClock::new(1_700_010_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, factory, clock);

    let result = core
        .link_retroachievements(
            "  jugador ".to_owned(),
            " clave-ra\n".to_owned(),
            CancelToken::new(),
        )
        .unwrap();
    assert_eq!(result, LinkResult::Ok);
    assert_eq!(
        secrets.get(secret_keys::RA_USERNAME).unwrap().as_deref(),
        Some("jugador")
    );
    assert_eq!(
        secrets.get(secret_keys::RA_API_KEY).unwrap().as_deref(),
        Some("clave-ra")
    );

    assert_eq!(
        core.unlink(Platform::RetroAchievements).unwrap(),
        LinkResult::Ok
    );
    assert_eq!(secrets.get(secret_keys::RA_USERNAME).unwrap(), None);
    assert_eq!(secrets.get(secret_keys::RA_API_KEY).unwrap(), None);

    core.shutdown();
}

#[test]
fn link_steam_psn_and_xbox_through_facade_work() {
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = FakeConnectorFactory::new();
    let clock = Arc::new(ManualClock::new(1_700_011_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, factory, clock);

    assert_eq!(
        core.link_steam(
            "gordon".to_owned(),
            "steam-key".to_owned(),
            CancelToken::new(),
        )
        .unwrap(),
        LinkResult::Ok
    );
    assert_eq!(
        secrets.get(secret_keys::STEAM_ID).unwrap().as_deref(),
        Some("76561198000000000")
    );

    assert_eq!(
        core.link_psn_with_npsso("a".repeat(64), CancelToken::new())
            .unwrap(),
        LinkResult::Ok
    );
    assert!(secrets.get(secret_keys::PSN_TOKENS).unwrap().is_some());

    assert_eq!(
        core.link_psn_with_code("v3.code".to_owned(), CancelToken::new())
            .unwrap(),
        LinkResult::Ok
    );

    let step = core.start_xbox_link(CancelToken::new()).unwrap();
    assert_eq!(
        step,
        XboxLinkStep::ShowCode {
            user_code: "ABCD1234".to_owned(),
            uri: "https://www.microsoft.com/link".to_owned(),
            prefilled_uri: "https://www.microsoft.com/link?otc=ABCD1234".to_owned(),
        }
    );
    assert_eq!(
        core.finish_xbox_link(CancelToken::new()).unwrap(),
        LinkResult::Ok
    );
    assert!(secrets.get(secret_keys::XBOX_TOKENS).unwrap().is_some());

    // Entrada vacía devuelve LinkResult::Error con el texto de validación de Kotlin.
    assert!(matches!(
        core.link_retroachievements(String::new(), "k".to_owned(), CancelToken::new())
            .unwrap(),
        LinkResult::Error { message } if !message.is_empty()
    ));

    core.shutdown();
}

#[test]
fn finish_xbox_link_can_be_cancelled() {
    let secrets = Arc::new(MemorySecretStore::new());
    let factory = FakeConnectorFactory::new();
    let entered = Gate::new();
    let never_released = Gate::new();
    factory
        .xbox_auth_fake()
        .set_await_tokens_gate(entered.clone(), never_released);

    let clock = Arc::new(ManualClock::new(1_700_012_000_000));
    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, factory, clock);

    let step = core.start_xbox_link(CancelToken::new()).unwrap();
    assert!(matches!(step, XboxLinkStep::ShowCode { .. }));

    let token = CancelToken::new();
    let cancel_token = Arc::clone(&token);
    let cancel_thread = thread::spawn(move || {
        assert!(
            entered.wait_blocking(Duration::from_secs(5)),
            "finish_xbox_link debió llegar a await_tokens"
        );
        cancel_token.cancel();
    });

    let err = core
        .finish_xbox_link(Arc::clone(&token))
        .expect_err("cancelar finish_xbox_link debió devolver Err(Cancelled)");
    assert_eq!(err, CoreError::Cancelled);
    cancel_thread.join().unwrap();
    assert_eq!(secrets.get(secret_keys::XBOX_TOKENS).unwrap(), None);
    assert!(core.accounts().is_ok());

    core.shutdown();
}

#[test]
fn shutdown_waits_for_running_work_and_later_calls_fail_with_closed() {
    let tokens_saved = Gate::new();
    let secrets = NotifyingSecretStore::new(secret_keys::PSN_TOKENS, tokens_saved);
    let expired = PsnTokens {
        access_token: "OLD-ACCESS".to_owned(),
        access_expires_at: 999_999,
        refresh_token: "OLD-REFRESH".to_owned(),
        refresh_expires_at: 99_000_000,
    };
    secrets.seed(secret_keys::PSN_TOKENS, &expired.to_json());

    let token_started = Gate::new();
    let release_token = Gate::new();
    let transport = HoldingPsnTransport::new(token_started.clone(), release_token.clone());
    let clock = Arc::new(ManualClock::new(1_000_000));
    let factory = Arc::new(HttpConnectorFactory::new(
        ApiClient::new(transport),
        Arc::clone(&clock) as _,
    ));

    let (_dir, core, _listener) =
        open_test_core_with_parts(Arc::clone(&secrets) as _, factory, clock);

    // Arrancamos una sincronización que dispara una renovación de PSN (tarea separada en el runtime).
    let sync_core = Arc::clone(&core);
    let sync_thread = thread::spawn(move || sync_core.sync_all(CancelToken::new()));
    assert!(
        token_started.wait_blocking(Duration::from_secs(5)),
        "debió empezar la renovación de tokens de PSN"
    );

    // Iniciamos `shutdown` mientras la renovación sigue en curso.
    let shutdown_done = Arc::new(AtomicBool::new(false));
    let shutdown_core = Arc::clone(&core);
    let shutdown_done_flag = Arc::clone(&shutdown_done);
    let shutdown_thread = thread::spawn(move || {
        shutdown_core.shutdown();
        shutdown_done_flag.store(true, Ordering::Release);
    });

    // `shutdown` marca el core como cerrado de inmediato y cancela el `sync_all` en curso.
    let sync_result = sync_thread
        .join()
        .expect("sync_all no debió entrar en pánico");
    assert_eq!(sync_result, Err(CoreError::Cancelled));

    // Una llamada nueva mientras `shutdown` espera ya debe fallar con `Closed` sin tocar el runtime.
    let deadline = Instant::now() + Duration::from_secs(5);
    while core.sync_state() != Err(CoreError::Closed) {
        assert!(Instant::now() < deadline, "el core debió marcarse cerrado");
        thread::sleep(Duration::from_millis(10));
    }
    assert!(
        !shutdown_done.load(Ordering::Acquire),
        "shutdown debe esperar a que termine la renovación en curso antes de apagar el runtime"
    );

    // Al soltar la respuesta de renovación, la tarea guarda los tokens y `shutdown` termina.
    release_token.open();
    shutdown_thread
        .join()
        .expect("shutdown no debió entrar en pánico");
    assert!(shutdown_done.load(Ordering::Acquire));

    let rotated = PsnTokens::from_json(
        &secrets
            .get(secret_keys::PSN_TOKENS)
            .unwrap()
            .expect("deben quedar guardados los tokens rotados antes de cerrar"),
    )
    .unwrap();
    assert_eq!(rotated.refresh_token, "REFRESH-TOKEN-1");

    // Toda llamada posterior debe devolver `Closed` sin pánico.
    assert_eq!(core.sync_state(), Err(CoreError::Closed));
    assert_eq!(core.sync_all(CancelToken::new()), Err(CoreError::Closed));
    assert_eq!(
        core.sync_art_only(Some(5), CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.link_retroachievements("u".to_owned(), "k".to_owned(), CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.link_steam("p".to_owned(), "k".to_owned(), CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.link_psn_with_npsso("x".to_owned(), CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.link_psn_with_code("c".to_owned(), CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.start_xbox_link(CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(
        core.finish_xbox_link(CancelToken::new()),
        Err(CoreError::Closed)
    );
    assert_eq!(core.unlink(Platform::Psn), Err(CoreError::Closed));
}

#[test]
fn concurrent_run_cancellable_and_shutdown_never_panics() {
    for _ in 0..8 {
        let secrets = Arc::new(MemorySecretStore::new());
        let factory = FakeConnectorFactory::new();
        let clock = Arc::new(ManualClock::new(1_700_013_000_000));
        let (_dir, core, _listener) = open_test_core_with_parts(secrets, factory, clock);

        let barrier = Arc::new(Barrier::new(2));
        let core_a = Arc::clone(&core);
        let barrier_a = Arc::clone(&barrier);
        let t_call = thread::spawn(move || {
            barrier_a.wait();
            core_a.sync_all(CancelToken::new())
        });

        let core_b = Arc::clone(&core);
        let barrier_b = Arc::clone(&barrier);
        let t_shutdown = thread::spawn(move || {
            barrier_b.wait();
            core_b.shutdown();
        });

        let call_res = t_call.join().expect("sync_all no debe entrar en pánico");
        t_shutdown
            .join()
            .expect("shutdown no debe entrar en pánico");

        // Puede haber terminado antes del cierre (`Ok`), haberse cancelado durante el cierre
        // (`Err(Cancelled)`) o haber entrado tras el cierre (`Err(Closed)`).
        assert!(
            matches!(
                call_res,
                Ok(_) | Err(CoreError::Cancelled | CoreError::Closed)
            ),
            "resultado inesperado ante shutdown concurrente: {call_res:?}"
        );
        assert_eq!(core.sync_all(CancelToken::new()), Err(CoreError::Closed));
    }
}
