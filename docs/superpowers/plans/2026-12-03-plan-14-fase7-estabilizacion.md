# Plan 14 — Fase 7: estabilización (registros, fallos, empaquetado, rendimiento y retiro de `desktopApp`)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dejar WinUI 3 y Android listas para el uso diario y para repartirse. Para eso: registros locales sin secretos generados por el core en Rust, rastro de los fallos y aviso de cierre inesperado, instalador Velopack con actualizaciones desde GitHub Releases, APK de release firmado, flujos de publicación, una medición reproducible contra `main` (Kotlin) y el retiro de `desktopApp`.

**Architecture:**
- Un crate nuevo, `logros-log` (`core/crates/log`), concentra todo el registro: redactor de secretos, archivo diario rotado con tope de tamaño, marcador de sesión y gancho de pánicos, sobre `tracing`.
- La fachada UniFFI expone funciones libres (`init_logging`, `log_event`…) que se pueden usar antes de abrir `LogrosCore`. C# y Kotlin escriben sus líneas a través de esas funciones.
- Velopack se integra en un `Program.cs` propio de WinUI, que también impone una sola instancia.
- La medición vive en `core/tools/bench` (Rust) y en `scripts/bench/` (arnés Kotlin que se inyecta en un worktree temporal de `main`, más scripts de arranque y memoria).

**Tech Stack:**
- Rust: `tracing`, `tracing-subscriber` (con `reload`) y `chrono` (ya en el workspace).
- Windows: Velopack (paquete NuGet `Velopack` y herramienta `vpk`, **misma versión**, la última estable en NuGet al empezar la Task 6, fijada) sobre .NET 10 y Windows App SDK 2.7.0.
- Android: AGP/R8 actuales del proyecto.
- CI: GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-03-fase7-estabilizacion-design.md`. Las decisiones de su §9 prevalecen sobre §5. Diseño padre: `docs/superpowers/specs/2026-12-01-core-rust-design.md` §8. Paridad: `docs/paridad-core-rust.md`.

## Global Constraints

- **Ningún secreto en un registro ni en un aviso.** Están prohibidos tokens, claves de API, NPSSO, códigos de autorización, cookies y URLs con parámetros sensibles. Todo texto que llega al archivo pasa por `logros_log::redact` y por la lista de secretos conocidos. Ninguna capa escribe cuerpos HTTP, títulos de juegos ni identificadores de cuenta a nivel `INFO`.
- **Rutas.**
  - Windows: los registros van en `%APPDATA%\logros\logs`, que en C# es `CorePaths.LogsDir()`, igual a `ConfigDir()\logs`. La BD y `secrets.bin` siguen donde están. El instalador instala en `%LOCALAPPDATA%\Logros` y **nunca** toca `%APPDATA%\logros`.
  - Android: los registros van en `filesDir/logs`.
- **Archivos de registro:**
  - Nombre `logros.YYYY-MM-DD.log` (fecha local).
  - Se conservan los 7 más recientes. Tope de 10 MB (10 485 760 bytes) por archivo. Al alcanzarlo se escribe una sola línea `… WARN  [log] tope diario alcanzado; se descartan líneas hasta mañana` y el resto del día se descarta.
  - Formato de línea: `2026-12-03T14:05:22.123-05:00 INFO  [origen] mensaje`. Es la fecha `%Y-%m-%dT%H:%M:%S%.3f%:z` con `chrono::Local`, el nivel en mayúsculas rellenado a 5 caracteres, `[origen]` y el mensaje.
- **Nivel:** `INFO` por defecto. El ajuste `log.level` de la tabla de ajustes vale `"debug"` o `"info"` (ausente = `"info"`). Cada app lo lee después de abrir el core y llama a `set_log_level`.
- **Textos visibles (copiar tal cual):**
  - Aviso de cierre inesperado: `La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros.`
  - Sección de Ajustes: `Registros`.
  - Interruptor: `Registro detallado`, con la descripción `Guarda más detalles para diagnosticar problemas. Ocupa más espacio.`
  - Botón de Windows: `Abrir carpeta de registros`. Botón de Android: `Compartir registros`.
  - Actualización: `Hay una versión nueva ({versión}). Reiniciar para actualizar.`, con el botón `Reiniciar`.
- **Versión única:** la fuente es `[workspace.package] version` de `core/Cargo.toml`. Se replica en `apps/windows/Directory.Build.props` (`<Version>`) y en `versionName` de `apps/android/androidApp/build.gradle.kts`, con `versionCode = major*10000 + minor*100 + patch`. La primera release es `0.7.0`.
- **Sin secretos en el repositorio.** Nada de tokens en la app ni en scripts: `GithubSource` usa `accessToken: null`. El keystore de Android queda fuera del repo (`*.jks` ya está ignorado). `dist/` se añade a `.gitignore`.
- Lints del workspace: `unwrap_used`/`expect_used` prohibidos. `TreatWarningsAsErrors` sigue activo en C#. uniffi se mantiene en `=0.32.2`. Android mínimo API 29.
- **Verificación por tarea** (lo que toque):
  - Rust, desde `core/`: `cargo test --workspace --all-features`, `cargo clippy --workspace --all-targets --all-features -- -D warnings` y `cargo fmt --check`.
  - Windows: `dotnet build apps/windows/Logros.slnx -c Debug -p:Platform=x64` y `dotnet test apps/windows/Logros.slnx -p:Platform=x64`.
  - Android, desde `apps/android/`: `./gradlew :core-bindings:desktopTest :shared:ui:desktopTest :androidApp:assembleDebug`.
- Commits en español, **sin** líneas de atribución (sin `Co-Authored-By`). Sin `push`, sin etiquetas, sin borrar ramas.

## Review Focus

1. **Un secreto que aparece por un camino inesperado.** Puede ser el texto de un `reqwest::Error` con la URL completa (`?key=…`, `&y=…`), un NPSSO pegado en la vinculación, un `XBL3.0 x=…;eyJ…` o el mensaje de un pánico que formatea un token. Nada de eso debe llegar al archivo. → `redacts_*` (Task 1) y `sync_with_failures_never_logs_known_secrets` (Task 2).
2. **Abrir Logros cuando ya está abierto (Windows).** Se trae al frente la ventana existente. La segunda instancia no abre el core ni toca el marcador, y al volver a arrancar no aparece un falso «se cerró inesperadamente». → `second_session_begin_while_marker_owned_*` (Task 1) y la comprobación manual de la Task 3.
3. **Sin red o con el repositorio privado,** la comprobación de actualizaciones falla. La app arranca igual y no muestra nada al usuario: solo deja una línea `INFO`. → `Update_check_failure_is_silent` (Task 6).
4. **Carpeta de registros sin permiso o disco lleno.** `init_logging` devuelve `false`, `log_event` no hace nada y la app arranca igual. → `init_in_unwritable_dir_returns_false_and_logging_is_noop` (Task 1).
5. **Un día con muchísimo registro (modo detallado en bucle).** El archivo no pasa de 10 MB y la retención borra los más viejos. → `caps_file_at_max_bytes_with_single_warning` y `keeps_only_newest_max_files` (Task 1).

## Orden y paralelismo (para el controlador)

```
Task 1 ─► Task 2 ─┬─► Task 3 (Windows) ─► Task 6 (Velopack) ─┐
                  └─► Task 4 (Android) ──► Task 7 (APK) ──────┼─► Task 8 (CI) ─► Task 11
Task 5 (retirar desktopApp) ── en paralelo desde el inicio ───┤
Task 9 (arnés de rendimiento) ── en paralelo tras Task 2 ─────┘
Task 10 (medir y corregir) ── tras Tasks 3, 4 y 9
```

Las tareas que corran en paralelo usan worktrees separados (`isolation: "worktree"`). Al terminar, el controlador integra sus commits en `feat/core-rust` con *cherry-pick*, por orden.

---

### Task 1: crate `logros-log` — redactor, archivo rotado, marcador de sesión y pánicos

**Files:**
- Create: `core/crates/log/Cargo.toml` (`logros-log`; dependencias `tracing`, `tracing-subscriber` con `fmt`, `registry` y `std`, `chrono`, `regex`, `thiserror`; dev: `tempfile`), `core/crates/log/src/{lib.rs,redact.rs,file.rs,session.rs,panic.rs}`
- Modify: `core/Cargo.toml` (miembro `crates/log`; añade `tracing = "0.1"` y `tracing-subscriber = { version = "0.3", default-features = false, features = ["fmt", "registry", "std"] }` a `[workspace.dependencies]`, y `logros-log = { path = "crates/log" }`)
- Test: `core/crates/log/tests/{redact.rs,file.rs,session.rs,init.rs}`. `init.rs` es su propio binario de prueba porque el suscriptor global se instala una sola vez por proceso.

**Interfaces — Produces (`logros_log`):**
- `pub enum Level { Error, Warn, Info, Debug, Trace }`
- `pub struct LogSettings { pub dir: PathBuf, pub level: Level, pub max_files: usize, pub max_file_bytes: u64, pub platform_tag: String, pub also_stderr: bool }` con `LogSettings::new(dir, platform_tag)`, que pone los valores por defecto: `Info`, 7, `10 * 1024 * 1024` y `false`.
- `pub fn init(settings: LogSettings) -> bool`:
  - Instala el suscriptor global (capa de formato propia → redactor → `RollingFile`) y el gancho de pánicos.
  - Escribe una primera línea `INFO [log] inicio {platform_tag} core {CARGO_PKG_VERSION}`.
  - Devuelve `false` si no puede crear la carpeta o abrir el archivo, y entonces todo lo demás es un no-op.
  - Es idempotente: una segunda llamada devuelve lo mismo que la primera y no hace nada más.
- `pub fn set_level(level: Level)`: con `tracing_subscriber::reload`.
- `pub fn record(level: Level, origin: &str, message: &str)`: emite un evento `tracing` con `target: "app"` y el campo `origin`. La capa de formato usa `origin` como `[origen]`. Para los eventos del core, el `[origen]` es el `target` de `tracing` (p. ej. `logros_sync::engine`).
- `pub fn flush()`: vacía el archivo de forma síncrona, sin hilo de fondo: escritura con `Mutex<BufWriter<File>>` y `flush` en cada `ERROR` y aquí. Solo vacía: no toca el marcador.
- `pub fn begin_session() -> bool` y `pub fn end_session()`: usan la carpeta de `init`. Si no hubo `init` (o falló), devuelven `false` / no hacen nada. Delegan en `session::begin(dir: &Path) -> bool` y `session::end(dir: &Path)`:
  - `begin` devuelve `true` si `dir/.session` ya existía (la sesión anterior no cerró limpio) y deja el marcador creado.
  - `end` lo borra.
- `pub fn add_known_secret(value: &str)`: lista global para la redacción exacta. Ignora los valores de menos de 6 caracteres, sin contar los espacios de los extremos.
- `pub fn redact(input: &str) -> String`: lista conocida + patrones. Patrones (los valores se sustituyen por `***` y se conserva el nombre):
  - Parámetros de consulta y pares `clave=valor` o `clave: valor` con las claves `key`, `apikey`, `api_key`, `y`, `token`, `access_token`, `refresh_token`, `id_token`, `code`, `npsso`, `password`, `secret`, sin distinguir mayúsculas.
  - Las cabeceras `Authorization`, `Cookie`, `Set-Cookie` y `X-Authorization`: se tapa todo lo que sigue hasta el fin de línea.
  - JWT (`eyJ[\w-]+\.[\w-]+\.[\w-]*`).
  - `XBL3.0 x=[^;\s]+;[^\s"]+`.
  - Las secuencias alfanuméricas de 32 o más caracteres. Esto incluye el NPSSO de 64 y las claves hex de Steam, RA y SteamGridDB.
- `pub fn log_dir() -> Option<PathBuf>`
- `file::RollingFile` (pub para las pruebas): `RollingFile::open(dir, prefix: &str, max_files, max_bytes, today: Box<dyn Fn() -> NaiveDate + Send + Sync>) -> io::Result<Self>` con `write_line(&mut self, line: &str)`. Cambia de archivo cuando cambia `today()`, aplica el tope y la retención al abrir y al cambiar de día. Solo borra archivos `logros.*.log` de esa carpeta.
- Gancho de pánicos: registra `ERROR [panic] {mensaje redactado} en {archivo}:{línea}` y la traza si `RUST_BACKTRACE` está activo, hace `flush()` y llama al gancho anterior.

- [ ] **Step 1: Escribe las pruebas que fallan**
  - `redact.rs`:
    - `redacts_query_params`: `https://ra.org/API?y=ABCDEF123456&u=pepe` → `https://ra.org/API?y=***&u=pepe`. Con `key=`, `token=` y `code=` igual.
    - `redacts_authorization_and_cookie_headers`.
    - `redacts_jwt_and_xbl3`: `XBL3.0 x=123;eyJhbGciOi.eyJzdWIi.sig` no deja ni `123;` del token, ni `eyJ`.
    - `redacts_long_alnum_runs`: un NPSSO de 64 y una clave hex de 32.
    - `keeps_ordinary_text`: `sync PSN ok juegos=12 nuevos=3 en 1520 ms` queda igual.
    - `redacts_known_secrets_exactly`: `add_known_secret("pepito-clave")` → el texto se tapa. `add_known_secret("abc")` se ignora.
  - `file.rs`:
    - `rotates_by_local_day`: el reloj de prueba avanza un día y hay dos archivos.
    - `keeps_only_newest_max_files`: 10 días con `max_files = 7` dejan 7, los más nuevos. Un archivo ajeno (`otro.txt`) sigue ahí.
    - `caps_file_at_max_bytes_with_single_warning`: con `max_bytes = 1024`, escribir 100 líneas de 50 bytes deja un archivo ≤ 1024 + la longitud de la línea de aviso, con exactamente una línea `tope diario alcanzado`.
    - `reopening_same_day_appends`.
  - `session.rs`:
    - `first_begin_returns_false`.
    - `begin_after_begin_without_end_returns_true`.
    - `begin_after_end_returns_false`.
    - `second_session_begin_while_marker_owned_returns_true_documented`: documenta que el marcador es único por carpeta; por eso Windows impone una sola instancia, Task 3.
  - `init.rs`:
    - `init_writes_header_and_redacts_events`: un `init` en una carpeta temporal, luego `record(Info, "app", "token=abc123def456")` y `flush()`. El archivo contiene `INFO  [app] token=***` y la cabecera `inicio test core`.
    - `set_level_debug_lets_debug_through`.
    - `panic_is_logged_redacted`: se provoca un pánico con `std::panic::catch_unwind` cuyo mensaje lleva `key=SECRETO1234567`. El archivo contiene `[panic]` y no contiene `SECRETO1234567`.
    - `second_init_is_noop`.
  - Un binario aparte, `core/crates/log/tests/init_unwritable.rs`: `init_in_unwritable_dir_returns_false_and_logging_is_noop` usa como `dir` la ruta de un **archivo** existente; `record` y `flush` no hacen pánico.
- [ ] **Step 2:** `cargo test -p logros-log` → FAIL (el crate no existe o faltan funciones).
- [ ] **Step 3:** Implementa el crate según las Interfaces. La capa de formato es una `Layer` propia que construye la línea, la pasa por `redact` y la entrega a `RollingFile`. No uses `tracing-appender`: no tiene tope de tamaño.
- [ ] **Step 4:** `cargo test -p logros-log`, luego clippy y fmt del workspace → PASS.
- [ ] **Step 5:** Commit `feat(core): crate de registros con redacción de secretos, rotación y marcador de sesión`.

### Task 2: fachada UniFFI de registros e instrumentación del core

**Files:**
- Create: `core/crates/ffi/src/logging.rs`, `core/crates/ffi/tests/logging.rs`
- Modify:
  - `core/crates/ffi/src/lib.rs` (`mod logging` y reexportes).
  - `core/crates/ffi/src/secrets.rs`: `FfiSecretStoreAdapter` llama a `logros_log::add_known_secret` con cada valor que lee o escribe. Si el valor es JSON (tokens PSN y Xbox), también lo llama con cada cadena interior de 6 caracteres o más.
  - `core/crates/ffi/src/core.rs`: registra la apertura y la duración del drenaje de `shutdown`.
  - `core/crates/store` (apertura y migraciones), `core/crates/sync` (inicio y fin por plataforma, fase de arte), `core/crates/http` (error de transporte: solo tipo y estado), `core/crates/connectors/{psn,xbox}` (renovación de tokens: «renovado» o «fallido»): añaden la dependencia `tracing` y sus eventos.
  - `core/crates/ffi/tests/version.rs`: compara con `env!("CARGO_PKG_VERSION")`, no con `"0.1.0"`.

**Interfaces:**
- Consumes: todo `logros_log` (Task 1).
- Produces (UniFFI; los nombres generados son `initLogging`, `InitLogging`, etc.):
  - `#[derive(uniffi::Enum)] pub enum LogLevel { Error, Warn, Info, Debug }`
  - `#[derive(uniffi::Record)] pub struct LogConfig { pub dir: String, pub level: LogLevel, pub max_files: u32, pub platform_tag: String, pub also_stderr: bool }`
  - `#[uniffi::export] fn init_logging(config: LogConfig) -> bool`
  - `fn log_event(level: LogLevel, origin: String, message: String)`
  - `fn set_log_level(level: LogLevel)`
  - `fn flush_logs()`
  - `fn begin_session() -> bool`
  - `fn end_session()`
  - `fn log_dir() -> Option<String>`

  Todas van envueltas en `catch_unwind` y nunca lanzan.
- Eventos que emite el core (target y mensaje; los valores entre llaves son números o nombres de plataforma):
  - `logros_store`: `BD abierta esquema={v} migraciones={n} en {ms} ms`
  - `logros_sync`: `sync {plataforma} inicio` / `sync {plataforma} fin juegos={n} actualizados={n} omitidos={n} en {ms} ms` / `sync {plataforma} error {tipo}`, y `arte fin encontrados={n} sin_arte={n} en {ms} ms`
  - `logros_http`: `WARN error de transporte {tipo} estado={código|-}`
  - PSN/Xbox: `tokens renovados` / `WARN renovación de tokens fallida {tipo}`
  - `logros_ffi`: `core abierto` y `core cerrado drenaje={ms} ms`

- [ ] **Step 1: Escribe las pruebas que fallan** en `core/crates/ffi/tests/logging.rs`. Es un binario de prueba propio: `init_logging` una vez por proceso, en un `OnceLock` con carpeta temporal. Sigue el patrón de fakes de `tests/common`.
  - `log_event_reaches_file_redacted`.
  - `begin_end_session_roundtrip`.
  - `sync_with_failures_never_logs_known_secrets`:
    - Monta un core con conectores falsos que guardan en el `SecretStore` `steam.apiKey = "STEAMKEY0123456789ABCDEF0123456789"` y unos `psn.tokens` JSON con `access_token = "eyJhbGciOi.eyJzdWIi.firma"`.
    - Un conector falla con `Unexpected` y otro con 401.
    - Ejecuta `sync_all`, `flush_logs()` y lee el archivo.
    - Comprueba que contiene `sync` y que no contiene ninguno de los dos valores, ni `eyJ`.
  - `opening_core_logs_schema_line`.
- [ ] **Step 2:** `cargo test -p logros-ffi --test logging` → FAIL.
- [ ] **Step 3:** Implementa `logging.rs`, el registro de secretos conocidos en el adaptador y los eventos. Nunca pongas el texto de un error ajeno en el mensaje: solo su variante o tipo.
- [ ] **Step 4:** Verificación de Rust completa (Global Constraints). Además, `dotnet build` de Windows y `./gradlew :core-bindings:desktopTest` para confirmar que los bindings nuevos generan y compilan → PASS.
- [ ] **Step 5:** Commit `feat(core): fachada de registros e instrumentación de apertura, sincronización y tokens`.

### Task 3: Windows — registros, fallos, instancia única, aviso y Ajustes → Registros

**Files:**
- Create:
  - `apps/windows/src/Logros.Core/Hosting/Log.cs`
  - `apps/windows/src/Logros.App/Program.cs`
  - `apps/windows/src/Logros.Presentation/Settings/ILogsFolder.cs`
  - `apps/windows/tests/Logros.Core.Tests/LogTests.cs`
- Modify:
  - `apps/windows/src/Logros.Core/Hosting/CorePaths.cs` (`LogsDir()`).
  - `apps/windows/src/Logros.App/Logros.App.csproj` (`<DefineConstants>$(DefineConstants);DISABLE_XAML_GENERATED_MAIN</DefineConstants>`).
  - `apps/windows/src/Logros.App/App.xaml.cs` (manejadores, `begin_session`, nivel; sustituye `Debug.WriteLine`).
  - `apps/windows/src/Logros.App/Composition/AppServices.cs` (cierre limpio → `Shutdown`, `Log.Flush`, `EndSession`).
  - `apps/windows/src/Logros.App/Views/Link/PsnWebLoginControl.xaml.cs` (su `Debug.WriteLine` pasa a `Log`).
  - `apps/windows/src/Logros.Presentation/Shell/ShellViewModel.cs` (aviso).
  - `apps/windows/src/Logros.Presentation/Settings/SettingsViewModel.cs`.
  - `apps/windows/src/Logros.App/Views/SettingsPage.xaml(.cs)` y `MainWindow.xaml` (InfoBar del aviso).
  - `apps/windows/tests/Logros.Presentation.Tests/{SettingsViewModelTests.cs,ShellLogicTests.cs}` o un `ShellViewModelTests.cs` nuevo.
  - `apps/windows/tests/Logros.Core.Tests/CoreVersionTests.cs` (sin el literal `"0.1.0"`: compara con la versión de `core/Cargo.toml`, leída subiendo desde `AppContext.BaseDirectory` hasta encontrar `core/Cargo.toml`).

**Interfaces:**
- Consumes: las funciones UniFFI de la Task 2 (en C#: `LogrosFfiMethods.InitLogging`…; el nombre exacto de la clase es el que genere `uniffi-bindgen-cs`).
- Produces:
  - `public static class Log` en `Logros.Core.Hosting`:
    - `bool Init(string dir, string platformTag = "windows")`
    - `void Info(string origin, string message)`, `void Warn(string origin, string message)` y `void Error(string origin, string message, Exception? error = null)`. Con excepción añade `{Tipo}: {Message}` y `StackTrace`; el core redacta.
    - `void SetVerbose(bool verbose)`, `void Flush()`, `bool BeginSession()`, `void EndSession()` y `string? Dir`.

    Ninguna lanza. En Debug también escriben en `Debug.WriteLine`.
  - `CorePaths.LogsDir()`.
  - `public interface ILogsFolder { void Open(); }`. `Logros.App` lo implementa con `Process.Start("explorer.exe", Log.Dir)`.
  - `SettingsViewModel`:
    - `bool VerboseLogging { get; set; }`: al cambiar, escribe `put_setting("log.level", "debug" | "info")` y llama a `Log.SetVerbose`. Se carga leyendo `log.level`.
    - `IRelayCommand OpenLogsFolderCommand`. Recibe `ILogsFolder` por el constructor.
  - `ShellViewModel`: `bool ShowCrashNotice` y `string CrashNoticeText` (constante de Global Constraints), más `void DismissCrashNotice()`. Recibe `bool previousSessionCrashed` por el constructor.
- Program.cs:
  1. `[STAThread] static int Main(string[] args)`.
  2. `Log.Init(CorePaths.LogsDir())`.
  3. `WinRT.ComWrappersSupport.InitializeComWrappers()`.
  4. `AppInstance.FindOrRegisterForKey("logros-main")`. Si `!IsCurrent`, se redirige la activación con `RedirectActivationToAsync(AppInstance.GetCurrent().GetActivatedEventArgs())`, esperando de forma síncrona como en la plantilla de instancia única de Windows App SDK, y se devuelve `0` sin abrir el core ni tocar el marcador. La instancia principal se suscribe a `Activated` y trae su ventana al frente en el hilo de interfaz.
  5. `Application.Start(p => { SynchronizationContext.SetSynchronizationContext(new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread())); new App(); })`.
- App: en el constructor, `AppDomain.CurrentDomain.UnhandledException` y `TaskScheduler.UnobservedTaskException` → `Log.Error` y `Log.Flush()`. `Application.UnhandledException` igual. `OnLaunched`: `var crashed = Log.BeginSession();` antes de abrir el core. Tras abrir, lee `log.level` y llama a `Log.SetVerbose`, y le pasa `crashed` al `ShellViewModel`.

- [ ] **Step 1: Escribe las pruebas que fallan**
  - `LogTests`, en una colección xUnit no paralela: `Init_then_Info_writes_line`, `Error_with_exception_includes_type_and_redacts` (mensaje `token=abc123def456`) y `Begin_end_session`.
  - `SettingsViewModelTests`: `Verbose_toggle_persists_log_level` (activarlo deja `log.level` = `debug`; desactivarlo, `info`), `Verbose_loads_from_setting` y `Open_logs_folder_calls_port`.
  - `ShellViewModelTests`: `Crash_notice_shown_once_when_previous_session_crashed` (se oculta tras `DismissCrashNotice`) y `No_crash_notice_on_clean_start`.
- [ ] **Step 2:** `dotnet test` → FAIL.
- [ ] **Step 3:** Implementa según las Interfaces. La sección «Registros» de `SettingsPage.xaml` va al final, con un `ToggleSwitch` y un `Button` (textos de Global Constraints). El aviso es un `InfoBar` (`Severity="Warning"`, `IsClosable`) en la parte superior de `MainWindow`, enlazado a `ShowCrashNotice`.
- [ ] **Step 4:** `dotnet build` y `dotnet test` → PASS. Después comprueba a mano con `dotnet run`:
  1. Existe `%APPDATA%\logros\logs\logros.<hoy>.log` con `inicio windows`.
  2. Lanzar una segunda vez trae al frente la ventana existente y no aparece otro proceso `Logros` vivo.
  3. Tras matar el proceso con `taskkill /F`, el siguiente arranque muestra el aviso. Tras cerrar con normalidad, no lo muestra.
- [ ] **Step 5:** Commit `feat(windows): registros, fallos, instancia única y Ajustes → Registros`.

### Task 4: Android — registros, fallos, marcador de sesión, aviso y compartir registros

**Files:**
- Create:
  - `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/log/AppLog.kt`
  - `apps/android/androidApp/src/main/res/xml/file_paths.xml`
  - Las pruebas `apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/core/log/AppLogTest.kt` y `apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/settings/LogSettingsTest.kt`
- Modify:
  - `apps/android/androidApp/src/main/kotlin/dev/logros/android/{LogrosApplication.kt,MainActivity.kt,sync/SyncWorker.kt}` y `AndroidManifest.xml` (un `FileProvider` con autoridad `dev.logros.android.logs`).
  - `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt` (y su ViewModel o estado).
  - `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt` (aviso).
  - El módulo de DI de Android (`androidModule`) para inyectar el puerto de compartir.
  - `apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/core/ffi/CoreVersionTest.kt`: sin el literal; lee `core/Cargo.toml` desde la raíz del repo.

**Interfaces:**
- Consumes: las funciones UniFFI de la Task 2 (`dev.logros.core.ffi.initLogging`…).
- Produces:
  - `object AppLog` (commonMain):
    - `fun init(dir: String, platformTag: String): Boolean`
    - `fun info(origin: String, message: String)`, `fun warn(origin: String, message: String)` y `fun error(origin: String, message: String, error: Throwable? = null)`. Con error añade `${error::class.simpleName}: ${error.message}` y `stackTraceToString()`.
    - `fun setVerbose(verbose: Boolean)`, `fun flush()`, `fun beginSession(): Boolean`, `fun endSession()` y `val dir: String?`.
    - `var mirror: ((level: String, origin: String, message: String) -> Unit)?`: la app Android lo apunta a `android.util.Log` (tag `Logros`).

    Ninguna lanza: todas van envueltas en `runCatching`.
  - Puerto `interface LogSharing { fun shareLatest() }` en `shared/ui`. Android lo implementa: `FileProvider.getUriForFile` del `logros.*.log` más reciente e `Intent.ACTION_SEND` (`text/plain`) con `FLAG_GRANT_READ_URI_PERMISSION` y un selector. En las pruebas, un fake.
  - El estado de Ajustes añade `verboseLogging: Boolean` y `onVerboseLoggingChange` (persiste `log.level` por `SettingsStore` y llama a `AppLog.setVerbose`), y la acción `Compartir registros`.
  - El aviso de cierre inesperado lo muestra `AppShell` una vez: es un estado `crashNotice: Boolean` que se descarta al pulsar o tras unos segundos, con el texto de Global Constraints. Se alimenta desde `MainActivity`.
- Ciclo de vida:
  - `LogrosApplication.onCreate`: primero `AppLog.init(filesDir.resolve("logs").path, "android")` y el espejo a logcat. Después `Thread.setDefaultUncaughtExceptionHandler`, que hace `AppLog.error` y `flush` y encadena el anterior. Sustituye los `Log.i`/`Log.e` actuales por `AppLog`. Tras abrir el core, lee `log.level` y llama a `setVerbose`.
  - `MainActivity.onStart`: `val crashed = AppLog.beginSession()`. Si `crashed` y es el primer `onStart` del proceso, activa el aviso. `onStop`: `AppLog.endSession()`.
  - `SyncWorker`: registra el inicio, el fin y el fallo (tipo, nunca el mensaje ajeno). No toca el marcador.
  - **No** se añade `CoroutineExceptionHandler` a `AppScope` (spec §9.4).

- [ ] **Step 1: Escribe las pruebas que fallan**
  - `AppLogTest`: `init_then_info_writes_line_and_mirror_receives_it` y `error_with_throwable_includes_type`. Cada uno usa su propia carpeta temporal, pero `init` es único por proceso, así que la prueba inicializa una vez en un `companion`/`lazy` y comprueba el contenido del archivo.
  - `LogSettingsTest`: `verbose_toggle_persists_log_level`, `share_logs_calls_port` y `crash_notice_shown_once`.
- [ ] **Step 2:** `./gradlew :core-bindings:desktopTest :shared:ui:desktopTest` → FAIL.
- [ ] **Step 3:** Implementa según las Interfaces. Copia los textos tal cual.
- [ ] **Step 4:** Verificación de Android (Global Constraints) → PASS. Después, en el emulador `Pixel_9_Pro`:
  1. Instala la app de depuración, ábrela y comprueba con `adb shell run-as dev.logros.android ls files/logs` que existe `logros.<hoy>.log`.
  2. Mata la app en primer plano (`adb shell am force-stop` con la actividad visible) y vuelve a abrirla: aparece el aviso.
  3. Mándala a segundo plano, mata el proceso y vuelve a abrirla: no aparece.
- [ ] **Step 5:** Commit `feat(android): registros, fallos, aviso de cierre inesperado y compartir registros`.

### Task 5: retirar `desktopApp` y la copia Kotlin de DPAPI

**Files:**
- Delete:
  - `apps/android/desktopApp/` completo, incluido `hs_err_pid*.log`.
  - `apps/android/core-bindings/src/desktopMain/kotlin/dev/logros/data/secrets/DpapiSecretStore.kt` y `apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/data/secrets/DpapiSecretStoreTest.kt`.
  - Lo que solo usaba la app en `apps/android/shared/ui/src/desktopMain/` (`DesktopModule.kt`, `PsnWebLogin.desktop.kt`, `BackgroundVideoPlayers.kt`, `Platform.desktop.kt`). Se borra solo si ningún `expect` ni ninguna prueba de `desktopTest` lo necesita; si un `actual` hace falta, se deja la versión mínima con el comentario `// Solo para las pruebas JVM; no hay app de escritorio desde la fase 7.`
- Modify:
  - `apps/android/settings.gradle.kts` (quita `include(":desktopApp")`).
  - `gradle/libs.versions.toml` y los `build.gradle.kts` (quita las dependencias que solo usaba la app: reproductor de vídeo de escritorio, `compose.desktop.currentOs` fuera de las pruebas, etc.).
  - `.gitignore`, si hace falta.

**Interfaces:** ninguna nueva. El destino JVM se sigue llamando `desktop`: no lo renombres (decisión de esta fase, para no tocar las 40 suites).

- [ ] **Step 1:** Antes de borrar nada, cuenta las pruebas JVM: `./gradlew :core-bindings:desktopTest :shared:ui:desktopTest` y suma los `tests="…"` de `build/test-results/desktopTest/*.xml` de los dos módulos. Anota el total N.
- [ ] **Step 2:** Borra y ajusta según Files.
- [ ] **Step 3:** `./gradlew :core-bindings:desktopTest :shared:ui:desktopTest :androidApp:assembleDebug` → PASS. El total de pruebas tiene que ser N − 6 (las 6 de `DpapiSecretStoreTest`) o N − 6 + las nuevas, si esta tarea corre después de la Task 4. `./gradlew projects` ya no lista `:desktopApp`.
- [ ] **Step 4:** Commit `chore(android): retira desktopApp y la copia Kotlin de DPAPI`.

### Task 6: Windows — Velopack, actualizaciones, versión única y script de empaquetado

**Files:**
- Create:
  - `apps/windows/src/Logros.App/Updates/VelopackUpdateService.cs`
  - `apps/windows/src/Logros.Presentation/Shell/IUpdateService.cs`
  - `apps/windows/src/Logros.App/Assets/logros.ico` (provisional: un trofeo simple en el morado del acento, 16–256 px)
  - `scripts/version.sh`
  - `scripts/package-windows.ps1`
  - `apps/windows/tests/Logros.Presentation.Tests/UpdateTests.cs`
- Modify:
  - `apps/windows/Directory.Packages.props` (`Velopack`).
  - `apps/windows/Directory.Build.props` (`<Version>0.7.0</Version>`).
  - `apps/windows/src/Logros.App/Logros.App.csproj` (paquete Velopack, `ApplicationIcon`).
  - `apps/windows/src/Logros.App/Program.cs` (primera línea de `Main`: `VelopackApp.Build().Run();`, antes de `Log.Init`).
  - `ShellViewModel` y `MainWindow.xaml` (InfoBar de actualización).
  - `core/Cargo.toml` (`version = "0.7.0"`).
  - `apps/android/androidApp/build.gradle.kts` (`versionName = "0.7.0"`, `versionCode = 700`).
  - `scripts/setup-toolchain.sh` (`dotnet tool install -g vpk --version <la fijada>`).
  - `.gitignore` (`dist/`).

**Interfaces:**
- Produces:
  - `public interface IUpdateService { bool IsInstalled { get; } Task<string?> CheckAndDownloadAsync(CancellationToken ct); void ApplyAndRestart(); }`. Devuelve la versión descargada o `null`.
  - `VelopackUpdateService` usa `new UpdateManager(new GithubSource("https://github.com/JBossa/tracker-achievements", null, false))`.
    - `CheckAndDownloadAsync` atrapa **todo**: registra `Log.Info("update", "comprobación fallida {Tipo}")` y devuelve `null`.
    - Si `!IsInstalled`, devuelve `null` sin llamar a la red.
  - `ShellViewModel`:
    - `string? UpdateVersion` y `string UpdateText`, que es `Hay una versión nueva ({v}). Reiniciar para actualizar.`.
    - `IRelayCommand RestartToUpdateCommand`: pide al `AppServices` el cierre limpio (`Shutdown`, `Log.Flush`, `EndSession`) y luego `ApplyAndRestart`. Recibe por el constructor el `IUpdateService` y una `Func<Task>` de cierre limpio.
    - `Task StartUpdateChecksAsync(TimeSpan firstDelay, TimeSpan interval, CancellationToken ct)`: la primera comprobación a los 10 s y luego cada 24 h. La app la lanza tras conectar la ventana.
  - `scripts/version.sh <x.y.z>`: valida el semver. Reescribe los tres sitios de Global Constraints (versión de Cargo, `<Version>`, `versionName` y `versionCode`) y ejecuta `cargo update -w` para el `Cargo.lock`. Con `--check <tag>`, sale con código distinto de cero si la etiqueta `vX.Y.Z` no coincide con alguno.
  - `scripts/package-windows.ps1 [-Version x.y.z] [-SignParams "…"]`:
    1. Lee la versión de `core/Cargo.toml` si no se pasa.
    2. `dotnet publish apps/windows/src/Logros.App -c Release -r win-x64 --self-contained -p:Platform=x64 -o dist/windows/publish`.
    3. `vpk pack --packId Logros --packVersion $v --packDir dist/windows/publish --mainExe Logros.exe --packTitle Logros --icon apps/windows/src/Logros.App/Assets/logros.ico --outputDir dist/windows/releases`, añadiendo `--signParams` si se pasa.
    4. Comprueba que existe `dist/windows/releases/Logros-win-Setup.exe`.

- [ ] **Step 1: Escribe las pruebas que fallan** (`UpdateTests`, con un `FakeUpdateService`):
  - `Update_check_failure_is_silent`: el fake lanza una excepción o devuelve `null`, y `UpdateVersion` sigue en `null` sin excepción.
  - `Shows_update_text_with_version`.
  - `Restart_runs_clean_shutdown_before_apply`: comprueba el orden de las llamadas.
  - `Not_installed_skips_checks`.
- [ ] **Step 2:** `dotnet test` → FAIL.
- [ ] **Step 3:** Implementa. Fija la versión de Velopack en `Directory.Packages.props` y la misma en `setup-toolchain.sh`.
- [ ] **Step 4:** `dotnet build`, `dotnet test` y `bash scripts/version.sh --check v0.7.0` → PASS. Ejecuta `pwsh scripts/package-windows.ps1` → existe `Setup.exe`. Después, a mano:
  1. Instala con `Setup.exe` (por usuario). La app arranca con los datos de `%APPDATA%\logros` y escribe el registro.
  2. Desinstala desde Configuración → Aplicaciones: `%APPDATA%\logros` sigue intacto. Haz una copia de seguridad de `%APPDATA%\logros` antes de la prueba y compara después.
  3. Reinstala para dejarla como estaba.
- [ ] **Step 5:** Commit `feat(windows): instalador Velopack, actualizaciones y versión única 0.7.0`.

### Task 7: Android — release firmado, R8 y script

**Files:**
- Create: `apps/android/androidApp/proguard-rules.pro`, `scripts/package-android.sh`
- Modify: `apps/android/androidApp/build.gradle.kts`

**Interfaces:**
- `signingConfigs.create("release")` lee las propiedades de Gradle o las variables de entorno `LOGROS_KEYSTORE` (ruta), `LOGROS_KEYSTORE_PASSWORD`, `LOGROS_KEY_ALIAS` y `LOGROS_KEY_PASSWORD`. Si falta alguna, `buildTypes.release` usa `signingConfigs.debug` y registra `logger.warn("Release firmado con la clave de depuración: faltan LOGROS_KEYSTORE…")`.
- `buildTypes.release`: `isMinifyEnabled = true` y `isShrinkResources = true`, con `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`. Reglas mínimas: `-keep class com.sun.jna.** { *; }`, `-keep class * implements com.sun.jna.** { *; }`, `-keep class dev.logros.core.ffi.** { *; }` y `-dontwarn java.awt.**`. Añade lo que pida R8.
- `scripts/package-android.sh`: ejecuta `./gradlew :androidApp:assembleRelease` y copia el APK a `dist/android/logros-<versión>.apk` (la versión sale de `core/Cargo.toml`).

- [ ] **Step 1:** `./gradlew :androidApp:assembleRelease` sin keystore → compila y avisa.
- [ ] **Step 2:** En el emulador `Pixel_9_Pro`, instala el APK de release y comprueba:
  1. Arranca y llega a Inicio.
  2. Ajustes abre.
  3. La pantalla de vinculación de RetroAchievements carga.
  4. No hay `UnsatisfiedLinkError` ni `ClassNotFoundException` en `adb logcat`.

  Si R8 rompe algo que no se arregla con reglas razonables en dos intentos, deja `isMinifyEnabled = false` e `isShrinkResources = false` con un comentario del motivo, y anótalo en el informe.
- [ ] **Step 3:** `bash scripts/package-android.sh` → existe `dist/android/logros-0.7.0.apk`.
- [ ] **Step 4:** Commit `feat(android): release firmado con R8 y script de empaquetado`.

### Task 8: flujos de GitHub Actions

**Files:**
- Create: `.github/workflows/release.yml`, `.github/workflows/ci.yml`

**Interfaces:**
- `release.yml`:
  - Se dispara con `on: push: tags: ['v*']` y con `workflow_dispatch`. `permissions: contents: write`.
  - Trabajo `windows` (`windows-latest`):
    1. checkout.
    2. `bash scripts/version.sh --check ${{ github.ref_name }}` (se omite con `workflow_dispatch`).
    3. Toolchain de Rust (lee `core/rust-toolchain.toml`) y caché de `core/target`.
    4. `cargo install uniffi-bindgen-cs --git https://github.com/NordSecurity/uniffi-bindgen-cs --tag v0.12.0+v0.32.0 --locked`, cacheado.
    5. `actions/setup-dotnet` con la versión de `global.json`.
    6. `dotnet tool install -g vpk --version <fijada>`.
    7. `cargo test --workspace --all-features` en `core/`.
    8. `dotnet test apps/windows/Logros.slnx -p:Platform=x64`.
    9. `pwsh scripts/package-windows.ps1`.
    10. `vpk upload github --repoUrl https://github.com/${{ github.repository }} --publish --releaseName "Logros ${{ github.ref_name }}" --tag ${{ github.ref_name }} --token ${{ secrets.GITHUB_TOKEN }} --outputDir dist/windows/releases`.
  - Trabajo `android` (`ubuntu-latest`, con `needs: windows` para que la release ya exista):
    1. checkout y JDK 21 (`actions/setup-java`, temurin).
    2. `android-actions/setup-android` con el NDK `28.2.13676358`.
    3. Rust, `cargo install cargo-ndk --version 4.1.2 --locked` y `local.properties` con `sdk.dir`.
    4. Keystore desde `secrets.ANDROID_KEYSTORE_BASE64`, decodificado a `$RUNNER_TEMP/release.jks`, más las variables `LOGROS_*` desde secretos.
    5. `bash scripts/package-android.sh`.
    6. `gh release upload ${{ github.ref_name }} dist/android/*.apk --clobber`.
- `ci.yml`: en `pull_request` y en `workflow_dispatch` (**no** en push, para no gastar minutos del repo privado). Trabajo `rust` en Ubuntu con test, clippy y fmt. Trabajo `windows` con `dotnet test`. Trabajo `android-jvm` en Ubuntu con `./gradlew :core-bindings:desktopTest :shared:ui:desktopTest`.
- Versiones de las acciones fijadas a la etiqueta mayor actual (`actions/checkout@v5` o la que esté vigente).

- [ ] **Step 1:** Escribe los dos flujos.
- [ ] **Step 2:** Valida con `actionlint` si está instalado (`go install` o binario). Si no, con `python -c "import yaml,sys;yaml.safe_load(open(sys.argv[1]))"` para cada archivo, y revisa a mano los nombres de los secretos contra la Task 7. No se hace push ni se dispara nada.
- [ ] **Step 3:** Commit `ci: flujos de publicación por etiqueta y de comprobación en pull requests`.

### Task 9: arnés de rendimiento (Rust, Kotlin de `main` y apps)

**Files:**
- Create:
  - `core/tools/bench/Cargo.toml` (`logros-bench`, `publish = false`) y `core/tools/bench/src/main.rs`.
  - `scripts/bench/kotlin/BenchMain.kt`.
  - `scripts/bench/run.ps1`.
  - `scripts/bench/README.md` (cómo se ejecuta y qué mide).
- Modify: `core/Cargo.toml` (miembro `tools/bench`).

**Interfaces:**
- `logros-bench --db <ruta> --runs <n> --warmup <n> --out <json>`:
  1. Copia la BD a una carpeta temporal en cada medición de apertura.
  2. Mide en ms (mediana y p95): `open_migrate`, `game_list`, `game_detail_top20` (los 20 juegos con más logros, la suma de las 20 llamadas), `recent_unlocks_50`, `stats_report`, `unlock_stats` y `database_stats`.
  3. Usa `logros-store` y `logros-metrics` directamente, sin red y sin `SecretStore`.
  4. Salida JSON: `{ "impl": "rust", "metrics": { "<nombre>": { "median_ms": f64, "p95_ms": f64 } } }`.
- `BenchMain.kt`: las mismas operaciones con las clases Kotlin de `main` (`SqlAchievementRepository` y las consultas de estadísticas y métricas de `shared/data` y `shared/core` en `main`). Mismos argumentos y mismo JSON, con `"impl": "kotlin"`. Las métricas sin equivalente se omiten.
- `scripts/bench/run.ps1 -Db <ruta> [-Runs 30] [-AppRuns 10] [-SkipApps] [-SkipAndroid]`:
  1. Copia `logros.db` (**nunca** `secrets.bin`) a `$env:TEMP\logros-bench\data\logros\logros.db` y fija `sync_interval` a desactivado en la copia, con el mismo `UPDATE` o `INSERT OR REPLACE` en la tabla de ajustes que usa `set_sync_interval`.
  2. `cargo run --release -p logros-bench`.
  3. Crea un worktree temporal de `main` en `..\tracker-achievements-bench-main` con `git worktree add --detach … main`. Copia `BenchMain.kt` a `apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/bench/` (o a la ruta equivalente que tenga `main`), lo ejecuta con un `JavaExec` temporal o `./gradlew :desktopApp:run` con la clase principal sobrescrita y guarda el JSON.
  4. Capa app: compara `dist/windows/publish/Logros.exe` (o `dotnet publish` Release si no existe) con `desktopApp` de `main` (`./gradlew :desktopApp:createDistributable` en el worktree y su `.exe`).
     - Lanza `AppRuns` veces cada una con `APPDATA` apuntando a `$env:TEMP\logros-bench\data`.
     - Mide el tiempo desde que se lanza hasta que `Process.MainWindowHandle != 0` y el título de la ventana no está vacío (sondeo cada 10 ms).
     - A los 10 s mide la memoria (`WorkingSet64` y `PrivateMemorySize64`, sumando los procesos hijo de WebView2 si los hay) y cierra la app con `CloseMainWindow`.
  5. Android, si `adb devices` lista algo y no se pasa `-SkipAndroid`:
     - Compila el APK de release de `main` en el worktree y el de la rama.
     - Para cada uno, en turnos: desinstala, instala, hace `am force-stop` y luego `am start -W -n dev.logros.android/.MainActivity` `AppRuns` veces. Guarda `TotalTime`.
     - Al terminar reinstala el APK de la rama.
  6. Escribe `scripts/bench/out/results.json` (ignorado) y una tabla Markdown por la salida estándar.
  7. **Siempre** elimina el worktree (`git worktree remove --force`) en un `finally`.

- [ ] **Step 1:** Implementa `logros-bench` y pruébalo sobre `core/fixtures` (el snapshot `6.db`, o una BD generada con `--synthetic 2000x30`: N juegos con M logros cada uno, para tener volumen) → produce JSON válido.
- [ ] **Step 2:** Implementa `BenchMain.kt` y `run.ps1`. Ejecútalo una vez con `-SkipApps -SkipAndroid` sobre la BD sintética → dos JSON y la tabla.
- [ ] **Step 3:** Verificación de Rust (Global Constraints) → PASS. `git worktree list` no deja restos.
- [ ] **Step 4:** Commit `feat(bench): arnés de rendimiento contra la versión Kotlin de main`.

### Task 10: medir, investigar regresiones y documentar

**Files:**
- Create: `docs/rendimiento-core-rust.md`
- Modify: lo que exija una regresión, si la hay (con sus pruebas).

- [ ] **Step 1:** Ejecuta `scripts/bench/run.ps1 -Db "$env:APPDATA\logros\logros.db"`, con apps y Android si hay emulador. Arranca primero el emulador `Pixel_9_Pro` si no está corriendo. Ejecuta también la BD sintética grande.
- [ ] **Step 2:** Para cada métrica con equivalente (spec §9.6) cuya mediana en Rust sea más de un 10 % peor que en Kotlin:
  1. Perfila (`cargo flamegraph`, si está, o `tracing` con tiempos).
  2. Corrige en el crate que toque, con una prueba si cambia el comportamiento.
  3. Vuelve a medir.

  Si no se puede corregir sin rediseñar, documenta la causa y el motivo.
- [ ] **Step 3:** Escribe `docs/rendimiento-core-rust.md` con:
  - La máquina (CPU, RAM, versión de Windows), la fecha y el commit de cada lado.
  - El tamaño de los datos (juegos y logros).
  - Una tabla por capa: Kotlin, Rust y la diferencia en %.
  - Las métricas solo de Rust, como referencia.
  - Conclusiones y cómo repetir la medición.

  La BD real del dueño **no** se versiona ni se copia al repo: solo sus tamaños.
- [ ] **Step 4:** Commit `docs: medición de rendimiento del core en Rust frente a Kotlin`, más los `perf(...)` que haga falta por separado.

### Task 11: paridad, documentación y verificación final

**Files:**
- Modify: `docs/paridad-core-rust.md`, `README.md`, `docs/superpowers/specs/2026-12-01-core-rust-design.md` (§8, §9) y `docs/superpowers/specs/2026-12-03-fase7-estabilizacion-design.md` (estado).

- [ ] **Step 1:** `docs/paridad-core-rust.md`:
  1. Sección «Fase 7».
  2. La fila de `DpapiSecretStoreTest.kt` pasa a «la copia Kotlin se borró en la fase 7».
  3. Las suites nuevas: `logros-log`, `ffi/tests/logging.rs`, `LogTests`, `UpdateTests`, `AppLogTest` y `LogSettingsTest`.
  4. El enlace a `rendimiento-core-rust.md`.
  5. La confirmación de que no queda ninguna fila **Pendiente**.
- [ ] **Step 2:** README:
  - Cambia a «Fase 7 de 8».
  - Saca `desktopApp` del árbol y de los comandos, y quita la nota de «una sola app de escritorio a la vez».
  - Sección «Instalar en Windows»: `Setup.exe`, el aviso de SmartScreen («Más información → Ejecutar de todas formas») y que la app se actualiza sola cuando las releases son accesibles. Con el repo privado eso no funciona y hay que descargar el instalador a mano.
  - «Registros»: rutas y cómo activar el registro detallado.
  - «Publicar una versión»: `scripts/version.sh x.y.z`, commit, etiqueta `vx.y.z` y push de la etiqueta (lo hace el dueño).
  - «Keystore de Android»: el comando `keytool -genkeypair -v -keystore logros-release.jks -alias logros -keyalg RSA -keysize 4096 -validity 10000` y los secretos de GitHub.
- [ ] **Step 3:** Diseño padre: en §8, la fase 7 queda «hecha el 2026-12-0X», y en §9 se anota que se usa Velopack en lugar de MSIX.
- [ ] **Step 4:** Verificación completa: Rust, Windows, Android (`desktopTest` y `assembleRelease`), `pwsh scripts/package-windows.ps1` y `bash scripts/version.sh --check v0.7.0` → todo en verde. Pega las cifras de pruebas en el informe.
- [ ] **Step 5:** Commit `docs: cierre de la fase 7 (paridad, README y diseño)`.
