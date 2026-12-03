# Plan 13 — Fase 6: Windows nativo (WinUI 3) sobre el core en Rust

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Una app de Windows en WinUI 3 (C#) que hace todo lo que hace hoy `desktopApp` (Compose): Inicio, Juegos, detalle de juego, Estadísticas, Perfiles, Ajustes, vinculación y desvinculación de las cuatro plataformas, SteamGridDB y sincronización. Abre la misma BD y el mismo `secrets.bin` que la app de escritorio actual, así que el usuario no pierde nada.

**Architecture:** Tres capas en `apps/windows/src`. `Logros.Core` tiene los bindings generados de UniFFI (como hoy) y una capa escrita a mano en `Hosting/`: almacén DPAPI, rutas, zona IANA, puente de secretos y `CoreHost`. `CoreHost` es dueño del `LogrosCore`, convierte los avisos del core en eventos de C#, ejecuta las llamadas bloqueantes en `Task.Run` y traduce `CancellationToken` ↔ `CancelToken`. `Logros.Presentation` es una biblioteca sin WinUI: el port a C# de la lógica de presentación de `shared/ui` (`*Logic.kt`, `Format.kt`, `SyncTexts.kt`…) y los ViewModels (CommunityToolkit.Mvvm), probados con xUnit contra un core real sobre una BD temporal. `Logros.App` contiene solo vistas XAML (Fluent estándar, `NavigationView`, Mica) enlazadas a esos ViewModels.

**Tech Stack:** .NET 10 (`net10.0-windows10.0.19041.0`, SDK 11.0.100), Windows App SDK 2.7.0 (WinUI 3 + WebView2), CommunityToolkit.Mvvm 8.4.2, System.Security.Cryptography.ProtectedData 10.0.0, xunit.v3 4.0.3; bindings con `uniffi-bindgen-cs v0.12.0+v0.32.0` desde `logros_ffi.dll`.

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 6 de §8; §6.1 frontera; §6.2 tabla de plataformas; §9 decisiones). Lista de paridad: `docs/paridad-core-rust.md`, en especial «Para la fase 6 (Windows nativo)».

## Global Constraints

- Fuente de verdad del comportamiento: los archivos Kotlin de `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/`. Cada port en C# lleva en su comentario de cabecera la ruta del archivo Kotlin del que sale. Los textos visibles (en español) se copian **tal cual**.
- Continuidad (anti-objetivo de la spec §2): la BD es `%APPDATA%\logros\logros.db` y los secretos son `%APPDATA%\logros\secrets.bin`. Si `APPDATA` está vacío, se usan `%USERPROFILE%\.config\logros\logros.db` y `%USERPROFILE%\AppData\Roaming\logros\secrets.bin` (las rutas de `DesktopModule.kt` y `DpapiSecretStore.kt`). La carpeta se crea si no existe.
- Formato de `secrets.bin` (igual que `DpapiSecretStore.kt`): un objeto JSON `{clave: valor}` en UTF-8, cifrado con `ProtectedData.Protect(bytes, optionalEntropy: null, DataProtectionScope.CurrentUser)`. Se escribe en `secrets.bin.tmp` y se mueve encima con reemplazo. Un archivo de 0 bytes cuenta como vacío. Un archivo ilegible se renombra a `secrets.bin.corrupt-<milisegundos Unix>` y el almacén queda vacío y usable. Claves: `ra.username`, `ra.apiKey`, `steam.id`, `steam.apiKey`, `psn.tokens`, `xbox.tokens`, `sgdb.apiKey`.
- Ningún texto de una excepción ajena, de la BD o de un secreto llega a la interfaz ni a `Debug.WriteLine`. La interfaz solo muestra textos propios (copiados de Kotlin), `CoreException.Unauthorized.message` y `LinkResult.Error.Message`.
- La frontera es bloqueante (spec §6.1): toda llamada a `LogrosCore` desde la interfaz pasa por `CoreHost` (`Task.Run`). Nunca se llama al core desde el hilo de interfaz.
- Los avisos (`CoreListener`) llegan en el hilo `logros-core-events`. Sus manejadores no bloquean: como mucho encolan trabajo (`Task.Run` o `DispatcherQueue.TryEnqueue`). Nunca esperan al hilo de interfaz ni al que cierra el core.
- Zona horaria: el core espera un identificador IANA o un desfase fijo. `TimeZoneInfo.Local.Id` en Windows es un id de Windows y se convierte con `TimeZoneInfo.TryConvertWindowsIdToIanaId`. Si no se puede, se usa `UTC±HH:MM` con el desfase base.
- Formato independiente de la cultura del equipo: números, fechas y porcentajes se construyen con separadores y nombres de mes explícitos, como en Kotlin, nunca con `CurrentCulture`.
- Fuera de alcance en esta fase (spec §2, el rediseño va en la fase 8): el video de fondo (`media/*`), el mando o *gamepad* y las pistas de botones (`input/*`, `HintLine`), las animaciones de deslizamiento y la restauración fina del foco. El modo de tema (Sistema/Claro/Oscuro) y el acento **sí** entran, porque son ajustes guardados (`appearance.mode`, `appearance.accent`).
- `TreatWarningsAsErrors` sigue activo. No se versiona nada generado.
- Cada tarea termina con `dotnet build apps/windows/Logros.slnx -c Debug -p:Platform=x64` y `dotnet test apps/windows/Logros.slnx -p:Platform=x64` en verde. Si una tarea toca Rust: `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings` y `cargo fmt --check` desde `core/`.
- Commits en español, sin líneas de atribución (sin `Co-Authored-By`). Sin `push`.

## Review Focus

1. **Al pasar de `desktopApp` a la app nueva el usuario conserva sus cuentas.** C# lee un `secrets.bin` escrito con el formato de Kotlin, y Kotlin (que sigue vivo hasta la fase 7) puede leer lo que escribe C#. → `Reads_file_in_kotlin_format` y `Written_file_is_a_dpapi_json_map` (Task 1).
2. **Un equipo con zona de Windows (`SA Pacific Standard Time`)** debe agrupar las estadísticas por el día y el mes de Bogotá, no por UTC. → `CurrentIana_converts_windows_ids` y `CurrentIana_falls_back_to_fixed_offset` (Task 1).
3. **Un equipo con cultura `de-DE` o `en-US`** muestra los mismos números y fechas que Kotlin («1.234», «12,5 %», «3 ene 2026»…). → `Formats_do_not_depend_on_current_culture` (Task 2).
4. **Cerrar la ventana durante una sincronización** no cuelga la app: `Shutdown()` vuelve, la tarea de sincronización termina con cancelación o `Closed` y un aviso que llega después se ignora. Un manejador de `DataChanged` puede consultar el core sin bloquearse. → `Shutdown_during_sync_returns_and_sync_ends` y `DataChanged_handler_can_query_core` (Task 1).
5. **Avisos rápidos y fallos de lectura** no rompen las pantallas. Si llegan dos recargas, gana la más nueva aunque la vieja termine después. Si una lectura lanza `CoreException`, el ViewModel conserva su último estado y la app no cae. → `Stale_reload_does_not_overwrite_newer` y `Reload_failure_keeps_previous_state` (Task 4).

---

### Task 1: `Logros.Core/Hosting` — DPAPI, rutas, zona, puente de secretos y `CoreHost`

**Files:**
- Modify: `apps/windows/Directory.Packages.props` (añade `CommunityToolkit.Mvvm` 8.4.2 y `System.Security.Cryptography.ProtectedData` 10.0.0), `apps/windows/src/Logros.Core/Logros.Core.csproj` (referencia a ProtectedData)
- Create en `apps/windows/src/Logros.Core/Hosting/`: `SecretKeys.cs`, `CorePaths.cs`, `ZoneIds.cs`, `DpapiSecretStore.cs`, `MemorySecretStore.cs`, `SecretStoreBridge.cs`, `CoreHost.cs`, `CoreCalls.cs`, `ISyncService.cs`, `IAccountService.cs`, `TestCores.cs`
- Test: `apps/windows/tests/Logros.Core.Tests/{DpapiSecretStoreTests.cs,ZoneIdsTests.cs,CoreHostTests.cs}`. `DpapiSecretStoreTests` es el port de las 6 pruebas de `apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/data/secrets/DpapiSecretStoreTest.kt`.

**Interfaces — Produces (espacio de nombres `Logros.Core.Hosting`):**
- `public static class SecretKeys` con las 7 constantes de Global Constraints (`RaUsername`, `RaApiKey`, `SteamId`, `SteamApiKey`, `PsnTokens`, `XboxTokens`, `SgdbApiKey`).
- `public static class CorePaths { string ConfigDir(); string DatabasePath(); string SecretsPath(); string CacheDir(); }`. `CacheDir` es `ConfigDir()\cache`. Lee el entorno en cada llamada. Hay una sobrecarga `internal` con `Func<string, string?> env` para las pruebas.
- `public static class ZoneIds { string ToCoreZoneId(TimeZoneInfo zone); string CurrentIana(); }`. `CurrentIana()` es `ToCoreZoneId(TimeZoneInfo.Local)`. Si `zone.HasIanaId`, devuelve `zone.Id`. Si no, devuelve la conversión de Windows a IANA o, si no la hay, `UTC+HH:MM`/`UTC-HH:MM` con `BaseUtcOffset`.
- `public sealed class DpapiSecretStore : SecretStore` (la interfaz generada `Logros.Core.Ffi.SecretStore`) con `DpapiSecretStore(string? file = null)`. Si `file` es `null`, usa `CorePaths.SecretsPath()`. Es síncrona, protegida con un `lock` y sigue el formato de Global Constraints. JSON con `System.Text.Json` (`Dictionary<string,string>`).
- `public sealed class MemorySecretStore : SecretStore` (diccionario con `lock`). Sirve para pruebas y para `TestCores`.
- `public sealed class SecretStoreBridge(SecretStore inner) : SecretStore`. Cualquier excepción de `inner` se convierte en `new SecretStoreException.Failed()`, sin el texto original.
- `public interface ISyncService { SyncState State { get; } event Action<SyncState>? StateChanged; Task<IReadOnlyList<PlatformSyncOutcome>> SyncAllAsync(CancellationToken ct = default); Task SyncArtOnlyAsync(uint? limit = null, CancellationToken ct = default); }`
- `public interface IAccountService` con `Task<LinkResult> LinkRetroAchievementsAsync(string username, string apiKey, CancellationToken ct = default)`, `LinkSteamAsync(string profileInput, string apiKey, CancellationToken ct = default)`, `LinkPsnWithNpssoAsync(string input, CancellationToken ct = default)`, `LinkPsnWithCodeAsync(string code, CancellationToken ct = default)`, `Task<XboxLinkStep> StartXboxLinkAsync(CancellationToken ct = default)`, `Task<LinkResult> FinishXboxLinkAsync(CancellationToken ct = default)` y `Task<LinkResult> UnlinkAsync(Platform platform)`.
- `public sealed partial class CoreHost : ISyncService, IAccountService, IDisposable`:
  - `static CoreHost Open(string databasePath, SecretStore secrets)` envuelve `secrets` en `SecretStoreBridge` y crea `new LogrosCore(new CoreConfig(databasePath), bridge, listener)`. El `CoreException` de apertura (p. ej. `UnsupportedDatabaseVersion`) se propaga.
  - `event Action<IReadOnlyList<DataTopic>>? DataChanged;` y `SyncState State`, que guarda el último `OnSyncState` y se inicializa con `core.SyncState()`.
  - `Task<T> ReadAsync<T>(Func<LogrosCore, T> read)` y `Task WriteAsync(Action<LogrosCore> write)`, que usan `Task.Run`.
  - `void Shutdown()` es idempotente: marca el host como cerrado (desde ese momento los avisos se descartan), cancela el `CancellationTokenSource` de cierre (corta las operaciones en curso), llama a `core.Shutdown()` y después a `Dispose()` del objeto generado. `Dispose()` llama a `Shutdown()`.
  - `public Task<T> RunCancellableAsync<T>(Func<LogrosCore, CancelToken, T> op, CancellationToken ct = default)` (en `CoreCalls.cs`, `partial class CoreHost`): crea un `CancelToken`, registra `ct` **y** el `CancellationTokenSource` interno de cierre del host → `token.Cancel()`, y ejecuta `op` en `Task.Run`. Si recibe `CoreException.Cancelled`, lanza `OperationCanceledException(ct)`. Si `ct` ya estaba cancelado, devuelve una tarea cancelada sin llamar al core. Es el equivalente de `cancellableCall` de `CoreCalls.kt`. Todas las operaciones de `ISyncService` e `IAccountService` (salvo `UnlinkAsync`) pasan por aquí.
- `TestCores.cs`: `public static CoreHost OpenTemp(SecretStore? secrets = null)`. Crea una carpeta temporal (que se borra en el `Shutdown` del host) y la abre con `MemorySecretStore` por defecto. Lo usan las pruebas de `Logros.Presentation`.

- [ ] **Step 1:** Escribir las pruebas:
  - Las 6 de `DpapiSecretStoreTest.kt` en PascalCase con guiones bajos (`RoundTrip`, `Missing_key_and_file_return_null`, `Remove`, `File_does_not_contain_plaintext`, `Corrupt_file_is_moved_aside_and_store_is_usable`, `Zero_byte_file_is_treated_as_empty`).
  - `Reads_file_in_kotlin_format` (Review Focus 1): escribe a mano `ProtectedData.Protect(UTF8("{\"ra.username\":\"juan\",\"ra.apiKey\":\"k\"}"), null, CurrentUser)` y `Get("ra.username") == "juan"`.
  - `Written_file_is_a_dpapi_json_map`: tras `Put`, `Unprotect` del archivo da JSON que deserializa a un diccionario con esa clave y ese valor.
  - `CurrentIana_converts_windows_ids` (Review Focus 2): `ToCoreZoneId(FindSystemTimeZoneById("SA Pacific Standard Time")) == "America/Bogota"`.
  - `CurrentIana_falls_back_to_fixed_offset`: `ToCoreZoneId(TimeZoneInfo.CreateCustomTimeZone("x", TimeSpan.FromHours(-5), "x", "x")) == "UTC-05:00"`.
  - `CorePaths_use_appdata_and_fallback`.
  - `Bridge_hides_exception_text`: un `SecretStore` que lanza `InvalidOperationException("key=SECRET")` hace que el puente lance `SecretStoreException.Failed`, y su `Message` no contiene `SECRET`.
  - `DataChanged_fires_after_write`: `WriteAsync(c => c.UpsertAccount(...))` y llega `Accounts` en menos de 2 s.
  - `DataChanged_handler_can_query_core` (Review Focus 4): el manejador llama a `host.ReadAsync(c => c.Accounts())` y espera el resultado con `.Wait(5 s)`. La prueba termina.
  - `Cancelling_token_cancels_core_operation`: `RunCancellableAsync` con un `op` que sondea `token.IsCancelled()` (cada 10 ms) y entonces lanza `new CoreException.Cancelled()`. Cancelar el `CancellationTokenSource` hace que la tarea termine en `OperationCanceledException` en menos de 2 s. (Las operaciones reales de red no sirven en pruebas: no son deterministas.)
  - `Sync_without_accounts_returns_empty`: `SyncAllAsync()` con un core sin cuentas devuelve una lista vacía o solo con resultados sin error, y `State.IsSyncing == false` al terminar.
  - `Shutdown_during_sync_returns_and_sync_ends` (Review Focus 4): el mismo `op` que la prueba anterior; desde otro hilo se llama a `Shutdown()`. `Shutdown()` vuelve en menos de 35 s y la tarea termina en menos de 5 s con `OperationCanceledException` o `CoreException.Closed`. Después, `ReadAsync` lanza `CoreException.Closed` y no se emite ningún `DataChanged`.
- [ ] **Step 2:** `dotnet test apps/windows/tests/Logros.Core.Tests -p:Platform=x64` → falla (faltan tipos).
- [ ] **Step 3:** Implementar los archivos de arriba.
- [ ] **Step 4:** Build y pruebas de la solución en verde.
- [ ] **Step 5:** Commit `feat(windows): almacén DPAPI, rutas y CoreHost sobre el core en Rust`.

### Task 2: `Logros.Presentation` — formato, textos de sincronización, lista y detalle de juegos

**Files:**
- Create: `apps/windows/src/Logros.Presentation/Logros.Presentation.csproj` (biblioteca `net10.0-windows10.0.19041.0`, referencia a `Logros.Core` y `CommunityToolkit.Mvvm`, sin WinUI) y `apps/windows/tests/Logros.Presentation.Tests/Logros.Presentation.Tests.csproj` (xunit.v3); Modify: `apps/windows/Logros.slnx`
- Create en `src/Logros.Presentation/`: `Common/{Instants.cs,Format.cs,Labels.cs}`, `Sync/SyncTexts.cs`, `Shell/ShellLogic.cs`, `Games/{GameListLogic.cs,GameDetailLogic.cs}`
- Test en `tests/Logros.Presentation.Tests/`: `FormatTests.cs` (port de `games/FormatTest.kt`, 12), `SyncTextsTests.cs` (`sync/SyncMessagesTest.kt`, 7), `ShellLogicTests.cs` (`shell/ShellLogicTest.kt`, 5, y `ShownNoticeTest.kt`, 2), `GameListLogicTests.cs` (`games/GameListLogicTest.kt`, 12) y `GameDetailLogicTests.cs` (`games/GameDetailLogicTest.kt`, 19). Las rutas Kotlin son relativas a `apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/`.

**Interfaces:**
- Consumes: los tipos generados de `Logros.Core.Ffi` (`GameListEntry`, `GameDetailData`, `Platform`, `Rarity`, `Progress`, `SyncState`, `PlatformSyncOutcome`…) y las funciones puras de `LogrosFfiMethods` (`Rarity`, `Rank`, `IsCompleted`, `FormatDurationEs`…). No se duplica lógica que ya expone el core.
- Produces: una clase estática por archivo Kotlin (`Format`, `SyncTexts`, `ShellLogic`, `GameListLogic`, `GameDetailLogic`), con los mismos miembros que el Kotlin en PascalCase y los mismos parámetros. Los instantes son `long` en milisegundos (`_ms` de la frontera) y la zona es `TimeZoneInfo`. `Instants.cs` tiene `DateTimeOffset ToLocal(long ms, TimeZoneInfo zone)` y las ayudas de calendario. Los `data class` pasan a `record` y los `enum` Kotlin a `enum` C#: `GameSort`, `GameFilter`, `GameListQuery`, `GameRowUi`, `AchievementSort`, `DetailOptions`, `DetailTab`, `AchievementRowUi`, `RarityCount`, `TierCount` (como `TierCountUi`, porque el nombre choca con el tipo generado), `GameMetricsSummary`, `DetailMilestone`, `DetailHeader`, `ChartPoint`, `DetailUi`, `CompletionKind`, `Completion`, `SyncNotice` y `SyncDot`. `Labels.cs` reúne `PlatformLabel`, `PlatformBadge`, `AwardLabel`, `SectionLabel`, `SyncIntervalLabel`, `ThemeModeLabel` y la tabla de acentos (`AccentColor` con `Label`, `Fill` y `Bright` como `uint` ARGB, con los valores de `theme/Accent.kt`). `ShellLogic` tiene `SyncAgo`, `ShellStatus`, `SyncDotOf`, `SidebarProfiles`, `NeighbourProfile`, `NoticeLingerMs = 10_000` y `NeverSyncedText`. `buildDetailUi` pierde el parámetro `gamepad` (en Windows siempre es `false`).

- [ ] **Step 1:** Portar las 57 pruebas. Cada clase de prueba conserva el nombre de cada `@Test` en PascalCase. Añadir `Formats_do_not_depend_on_current_culture` (Review Focus 3): ejecuta `FormatThousands(1234)`, `FormatOneDecimal(12.5)`, `FormatDate` y `RarityLabel` con `CultureInfo.CurrentCulture` en `de-DE` y en `en-US`, y obtiene lo mismo que con `es-CO`.
- [ ] **Step 2:** `dotnet test apps/windows/tests/Logros.Presentation.Tests -p:Platform=x64` → falla.
- [ ] **Step 3:** Implementar los ports.
- [ ] **Step 4:** Build y pruebas de la solución en verde.
- [ ] **Step 5:** Commit `feat(windows): lógica de presentación de juegos y sincronización en C#`.

### Task 3: `Logros.Presentation` — Inicio, Perfil y Estadísticas (lógica)

**Files:**
- Create en `src/Logros.Presentation/`: `Home/HomeLogic.cs`, `Profile/ProfileLogic.cs`, `Stats/{StatsInputs.cs,StatsFormat.cs}`
- Test: `HomeLogicTests.cs` (port de `home/HomeLogicTest.kt`, 23), `ProfileLogicTests.cs` (`profile/ProfileLogicTest.kt`, 12) y `StatsFormatTests.cs` (nuevo)

**Interfaces:**
- Consumes: `Format`, `Labels`, `Instants`, `ShellLogic` y `GameListLogic` de la Task 2.
- Produces: `HomeLogic` (`WeeklyCounts`, `WeeklySince`, `PointsText`, `NextGoal`, `MainIdentity`, `BuildHomeUi`, `Weeks = 12`, `ActivityLimit = 6`, más los `record` `HomeKpis`, `RecentTileUi`, `FeaturedUi`, `ActivityRowUi`, `PlatformSummaryUi`, `NextGoalUi`, `SyncAlertUi` y `HomeUi`). `ProfileLogic` (`EligibleSteamShowcaseGames`, `BuildProfileUi`, más `StatUi`, `ShowcaseUi`, `ProfileActivityRowUi` y `ProfileUi`). El `sealed interface` Kotlin pasa a `abstract record ProfileUi` con los casos anidados del original. `StatsInputs` (`ToStatGameInput(GameListEntry, GameArt?)` y `ToStatUnlockInput(UnlockStatRow)`, de `StatsViewModel.kt`) y `StatsFormat` (`YearMonthShortLabel`, `YearMonthFullLabel`, `CompletionBucketLabel`, `FormatLongThousands`). Los colores de `rarityColor`/`rankColor` pasan a `uint` ARGB con los valores de la paleta oscura de `theme/Palette.kt`.

- [ ] **Step 1:** Portar las 35 pruebas. En `StatsFormatTests`, comprobar los textos de los cuatro formateadores con los mismos valores que usan las pruebas de `StatsScreenTest.kt`.
- [ ] **Step 2:** Las pruebas fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Build y pruebas en verde.
- [ ] **Step 5:** Commit `feat(windows): lógica de Inicio, Perfil y Estadísticas en C#`.

### Task 4: ViewModels de armazón — recarga en vivo, sincronización, ajustes y vinculación

**Files:**
- Create en `src/Logros.Presentation/`: `Infrastructure/{IUiDispatcher.cs,LiveReload.cs,ImmediateDispatcher.cs}`, `Sync/{SyncController.cs,SyncScheduler.cs}`, `Shell/ShellViewModel.cs`, `Settings/{AppearanceSettings.cs,SettingsViewModel.cs}`, `Link/{RaLinkViewModel.cs,SteamLinkViewModel.cs,PsnLinkViewModel.cs,XboxLinkViewModel.cs,LinkTexts.cs}`
- Test: `LiveReloadTests.cs`, `SyncControllerTests.cs` (incluye la semántica de `shell/SyncStatusTest.kt`, 5), `SyncSchedulerTests.cs`, `SettingsViewModelTests.cs` (lo que comprueba `settings/SettingsScreenTest.kt` sobre estado y acciones, sin la parte visual), `LinkViewModelTests.cs` (las pruebas de delegación de `link/*LinkViewModelTest.kt`, 13) y `Fakes/{FakeSyncService.cs,FakeAccountService.cs}`

**Interfaces:**
- Consumes: `CoreHost`, `ISyncService`, `IAccountService`, `SecretStore` y `TestCores` de la Task 1; textos de las Tasks 2 y 3.
- Produces:
  - `public interface IUiDispatcher { void Post(Action action); }`. `ImmediateDispatcher` lo ejecuta en línea y sirve para pruebas. La app lo implementa con `DispatcherQueue.TryEnqueue`.
  - `public sealed class LiveReload<T> : IDisposable` con `LiveReload(CoreHost host, IUiDispatcher ui, IReadOnlyCollection<DataTopic> topics, Func<LogrosCore, T> query, Action<T> apply)`, `Task RefreshAsync()` y `Task? Current`. En la construcción y con cada `DataChanged` que comparte algún tema hace la consulta en `host.ReadAsync`. Numera cada consulta y solo aplica (con `ui.Post`) el resultado de la más nueva. Una excepción de la consulta se descarta: el estado anterior se queda y se escribe una línea fija en `Debug.WriteLine`, sin el mensaje de la excepción. Se da de baja del evento en `Dispose`. Mapa de temas: el de `LiveQueries.kt`.
  - `SyncController` es el port de `sync/SyncController.kt`: `SyncController(ISyncService sync, CoreHost host, IUiDispatcher ui)`, `SyncNotice? Status`, `bool Busy`, `void SyncNow()`, `void SyncArtNow()`, más `INotifyPropertyChanged` (`ObservableObject`). Mismos textos y mismas reglas: no hace nada si ya sincroniza y el aviso final es el de `syncStatus`/`syncMessages`.
  - `SyncScheduler` es el port del bucle de `desktopApp/Main.kt`: `SyncScheduler(ISyncService sync, CoreHost host, TimeProvider time)`, `void Start()` y `void Stop()`. Al empezar, si el intervalo no es `Manual`, sincroniza una vez. Después espera el intervalo y vuelve a sincronizar. Si cambia `SyncInterval` (tema `Settings`), reprograma la espera sin sincronizar. `Stop()` cancela la espera y la sincronización en curso.
  - `ShellViewModel(CoreHost host, ISyncService sync, SyncController controller, IUiDispatcher ui, TimeProvider time)` expone `IReadOnlyList<SidebarProfile> Profiles`, `IReadOnlyList<Platform> Linked`, `SidebarSync Sync` (texto y punto), `bool HasSyncErrors`, `bool IsSyncing` y `DatabaseStats? Stats`, y refresca el texto «hace X» cada minuto.
  - `AppearanceSettings(CoreHost host)` tiene `ThemeMode Mode`, `AccentColor Accent`, `Task SetModeAsync(ThemeMode)`, `Task SetAccentAsync(AccentColor)` y el evento `Changed`. Las claves y la regla «un valor desconocido vuelve al predeterminado» son las de `settings/Appearance.kt`.
  - `SettingsViewModel(CoreHost host, ISyncService sync, IAccountService accounts, SecretStore secrets, SyncController controller, AppearanceSettings appearance, IUiDispatcher ui)` cubre apariencia, cuentas vinculadas con `UnlinkAsync(Platform)`, intervalo (`SetSyncIntervalAsync`), SteamGridDB (`HasSgdbKey`, `SaveSgdbKeyAsync(string)` y `RemoveSgdbKeyAsync()`; al guardar una clave no vacía llama a `controller.SyncArtNow()`, como `AppRoot.kt`), «Sincronizar ahora», progreso por plataforma y estadísticas de la BD. Los secretos se leen y escriben en `Task.Run`.
  - `RaLinkViewModel(IAccountService accounts, Func<Task> onLinked)` y lo mismo para Steam, PSN y Xbox: los mismos métodos que en Kotlin, con sufijo `Async` y un `CancellationToken`, más el estado de formulario observable (`IsBusy` y `Error`). `onLinked` solo se llama con `LinkResult.Ok`. La app lo implementa como «lanzar `SyncAllAsync` sin esperar y volver a Ajustes» (`link/OnLinked.kt`). `LinkTexts` tiene `PsnWebLoginIncompleteMessage` (de `PsnWebLogin.kt`) y los demás textos de las pantallas de vinculación.

- [ ] **Step 1:** Escribir las pruebas:
  - `Stale_reload_does_not_overwrite_newer` (Review Focus 5): una consulta que la prueba retiene y otra rápida. La rápida aplica primero; cuando la lenta termina después, no se aplica.
  - `Reload_failure_keeps_previous_state` (Review Focus 5): tras un primer resultado, la siguiente consulta lanza `CoreException.Storage` y el valor aplicado no cambia (no hay excepción sin observar).
  - `LiveReload_ignores_unrelated_topics` y `LiveReload_reloads_after_write` (core real de `TestCores`).
  - `SyncController`: las 5 de `SyncStatusTest.kt` reescritas contra `FakeSyncService`, más `SyncNow_while_syncing_does_nothing` y `SyncArtNow_reports_up_to_date_when_total_is_zero`.
  - `SyncScheduler`: con `FakeTimeProvider` (escrito en la prueba, sin paquete nuevo): `Manual_does_not_sync_on_start`, `Hourly_syncs_on_start_and_after_one_hour` y `Changing_interval_reschedules_without_extra_sync`.
  - `SettingsViewModel`: `Saving_sgdb_key_triggers_art_sync`, `Unlink_delegates_and_reports_error_text`, `Unknown_appearance_values_fall_back_to_defaults` y `Sync_interval_round_trips_through_core`.
  - Las 13 de delegación de los `*LinkViewModelTest.kt`.
- [ ] **Step 2:** Las pruebas fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Build y pruebas en verde.
- [ ] **Step 5:** Commit `feat(windows): ViewModels de armazón, sincronización, ajustes y vinculación`.

### Task 5: ViewModels de contenido — Inicio, Juegos, Detalle, Perfil y Estadísticas

**Files:**
- Create en `src/Logros.Presentation/`: `Home/HomeViewModel.cs`, `Games/{GameListViewModel.cs,GameDetailViewModel.cs}`, `Profile/ProfileViewModel.cs`, `Stats/StatsViewModel.cs`
- Test: `HomeViewModelTests.cs` (port de `home/HomeViewModelsTest.kt`, 9), `GameViewModelTests.cs` (`games/GameViewModelsTest.kt`, 12), `ProfileViewModelTests.cs` (nuevo, 3) y `StatsViewModelTests.cs` (`stats/StatsViewModelTest.kt`, 3)

**Interfaces:**
- Consumes: `LiveReload`, `IUiDispatcher` y `TestCores` (Tasks 1 y 4); la lógica de las Tasks 2 y 3.
- Produces (todos son `ObservableObject` e `IDisposable`, que da de baja sus `LiveReload`; cada uno recibe `CoreHost host, IUiDispatcher ui, TimeProvider time` además de lo que se indica, y la zona sale de `TimeZoneInfo.Local` salvo que se inyecte una):
  - `HomeViewModel` tiene `HomeUi? State`, `int FeaturedIndex`, `StepFeatured(int by)` y `ResetFeatured()`. Es el port de `HomeViewModel.kt`, con la misma combinación de cuentas, juegos, arte, desbloqueos recientes, errores y preferencias.
  - `GameListViewModel` tiene `GameListQuery Query`, `IReadOnlyList<GameRowUi> Rows`, `IReadOnlyList<Platform?> PlatformChips`, `SetPlatform(Platform?)`, `SetFilter(GameFilter)` y `CycleSort()`.
  - `GameDetailViewModel(..., GameKey key)` tiene `DetailOptions Options`, `DetailUi? State`, `NextTab()`, `PrevTab()`, `SelectTab(int)`, `CycleSort()`, `ToggleHideEarned()`, `ToggleReveal(AchievementKey)` y `ToggleRevealAll(IReadOnlyCollection<AchievementKey>)`. `GameDetailMemory` conserva las `DetailOptions` por juego mientras la app está abierta (como `DetailMemory` de `AppRoot.kt`).
  - `ProfileViewModel(..., Platform platform)` tiene `ProfileUi? State`, `IReadOnlyList<GameListEntry> ShowcaseCandidates` (Steam) y `Task SetShowcaseAsync(IReadOnlyList<string> gameIds)`.
  - `StatsViewModel` tiene `Platform? SelectedPlatform`, `IReadOnlyList<Platform> AvailablePlatforms`, `StatsReport? Report` y `SetPlatform(Platform?)`. Construye el informe con `LogrosFfiMethods.BuildStatsReport(filter, juegos, desbloqueos, nowMs, ZoneIds.ToCoreZoneId(zone))` en `Task.Run`.

- [ ] **Step 1:** Portar las 24 pruebas sembrando con `TestCores.OpenTemp()` y las escrituras de la fachada (`UpsertAccount`, `SaveGameSummary`, `SaveGameDetail`, `SetSyncError`…). Las pruebas que esperan una emisión esperan a que cambie la propiedad (`PropertyChanged` + `TaskCompletionSource`, tiempo límite de 5 s). Añadir en `StatsViewModelTests` `Report_uses_local_zone_buckets`: con la zona inyectada `SA Pacific Standard Time`, un desbloqueo a las 02:00 UTC del 1 de enero cuenta en diciembre.
- [ ] **Step 2:** Las pruebas fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Build y pruebas en verde.
- [ ] **Step 5:** Commit `feat(windows): ViewModels de Inicio, Juegos, Perfil y Estadísticas`.

### Task 6: App WinUI — armazón, navegación, tema, ciclo de vida y Ajustes

**Files:**
- Modify: `apps/windows/src/Logros.App/{Logros.App.csproj,App.xaml,App.xaml.cs,MainWindow.xaml,MainWindow.xaml.cs}` (referencia a `Logros.Presentation`)
- Create: `apps/windows/src/Logros.Presentation/Navigation/{Dest.cs,Navigator.cs}` (port de `nav/Navigator.kt`, sin WinUI) y, en `apps/windows/src/Logros.App/`, `Composition/{AppServices.cs,WinUiDispatcher.cs}`, `Navigation/NavigationService.cs` (lleva el `Navigator` al `Frame`), `Theming/ThemeApplier.cs`, `Converters/*.cs` (los que necesiten las vistas) y `Views/{SettingsPage.xaml(.cs),PlaceholderPage.xaml(.cs)}`
- Test: `tests/Logros.Presentation.Tests/NavigatorTests.cs` (port de `nav/NavigatorTest.kt`, 15)

**Interfaces:**
- Consumes: todos los ViewModels de las Tasks 4 y 5 y `CoreHost` de la Task 1.
- Produces:
  - `AppServices` es la raíz de composición, sin contenedor de DI. Crea `CoreHost.Open(CorePaths.DatabasePath(), new DpapiSecretStore())`, el `WinUiDispatcher`, `SyncController`, `SyncScheduler`, `AppearanceSettings` y `ShellViewModel`, además de fábricas para los ViewModels de página. Si la apertura falla con `CoreException.UnsupportedDatabaseVersion`, la app muestra un `ContentDialog` con un texto fijo y se cierra **sin tocar la BD**.
  - `MainWindow`: `NavigationView` (`PaneDisplayMode="Auto"`) con Inicio, Juegos y Estadísticas, un grupo Perfiles con una entrada por cuenta vinculada (avatar, nombre y plataforma) más «Agregar perfil» (abre Ajustes en Cuentas), y Ajustes en el pie, con una marca de error si hay errores de sincronización. En el `PaneFooter` va el estado de sincronización (punto + texto de `ShellViewModel.Sync`). El fondo es `MicaBackdrop`. Tamaño inicial y mínimo de 1280×720.
  - `Navigator` lleva una pila por sección, como `nav/Navigator.kt` (`abstract record Dest`: `Home`, `Games`, `Stats`, `Settings`, `Profile(Platform)`, `GameDetail(GameKey)`, `LinkRa`, `LinkSteam`, `LinkPsn`, `LinkXbox`), con `Push`, `Back`, `SwitchTo`, `CanGoBack`, `Current`, `Section` y el evento `Changed`). `NavigationService` escucha `Changed` y navega el `Frame` a la página de `Current`. El botón Atrás del `NavigationView` y Esc retroceden dentro de la sección.
  - Teclado: F5 = `SyncController.SyncNow()` (`KeyboardAccelerator` en la ventana); Esc = atrás.
  - `ThemeApplier` aplica `AppearanceSettings.Mode` a `RequestedTheme` del contenido raíz (Sistema = `Default`) y el acento a los recursos `SystemAccentColor`, `SystemAccentColorLight1..3` y `SystemAccentColorDark1..3`, derivados de `Fill`/`Bright`. Se vuelve a aplicar en `Changed`.
  - Ciclo de vida: al activarse la ventana, `SyncScheduler.Start()`. En `Closed`, `SyncScheduler.Stop()`, se dan de baja los ViewModels y se llama a `CoreHost.Shutdown()`, en ese orden y sin bloquear con esperas sobre el hilo de interfaz más allá de lo que dura `Shutdown`. `App.UnhandledException` escribe una línea fija con el tipo de la excepción, nunca su mensaje.
  - `SettingsPage`: tarjetas Fluent (`Expander`/`SettingsCard` hechos con `Border` + `StackPanel`; sin paquetes nuevos) para Apariencia (modo con `RadioButtons` y acento con muestras), Cuentas (cada plataforma con «Vincular» o con el nombre y «Desvincular»), SteamGridDB (guardar, cambiar o quitar la clave con `PasswordBox`), Sincronización (intervalo, «Sincronizar ahora», último resultado y progreso por plataforma) y Base de datos local (estadísticas). Los textos salen de `SettingsScreen.kt`.
  - Las páginas de Inicio, Juegos, Estadísticas y Perfil son `PlaceholderPage` hasta las Tasks 8 y 9.
- [ ] **Step 1:** Portar las 15 pruebas de `nav/NavigatorTest.kt` a `NavigatorTests.cs`.
- [ ] **Step 2:** Las pruebas fallan.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Build y pruebas en verde. `dotnet run --project apps/windows/src/Logros.App -p:Platform=x64` abre la ventana con la BD real: se ven los perfiles vinculados en el panel, el cambio de tema se aplica al momento y F5 sincroniza. Cerrar la ventana durante una sincronización deja el proceso terminado en menos de 35 s (comprobar con `tasklist | grep -i Logros`).
- [ ] **Step 5:** Commit `feat(windows): armazón WinUI con navegación, tema, ciclo de vida y Ajustes`.

### Task 7: App WinUI — pantallas de vinculación (RA, Steam, PSN con WebView2 y Xbox)

**Files:**
- Create en `apps/windows/src/Logros.App/Views/Link/`: `RaLinkPage`, `SteamLinkPage`, `PsnLinkPage`, `XboxLinkPage` (`.xaml` + `.xaml.cs`) y `PsnWebLoginControl.xaml(.cs)`

**Interfaces:**
- Consumes: los `*LinkViewModel` de la Task 4; `LogrosFfiMethods.PsnAuthorizeUrl()`, `PsnCodeFromRedirect(url)`, `PsnRedirectUri()` y `PsnNpssoPageUrl()`.
- Produces:
  - Formularios con los campos, ayudas, enlaces y textos de `link/{Ra,Steam,Psn,Xbox}LinkScreen.kt` y `LinkCard.kt`. El botón principal se desactiva mientras `IsBusy`. El error se muestra en un `InfoBar`. Al salir de la página se cancela el `CancellationToken` de la operación en curso.
  - `PsnWebLoginControl` es el port de `PsnWebLogin.android.kt` sobre `WebView2`. Usa un `CoreWebView2Environment` con carpeta de datos de usuario temporal (`%TEMP%\logros-psn-<guid>`), que se borra al cerrar: así no quedan cookies de Sony y no se salta el login. Navega a `PsnAuthorizeUrl()`. En `NavigationStarting`, si la URI empieza por `PsnRedirectUri()`, cancela la navegación y entrega el código una sola vez (`PsnCodeFromRedirect`), o `LinkTexts.PsnWebLoginIncompleteMessage` si no hay código. Tiene botón «Cancelar». Si WebView2 no está disponible (excepción al crear el entorno), la página oculta el login web y deja solo el NPSSO (`psnWebLoginAvailable = false`).
  - Xbox: muestra el código y la URL. «Abrir navegador» abre `PrefilledUri` con `Launcher.LaunchUriAsync` y «Copiar código» usa el portapapeles. Después espera `FinishXboxLinkAsync` y sale de la página al terminar; si el usuario sale antes, se cancela.
- [ ] **Step 1:** Sin pruebas automáticas nuevas: la lógica está en las Tasks 1 y 4. Comprobación manual en el Step 3.
- [ ] **Step 2:** Implementar.
- [ ] **Step 3:** Build y pruebas en verde. Con `dotnet run`, vincular RetroAchievements (o Steam) con credenciales reales del dueño si están disponibles. Si no, comprobar que un usuario vacío muestra el error de validación de Kotlin y que salir durante Xbox cancela sin colgar.
- [ ] **Step 4:** Commit `feat(windows): pantallas de vinculación con WebView2 para PlayStation`.

### Task 8: App WinUI — Inicio, Juegos y detalle de juego

**Files:**
- Create en `apps/windows/src/Logros.App/`: `Views/{HomePage,GamesPage,GameDetailPage}.xaml(.cs)` y `Controls/{ProgressRing.xaml(.cs),WeeklyBarChart.cs,CumulativeChart.cs,CoverImage.xaml(.cs)}`

**Interfaces:**
- Consumes: `HomeViewModel`, `GameListViewModel`, `GameDetailViewModel` y `GameDetailMemory` (Task 5); `NavigationService` (Task 6).
- Produces:
  - `HomePage`: el destacado con carrusel (`FlipView` sobre `FeaturedUi`, con `StepFeatured`), los KPI, la actividad semanal (`WeeklyBarChart`), la lista de actividad, el resumen por plataforma, el siguiente objetivo y las alertas de sincronización (con enlace a Ajustes). Al pulsar un juego se navega a `GameDetail`.
  - `GamesPage`: chips de plataforma (`PlatformChips`), filtro, orden y una `ListView` virtualizada de `GameRowUi` con portada, progreso y etiquetas. Al volver de un detalle, la fila abierta queda seleccionada y visible (`ScrollIntoView`).
  - `GameDetailPage`: cabecera (`DetailHeader`, arte), pestañas (`TabView` o `SelectorBar` de `DetailTab`), cuadrícula o lista de logros (`AchievementRowUi`, con los ocultos revelables), orden, ocultar conseguidos, métricas y `CumulativeChart` (`ChartPoint`).
  - `CoverImage`: un `Image` con `BitmapImage` (la caché de WinUI basta en esta fase), un marcador si la URL es nula o falla y `DecodePixelWidth` ajustado al tamaño mostrado.
  - Los gráficos son controles propios (`Canvas` + `Polyline`/`Rectangle`) que se redibujan en `SizeChanged`. No se añade ninguna biblioteca de gráficos.
- [ ] **Step 1:** Implementar.
- [ ] **Step 2:** Build y pruebas en verde. Con `dotnet run` y la BD real, las tres pantallas muestran los mismos datos que `./gradlew :desktopApp:run` (comparar títulos, porcentajes y fechas de 3 juegos).
- [ ] **Step 3:** Commit `feat(windows): pantallas de Inicio, Juegos y detalle`.

### Task 9: App WinUI — Perfil y Estadísticas

**Files:**
- Create en `apps/windows/src/Logros.App/`: `Views/{ProfilePage,StatsPage}.xaml(.cs)`, `Controls/{DistributionBar.cs,LineChart.cs}` (o reutilizar `CumulativeChart` si sirve)

**Interfaces:**
- Consumes: `ProfileViewModel` y `StatsViewModel` (Task 5); `StatsFormat` (Task 3).
- Produces:
  - `ProfilePage`: banner (avatar, nombre, nivel, insignias), estadísticas (`StatUi`), vitrina (en Steam se edita: un diálogo con `ShowcaseCandidates`, que guarda con `SetShowcaseAsync`) y actividad reciente. Al pulsar un juego se navega a su detalle dentro de la sección Perfiles.
  - `StatsPage`: selector de plataforma (`AvailablePlatforms`, «Todas»), los destacados y récords, la línea acumulada, las distribuciones (rareza, rango, plataforma, categoría y completado, con sus colores de `StatsFormat`), la línea de tiempo de PSN y la actividad mensual. Las secciones vacías muestran el texto de vacío de `stats/parts/*.kt`.
- [ ] **Step 1:** Implementar.
- [ ] **Step 2:** Build y pruebas en verde. Con `dotnet run`, comparar Perfil y Estadísticas con `desktopApp` (los mismos totales y la misma distribución de rareza para «Todas» y para una plataforma).
- [ ] **Step 3:** Commit `feat(windows): pantallas de Perfil y Estadísticas`.

### Task 10: Verificación, paridad y documentación

**Files:**
- Modify: `docs/paridad-core-rust.md` (la fila `DpapiSecretStoreTest.kt` pasa a **Portada** → `apps/windows/tests/Logros.Core.Tests/DpapiSecretStoreTests.cs`; nueva sección «Interfaz de Windows (fase 6)» con cada suite de `shared/ui` y su port en C# o **No aplica** (con motivo: foco, mando, video o vista Compose); «Diferencias de la fase 6»; notas para la fase 7, entre ellas cuándo se borra `desktopApp` y la copia Kotlin de `DpapiSecretStore`), `docs/superpowers/specs/2026-12-01-core-rust-design.md` (§5: capas de `apps/windows`), `README.md` (cómo compilar y ejecutar la app de Windows)

- [ ] **Step 1:** Continuidad. Con `desktopApp` (`./gradlew :desktopApp:run`) se vincula al menos una cuenta y se sincroniza; se cierra. Luego se abre la app de Windows **sin borrar nada**: la cuenta, los juegos y la clave de SteamGridDB siguen ahí y sincronizar funciona. Después se vuelve a abrir `desktopApp` y también lee los secretos que haya escrito C#. Si no hay cuentas reales disponibles, dejar la lista de comprobación y los comandos en el informe para el dueño.
- [ ] **Step 2:** Capturas de las 6 secciones principales en `docs/superpowers/capturas/fase6-*.png` (con la app abierta, capturar la ventana con PowerShell y `System.Drawing`).
- [ ] **Step 3:** Actualizar los tres documentos.
- [ ] **Step 4:** Verificación completa: `cargo test --workspace --all-features`, clippy y fmt desde `core/`; `dotnet build` y `dotnet test` de `apps/windows/Logros.slnx`; `./gradlew :shared:ui:desktopTest :core-bindings:desktopTest :androidApp:assembleDebug` desde `apps/android/`.
- [ ] **Step 5:** Commit `docs: paridad de la fase 6 (Windows nativo)`.
