# Diseño — Fase 7: estabilización

**Fecha:** 2026-12-03
**Rama:** `feat/core-rust`
**Estado:** aprobado por el dueño ("haz tus recomendados").
**Diseño padre:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (§8, fase 7).

## 1. Intención

Cerrar la migración al core en Rust dejando las dos apps (WinUI 3 y Android) listas para usarse a diario y para repartirse: que cuando algo falle quede rastro local útil y sin secretos, que la app de Windows se instale con un clic y se actualice sola, que haya pruebas con números de que la versión nueva no es más lenta que la Kotlin, y retirar el escritorio Compose (`desktopApp`).

El dueño confirmó (2026-12-03) que WinUI ya cubre todo lo de `desktopApp`, incluidas las dos comprobaciones manuales que quedaban: `secrets.bin` reescrito por C# leído por Compose, y el login PSN completo por WebView2.

## 2. Objetivos, no-objetivos y anti-objetivos

**Objetivos:**
1. **Registros** locales con rotación, comunes a las dos apps, generados por el core en Rust.
2. **Manejo de fallos:** pánicos de Rust, excepciones no controladas de C# y de Kotlin quedan registrados; al siguiente arranque se avisa de que la app se cerró inesperadamente.
3. **Empaquetado de Windows** con Velopack: instalador `Setup.exe` por usuario, actualizaciones automáticas desde GitHub Releases.
4. **Release de Android** firmado (APK) con un keystore fuera del repositorio.
5. **Flujo de publicación** en GitHub Actions disparado por etiqueta `v*`.
6. **Medición de rendimiento** reproducible contra `main` (Kotlin), con resultados versionados en `docs/rendimiento-core-rust.md`.
7. **Borrar `desktopApp`** y la copia Kotlin de `DpapiSecretStore`, sin perder las pruebas de interfaz que corren en la JVM.
8. Lista de paridad cerrada y README/diseño padre actualizados (la migración pasa a "fase 7 de 8 hecha").

**No-objetivos:** telemetría o envío de informes de fallos a un servidor (el proyecto es local-first y sin backend); MSIX o Microsoft Store; firma de código de Windows con certificado (se deja preparado el hueco, no se compra nada); publicar en Google Play; funciones nuevas; rediseño UI.

**Anti-objetivos (fracaso aunque "funcione"):**
- Que un token, clave de API, NPSSO, código de autorización, cookie o URL con parámetros sensibles aparezca en un registro o en un aviso de fallo.
- Que el instalador o una actualización borre o mueva `%APPDATA%\logros` (BD y `secrets.bin`).
- Que el registro haga más lenta la app o crezca sin límite en disco.
- Que el sistema de actualizaciones impida arrancar sin red o con el repositorio privado.
- Que se pierdan las ~40 suites de pruebas de interfaz Compose al borrar `desktopApp`.

## 3. Restricciones

- Todas las del diseño padre (§3): uniffi 0.32.x, API 29, commits en español sin atribución, sin `push` ni borrar ramas.
- El repositorio de GitHub es **privado** hoy. No se incrusta ningún token en la app.
- La BD y los secretos siguen en `%APPDATA%\logros` (Windows) y en el almacenamiento interno de la app (Android). El instalador no los toca.
- Lints del workspace: `unwrap_used` y `expect_used` prohibidos; `cargo clippy -- -D warnings` en verde.
- WinUI sigue siendo self-contained (`WindowsAppSDKSelfContained=true`) y win-x64.

## 4. Enfoques considerados

### 4.1 Empaquetado de Windows

| Enfoque | Ventajas | Inconvenientes | Decisión |
|---|---|---|---|
| **Velopack + GitHub Releases** | Instalación por usuario sin admin, actualizaciones delta automáticas, no exige certificado, buen soporte .NET | SmartScreen avisa la primera vez sin firma; actualizaciones desde repo privado no funcionan sin token | **Elegido por el dueño** |
| MSIX | Paquete "nativo", desinstalación limpia | Exige certificado de confianza o Store; virtualiza `%APPDATA%` y rompería la ruta compartida | Descartado |
| Zip portable | Trivial | Sin accesos directos ni actualizaciones | Descartado |

### 4.2 Registros

| Enfoque | Ventajas | Inconvenientes | Decisión |
|---|---|---|---|
| **El core en Rust escribe el registro; las apps le pasan sus líneas por la fachada** | Un formato, una rotación y un filtro de secretos; los pánicos de Rust se registran solos | Las apps dependen del core para registrar (antes de abrirlo hay que inicializar el registro) | **Elegido** |
| Registrador por plataforma (Serilog / logcat) y Rust reenvía por callback | Idiomático en cada lado | Filtro de secretos triplicado; callbacks desde hilos de tokio frágiles; registro de pánicos más difícil | Descartado |

### 4.3 Medición de rendimiento

| Enfoque | Ventajas | Inconvenientes | Decisión |
|---|---|---|---|
| **Arnés por capas: núcleo (Rust vs Kotlin JVM sobre la misma BD) + app (arranque y memoria de WinUI vs `desktopApp` de `main`)** | Compara lo que el usuario nota y aísla el core; reproducible con un script | Hay que inyectar un arnés temporal en un worktree de `main` | **Elegido** |
| Solo cronómetro manual | Barato | No reproducible, no sirve como criterio de "sin regresiones" | Descartado |

## 5. Diseño

### 5.1 Registros (core en Rust)

- Nuevo módulo en `logros-ffi` (o crate `logros-log` si el constructor lo ve más limpio) basado en `tracing` + `tracing-subscriber` + `tracing-appender` (rotación diaria).
- **Fachada nueva** (funciones libres, utilizables antes de construir `LogrosCore`):
  - `init_logging(config: LogConfig) -> Result<(), CoreError>` — `LogConfig { dir: String, level: LogLevel, max_files: u32, platform_tag: String, also_stderr: bool }`. Idempotente: la segunda llamada no hace nada (y no falla).
  - `log_event(level: LogLevel, origin: String, message: String)` — para que C#/Kotlin escriban en el mismo archivo. Nunca lanza.
  - `log_dir() -> Option<String>` y `last_session_crashed() -> bool` (ver 5.2).
  - `flush_logs()` — se llama al cerrar.
- **Formato:** una línea por evento: `2026-12-03T14:05:22.123-05:00 INFO  [core::sync] mensaje k=v`. Texto plano UTF-8, fácil de adjuntar a un issue.
- **Retención:** archivos `logros.YYYY-MM-DD.log`, se conservan los últimos `max_files` (por defecto 7) y como tope 10 MB por archivo (si se supera, se trunca esa jornada con una línea de aviso). Escritura no bloqueante (`tracing_appender::non_blocking`) con su guardia guardada en un `OnceLock` global.
- **Filtro de secretos (obligatorio, probado):** toda línea pasa por un redactor antes de escribirse:
  - Valores de parámetros de consulta y de cabeceras sensibles (`key`, `apikey`, `y`, `token`, `access_token`, `refresh_token`, `code`, `npsso`, `Authorization`, `Cookie`, `X-Authorization`, etc.) → `***`.
  - Cadenas con forma de JWT, de token de Xbox (`XBL3.0 x=…`), NPSSO (64 caracteres alfanuméricos) y claves de API de Steam/RA/SteamGridDB (hex/alfanuméricas de 32+) → `***`.
  - Los valores guardados en el `SecretStore` que se conocen en tiempo de ejecución se añaden a una lista de redacción exacta.
  - Pruebas con fixtures que contienen cada tipo de secreto.
- **Qué registra el core (nivel INFO por defecto, DEBUG configurable):** apertura de la BD (versión de esquema, migraciones aplicadas, duración), inicio/fin de cada sincronización por plataforma con contadores y duración, errores de conector (tipo y estado HTTP, nunca el cuerpo), renovaciones de tokens (solo "renovado/fallido"), fase de arte, `shutdown` (duración del drenaje). Nada de títulos de juegos ni identificadores de cuenta a nivel INFO.
- **Nivel:** ajuste `log_level` en la tabla de ajustes (INFO por defecto); Ajustes de cada app ofrece "Registro detallado" (DEBUG) — opcional para el constructor si complica, pero el valor se lee al iniciar.
- **Windows:** `dir = %APPDATA%\logros\logs`. `App` llama a `init_logging` antes de nada en el arranque. Un `Logros.Core.Logging.Log` estático envuelve `log_event` (con `Debug.WriteLine` además en Debug). Se sustituyen los `Debug.WriteLine` actuales.
- **Android:** `dir = filesDir/logs`, `also_stderr = false`, y además las líneas de la app Kotlin van a logcat. `LogrosApplication.onCreate` llama a `init_logging` primero. Envoltorio Kotlin `dev.logros.core.log.Log` en `core-bindings` (commonMain) que llama a `logEvent`; se sustituyen los `android.util.Log` actuales del arranque.

### 5.2 Manejo de fallos

- **Pánicos de Rust:** `std::panic::set_hook` instalado por `init_logging`: registra mensaje y ubicación (y backtrace si `RUST_BACKTRACE` lo pide) a nivel ERROR, pasando por el redactor, y encadena el hook anterior. Los `catch_unwind` existentes siguen devolviendo `CoreError::Unexpected`. Las tareas de tokio que hacen pánico también quedan registradas por el hook.
- **Marcador de sesión:** `init_logging` crea `logs/.session` y comprueba si ya existía (sesión anterior sin cierre limpio) → `last_session_crashed()`. `flush_logs()` en el cierre limpio lo borra. Si la app se cierra de forma limpia por el sistema (Android mata el proceso en segundo plano) no debe contarse como fallo: en Android el marcador solo se escribe mientras haya una Activity visible (se crea en `onStart` de la actividad principal, se borra en `onStop`); el constructor puede ajustar el mecanismo manteniendo esa semántica.
- **C# (WinUI):** `Application.UnhandledException`, `AppDomain.CurrentDomain.UnhandledException` y `TaskScheduler.UnobservedTaskException` → `Log.Error` con tipo, mensaje redactado y pila; `flush_logs()` antes de que el proceso muera. Las `async void` existentes conservan su try/catch y registran.
- **Kotlin (Android):** `Thread.setDefaultUncaughtExceptionHandler` que registra y encadena el anterior; el `CoroutineExceptionHandler` de `AppScope` también registra. `SyncWorker` registra inicio/fin/fallo.
- **Aviso al usuario:** si `last_session_crashed()`, al arrancar se muestra un aviso no bloqueante (InfoBar en WinUI, Snackbar/aviso en Compose): "La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros." Se muestra una vez.
- **Ajustes:** sección "Registros" con "Abrir carpeta de registros" (WinUI: abre el Explorador; Android: "Compartir registros" con un `Intent.ACTION_SEND` del archivo más reciente vía `FileProvider`) y el interruptor de registro detallado.

### 5.3 Empaquetado de Windows (Velopack)

- Paquete NuGet `Velopack` en `Logros.App`. WinUI genera su propio `Main`: se define `DISABLE_XAML_GENERATED_MAIN` y un `Program.cs` que llama primero a `VelopackApp.Build().Run()` y luego arranca la app WinUI como hace el `Main` generado.
- **Identidad:** id de paquete `Logros`, título "Logros", icono de la app (si no existe, se crea un `.ico` provisional a partir del arte existente o uno simple). Instala en `%LOCALAPPDATA%\Logros`, crea acceso directo en el menú Inicio y en el escritorio.
- **Datos:** la app sigue usando `%APPDATA%\logros`; la desinstalación de Velopack no lo toca (comprobar y documentar).
- **Versión única:** la versión de la release es la de `[workspace.package] version` en `core/Cargo.toml`. Se replica en `Directory.Build.props` (`<Version>`) y en `versionName`/`versionCode` de Android. Un script `scripts/version.sh <x.y.z>` la cambia en los tres sitios; la CI comprueba que la etiqueta `vX.Y.Z` coincide con los tres. Primera release: `0.7.0` (fase 7).
- **Script local:** `scripts/package-windows.ps1` (o `.sh`): `dotnet publish -c Release -r win-x64 --self-contained` → `vpk pack --packId Logros --packVersion <v> --packDir <publish> --mainExe Logros.exe --icon …` → salida en `dist/windows/` (ignorada por git). `vpk` se instala como herramienta global de .NET fijada (`dotnet tool install -g vpk --version …`), añadida a `setup-toolchain.sh`.
- **Actualizaciones:**
  - `UpdateManager` con `GithubSource("https://github.com/JBossa/tracker-achievements", accessToken: null, prerelease: false)`.
  - Comprobación en segundo plano 10 s después de arrancar y luego cada 24 h mientras la app está abierta. Nunca bloquea el arranque; sin red, repo privado o error → se registra a nivel INFO y se ignora.
  - Si hay versión nueva, se descarga en segundo plano y se muestra un InfoBar "Hay una versión nueva (x.y.z). Reiniciar para actualizar", que llama a `ApplyUpdatesAndRestart` tras cerrar el core limpiamente (`shutdown` + `flush_logs`).
  - En ejecuciones sin instalar (`dotnet run`), `UpdateManager.IsInstalled` es falso: no se comprueba nada.
  - Mientras el repo sea privado las actualizaciones automáticas fallan de forma silenciosa; el README lo explica (hacer públicas las releases o el repo cuando el dueño decida).
- **Firma:** no hay certificado. El script deja preparado un parámetro opcional `--signParams` y el README explica el aviso de SmartScreen ("Más información → Ejecutar de todas formas").

### 5.4 Release de Android

- `signingConfigs.release` leyendo de `~/.gradle/gradle.properties` o variables de entorno (`LOGROS_KEYSTORE`, `LOGROS_KEYSTORE_PASSWORD`, `LOGROS_KEY_ALIAS`, `LOGROS_KEY_PASSWORD`). Si faltan, el build de release se firma con la clave de depuración y avisa (para que `assembleRelease` no rompa en máquinas sin keystore).
- `isMinifyEnabled = true` con reglas de R8 para JNA y los bindings UniFFI (`-keep class com.sun.jna.** { *; }`, `-keep class dev.logros.core.ffi.** { *; }` y lo que haga falta); probar que el APK de release arranca y sincroniza en el emulador. Si R8 da problemas que no se resuelvan con reglas razonables, se deja `isMinifyEnabled = false` y se anota.
- El core en Rust se compila en release para el APK de release (comprobar que la tarea de `core-bindings` ya distingue perfiles; si no, añadirlo).
- `scripts/package-android.sh` → `dist/android/logros-<v>.apk`.
- El keystore lo genera el dueño (instrucciones en README con `keytool`); `*.jks` ya está en `.gitignore`.

### 5.5 Flujo de publicación (GitHub Actions)

- `.github/workflows/release.yml`, disparado por `push` de etiquetas `v*` y `workflow_dispatch`.
- Trabajo `windows` (`windows-latest`): Rust (toolchain de `rust-toolchain.toml`), `uniffi-bindgen-cs` fijado (cacheado), .NET 10, `vpk`; ejecuta `cargo test`, `dotnet test`, el script de empaquetado; `vpk upload github --repoUrl … --publish --releaseName "Logros vX.Y.Z" --tag vX.Y.Z --token ${{ secrets.GITHUB_TOKEN }}`.
- Trabajo `android` (`ubuntu-latest`): JDK 21, SDK/NDK fijados, `cargo-ndk`; keystore desde secretos (`ANDROID_KEYSTORE_BASE64`, etc.); `./gradlew :androidApp:assembleRelease`; sube el APK a la misma release.
- `.github/workflows/ci.yml` opcional: en `pull_request` y `push` a `main`/`feat/**`, `cargo test` + `clippy` + `fmt --check` en Linux, `dotnet test` en Windows, pruebas JVM de Gradle. Se escribe pero, al ser repo privado, el dueño decide cuándo activarlo (los minutos de Windows cuentan doble).
- Nada se empuja ni se etiqueta en esta fase sin permiso del dueño. Los flujos se validan con `actionlint` si está disponible (si no, revisión manual).

### 5.6 Medición de rendimiento

- **Datos:** una copia de la BD real del dueño (`%APPDATA%\logros\logros.db`) a una carpeta temporal fuera del repo; nunca se versiona. Si la BD es muy pequeña, el arnés puede generar una sintética grande (p. ej. 2.000 juegos, 60.000 logros) con el esquema v6 y medir las dos.
- **Capa núcleo:**
  - Rust: binario `core/tools/bench` (crate del workspace, `publish = false`) que, sobre la BD dada, mide N repeticiones (con calentamiento) de: abrir+migrar BD, `game_list`, `game_detail` de los 20 juegos con más logros, `recent_unlocks(50)`, `unlock_stats`, `build_stats_report`, `database_stats`. Salida JSON (mediana, p95).
  - Kotlin: `scripts/bench/kotlin/` contiene un arnés JVM que el script copia de forma temporal en un `git worktree` de `main` (en `../tracker-achievements-bench-main`, fuera del repo) como un `main` en `desktopApp/src/jvmMain` y ejecuta con Gradle, midiendo las operaciones equivalentes de los repositorios Kotlin. El worktree se elimina al acabar. No se crea ningún commit en `main`.
  - Sin red: la sincronización contra servidores reales es ruidosa. Se mide la **aplicación** de una sincronización con conectores falsos que devuelven los fixtures (`SyncEngine` vs `logros-sync`) si es factible en las dos; si no, se omite y se anota.
- **Capa app (Windows):** script PowerShell que arranca N veces cada app (WinUI publicada en Release y `desktopApp` de `main` con `./gradlew :desktopApp:run` o su distribución) apuntando a la misma copia de datos y mide: tiempo hasta ventana visible (proceso lanzado → ventana principal con título, vía `MainWindowHandle`/UIAutomation) y memoria (working set y privada) a los 10 s en reposo. Como las dos apps leen `%APPDATA%\logros`, el script redirige `APPDATA` del proceso hijo a la carpeta temporal.
- **Android:** si hay dispositivo/emulador conectado, `adb shell am start -W` (TotalTime) de la APK de `main` y la de la rama, en release. Si no hay, se anota como pendiente.
- **Criterio:** regresión = mediana más de un 10 % peor que Kotlin en cualquier métrica. Cada regresión se investiga y se corrige o se justifica en el documento.
- **Resultado:** `docs/rendimiento-core-rust.md` con máquina, fecha, tamaño de los datos, tabla Kotlin vs Rust y conclusiones; `scripts/bench/run.sh` (o `.ps1`) para repetirlo.

### 5.7 Retirar `desktopApp`

- Se borran `apps/android/desktopApp/` y su `include` en `settings.gradle.kts`.
- Se borra `core-bindings/src/desktopMain/kotlin/dev/logros/data/secrets/DpapiSecretStore.kt` y su prueba (ya portada a C#).
- El destino JVM `desktop` de `shared/ui` y `core-bindings` **se conserva** porque las pruebas de interfaz (`desktopTest`) y `RustCoreTest`/`CoreVersionTest` corren ahí. Se renombra a `jvm` solo si es mecánico y no rompe nada; si no, se deja `desktop` con un comentario que explique que es solo para pruebas.
- Código de `desktopMain` de `shared/ui` que solo usaba la app (`DesktopModule`, `PsnWebLogin.desktop`, `BackgroundVideoPlayers`, `Platform.desktop`): se conserva lo mínimo que exijan los `expect`/`actual` y las pruebas; lo demás se borra. Dependencias de Gradle que solo usaba la app (p. ej. `compose.desktop.currentOs` fuera de pruebas, reproductor de vídeo de escritorio) se retiran si ya no hacen falta.
- La biblioteca nativa del core para la JVM de escritorio (Windows) que solo usaba `desktopApp` se mantiene si la necesitan las pruebas JVM.
- Se retiran las menciones a Compose escritorio en README y diseño padre; la nota de "ejecuta una sola app de escritorio a la vez" desaparece.

### 5.8 Paridad y documentación

- `docs/paridad-core-rust.md`: sección "Fase 7" con el estado final (todas las filas Portada/Sustituida/No aplica), las pruebas nuevas (redactor, registros, marcador de sesión, versión) y el enlace a `rendimiento-core-rust.md`.
- README: "Fase 7 de 8", cómo instalar (Setup.exe, aviso de SmartScreen), dónde están los registros, cómo publicar una versión (etiqueta), cómo crear el keystore.
- Diseño padre §8: fase 7 marcada como hecha con fecha.

## 6. Criterio de "hecho"

- `cargo test --workspace`, `cargo clippy --workspace --all-targets --all-features -- -D warnings`, `cargo fmt --check` en verde.
- `dotnet test apps/windows/Logros.slnx -p:Platform=x64` en verde.
- `./gradlew :shared:ui:desktopTest :core-bindings:desktopTest :androidApp:assembleRelease` (o los nombres equivalentes tras el cambio) en verde.
- `scripts/package-windows` produce `Setup.exe`; instalarlo en la máquina arranca la app, muestra los datos existentes y el registro aparece en `%APPDATA%\logros\logs`; desinstalar no borra `%APPDATA%\logros`. Comprobación manual del dueño al final.
- `docs/rendimiento-core-rust.md` sin regresiones sin justificar.
- `desktopApp` borrado y ninguna suite de pruebas perdida (mismo número de pruebas JVM que antes, salvo `DpapiSecretStoreTest`).

## 7. Decisiones tomadas por Claude (corregibles)

- Registros escritos por el core en Rust (`tracing`) con rotación diaria, 7 archivos, 10 MB por archivo, INFO por defecto.
- Fallos solo en local; aviso de cierre inesperado una vez al siguiente arranque.
- Versión única desde `core/Cargo.toml`; primera release `0.7.0`.
- Actualizaciones desde GitHub Releases sin token; con el repo privado fallan en silencio hasta que el dueño haga públicas las releases.
- Android: APK firmado (no AAB), R8 activado si no da problemas.
- CI escrita pero sin activar ni empujar; nada de etiquetas sin permiso.
- Rendimiento: arnés por capas sobre una copia de la BD real; umbral de regresión 10 %.
- El destino JVM de Gradle se conserva para las pruebas.

## 8. Abierto para el constructor

- Si el registro va en un crate nuevo `logros-log` o como módulo de `logros-ffi`.
- Mecanismo exacto del marcador de sesión en Android, respetando la semántica de §5.2.
- Detalles del arnés Kotlin (qué clases de `main` llamar) y si la medición de sincronización con fixtures es factible en las dos versiones.
- Renombrar `desktop` → `jvm` en Gradle o no.

## 9. Respuestas a la revisión del constructor (decisiones de Claude, corregibles)

Un revisor leyó el diseño como constructor y planteó estas preguntas; prevalecen sobre lo dicho antes en §5 cuando lo contradicen.

1. **Una sola instancia en Windows.** `Program.cs` usa `AppInstance.FindOrRegisterForKey("logros-main")`: si ya hay una instancia, le redirige la activación (`RedirectActivationToAsync`), que trae su ventana al frente, y la segunda sale sin abrir el core. Así el marcador de sesión, el archivo de registro y la actualización de Velopack ven un único proceso. La comprobación de "otra instancia" de `PsnWebLoginControl.LimpiarPerfilesHuérfanos` se mantiene (no estorba).
2. **El arnés de rendimiento copia solo `logros.db`**, nunca `secrets.bin`: sin cuentas vinculadas no se sincroniza ni se toca la red, y no se rotan tokens. Además fija `sync_interval` a "desactivado" en la copia. La capa app mide arranque y memoria con los datos pero sin red.
3. **Fachada de registro ampliada:** además de lo de §5.1 se añaden `begin_session()` (crea el marcador y devuelve si la sesión anterior terminó sin cierre limpio), `end_session()` (lo borra; solo en cierre limpio) y `set_log_level(level)` (cambia el nivel en caliente tras leer el ajuste de la BD). `init_logging` ya **no** crea el marcador y `last_session_crashed()` se sustituye por el resultado de `begin_session()`. `flush_logs()` solo vacía el búfer; los manejadores de excepciones lo llaman sin borrar el marcador.
   - Windows: `begin_session` al arrancar la ventana principal; `end_session` en el cierre limpio (después de `shutdown`).
   - Android: `begin_session` en `onStart` de la actividad principal y `end_session` en `onStop`; `SyncWorker` nunca toca el marcador. `init_logging` sigue en `Application.onCreate`.
4. **Android mantiene el comportamiento actual ante excepciones no capturadas** (la app se cae): no se añade un `CoroutineExceptionHandler` que las trague. El manejador global (`setDefaultUncaughtExceptionHandler`) las registra, vacía el registro y encadena el anterior.
5. **Android en el arnés:** se mide el arranque en frío (`am start -W`, TotalTime) con instalación vacía de cada versión (desinstalar/instalar por turnos), sin datos ni cuentas. Es la comparación honesta posible sin copiar secretos ligados al keystore del dispositivo. Solo si hay dispositivo o emulador conectado.
6. **Criterio de regresión:** el umbral del 10 % aplica a las operaciones con equivalente en las dos versiones (abrir+migrar BD, lista de juegos, detalle, desbloqueos recientes, informe de estadísticas, arranque, memoria). Las que solo existen en Rust (`unlock_stats`, `database_stats`) se informan como referencia.
7. **Pruebas de versión:** dejan de usar el literal `"0.1.0"`. Rust compara con `env!("CARGO_PKG_VERSION")`; C# y Kotlin comparan con la versión leída de `core/Cargo.toml` en la prueba (o una constante que `scripts/version.sh` actualiza; a elección del constructor, pero `version.sh` debe dejar todo en verde).
