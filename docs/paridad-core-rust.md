# Paridad del core Kotlin → Rust

Lista viva que exige el diseño (`docs/superpowers/specs/2026-12-01-core-rust-design.md`, §7): cada suite de pruebas del core Kotlin y dónde queda en Rust. Cada fase la actualiza. Un módulo Kotlin solo se borra (fase 5) cuando todas sus filas están en **Portada** o **Sustituida**.

En la fase 5 se borraron los módulos `shared/core`, `shared/data` y `shared/connectors` al pasar Android y la interfaz Compose al core en Rust, con todas sus filas de lógica en **Portada** o **Sustituida**. `DpapiSecretStoreTest.kt` pasó temporalmente a `core-bindings/src/desktopTest/`, se portó a C# en la fase 6 y se borró de Kotlin en la fase 7.

Estados: **Pendiente** · **Portada** (comprobaciones equivalentes en Rust o C#) · **Sustituida** (la cubre otra prueba, indicada) · **No aplica** (con motivo).

Rutas Kotlin relativas a `apps/android/shared/` (salvo indicación explícita).

## core *(módulo borrado en la fase 5)*

| Suite Kotlin | Pruebas | Fase | Destino Rust | Estado |
|---|---:|---|---|---|
| `core/…/model/ModelTest.kt` | 2 | 1 | `core/crates/model/tests/modelo.rs` | Portada |
| `core/…/connector/ConnectorErrorTest.kt` | 1 | 2 | `core/crates/http/tests/api_http.rs` | Portada |
| `core/…/metrics/DurationFormatTest.kt` | 5 | 4 | `core/crates/metrics/tests/duration_format.rs` | Portada |
| `core/…/metrics/MetricsTest.kt` | 10 | 4 | `core/crates/metrics/tests/metrics.rs` | Portada |
| `core/…/metrics/PsnLevelTest.kt` | 8 | 4 | `core/crates/metrics/tests/psn_level.rs` | Portada |
| `core/…/metrics/StatsTest.kt` | 9 | 4 | `core/crates/metrics/tests/stats.rs` | Portada |

## connectors *(módulo borrado en la fase 5)*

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

## data *(módulo borrado en la fase 5)*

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
| `data/…/secrets/DpapiSecretStoreTest.kt` *(después en `core-bindings/src/desktopTest/`)* | 6 | 6 | `apps/windows/tests/Logros.Core.Tests/DpapiSecretStoreTests.cs` | **Portada**. La copia Kotlin se borró en la fase 7 |

## Diferencias de la fase 3

- En `StatsQueriesTest.kt`, las 3 pruebas de consultas, instantáneas y migración v5→v6 quedaron portadas en `core/crates/store/tests/stats.rs`. La prueba de sincronización y deduplicación de instantáneas se portó en la fase 4 a `core/crates/sync/tests/profile_snapshot.rs`.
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

## ui

Suites de `apps/android/shared/ui/src/desktopTest/` cuya lógica de conectores o vinculación se portó a `logros-app` en la fase 5 (borradas o reducidas a pruebas de delegación en Kotlin):

| Suite Kotlin | Pruebas | Fase | Destino Rust | Estado |
|---|---:|---|---|---|
| `ui/…/di/ConnectorsFromSecretsTest.kt` | 4 | 5 | `core/crates/app/tests/sources.rs` (borrada en Kotlin) | Portada |
| `ui/…/link/AccountLinkerTest.kt` | 11 | 5 | `core/crates/app/tests/link.rs` (borrada en Kotlin) | Portada |
| `ui/…/link/RaLinkViewModelTest.kt` | 6 | 5 | `core/crates/app/tests/link.rs` (lógica) · sigue en Kotlin reducida a 4 pruebas de delegación | Portada (una prueba **Sustituida**, ver nota) |
| `ui/…/link/SteamLinkViewModelTest.kt` | 5 | 5 | `core/crates/app/tests/link.rs` (lógica) · sigue en Kotlin reducida a 3 pruebas de delegación | Portada |
| `ui/…/link/PsnLinkViewModelTest.kt` | 7 | 5 | `core/crates/app/tests/link.rs` (lógica) · sigue en Kotlin reducida a 3 pruebas de delegación | Portada |
| `ui/…/link/XboxLinkViewModelTest.kt` | 7 | 5 | `core/crates/app/tests/link.rs` (lógica) · sigue en Kotlin reducida a 3 pruebas de delegación | Portada |

- `on_linked_sync_survives_caller_cancellation`: **Sustituida**. `onLinked` ahora vive en la UI (la supervivencia ante la cancelación del llamador se mantiene en `RaLinkViewModelTest.onLinkedSyncSurvivesCallerCancellation` en Kotlin) y la cancelación cooperativa a través de la frontera FFI la cubre `cancelling_the_coroutine_cancels_the_token` en `apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/core/rust/RustCoreTest.kt`.

## Diferencias de la fase 5

- Si `Unauthorized` llega con mensaje vacío durante la vinculación, Rust devuelve el texto por defecto; Kotlin pasaba `""`.
- Las renovaciones en segundo plano de PSN y Xbox en `logros-http` usan `ApiClient::spawn_background`, y `shutdown()` espera únicamente ese trabajo pendiente (más las operaciones activas) en lugar de contar todas las tareas vivas del runtime (evitando esperar 30 s por conexiones HTTP keep-alive ociosas).
- La fachada `LogrosCore` se cierra con `shutdown()` y no con `close()`, porque UniFFI genera `AutoCloseable.close()` en Kotlin y el nombre colisionaba.
- Los avisos de `CoreListener` (`on_data_changed`, `on_sync_state`) se despachan desde el hilo dedicado `logros-core-events`, fuera de cualquier escritura de SQLite y sin ocupar hilos trabajadores del runtime de Tokio.
- En Kotlin, `CoreError.Unauthorized.message` se renombra a `detail` mediante `core/crates/ffi/uniffi.toml` para evitar el choque con `Throwable.message` (Rust y C# conservan `message`).
- `syncAll` (y `syncArtOnly`) del puerto Kotlin `SyncEngine` no lanzan excepciones, salvo `CancellationException`; cualquier fallo inesperado del core se traduce a `PlatformSyncResult.Failed(ConnectorError.Unexpected("Error inesperado"))` por plataforma vinculada.
- Las operaciones largas de la fachada (sincronización y vinculación) reciben un `CancelToken` para la cancelación cooperativa desde Kotlin o C#.
- Las pruebas de la interfaz en `apps/android/shared/ui/src/desktopTest/` corren contra el core real en Rust mediante `openTestCore()` (sin SQLDelight ni red).

## Interfaz de Windows (fase 6)

Suites vigentes de `apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/`. Los archivos C# de la tabla viven en `apps/windows/tests/Logros.Presentation.Tests/`. Las suites de interfaz Compose siguen ejecutándose en Gradle. Cuando hay cobertura para una parte de su comportamiento en C#, la columna de estado indica el alcance.

| Suite Kotlin | Estado | Suite C# o motivo |
|---|---|---|
| `accounts/AccountsFocusTest.kt` | **No aplica** | Foco de cuentas en Compose |
| `components/ProgressColorTest.kt` | **No aplica** | Colores del indicador de progreso en la vista Compose |
| `design/FramedIconTest.kt` | **No aplica** | Componente visual Compose |
| `design/GlassTest.kt` | **No aplica** | Componente visual Compose |
| `design/PlatformTagTest.kt` | **No aplica** | Componente visual Compose |
| `games/FormatTest.kt` | **Portada** | `FormatTests.cs` |
| `games/GameDetailLogicTest.kt` | **Portada** | `GameDetailLogicTests.cs`. La aserción «Pulsa A para revelarlo» es **No aplica** por mando. La prueba de teclado verifica «Pulsa Enter para revelarlo» |
| `games/GameDetailScreenTest.kt` | **No aplica** | Vista Compose, sus interacciones y su foco |
| `games/GameListLogicTest.kt` | **Portada** | `GameListLogicTests.cs` |
| `games/GameListScreenTest.kt` | **No aplica** | Vista Compose, sus interacciones y su foco |
| `games/GameViewModelsTest.kt` | **Portada** | `GameViewModelTests.cs` |
| `games/parts/DetailPartsTest.kt` | **No aplica** | Componentes visuales Compose |
| `games/parts/DetailSheetTest.kt` | **No aplica** | Vista Compose del panel de logro y su foco |
| `home/HomeLogicTest.kt` | **Portada** | `HomeLogicTests.cs` |
| `home/HomeScreenTest.kt` | **No aplica** | Vista Compose, su foco y las pistas de mando |
| `home/HomeViewModelsTest.kt` | **Portada** | `HomeViewModelTests.cs` |
| `home/parts/HomePartsTest.kt` | **No aplica** | Componentes visuales Compose |
| `input/PadTest.kt` | **No aplica** | Mando |
| `input/TriggerKeysTest.kt` | **No aplica** | Gatillos del mando |
| `link/LinkScreensFocusTest.kt` | **No aplica** | Foco de los formularios Compose |
| `link/PsnLinkViewModelTest.kt` | **Portada** | `LinkViewModelTests.cs` |
| `link/RaLinkViewModelTest.kt` | **Portada** | `LinkViewModelTests.cs` |
| `link/SteamLinkViewModelTest.kt` | **Portada** | `LinkViewModelTests.cs` |
| `link/XboxLinkViewModelTest.kt` | **Portada** | `LinkViewModelTests.cs` |
| `media/AnimatedBackgroundTest.kt` | **No aplica** | Vídeo de fondo |
| `media/BackgroundVideoPlayersTest.kt` | **No aplica** | Reproducción de vídeo de fondo |
| `media/VideoCacheTest.kt` | **No aplica** | Caché del vídeo de fondo |
| `nav/NavigatorTest.kt` | **Portada** | `NavigatorTests.cs` |
| `profile/ProfileLogicTest.kt` | **Portada** | `ProfileLogicTests.cs` |
| `profile/ProfileScreenTest.kt` | **No aplica** | Vista Compose. `ProfileViewModelTests.cs` cubre por separado el estado de perfil y el guardado del expositor |
| `settings/AppearanceTest.kt` | **Portada** (ajustes) | `SettingsViewModelTests.cs` comprueba valores alternativos y persistencia. La aplicación visual de la paleta Compose es **No aplica** |
| `settings/SettingsScreenTest.kt` | **No aplica** | Vista Compose. `SettingsViewModelTests.cs` cubre por separado cuentas, intervalo, arte y estadísticas locales |
| `shell/AppNavigationTest.kt` | **No aplica** | Integración de vistas Compose, foco, mando y transiciones. `NavigatorTests.cs`, `SettingsViewModelTests.cs` y `GameViewModelTests.cs` cubren la lógica de navegación, ajustes y memoria |
| `shell/AppShellTest.kt` | **No aplica** | Vista Compose, foco y pistas de mando |
| `shell/LeavingSectionTest.kt` | **No aplica** | Captura de teclas en la transición animada de Compose |
| `shell/ShellFocusTest.kt` | **No aplica** | Foco y mando |
| `shell/ShellLogicTest.kt` | **Portada** | `ShellLogicTests.cs` |
| `shell/ShownNoticeTest.kt` | **Portada** | `ShellLogicTests.cs` y `SyncControllerTests.cs` comprueban caducidad y permanencia |
| `shell/SidebarTest.kt` | **No aplica** | Vista y foco de la barra Compose. `ShellLogicTests.cs` cubre por separado los datos de la barra |
| `shell/SyncStatusTest.kt` | **Portada** | `SyncControllerTests.cs` |
| `stats/StatsScreenTest.kt` | **No aplica** | Vista Compose. `StatsViewModelTests.cs` cubre por separado la agregación y el filtro de plataforma |
| `stats/StatsViewModelTest.kt` | **Portada** | `StatsViewModelTests.cs` |
| `sync/SyncMessagesTest.kt` | **Portada** | `SyncTextsTests.cs` |
| `theme/ThemeTest.kt` | **No aplica** | Tokens y composición visual del tema Compose |

Capturas de WinUI de la fase 6 con los alias y avatares cubiertos. [Inicio](superpowers/capturas/fase6-inicio.png), [Juegos](superpowers/capturas/fase6-juegos.png), [Detalle de juego](superpowers/capturas/fase6-detalle.png), [Perfil](superpowers/capturas/fase6-perfil.png), [Estadísticas](superpowers/capturas/fase6-estadisticas.png) y [Ajustes](superpowers/capturas/fase6-ajustes.png).

## Diferencias de la fase 6

- `GameDetailMemory` usa `GameKey` en Windows. La pestaña, el orden y la selección del mismo juego se comparten al abrirlo desde otra sección. Compose guarda el estado por sección y juego.
- Windows usa textos fijos propios para la apertura de la base de datos («No se pudo abrir la base de datos local.») y el guardado de ajustes («No se pudo guardar el ajuste.»). En Cuentas, los nombres accesibles de vinculación incluyen la plataforma, como «Volver a vincular PlayStation». El diálogo nativo de la vitrina de Steam añade la instrucción «Elige hasta 4 juegos. Deja la selección vacía para usar el expositor automático.» y el error «No se pudo guardar la vitrina. Inténtalo de nuevo.».
- Tras vincular, Windows llama directamente a `CoreHost.SyncAllAsync()`, como `OnLinked.kt` llama a `engine.syncAll()`. La fachada serializa la llamada incluso si ya hay una sincronización en curso. La barra lateral recibe el estado del core. El aviso final del comando manual corresponde a «Sincronizar ahora».
- La barra lateral WinUI conserva «Agregar perfil» como acceso a Cuentas con las cuatro plataformas vinculadas. Compose oculta esa fila al completar las cuatro.
- Quedan fuera de esta fase el vídeo de fondo, el mando y sus pistas de botones, las animaciones de deslizamiento y la restauración fina de foco. El modo Sistema/Claro/Oscuro y el acento se conservan como ajustes compartidos.

## Fase 7

Se retiraron `desktopApp` y la implementación Kotlin de `DpapiSecretStore` con su suite ya portada a C#. Los destinos JVM de `core-bindings` y `shared/ui` siguen ejecutando `desktopTest`.

El crate `logros-log` escribe los registros y expone sus operaciones a las apps mediante `core/crates/ffi/src/logging.rs`. Ambas apps ofrecen el ajuste de registro detallado y avisan de un cierre inesperado. Windows redirige las nuevas activaciones a la instancia principal.

| Suite | Cobertura |
|---|---|
| [`logros-log`](../core/crates/log/tests) | Redacción, rotación, retención, tope por archivo, pánicos y marcador de sesión |
| [`ffi/tests/logging.rs`](../core/crates/ffi/tests/logging.rs) | Registro a través de la fachada, cambio de nivel, sesión y redacción de secretos durante la sincronización |
| [`LogTests`](../apps/windows/tests/Logros.Core.Tests/LogTests.cs) | Adaptador C# de registros, redacción de cadenas de excepciones y sesión |
| [`UpdateTests`](../apps/windows/tests/Logros.Presentation.Tests/UpdateTests.cs) | Fallo silencioso, aviso de actualización y cierre limpio antes de reiniciar |
| [`AppLogTest`](../apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/core/log/AppLogTest.kt) | Adaptador Kotlin, registro de excepciones y redacción en la salida secundaria |
| [`LogSettingsTest`](../apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/settings/LogSettingsTest.kt) | Persistencia del nivel, acción de compartir y aviso de cierre inesperado |

Las pruebas de versión de Rust, Windows y Android comprueban la versión que devuelve el core. `bash scripts/version.sh --check v0.7.0` verifica la versión de publicación, incluida la de Android con `versionCode = 700`.

Todas las filas de paridad están en **Portada**, **Sustituida** o **No aplica**. No queda ninguna fila **Pendiente**. Los resultados y el procedimiento de medición están en [Rendimiento del núcleo Rust frente a Kotlin](rendimiento-core-rust.md).

## Notas para las fases siguientes

### Resueltas en la fase 5

- **Runtime multihilo en la fachada:** `LogrosCore` crea un runtime `new_multi_thread().enable_all()` que vive con la fachada y da servicio a `tokio::spawn`, `reqwest` y `SystemClock::sleep`.
- **Espera de renovaciones al cerrar:** `shutdown()` espera hasta 30 s a que terminen `active_ops` y las tareas registradas en `ApiClient::spawn_background` (renovaciones de tokens PSN/Xbox), y después apaga el runtime con `shutdown_timeout` (o `shutdown_background()` si se llama dentro de un runtime de Tokio).
- **Prueba de cancelación durante una renovación:** cubierta a través de la fachada real en `cancelled_sync_during_psn_renewal_still_saves_rotated_tokens` (`core/crates/ffi/tests/sync.rs`).
- **Motor y fuentes de sincronización en la fachada:** `LogrosCore` construye `SyncEngine` con `Store` y `SecretSyncSources` (de `logros-app`).
- **Cancelación y reenvío de estado:** las operaciones largas usan `CancelToken`; el reenvío de `SyncState` clona y suelta `watch::Ref` (`borrow_and_update().clone()`) antes de encolar al hilo dedicado `logros-core-events`.
- **Zona horaria IANA:** `build_stats_report` convierte el identificador IANA recibido con `chrono-tz` (respaldo a `UTC` si es desconocido).
- **Manejo de `JoinError`:** un pánico en una tarea lanzada por la fachada se captura y se devuelve como `CoreError::Unexpected` sin abortar ni corromper el estado (`panicking_connector_is_reported_as_unexpected_and_core_stays_usable`).
- **Prueba multihilo de serialización:** añadida a través de la fachada en `two_threads_calling_sync_all_both_finish` (`core/crates/ffi/tests/sync.rs`).
- **`sync_art_only` en FFI:** exportado con `limit: Option<u32>` y convertido internamente a `Option<usize>`.

### Vigentes

- Desde la fase 2, `to_string()` de `ConnectorError::Unauthorized` y `ConnectorError::Unexpected` devuelve el texto interno tal cual, igual que `e.message` en Kotlin. `SyncEngine` solo guarda el texto de `Unauthorized` como error de sincronización para que la interfaz lo muestre; el texto de `Unexpected` nunca se guarda.
- Las funciones compartidas que reproducen el comportamiento JSON de kotlinx.serialization están en `logros-http::json`.
- `SyncEngine` llama a `Store` (SQLite síncrono bajo un `std::sync::Mutex`) dentro de código asíncrono. Con el runtime multihilo esto ocupa un hilo trabajador mientras dura cada consulta.
- Las pruebas de concurrencia de `logros-sync` siguen corriendo en `current_thread` con bucles de `tokio::task::yield_now()` (10 iteraciones); si se pasan a `multi_thread`, hay que sustituirlos por sincronización explícita. Tampoco hay prueba aislada de la ruta de pánico dentro de `run_exclusive`.

### Windows nativo

- Los bindings de C# (`apps/windows/src/Logros.Core`) ya exponen la fachada completa de `logros-ffi` (`LogrosCore`, `CancelToken`, lecturas, escrituras, sincronización, vinculación y funciones puras).
- `SecretStore` y `CoreListener` son *callback interfaces* (`public interface SecretStore` y `public interface CoreListener` en C#). Los avisos llegan desde el hilo `logros-core-events`; las implementaciones de C# no deben bloquear esperando al hilo que cierra el core.
- C# guarda `secrets.bin` como un objeto JSON en UTF-8 cifrado con DPAPI para el usuario actual de Windows. Las pruebas C# comprueban la lectura de archivos de la versión Kotlin y el formato de lo escrito por C#.
- En C#, `LogrosCore` implementa `IDisposable` (`Dispose()`) y además expone `Shutdown()`. `Dispose()` solo suelta la referencia: si es la última, el `Drop` de Rust llama a `shutdown()`. Al cerrar la aplicación conviene llamar a `Shutdown()` de forma explícita para drenar las renovaciones en curso y detener el hilo de avisos aunque queden otras referencias vivas.
- Notas de la fase 5 sobre avisos y apagado:
  - El canal `mpsc` de `SyncState` hacia el hilo `logros-core-events` no coalesce actualizaciones consecutivas rápidas.
  - La lógica de apagado del runtime está duplicada entre `shutdown()` y `shutdown_runtime()` en `core/crates/ffi/src/core.rs` (y `shutdown()` llamado desde dentro de un runtime Tokio descarta renovaciones pendientes sin documentarlo).

