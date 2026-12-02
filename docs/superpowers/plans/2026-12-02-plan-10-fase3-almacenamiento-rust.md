# Plan 10 — Fase 3: almacenamiento SQLite en Rust (`logros-store`)

**Goal:** Portar a Rust el almacenamiento local sobre SQLite (`logros-store`): esquema compatible con la app Kotlin actual (versión 6), migraciones desde `1.db` … `5.db`, reconstrucción de bases heredadas sin versionado (`user_version = 0` con tablas), repositorio de logros/juegos/cuentas/actividad/estadísticas/instantáneas, repositorio de arte (`game_art`) y sistema de avisos de cambio (`ChangeTopic` / `ChangeHub`).

**Architecture:** `logros-store` envuelve una conexión `rusqlite::Connection` (con SQLite incluido vía feature `bundled`) dentro de `Arc<StoreInner>` protegido por `std::sync::Mutex` para ofrecer un `Store` clonable, `Send + Sync` y síncrono. Todas las consultas SQL conservan las restricciones de compatibilidad (sin `UPSERT` `ON CONFLICT … DO UPDATE`; se usa `INSERT OR REPLACE` e `INSERT OR IGNORE` + `UPDATE`). Tras confirmar cada transacción (y ya liberado el cerrojo de la BD, evitando interbloqueos), `Store` publica los temas modificados (`ChangeTopic`) a través de `ChangeHub`, tanto para suscriptores asíncronos (`tokio::sync::broadcast`) como para listeners síncronos (pensados para `CoreListener` en la fase 5).

**Tech Stack:** Rust 1.100 (edición 2024); `rusqlite` (`bundled`), `serde_json`, `chrono`, `thiserror`, `tokio` (`sync`); dev-dependencies: `tempfile`, `tokio` (`macros`, `rt`).

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 3 de §8; §3 restricciones e invariantes; §6.1 avisos de cambio; §6.3 BD y continuidad de datos; §7 snapshots `1.db` … `6.db`). Lista de paridad: `docs/paridad-core-rust.md`.

## Global Constraints

- Fuente de verdad del comportamiento: `apps/android/shared/data/src/commonMain/sqldelight/dev/logros/data/db/{Logros.sq,1..5.sqm}`, `DriverFactory.kt`, `AchievementRepository.kt`, `SqlAchievementRepository.kt`, `GameArtRepository.kt`, `ArtStatus.kt` y las 5 suites de pruebas de fase 3.
- Dependencias estrictas según §5: `logros-model` ← `logros-store` (`logros-store` no depende de `logros-metrics` ni de `uniffi`). El tipo de valor `Progress` vive en `logros-model` para que lo compartan `store`, `metrics` y `sync`.
- Compatibilidad binaria y de esquema con bases de datos reales de la app Kotlin: mismo `PRAGMA user_version = 6`, mismos nombres de tabla/columna/índice, mismos nombres de enum en texto (`PSN`, `STEAM`, `RETROACHIEVEMENTS`, `XBOX`, `PLATINUM`…, `BEATEN_SOFTCORE`…, `UNAUTHORIZED`…), timestamps en milisegundos UTC, `UNKNOWN_UNLOCK_TIME = 0`, `native_stats` en JSON `{clave: valor}`.
- Los avisos de cambio se emiten siempre **después** de `commit()` y **fuera** del `Mutex<Connection>` para que cualquier listener pueda consultar la BD inmediatamente sin deadlock y viendo los datos ya confirmados. Si una operación no modifica datos (p. ej. `save_profile_snapshot_if_changed` sin cambio o lista vacía en `save_game_summaries`), no se emite aviso.
- Snapshots de esquema (`1.db` … `6.db`): se **copian** (no se mueven) a `core/fixtures/db/`.
- Lints del workspace intactos (`unwrap_used`/`expect_used` denegados fuera de pruebas; `#![forbid(unsafe_code)]`).
- Cada tarea termina con `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings` y `cargo fmt --check` en verde (desde `core/`).
- Commits en español, sin líneas de atribución. Sin `push`.

## Review Focus

1. **Continuidad de datos reales:** abrir cada snapshot real (`1.db` … `6.db`) con datos de prueba migrando hasta v6 sin pérdida de filas y verificando paridad de tablas, columnas e índices.
2. **Invariantes de datos:** `UNKNOWN_UNLOCK_TIME` (`0`) nunca entra en actividad reciente, `unlock_times_since`, ni en `MIN`/`MAX` de `game_list`, pero sí entra en `unlock_stats` y se cuenta en `unlocks_undated`. Los metadatos nulos en resumen/detalle nunca borran valores ya conocidos (`COALESCE`).
3. **Avisos de cambio sin interbloqueo:** los listeners síncronos pueden volver a consultar `Store` dentro del propio callback sin deadlock, y las transacciones fallidas o no-op no emiten notificaciones.
4. **Compilación cruzada de SQLite (`bundled`) en Android y Windows:** `rusqlite` compila C con `cc`; verificar `:core-bindings:testDebugUnitTest :androidApp:assembleDebug` (NDK `arm64-v8a` y `x86_64`) y `dotnet test apps/windows/Logros.slnx -p:Platform=x64`.

---

### Task 1: Fixtures de BD, `Progress` en `logros-model` y dependencias del workspace

- Copy: `apps/android/shared/data/src/commonMain/sqldelight/databases/{1..6}.db` → `core/fixtures/db/`
- Modify: `core/crates/model/src/{game.rs,lib.rs}` (añadir `Progress { earned, total }` y `percent()`)
- Modify: `core/crates/model/tests/modelo.rs` (pruebas de `Progress`)
- Modify: `core/Cargo.toml` (`rusqlite` con `bundled`, `tempfile`) y `core/crates/store/Cargo.toml`

### Task 2: Esquema, migraciones, apertura de BD y avisos de cambio

- Create: `core/crates/store/src/{error.rs,schema.rs,notify.rs,types.rs,store.rs}`
- Apertura versionada (`PRAGMA user_version`), recreación de bases heredadas (`user_version = 0` con tablas, limpiando `-journal`, `-wal`, `-shm`), migraciones atómicas v1→v2→v3→v4→v5→v6, rechazo de versiones futuras (`UnsupportedSchemaVersion`), `ChangeTopic` y `ChangeHub` (listeners síncronos + suscripción broadcast).
- Tests: `core/crates/store/tests/migrations.rs` (las 4 pruebas de `DesktopDriverTest.kt` + migraciones desde `2.db`, `3.db`, `4.db`, `5.db`, `6.db` + versión futura + avisos de cambio).

### Task 3: Repositorio de logros, actividad, estadísticas, instantáneas y arte

- Create: `core/crates/store/src/{repo.rs,art.rs}` y exportaciones en `core/crates/store/src/lib.rs`.
- Port completo de `SqlAchievementRepository` y `SqlGameArtRepository` con consultas SQL idénticas a `Logros.sq`, limpieza de espacios en títulos, dedup de `ProfileSnapshot` con tolerancia `0.05 - 1e-9` y reglas de reintento de arte (`ART_RETRY_NOT_FOUND = 30d`, `ART_RETRY_FAILED = 1d`).
- Tests:
  - `core/crates/store/tests/repository.rs` (las 37 pruebas de `SqlAchievementRepositoryTest.kt` + pruebas de avisos de cambio)
  - `core/crates/store/tests/activity.rs` (las 3 pruebas de `ActivityQueriesTest.kt`)
  - `core/crates/store/tests/stats.rs` (las 3 pruebas de almacenamiento de `StatsQueriesTest.kt`; la 4.ª usa `SyncEngine` y se anota para la fase 4 en `logros-sync`)
  - `core/crates/store/tests/art.rs` (las 9 pruebas de `SqlGameArtRepositoryTest.kt`)

### Task 4: Cierre de la fase — verificación en todas las plataformas y paridad

- `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings`, `cargo fmt --check`
- Android: `./gradlew :core-bindings:testDebugUnitTest :androidApp:assembleDebug`
- Windows: `dotnet test --solution apps/windows/Logros.slnx -p:Platform=x64`
- Actualizar `docs/paridad-core-rust.md` y `README.md` (fase 3 de 8).
