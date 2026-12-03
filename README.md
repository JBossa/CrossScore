# logros

Seguidor de logros y trofeos (PSN, Steam, RetroAchievements, Xbox), de código abierto, local-first y sin backend propio. Nombre provisional.

> **Fase 6 de 8.** Windows (WinUI 3) y Android (Compose) funcionan sobre el core en Rust. El escritorio Compose sigue disponible durante la transición a Windows nativo. [Diseño de la migración](docs/superpowers/specs/2026-12-01-core-rust-design.md).

## Organización

```
core/                         Workspace de Cargo: el core en Rust
├─ crates/model/              tipos de dominio y errores
├─ crates/http/               cliente HTTP de los conectores
├─ crates/connectors/         un crate por plataforma (RetroAchievements, Steam, PSN, Xbox, SteamGridDB)
├─ crates/store/              SQLite: esquema, migraciones, repositorio
├─ crates/metrics/            métricas y estadísticas
├─ crates/sync/               motor de sincronización
├─ crates/app/                secretos, conectores desde secretos y vinculación de cuentas
├─ crates/ffi/                fachada UniFFI: lo único que ven las apps
├─ tools/uniffi-bindgen/      generador de bindings de Kotlin
└─ fixtures/                  JSON de prueba por plataforma y snapshots de la BD
apps/
├─ android/                   proyecto Gradle (Android y escritorio Compose sobre el core en Rust)
│  ├─ androidApp/             app Android (Compose, WorkManager)
│  ├─ desktopApp/             app de escritorio Compose (hasta la fase 7)
│  ├─ shared/ui/              interfaz Compose Multiplatform, ViewModels y DI
│  ├─ core-bindings/          módulo KMP: bindings UniFFI, dominio Kotlin y RustCore
│  └─ build-logic/            plugins de convención de Gradle
└─ windows/                   solución WinUI 3 (C#)
   ├─ src/Logros.App/          ventanas, páginas XAML y composición
   ├─ src/Logros.Presentation/ ViewModels y lógica de presentación
   ├─ src/Logros.Core/         bindings UniFFI, CoreHost y secretos DPAPI
   └─ tests/                   suites de Core y Presentación
scripts/                      instalación de la cadena de herramientas
docs/                         diseños, planes, bocetos y lista de paridad
```

Las apps compilan el core por su cuenta y generan los bindings (Kotlin y C#) a partir de la biblioteca recién construida; nada generado se versiona.

## Requisitos

- **Rust:** la versión la fija `core/rust-toolchain.toml` (rustup la instala sola, con los destinos de Android).
- **Herramientas del core:** `scripts/setup-toolchain.sh` instala `cargo-ndk` y `uniffi-bindgen-cs` en las versiones fijadas (uniffi-bindgen-cs debe coincidir con la versión de `uniffi` del workspace).
- **Android:** SDK de Android con el NDK `28.2.13676358` (`apps/android/local.properties` con `sdk.dir`, no se versiona) y un JDK 21 para el daemon de Gradle.
- **Windows:** .NET SDK 10 o posterior. No hace falta el workload de WinUI de Visual Studio: el Windows App SDK llega por NuGet.

### JDK de Gradle

- El JDK del daemon está fijado de forma portable en `apps/android/gradle/gradle-daemon-jvm.properties` (`./gradlew updateDaemonJvm --jvm-version=21`). Gradle puede lanzarse con cualquier JDK 17+ (por ejemplo, el 25 del sistema): el daemon arranca siempre con un JDK 21.
- Si Gradle no encuentra un JDK 21 instalado, lo descarga solo (plugin `foojay-resolver-convention` en `settings.gradle.kts`).
- Para usar uno que ya tengas y Gradle no detecta (por ejemplo, el JBR de Android Studio), indícalo fuera del repositorio, en `~/.gradle/gradle.properties` o en la línea de comandos:

  ```
  org.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr
  ```

  No pongas `org.gradle.java.home` en el `gradle.properties` del proyecto: es una ruta de una máquina concreta.
- La distribución de Gradle del wrapper se valida con `distributionSha256Sum`.

## Compilar, probar y ejecutar Windows

Ejecuta estos comandos desde la raíz del repositorio en Windows x64. La compilación necesita `cargo` y `uniffi-bindgen-cs` en el PATH.

```powershell
dotnet build apps/windows/Logros.slnx -c Debug -p:Platform=x64
dotnet test apps/windows/Logros.slnx -p:Platform=x64
dotnet run --project apps/windows/src/Logros.App -p:Platform=x64
```

La app se ejecuta sin empaquetar e incluye el runtime del Windows App SDK. El inicio de sesión integrado de PlayStation requiere el runtime de Microsoft Edge WebView2.

WinUI y `desktopApp` comparten `%APPDATA%\logros\logros.db` y `%APPDATA%\logros\secrets.bin`. Para conservar el historial y las cuentas, abre WinUI con el mismo usuario de Windows después de cerrar Compose. Durante la transición, ejecuta una sola aplicación de escritorio a la vez.

## Compilar y probar el core, Android y escritorio Compose

```
# Core en Rust
cd core
cargo test --workspace --all-features
cargo clippy --workspace --all-targets --all-features -- -D warnings
cargo fmt --check
cd ..

# Android y escritorio Compose
cd apps/android
./gradlew :androidApp:assembleDebug                         # APK (arm64-v8a y x86_64)
./gradlew :core-bindings:desktopTest :shared:ui:desktopTest # bindings y UI contra el core en Rust
./gradlew :desktopApp:run                                   # app de escritorio Compose (hasta la fase 7)
```

## Licencia

MIT.
