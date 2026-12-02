# Plan 8 — Fase 1: esqueleto del repositorio y cadena de herramientas Rust → Android / Windows

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dejar el repositorio con la organización final (`core/`, `apps/android/`, `apps/windows/`, `scripts/`) y una cadena de compilación probada de punta a punta: una función del core en Rust (`core_version()`) llamada desde Android (Kotlin) y desde una app WinUI 3 (C#).

**Architecture:** Workspace de Cargo con un crate por responsabilidad (stubs salvo `logros-model` y `logros-ffi`). `logros-ffi` es un `cdylib` con UniFFI 0.32; los bindings de Kotlin y C# se **generan al compilar** a partir de la biblioteca recién construida (nunca se versionan). Gradle y MSBuild llaman a `cargo` por su cuenta, así que un clon limpio compila sin pasos manuales aparte de instalar la cadena de herramientas.

**Tech Stack:** Rust 1.100 (edición 2024), uniffi 0.32.2, chrono 0.4, thiserror 2, async-trait; cargo-ndk 4.1.2; uniffi-bindgen-cs v0.12.0+v0.32.0; Gradle/AGP 8.13 + JNA 5.19.1; .NET 10, Windows App SDK 2.7.0, xunit.v3 4.0.3.

**Spec:** `docs/superpowers/specs/2026-12-01-core-rust-design.md` (fase 1 de §8; organización de §5).

## Global Constraints

- `uniffi` fijado a `=0.32.2` en el workspace; `uniffi-bindgen-cs` instalado desde el tag `v0.12.0+v0.32.0`. Se suben juntos o no se suben.
- Destinos Android: `arm64-v8a` y `x86_64`. `minSdk = 29`, `compileSdk = targetSdk = 36`.
- NDK `28.2.13676358` (instalado en `%LOCALAPPDATA%/Android/Sdk/ndk`).
- Windows: `net10.0-windows10.0.19041.0`, app **sin empaquetar** (`WindowsPackageType=None`) y `WindowsAppSDKSelfContained=true`, plataforma `x64`.
- Nada generado se versiona: bindings Kotlin/C#, `.so`, `.dll`, `core/target/`.
- En el perfil de release de Cargo nunca `strip = true` ni `"symbols"` (UniFFI lee los metadatos de los símbolos de la biblioteca); como mucho `strip = "debuginfo"`.
- Ningún crate salvo `logros-ffi` depende de UniFFI. Todos los crates salvo `logros-ffi` llevan `#![forbid(unsafe_code)]`.
- Clippy: `unwrap_used` y `expect_used` denegados fuera de pruebas.
- Commits en español, sin líneas de atribución. Sin `push`.

## Review Focus

1. **Clon limpio:** sin `core/target` ni carpetas `build/`/`obj/`, `gradlew :androidApp:assembleDebug` y `dotnet build` deben generar bindings y bibliotecas solos → verificación explícita en las tareas 5 y 6 borrando esos directorios antes de compilar.
2. **Falta `cargo`, `cargo-ndk` o `uniffi-bindgen-cs`:** el build debe fallar con un mensaje en español que diga qué instalar y apunte a `scripts/setup-toolchain.sh`, no con un error críptico de Exec → paso de verificación en las tareas 5 y 6.
3. **Desajuste de versiones de UniFFI** (bindings generados con otra versión que la biblioteca): falla al cargar → las pruebas JVM (tarea 5) y xUnit (tarea 6) llaman de verdad a `coreVersion` y fallarían.
4. **APK sin alguna ABI:** la app se cae al arrancar en ese dispositivo → la tarea 5 comprueba con `unzip -l` que el APK trae `lib/arm64-v8a/liblogros_ffi.so` y `lib/x86_64/liblogros_ffi.so`.
5. **`logros_ffi.dll` no está junto al `.exe`:** `DllNotFoundException` al abrir la ventana → la tarea 6 comprueba que la DLL está en la carpeta de salida y que el proceso sigue vivo 5 s después de lanzarlo.

---

### Task 1: Mover el proyecto Gradle a `apps/android/`

**Files:**
- Move (con `git mv`): `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/`, `gradlew`, `gradlew.bat`, `build-logic/`, `androidApp/`, `desktopApp/`, `shared/` → `apps/android/`
- Copy (no versionado): `local.properties` → `apps/android/local.properties`
- Modify: `README.md` (comandos con `cd apps/android`)

**Interfaces:**
- Produces: raíz de Gradle en `apps/android/`; las rutas de módulos (`:shared:core`, `:androidApp`, …) no cambian.

- [ ] **Step 1:** Borrar las carpetas de salida antiguas de la raíz (`build/`, `.gradle/`, `.kotlin/`, `*/build`) para que no queden huérfanas, y ejecutar los `git mv`.
- [ ] **Step 2:** Copiar `local.properties` a `apps/android/` y borrar el de la raíz.
- [ ] **Step 3: Verificar que todo compila y las pruebas siguen igual**

Run (desde `apps/android`): `./gradlew :shared:core:desktopTest :shared:data:desktopTest :shared:ui:desktopTest :desktopApp:compileKotlinJvm :androidApp:assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4:** Actualizar en `README.md` los comandos de compilación (prefijo `cd apps/android`). El README completo se reescribe en la tarea 7.
- [ ] **Step 5: Commit** — `refactor: mover el proyecto Gradle a apps/android`

### Task 2: Workspace de Cargo con todos los crates

**Files:**
- Create: `core/Cargo.toml`, `core/rust-toolchain.toml`, `core/clippy.toml`, `core/.gitignore` (`target/`)
- Create stubs (`Cargo.toml` + `src/lib.rs` con `//!` de una línea que diga su responsabilidad según §5 del spec y `#![forbid(unsafe_code)]`): `core/crates/{http,store,metrics,sync}`, `core/crates/connectors/{retroachievements,steam,psn,xbox,steamgriddb}`
- Create: `scripts/setup-toolchain.sh`

**Interfaces:**
- Produces: paquetes `logros-model`, `logros-http`, `logros-connector-ra`, `logros-connector-steam`, `logros-connector-psn`, `logros-connector-xbox`, `logros-connector-steamgriddb`, `logros-store`, `logros-metrics`, `logros-sync`, `logros-ffi`, `uniffi-bindgen` (los tres últimos y `model` se rellenan en las tareas 3 y 4; aquí se crean vacíos para que el workspace compile).

- [ ] **Step 1: `core/Cargo.toml`**
  - `[workspace]` `resolver = "3"`, `members` con la lista explícita de carpetas de crates más `tools/uniffi-bindgen` (un glob `crates/*` fallaría al incluir `crates/connectors`, que no es un paquete).
  - `[workspace.package]` `version = "0.1.0"`, `edition = "2024"`, `license = "MIT"`, `publish = false`.
  - `[workspace.dependencies]`: `uniffi = "=0.32.2"`, `chrono = { version = "0.4", default-features = false, features = ["std"] }`, `thiserror = "2"`, `async-trait = "0.1"`, `tokio = { version = "1", features = ["macros", "rt"] }` (solo para pruebas en esta fase) y cada crate interno por `path`.
  - `[workspace.lints.clippy]` `unwrap_used = "deny"`, `expect_used = "deny"`; cada crate usa `[lints] workspace = true`.
  - `[profile.release]` `lto = "thin"`, `codegen-units = 1`, `strip = "debuginfo"`.
- [ ] **Step 2:** `core/clippy.toml` con `allow-unwrap-in-tests = true` y `allow-expect-in-tests = true`. `core/rust-toolchain.toml`: `channel = "1.100.0"`, `components = ["clippy", "rustfmt"]`, `targets = ["aarch64-linux-android", "x86_64-linux-android"]`.
- [ ] **Step 3:** Dependencias de los stubs según §5 del spec: `http` → `model`; cada conector → `model` y `http`; `store` → `model`; `metrics` → `model`; `sync` → los 5 conectores, `store`, `metrics` y `model`; `ffi` → `sync` y `model`.
- [ ] **Step 4:** `scripts/setup-toolchain.sh` (bash, `set -euo pipefail`): `rustup show` (instala lo de `rust-toolchain.toml`), `cargo install cargo-ndk --version 4.1.2 --locked`, `cargo install uniffi-bindgen-cs --git https://github.com/NordSecurity/uniffi-bindgen-cs --tag v0.12.0+v0.32.0 --locked`. Ejecutarlo.
- [ ] **Step 5: Verificar**

Run (desde `core`): `cargo build --workspace && cargo clippy --workspace --all-targets -- -D warnings && cargo fmt --check`
Expected: sin errores ni avisos.

- [ ] **Step 6: Commit** — `build(core): workspace de Cargo con los crates del core`

### Task 3: `logros-model` — modelo de dominio portado de Kotlin

**Files:**
- Create: `core/crates/model/src/{lib.rs,platform.rs,game.rs,connector.rs,art.rs}`
- Test: pruebas unitarias en cada módulo (`#[cfg(test)]`)
- Fuente a portar: `apps/android/shared/core/src/commonMain/kotlin/dev/logros/core/{model/Model.kt,connector/PlatformConnector.kt,art/Art.kt}`

**Interfaces:**
- Produces (todo reexportado desde la raíz del crate):
  - `pub type Timestamp = chrono::DateTime<chrono::Utc>;`
  - `pub const BASE_GROUP_ID: &str = "base";` `pub const UNKNOWN_UNLOCK_TIME: Timestamp = DateTime::UNIX_EPOCH;`
  - `enum Platform { Psn, Steam, RetroAchievements, Xbox }`, `enum Tier { Platinum, Gold, Silver, Bronze }`, `enum RaAwardKind { BeatenSoftcore, BeatenHardcore, Completed, Mastered }`; los tres con `fn as_str(&self) -> &'static str`, `impl FromStr` (error `UnknownVariant(String)`), `const ALL: [Self; N]` en el orden de Kotlin, y `derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)`.
  - Structs con los mismos campos que Kotlin en snake_case: `GameKey`, `AchievementKey`, `Account` (`native_stats: BTreeMap<String, String>`), `Game`, `AchievementGroup`, `Achievement`, `Unlock`, `RaGameAward`, `GameSummary`, `GameDetail`, `GameArt`. `Instant` → `Timestamp`; `Int` → `i32`; `Long` → `i64`; `Double` → `f64`; anulables → `Option`.
  - `enum ConnectorError` (`thiserror`): `Unauthorized(String)`, `RateLimited { retry_after_seconds: Option<u64> }`, `Network(String)` (solo el tipo de fallo ya saneado, nunca una URL), `Unexpected(String)`.
  - `#[async_trait] trait PlatformConnector: Send + Sync { fn platform(&self) -> Platform; fn detail_pacing(&self) -> std::time::Duration { Duration::ZERO } async fn fetch_profile(&self) -> Result<Account, ConnectorError>; async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError>; async fn fetch_game_detail(&self, game: &GameKey) -> Result<GameDetail, ConnectorError>; }`
  - `#[async_trait] trait ArtSource: Send + Sync { async fn find(&self, game: &Game) -> Result<Option<GameArt>, ConnectorError>; }`

- [ ] **Step 1: Escribir las pruebas que fallan**

```rust
#[test] fn platform_storage_names_match_kotlin_enum_names() {
    assert_eq!(Platform::ALL.map(|p| p.as_str()), ["PSN", "STEAM", "RETROACHIEVEMENTS", "XBOX"]);
    for p in Platform::ALL { assert_eq!(p.as_str().parse::<Platform>().unwrap(), p); }
    assert!("psn".parse::<Platform>().is_err());   // igual que valueOf: distingue mayúsculas
}
#[test] fn tier_and_award_names_match_kotlin() {
    assert_eq!(Tier::ALL.map(|t| t.as_str()), ["PLATINUM", "GOLD", "SILVER", "BRONZE"]);
    assert_eq!(RaAwardKind::ALL.map(|k| k.as_str()),
        ["BEATEN_SOFTCORE", "BEATEN_HARDCORE", "COMPLETED", "MASTERED"]);
}
#[test] fn unknown_unlock_time_is_epoch_zero() { assert_eq!(UNKNOWN_UNLOCK_TIME.timestamp_millis(), 0); }
#[test] fn connector_errors_never_echo_more_than_given() {
    assert_eq!(ConnectorError::Network("Timeout".into()).to_string(), "network (Timeout)");
    assert_eq!(ConnectorError::RateLimited { retry_after_seconds: Some(30) }.to_string(), "rate limited");
}
#[tokio::test] async fn default_detail_pacing_is_zero() { /* conector de prueba mínimo */ assert_eq!(FakeConnector.detail_pacing(), Duration::ZERO); }
```

- [ ] **Step 2:** `cargo test -p logros-model` → FAIL (no compila: tipos no definidos).
- [ ] **Step 3:** Implementar los módulos según Interfaces. Copiar los comentarios de documentación de Kotlin traducidos tal cual (llevan reglas de negocio, p. ej. “nulos: la plataforma no da los contadores en el resumen (Steam)”).
- [ ] **Step 4:** `cargo test -p logros-model && cargo clippy -p logros-model --all-targets -- -D warnings` → PASS.
- [ ] **Step 5: Commit** — `feat(core): modelo de dominio en Rust (logros-model)`

### Task 4: `logros-ffi` y el generador de bindings

**Files:**
- Create: `core/crates/ffi/Cargo.toml` (`[lib] name = "logros_ffi"`, `crate-type = ["cdylib", "lib"]`), `core/crates/ffi/src/lib.rs`, `core/crates/ffi/uniffi.toml`
- Create: `core/tools/uniffi-bindgen/{Cargo.toml,src/main.rs}` (`uniffi` con feature `cli`; `main` llama a `uniffi::uniffi_bindgen_main()`)

**Interfaces:**
- Produces: `#[uniffi::export] pub fn core_version() -> String` (devuelve `env!("CARGO_PKG_VERSION")`), expuesta como `coreVersion()` en Kotlin (paquete `dev.logros.core.ffi`) y como el método estático equivalente en C# (namespace `Logros.Core.Ffi`). Biblioteca: `liblogros_ffi.so` / `logros_ffi.dll`.
- `uniffi.toml`: `[bindings.kotlin] package_name = "dev.logros.core.ffi"`, `cdylib_name = "logros_ffi"`; `[bindings.csharp] namespace = "Logros.Core.Ffi"`, `cdylib_name = "logros_ffi"`.

- [ ] **Step 1:** Prueba `core_version_matches_package_version` (`assert_eq!(core_version(), "0.1.0")`) → `cargo test -p logros-ffi` FAIL.
- [ ] **Step 2:** Implementar con `uniffi::setup_scaffolding!();` y la función. La fachada no puede tener `unwrap`/`expect` (los lints del workspace lo aseguran).
- [ ] **Step 3:** `cargo test -p logros-ffi` → PASS.
- [ ] **Step 4: Verificar la generación de Kotlin desde la biblioteca**

Run (desde `core`): `cargo build -p logros-ffi && cargo run -p uniffi-bindgen -- generate --library target/debug/logros_ffi.dll --language kotlin --out-dir target/bindgen-check`
Expected: existe `target/bindgen-check/dev/logros/core/ffi/logros_ffi.kt` y contiene `fun \`coreVersion\`()`.

- [ ] **Step 5: Verificar la generación de C#** — `uniffi-bindgen-cs --library target/debug/logros_ffi.dll --out-dir target/bindgen-check-cs` → genera un `.cs` con `namespace Logros.Core.Ffi`. Anotar el nombre de la clase estática de funciones generada (se usa en la tarea 6).
- [ ] **Step 6: Commit** — `feat(core): fachada UniFFI con core_version y generador de bindings`

### Task 5: Android — módulo `:core-bindings`

**Files:**
- Create: `apps/android/core-bindings/build.gradle.kts`, `apps/android/core-bindings/src/main/AndroidManifest.xml`, `apps/android/core-bindings/src/test/kotlin/dev/logros/core/ffi/CoreVersionTest.kt`
- Modify: `apps/android/settings.gradle.kts` (`include(":core-bindings")`), `apps/android/gradle/libs.versions.toml` (`jna` ya está en 5.19.1: añadir `jna = { module = "net.java.dev.jna:jna", version.ref = "jna" }`), `apps/android/androidApp/build.gradle.kts` (`implementation(project(":core-bindings"))`), `apps/android/androidApp/src/main/kotlin/dev/logros/android/LogrosApplication.kt`

**Interfaces:**
- Consumes: `core_version` / `liblogros_ffi` de la tarea 4.
- Produces: módulo Android `:core-bindings` (namespace `dev.logros.core.ffi`, plugins `androidLibrary` + `kotlinAndroid`, `ndkVersion = "28.2.13676358"`) que expone el paquete generado `dev.logros.core.ffi` y empaqueta `liblogros_ffi.so` para las dos ABIs.

Tareas Gradle del módulo (registradas con `Exec`, ruta del core = `rootDir/../../core`):
- `buildRustAndroid`: `cargo ndk -t arm64-v8a -t x86_64 -o <build>/rustJniLibs build -p logros-ffi --release` con `ANDROID_NDK_HOME` = `android.ndkDirectory`. Salida añadida a `sourceSets.main.jniLibs`.
- `generateUniffiKotlin` (depende de la anterior): `cargo run -p uniffi-bindgen -- generate --library <build>/rustJniLibs/arm64-v8a/liblogros_ffi.so --language kotlin --out-dir <build>/generated/uniffi`. Salida añadida a `sourceSets.main.kotlin`.
- `buildRustHost`: `cargo build -p logros-ffi` (para las pruebas en la JVM del PC).
- `preBuild` depende de `generateUniffiKotlin`; las tareas de prueba unitaria dependen de `buildRustHost` y reciben `systemProperty("jna.library.path", "<core>/target/debug")`.
- Antes de ejecutar, cada tarea comprueba que `cargo` (y `cargo ndk`) existen; si no, `GradleException("No se encontró <herramienta>. Ejecuta scripts/setup-toolchain.sh")`.
- Dependencias: `implementation("net.java.dev.jna:jna:5.19.1@aar")`, `testImplementation(libs.jna)` (JAR con el `jnidispatch` de Windows), `testImplementation(libs.kotlin.test)`.

- [ ] **Step 1: Prueba que falla** — `CoreVersionTest.coreVersionComesFromRust`: `assertEquals("0.1.0", coreVersion())`.
- [ ] **Step 2:** `./gradlew :core-bindings:testDebugUnitTest` → FAIL (módulo o tareas inexistentes).
- [ ] **Step 3:** Crear el módulo, las tareas y las dependencias descritas arriba.
- [ ] **Step 4:** `./gradlew :core-bindings:testDebugUnitTest` → PASS.
- [ ] **Step 5:** En `LogrosApplication.onCreate` registrar `Log.i("Logros", "core ${coreVersion()}")`.
- [ ] **Step 6: Verificar clon limpio y ABIs**

Run: borrar `core/target` y `apps/android/core-bindings/build`; `./gradlew :androidApp:assembleDebug`; `unzip -l androidApp/build/outputs/apk/debug/androidApp-debug.apk | grep liblogros_ffi`
Expected: `BUILD SUCCESSFUL` y dos líneas: `lib/arm64-v8a/liblogros_ffi.so` y `lib/x86_64/liblogros_ffi.so`.

- [ ] **Step 7: Verificar el mensaje sin herramientas** — ejecutar `:core-bindings:buildRustHost` con un `PATH` sin `cargo` → falla con el mensaje en español de arriba.
- [ ] **Step 8:** Si hay emulador disponible, instalar el APK y comprobar en `adb logcat -s Logros` la línea `core 0.1.0`. Si no, dejarlo anotado en el informe.
- [ ] **Step 9: Commit** — `feat(android): módulo core-bindings que compila el core en Rust y genera los bindings`

### Task 6: Windows — solución WinUI 3 mínima

**Files:**
- Create: `apps/windows/Logros.slnx`, `apps/windows/Directory.Build.props` (`Nullable=enable`, `ImplicitUsings=enable`, `LangVersion=latest`), `apps/windows/Directory.Packages.props` (gestión central: `Microsoft.WindowsAppSDK 2.7.0`, `xunit.v3 4.0.3`, `xunit.runner.visualstudio 4.0.1`, `Microsoft.NET.Test.Sdk 18.12.0`), `apps/windows/.gitignore` (`bin/`, `obj/`)
- Create: `apps/windows/src/Logros.Core/Logros.Core.csproj` (biblioteca `net10.0-windows10.0.19041.0`, `AllowUnsafeBlocks=true`, `Platforms=x64`)
- Create: `apps/windows/src/Logros.App/{Logros.App.csproj,App.xaml,App.xaml.cs,MainWindow.xaml,MainWindow.xaml.cs,app.manifest}`
- Create: `apps/windows/tests/Logros.Core.Tests/{Logros.Core.Tests.csproj,CoreVersionTests.cs}`

**Interfaces:**
- Consumes: `logros_ffi.dll` y `uniffi-bindgen-cs` (tarea 4, con el nombre de clase anotado en su paso 5).
- Produces: proyecto `Logros.Core` (bindings generados + DLL nativa copiada a la salida de quien lo referencie), app `Logros.App` (WinUI 3, sin empaquetar) y pruebas `Logros.Core.Tests`.

Targets MSBuild en `Logros.Core.csproj` (antes de `CoreCompile`), ruta del core = `$(MSBuildThisFileDirectory)../../../../core`:
- `BuildRustCore`: `cargo build -p logros-ffi` (perfil `release` si `$(Configuration)` es `Release`).
- `GenerateUniffiCs`: `uniffi-bindgen-cs --library <dll> --out-dir $(IntermediateOutputPath)uniffi`; incluir esos `.cs` en `Compile`.
- `logros_ffi.dll` como `None` con `CopyToOutputDirectory=PreserveNewest` y `Link="logros_ffi.dll"`.
- Si falta `cargo` o `uniffi-bindgen-cs`: `<Error Text="No se encontró <herramienta>. Ejecuta scripts/setup-toolchain.sh" />`.

- [ ] **Step 1: Prueba que falla** — `CoreVersionTests.CoreVersion_ComesFromRust`: `Assert.Equal("0.1.0", <ClaseGenerada>.CoreVersion())`.
- [ ] **Step 2:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → FAIL (proyectos inexistentes).
- [ ] **Step 3:** Crear `Logros.Core` y el proyecto de pruebas.
- [ ] **Step 4:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → PASS.
- [ ] **Step 5:** Crear `Logros.App`: `OutputType=WinExe`, `UseWinUI=true`, `WindowsPackageType=None`, `WindowsAppSDKSelfContained=true`, `RuntimeIdentifier=win-x64`. `MainWindow` con título `Logros` y un `TextBlock` centrado `x:Name="CoreVersionText"` que muestra `Core <versión>` leída en el constructor.
- [ ] **Step 6: Verificar clon limpio y arranque**

Run: borrar `core/target` y todos los `bin/`/`obj/` de `apps/windows`; `dotnet build apps/windows/Logros.slnx -c Debug -p:Platform=x64`; comprobar que `logros_ffi.dll` está junto a `Logros.App.exe`; lanzar el `.exe`, esperar 5 s, comprobar que el proceso sigue vivo y cerrarlo.
Expected: compila sin errores, la DLL está en la carpeta de salida y el proceso sigue vivo.

- [ ] **Step 7: Commit** — `feat(windows): solución WinUI 3 mínima que llama al core en Rust`

### Task 7: Documentación de la estructura

**Files:**
- Modify: `README.md` (reescritura)
- Modify: `.gitignore` raíz (solo si quedó algo que las tareas anteriores no cubrieron)

- [ ] **Step 1:** Reescribir `README.md`: qué es la app; el árbol de §5 del spec con una línea por carpeta; requisitos (Rust vía `rust-toolchain.toml`, Android SDK + NDK 28.2.13676358, JDK 21, .NET 10 SDK); `scripts/setup-toolchain.sh`; comandos: `cd core && cargo test --workspace`, `cd apps/android && ./gradlew :androidApp:assembleDebug`, `dotnet build apps/windows/Logros.slnx -p:Platform=x64` y cómo ejecutar la app de Windows; estado de la migración (fase 1 de 8, enlace al spec). Conservar las notas actuales sobre el JDK 21 del daemon.
- [ ] **Step 2: Verificación final de la fase**

Run: `cd core && cargo test --workspace && cargo clippy --workspace --all-targets -- -D warnings`; `cd apps/android && ./gradlew :core-bindings:testDebugUnitTest :shared:core:desktopTest :shared:data:desktopTest :shared:ui:desktopTest :androidApp:assembleDebug`; `dotnet test apps/windows/Logros.slnx -p:Platform=x64`; `git status` limpio (nada generado sin ignorar).
Expected: todo en verde y `git status` sin archivos generados.

- [ ] **Step 3: Commit** — `docs: README con la nueva organización del repositorio`
