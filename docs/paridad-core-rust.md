# Paridad del core Kotlin → Rust

Lista viva que exige el diseño (`docs/superpowers/specs/2026-12-01-core-rust-design.md`, §7): cada suite de pruebas del core Kotlin y dónde queda en Rust. Cada fase la actualiza. Un módulo Kotlin solo se borra (fase 5) cuando todas sus filas están en **Portada** o **Sustituida**.

Estados: **Pendiente** · **Portada** (mismas comprobaciones en Rust) · **Sustituida** (la cubre otra prueba de Rust, indicada) · **No aplica** (con motivo).

Rutas Kotlin relativas a `apps/android/shared/`.

## core

| Suite Kotlin | Pruebas | Fase | Destino Rust | Estado |
|---|---:|---|---|---|
| `core/…/model/ModelTest.kt` | 2 | 1 | `core/crates/model/tests/modelo.rs` | Portada |
| `core/…/connector/ConnectorErrorTest.kt` | 1 | 2 | `core/crates/http/tests/api_http.rs` | Portada |
| `core/…/metrics/DurationFormatTest.kt` | 5 | 4 | `core/crates/metrics/tests/duration_format.rs` | Portada |
| `core/…/metrics/MetricsTest.kt` | 10 | 4 | `core/crates/metrics/tests/metrics.rs` | Portada |
| `core/…/metrics/PsnLevelTest.kt` | 8 | 4 | `core/crates/metrics/tests/psn_level.rs` | Portada |
| `core/…/metrics/StatsTest.kt` | 9 | 4 | `core/crates/metrics/tests/stats.rs` | Portada |

## connectors

| Suite Kotlin | Pruebas | Fase | Destino Rust | Estado |
|---|---:|---|---|---|
| `connectors/common/…/ApiHttpTest.kt` | 7 | 2 | `core/crates/http/tests/api_http.rs` | Portada |
| `connectors/retroachievements/…/RetroAchievementsConnectorTest.kt` | 24 | 2 | `core/crates/connectors/retroachievements/tests/connector.rs`, `core/crates/connectors/retroachievements/src/mapper.rs` | Portada |
| `connectors/retroachievements/…/RaApiMessagesTest.kt` | 1 | 2 | `core/crates/connectors/retroachievements/src/api.rs` | Portada |
| `connectors/steam/…/SteamGamesTest.kt` | 17 | 2 | `core/crates/connectors/steam/tests/games.rs` | Portada |
| `connectors/steam/…/SteamProfileTest.kt` | 10 | 2 | `core/crates/connectors/steam/tests/profile.rs` | Portada |
| `connectors/psn/…/PsnAuthTest.kt` | 10 | 2 | `core/crates/connectors/psn/tests/auth.rs` | Portada |
| `connectors/psn/…/PsnGamesTest.kt` | 13 | 2 | `core/crates/connectors/psn/tests/games.rs` | Portada |
| `connectors/psn/…/PsnProfileTest.kt` | 12 | 2 | `core/crates/connectors/psn/tests/profile.rs` | Portada |
| `connectors/xbox/…/XboxAuthTest.kt` | 18 | 2 | `core/crates/connectors/xbox/tests/auth.rs` | Portada |
| `connectors/xbox/…/XboxGamesTest.kt` | 14 | 2 | `core/crates/connectors/xbox/tests/games.rs`, `core/crates/connectors/xbox/src/mapper.rs` | Portada |
| `connectors/xbox/…/XboxProfileTest.kt` | 16 | 2 | `core/crates/connectors/xbox/tests/profile.rs` | Portada (una prueba **Sustituida**, ver nota) |
| `connectors/steamgriddb/…/SteamGridDbApiTest.kt` | 15 | 2 | `core/crates/connectors/steamgriddb/tests/api.rs` | Portada |
| `connectors/steamgriddb/…/SteamGridDbArtSourceTest.kt` | 9 | 2 | `core/crates/connectors/steamgriddb/tests/art_source.rs` | Portada |
| `connectors/steamgriddb/…/TitleCleanerTest.kt` | 1 | 2 | `core/crates/connectors/steamgriddb/tests/title_cleaner.rs` | Portada |

## Diferencias de la fase 2

- En Xbox, `cancellationWhileSavingIsNotTurnedIntoUnauthorized` queda **Sustituida** por `dropping_the_call_during_renew_still_saves_tokens`. El equivalente en Rust a cancelar la llamada con `CancellationException` es descartar el `Future`. La renovación continúa en la tarea iniciada con `tokio::spawn` y guarda los tokens. PSN tiene la misma prueba adicional en su suite de perfil.
- En PSN y Xbox, `retriesOnceOn401` se portó como `retries_once_on_401`. En Xbox, `retryOn401RefreshesAccessWhenExpired` se portó como `retry_on_401_refreshes_access_when_expired`. Estos nombres Rust añaden un guion bajo antes de `401`.
- Si Microsoft devuelve un `error` desconocido durante el sondeo del código de dispositivo, Rust devuelve `ConnectorError::Unexpected` con solo el estado HTTP como detalle. Kotlin añade el código de error. La diferencia es deliberada para excluir de los mensajes los datos devueltos por el servidor.

## data

| Suite Kotlin | Pruebas | Fase | Destino Rust | Estado |
|---|---:|---|---|---|
| `data/…/repo/SqlAchievementRepositoryTest.kt` | 37 | 3 | `core/crates/store/tests/repository.rs` | Portada |
| `data/…/repo/ActivityQueriesTest.kt` | 3 | 3 | `core/crates/store/tests/activity.rs` | Portada |
| `data/…/repo/StatsQueriesTest.kt` | 4 | 3 / 4 | `core/crates/store/tests/stats.rs` (3 de almacenamiento) · `core/crates/sync/tests/profile_snapshot.rs` (1 de `SyncEngine`) | Portada |
| `data/…/art/SqlGameArtRepositoryTest.kt` | 9 | 3 | `core/crates/store/tests/art.rs` | Portada |
| `data/…/db/DesktopDriverTest.kt` | 4 | 3 | `core/crates/store/tests/migrations.rs` | Portada |
| `data/…/settings/SqlSettingsStoreTest.kt` | 2 | 4 | `core/crates/store/tests/settings.rs` | Portada |
| `data/…/settings/UserPreferencesRepositoryTest.kt` | 4 | 4 | `core/crates/store/tests/settings.rs` | Portada |
| `data/…/sync/SyncEngineTest.kt` | 31 | 4 | `core/crates/sync/tests/engine.rs` | Portada (algunas traducidas, ver nota) |
| `data/…/sync/SyncEngineArtTest.kt` | 14 | 4 | `core/crates/sync/tests/engine_art.rs` | Portada (una prueba **Sustituida**, ver nota) |
| `data/…/secrets/DpapiSecretStoreTest.kt` | 6 | 6 | `apps/windows` (almacén DPAPI en C#, mismo formato de archivo) | Pendiente |

## Diferencias de la fase 3

- En `StatsQueriesTest.kt`, las 3 pruebas de consultas, instantáneas y migración v5→v6 quedaron portadas en `core/crates/store/tests/stats.rs`. La prueba restante (`syncEngineSavesProfileSnapshotWithoutDuplicatesWhenUnchanged`) ejecuta `SyncEngine.syncAll()` y queda pendiente para la fase 4 (`logros-sync`).
- La reconstrucción de bases heredadas (`user_version = 0` con tablas) y las migraciones `1.db`…`5.db` → v6 se ejecutan dentro de una transacción `IMMEDIATE`, serializando aperturas concurrentes y evitando modificar archivos con `user_version` futuro antes de devolver `StoreError::UnsupportedSchemaVersion`.
- Si un entero leído de SQLite (p. ej. una suma de puntos) desborda `i32`, Rust devuelve `StoreError::InvalidInteger` en lugar de truncar silenciosamente como `Long.toInt()` en Kotlin.
- `Progress` vive en `logros-model` para que `logros-store` y `logros-metrics` lo compartan sin crear dependencia entre ellos (spec §5).

## Diferencias de la fase 4

- **Excepciones que Rust no tiene.** En Kotlin un conector puede lanzar cualquier excepción; en Rust un `PlatformConnector` o un `ArtSource` solo devuelve `ConnectorError`. Las pruebas que lanzaban una excepción ajena se traducen inyectando un `StoreError` en el mismo punto mediante un envoltorio de `Store` (`FaultyStore` en `core/crates/sync/tests/common/mod.rs`):
  - `nonConnectorExceptionInOneGameIsSkipped`: falla `save_game_detail` del juego → se omite y cuenta en `skipped`.
  - `unexpectedExceptionMessageIsNotLeaked`: falla `upsert_account` con un texto que contiene `key=SECRET` → `Failed(Unexpected("StoreError"))` y ningún error guardado contiene `SECRET`. Kotlin usaba el nombre de la clase de la excepción; Rust usa siempre `"StoreError"` y nunca el texto del error.
  - `isSyncingResetsAfterConnectorThrowsAndAfterCancellation` (primera parte): falla `upsert_account` con `"x"` → `is_syncing()` vuelve a `false`.
  - `syncErrorPersistenceFailureDoesNotStopOtherPlatforms`: falla `set_sync_error`, igual que en Kotlin.
- En `SyncEngineArtTest.kt`, `anyOtherExceptionIsAPoisonedGame` queda **Sustituida** por `one_poisoned_game_is_marked_and_the_rest_continue` (`Unexpected` es el único error «de juego» posible). Se añadió `art_repo_save_failure_ends_phase_quietly`: un fallo al guardar el arte termina la fase sin marcar juegos.
- **Cancelación = soltar el futuro.** `cancelAndJoin` de Kotlin se porta como `JoinHandle::abort()` o soltando el futuro de `sync_all` / `sync_art_only`. Un guardia con `Drop` restablece `is_syncing`, `run_snapshot` (`running`, `active_platform`, `art.active`) y `progress` antes de liberar el mutex. `run_exclusive` descuenta su petición de parada también si su futuro se suelta. Lo prueban `dropping_sync_all_resets_snapshot_and_releases_lock` y `dropping_sync_art_only_resets_snapshot_and_releases_lock`. La prueba `assertFailsWith` de `runExclusiveWhenIdleRunsAndLaterSyncsAreNotStopped` se porta como un `Err` devuelto por el bloque más un futuro soltado.
- `SyncRunSnapshot.platforms` es un `Vec` en el orden de los conectores (equivale al `LinkedHashMap` de Kotlin); `platform(p)` busca una entrada. `psn_trophies` y `ra_awards` del informe de estadísticas son `BTreeMap` (orden del enum, no de inserción); la igualdad no cambia.
- `build_stats_report` recibe la zona horaria como `&impl chrono::TimeZone`; la prueba `non_utc_zone_buckets_by_local_month_and_day` cubre una zona `UTC−5`.
- `put_setting` avisa `ChangeTopic::Settings` cuando SQLite cuenta filas cambiadas: borrar una clave inexistente no avisa, pero reescribir el mismo valor sí (`INSERT OR REPLACE`; `ON CONFLICT … DO UPDATE` está prohibido por la API 29).

## Notas para las fases siguientes

- Desde la fase 2, `to_string()` de `ConnectorError::Unauthorized` y `ConnectorError::Unexpected` devuelve el texto interno tal cual, igual que `e.message` en Kotlin. `SyncEngine` solo guarda el texto de `Unauthorized` como error de sincronización para que la interfaz lo muestre; el texto de `Unexpected` nunca se guarda.
- En las fases 4 y 5, la fachada FFI debe llamar a los conectores dentro de un runtime de Tokio. La fachada de la fase 5 debe crear un runtime **multihilo** con `new_multi_thread().enable_all()` que viva tanto como `LogrosCore`. PSN y Xbox usan `tokio::spawn` al renovar tokens y esta función entra en pánico fuera del runtime. `reqwest` y `SystemClock::sleep` requieren los controladores de E/S y tiempo.
- Al cerrar `LogrosCore`, la fachada debe esperar las renovaciones en curso con el runtime activo y prever el tiempo de petición (~30 s). Después debe apagar el runtime con `shutdown_timeout` (~30 s). Tokio cancela las tareas asíncronas pendientes al iniciar el apagado.
- El plan de la fase 5 debe incluir una prueba que, a través de la fachada real, inicie una sincronización con `block_on`, la suelte mediante `cancel_sync` durante una renovación y verifique que los tokens rotados quedan guardados.
- Las funciones compartidas que reproducen el comportamiento JSON de kotlinx.serialization están en `logros-http::json`.
- La fachada de la fase 5 crea `SyncEngine` con `Store` (implementa `SyncRepository`, `ArtRepository` y `SettingsWriter`) y una implementación de `SyncSources` que construye los conectores y la fuente de SteamGridDB a partir del `SecretStore`. `SyncSources::art_source` es obligatorio a propósito.
- `cancel_sync()` debe abortar la tarea que ejecuta `sync_all` (soltar el futuro). `subscribe_run_snapshot()` se reenvía a `CoreListener.on_sync_progress`; `subscribe_is_syncing()` sirve para el indicador global.
- La zona horaria de las estadísticas la da la plataforma (identificador IANA); la fachada elige cómo convertirla a un `chrono::TimeZone`.
- `SyncEngine` llama a `Store` (SQLite síncrono bajo un `std::sync::Mutex`) dentro de código asíncrono. Con el runtime multihilo de la fase 5 esto ocupa un hilo trabajador mientras dura cada consulta; valorar `spawn_blocking` o `block_in_place` si se nota.
- Todas las pruebas del motor corren en el runtime `current_thread` (el workspace no activa `rt-multi-thread`). El orden «restablecer estado y después liberar el mutex» de los guardias es correcto, pero ninguna prueba fallaría si se invirtiera; la fase 5 debería añadir una prueba multihilo a través de la fachada. Tampoco hay prueba de la ruta de pánico dentro de `run_exclusive`.
- Las pruebas de concurrencia de `logros-sync` usan bucles de `tokio::task::yield_now()` (10 iteraciones) que dependen del planificador `current_thread`; si se pasan a `multi_thread`, hay que sustituirlos por sincronización explícita.
- Al reenviar `subscribe_run_snapshot` a `CoreListener.on_sync_progress`, la fachada debe clonar y soltar el `watch::Ref` (`borrow_and_update().clone()`) antes de llamar al callback extranjero; mantener el préstamo bloquea `send_modify` del motor.
- Un pánico dentro de la tarea de `sync_all` llega como `JoinError`; la fachada debe reportarlo como error, no abortar. El guardia deja el estado coherente.
- `sync_art_only(Option<usize>)` no se puede exportar tal cual con UniFFI (no hay `usize`); la fachada debe convertir, p. ej. desde `Option<u32>`.

