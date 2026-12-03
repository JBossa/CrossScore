# logros

Seguidor de logros y trofeos (PSN, Steam, RetroAchievements, Xbox), de código abierto, local-first y sin backend propio. Nombre provisional.

> **Fase 7 de 8.** Windows (WinUI 3) y Android (Compose) funcionan sobre el core en Rust y tienen paquetes de instalación. [Diseño de la migración](docs/superpowers/specs/2026-12-01-core-rust-design.md) · [Paridad](docs/paridad-core-rust.md) · [Mediciones de rendimiento](docs/rendimiento-core-rust.md).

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
├─ crates/log/                registros locales, filtro de secretos y marcador de sesión
├─ crates/ffi/                fachada UniFFI: lo único que ven las apps
├─ tools/uniffi-bindgen/      generador de bindings de Kotlin
└─ fixtures/                  JSON de prueba por plataforma y snapshots de la BD
apps/
├─ android/                   proyecto Gradle de Android y pruebas JVM
│  ├─ androidApp/             app Android (Compose, WorkManager)
│  ├─ shared/ui/              interfaz Compose Multiplatform, ViewModels y DI
│  ├─ core-bindings/          módulo KMP: bindings UniFFI, dominio Kotlin y RustCore
│  └─ build-logic/            plugins de convención de Gradle
└─ windows/                   solución WinUI 3 (C#)
   ├─ src/Logros.App/          ventanas, páginas XAML y composición
   ├─ src/Logros.Presentation/ ViewModels y lógica de presentación
   ├─ src/Logros.Core/         bindings UniFFI, CoreHost y secretos DPAPI
   └─ tests/                   suites de Core y Presentación
scripts/                      cadena de herramientas, versiones y empaquetado
docs/                         diseños, planes, bocetos y lista de paridad
```

Las apps compilan el core por su cuenta y generan los bindings (Kotlin y C#) a partir de la biblioteca recién construida; nada generado se versiona.

## Instalar en Windows

Descarga y ejecuta `Logros-win-Setup.exe`. Si Microsoft Defender SmartScreen muestra un aviso, elige **Más información → Ejecutar de todas formas**. Velopack instala la app para tu usuario en `%LOCALAPPDATA%\Logros`. El historial y las cuentas siguen en `%APPDATA%\logros`. [GitHub Releases](https://github.com/JBossa/tracker-achievements/releases).

Cuando la app instalada puede acceder a GitHub Releases, descarga las actualizaciones en segundo plano y ofrece **Reiniciar** para aplicarlas. Mientras el repositorio sea privado, la comprobación falla en silencio. Para actualizar, descarga y ejecuta el instalador de la versión nueva desde GitHub con una cuenta que tenga acceso al repositorio.

Para generar el instalador localmente, ejecuta `pwsh scripts/package-windows.ps1` desde la raíz. Con Windows PowerShell, usa `powershell -ExecutionPolicy Bypass -File scripts/package-windows.ps1`. El instalador queda en `dist/windows/releases/Logros-win-Setup.exe`.

## Registros

El core en Rust escribe los registros locales de las dos apps. Abre **Ajustes → Registros** para consultarlos.

- **Windows** guarda los archivos en `%APPDATA%\logros\logs`. Selecciona **Abrir carpeta de registros** para abrir el Explorador.
- **Android** guarda los archivos en `filesDir/logs`, en el almacenamiento interno de la app. Selecciona **Compartir registros** para compartir el archivo más reciente.

Activa **Registro detallado** en esa sección para guardar más información de diagnóstico. Si la sesión anterior terminó inesperadamente, la app muestra un aviso al volver a abrirla.

## Requisitos

- **Rust:** la versión la fija `core/rust-toolchain.toml` (rustup la instala sola, con los destinos de Android).
- **Herramientas del core y del instalador:** `scripts/setup-toolchain.sh` instala `cargo-ndk`, `uniffi-bindgen-cs` y `vpk` (Velopack) en las versiones fijadas. `uniffi-bindgen-cs` debe ser compatible con la versión de `uniffi` del workspace.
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

WinUI abre el historial y las cuentas de la versión anterior desde `%APPDATA%\logros\logros.db` y `%APPDATA%\logros\secrets.bin` al ejecutarse con el mismo usuario de Windows. Si la app ya está abierta, Windows trae al frente la ventana existente.

## Compilar y probar el core y Android

```
# Core en Rust
cd core
cargo test --workspace --all-features
cargo clippy --workspace --all-targets --all-features -- -D warnings
cargo fmt --check
cd ..

# Android y suites JVM de bindings e interfaz
cd apps/android
./gradlew :androidApp:assembleDebug                         # APK (arm64-v8a y x86_64)
./gradlew :core-bindings:desktopTest :shared:ui:desktopTest # bindings y UI contra el core en Rust
```

## Publicar una versión

La versión parte de `[workspace.package]` en `core/Cargo.toml`. Desde Bash, el dueño ejecuta `scripts/version.sh x.y.z` para actualizarla también en `Cargo.lock`, Windows y Android, comprueba el resultado con `bash scripts/version.sh --check vx.y.z` y hace commit de los cambios. Después etiqueta ese commit con `git tag vx.y.z` y envía la etiqueta con `git push origin vx.y.z`.

El flujo de publicación se dispara al enviar una etiqueta `v*`. Comprueba que la versión coincide, publica los paquetes de Windows con Velopack y adjunta el APK y su mapa de R8 a la misma release. Usa el `GITHUB_TOKEN` que GitHub Actions proporciona automáticamente. Una ejecución manual sobre una rama es un simulacro y guarda los paquetes como artefactos de la ejecución. [Flujo de publicación](.github/workflows/release.yml).

El flujo de CI verifica Rust, Windows y las pruebas JVM de Android en los pull requests y admite ejecución manual. [Flujo de CI](.github/workflows/ci.yml).

## Keystore de Android

Genera la clave y guarda el archivo fuera del repositorio.

```bash
keytool -genkeypair -v -keystore logros-release.jks -alias logros -keyalg RSA -keysize 4096 -validity 10000
```

Para compilar localmente, configura `LOGROS_KEYSTORE` (ruta al archivo), `LOGROS_KEYSTORE_PASSWORD`, `LOGROS_KEY_ALIAS` y `LOGROS_KEY_PASSWORD` en `~/.gradle/gradle.properties` o como variables de entorno. Desde la raíz, `bash scripts/package-android.sh` genera `dist/android/logros-<versión>.apk` con R8 activado y `dist/android/logros-<versión>-mapping.txt`. Si falta algún dato, Gradle avisa y usa la clave de depuración.

Pasar de un APK firmado con la clave de depuración a uno firmado con la clave de publicación exige desinstalar Logros. La desinstalación borra la base de datos, las cuentas vinculadas y los demás datos locales de la app.

Configura estos secretos en GitHub Actions para firmar el APK de publicación.

| Secreto | Valor |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Contenido de `logros-release.jks` codificado en Base64 |
| `LOGROS_KEYSTORE_PASSWORD` | Contraseña del keystore |
| `LOGROS_KEY_ALIAS` | Alias de la clave, `logros` en el ejemplo |
| `LOGROS_KEY_PASSWORD` | Contraseña de la clave |

El flujo decodifica el keystore en un archivo temporal y pasa su ruta como `LOGROS_KEYSTORE`. Si falta algún secreto, el trabajo de Android falla en una publicación por etiqueta. En un simulacro emite un aviso y usa la clave de depuración.

## Licencia

MIT.
