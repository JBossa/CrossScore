<p align="center">
  <img src="docs/assets/crossscore-logo.png" alt="Logo de CrossScore" width="128" />
</p>

<h1 align="center">CrossScore</h1>

<p align="center">
  Tu biblioteca, logros y trofeos de <strong>Steam, PlayStation Network, Xbox y RetroAchievements</strong> en un solo lugar.
</p>

---

CrossScore reúne tu biblioteca, logros y trofeos de **Steam, PlayStation Network, Xbox y RetroAchievements**. Puedes consultar cuánto te falta para completar un juego, revisar tus últimos desbloqueos y seguir tu progreso con estadísticas por plataforma.

Hay dos apps, **Windows** (WinUI 3) y **Android** (Jetpack Compose). Comparten un núcleo en Rust y guardan el historial en SQLite en cada dispositivo. Una vez sincronizados los datos, puedes consultarlos sin conexión. Cada app se conecta a los servicios que vincules desde Ajustes. CrossScore funciona sin servidor propio.

Puedes descargar la versión de Windows (instalador o portable) desde [GitHub Releases](https://github.com/JBossa/CrossScore/releases) o compilar desde el código siguiendo esta guía.

## Primer arranque

En **Ajustes → Cuentas**, vincula una plataforma y ejecuta **Sincronizar** para importar tus juegos y logros. Steam pide tu perfil y una clave de Steam Web API. RetroAchievements pide tu usuario y tu clave web. PlayStation y Xbox te guían por el inicio de sesión de cada servicio. SteamGridDB es opcional y se usa para obtener carátulas.

## Compilar desde el código

```bash
git clone https://github.com/JBossa/CrossScore.git
cd CrossScore
```

Instala [Rust con rustup](https://rustup.rs/) y deja `cargo` en el `PATH`. El archivo [`core/rust-toolchain.toml`](core/rust-toolchain.toml) fija la versión de Rust y los destinos de Android. En Windows, la compilación nativa de Rust necesita las herramientas de C++ de Visual Studio con MSVC y el SDK de Windows. Las apps compilan el núcleo y generan sus conexiones Kotlin y C# con UniFFI durante la compilación.

### Windows x64

Instala el SDK de .NET 10 y el runtime de Microsoft Edge WebView2 si vas a vincular PlayStation desde la app. Desde la raíz, con Git Bash disponible, instala las herramientas fijadas por el proyecto. El script prepara UniFFI para C#, Velopack y `cargo-ndk`.

```bash
bash scripts/setup-toolchain.sh
```

Abre PowerShell en la raíz del repositorio y ejecuta la app.

```powershell
dotnet run --project apps/windows/src/Logros.App -p:Platform=x64
```

Para probar una instalación local, genera el instalador y abre el `.exe` resultante.

```powershell
powershell -ExecutionPolicy Bypass -File scripts/package-windows.ps1
```

Velopack genera el instalador `dist/windows/releases/CrossScore-win-Setup.exe` y la versión portable `dist/windows/releases/CrossScore-win-Portable.zip`. Si ya empaquetaste la misma versión y Velopack la rechaza, guarda la carpeta `dist/windows/releases` con otro nombre y vuelve a ejecutar el script.

### Android

Instala Android Studio con un **JDK 21**, la plataforma **Android SDK 36**, **Platform-Tools** y **NDK (Side by side) 28.2.13676358** desde SDK Manager. Verifica que `apps/android/local.properties` indique la ruta de tu SDK, normalmente configurada por Android Studio al abrir `apps/android`. Desde la raíz instala `cargo-ndk` si no lo preparaste con `setup-toolchain.sh`.

```bash
cargo install cargo-ndk --version 4.1.2 --locked
```

Arranca un emulador o conecta un teléfono con depuración USB. En Android Studio puedes seleccionar el módulo `androidApp` y pulsar **Run**. Para instalar desde PowerShell, con `adb` en el `PATH`, ejecuta desde la raíz los comandos siguientes.

```powershell
cd apps/android
.\gradlew.bat :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

En macOS o Linux, usa `./gradlew` en lugar de `.\gradlew.bat`. El APK admite Android 10 o posterior en `arm64-v8a` y `x86_64`. Busca **CrossScore** en el lanzador.

## Datos y diagnóstico

- **Windows.** El historial y las cuentas se guardan en `%APPDATA%\logros`. CrossScore puede abrir los datos de Logros del mismo usuario de Windows. En **Ajustes → Registros → Abrir carpeta de registros** puedes consultar los archivos de diagnóstico.
- **Android.** Los datos viven en el almacenamiento privado de la app. Una instalación de `dev.logros.android` con la misma clave de firma conserva sus datos al actualizar. Si cambia la clave, Android rechaza la actualización y desinstalar la app borra los datos locales. Abre **Ajustes → Registros → Compartir registros** para extraer el registro reciente.

Puedes activar **Registro detallado** en Ajustes para investigar un fallo. Al reportarlo, indica la plataforma, la revisión del código y los pasos para reproducirlo. Revisa los archivos de diagnóstico antes de adjuntarlos.

## Pruebas

Desde `core/`, ejecuta las pruebas y las comprobaciones de Rust.

```bash
cargo test --workspace --all-features
cargo clippy --workspace --all-targets --all-features -- -D warnings
cargo fmt --check
```

Desde la raíz, ejecuta las pruebas de Windows. Desde `apps/android`, ejecuta las pruebas JVM de Android para las conexiones con el núcleo y la interfaz.

```powershell
dotnet test apps/windows/Logros.slnx -p:Platform=x64
cd apps/android
.\gradlew.bat :core-bindings:desktopTest :shared:ui:desktopTest
```

## Cómo está organizado

| Ruta | Responsabilidad |
| --- | --- |
| [`core/`](core/) | Modelo, conectores, sincronización, SQLite, métricas, registros y fachada UniFFI. |
| [`apps/windows/`](apps/windows/) | App WinUI 3, presentación en C# e integración con Windows. |
| [`apps/android/`](apps/android/) | App Compose, sincronización en segundo plano con WorkManager y conexiones Kotlin con el núcleo. |
| [`scripts/`](scripts/) | Herramientas, empaquetado, versionado y benchmarks. |

Consulta el [diseño del núcleo](docs/superpowers/specs/2026-12-01-core-rust-design.md), la [paridad de la migración](docs/paridad-core-rust.md) y las [mediciones de rendimiento](docs/rendimiento-core-rust.md) para conocer las decisiones y los resultados técnicos.

<details>
<summary>Empaquetado y firma de Android</summary>

Desde la raíz, `bash scripts/package-android.sh` genera `dist/android/CrossScore-<versión>.apk` y el archivo `CrossScore-<versión>-mapping.txt` para interpretar trazas de R8. El empaquetado local usa la clave de depuración si falta la configuración de firma. Para una compilación firmada, configura `LOGROS_KEYSTORE`, `LOGROS_KEYSTORE_PASSWORD`, `LOGROS_KEY_ALIAS` y `LOGROS_KEY_PASSWORD` en las variables de entorno o en `~/.gradle/gradle.properties`. Guarda el keystore fuera del repositorio.

La versión se mantiene en [`core/Cargo.toml`](core/Cargo.toml). `bash scripts/version.sh x.y.z` la propaga a Windows y Android. El [flujo de empaquetado](.github/workflows/release.yml) puede ejecutarse manualmente sobre una rama para generar artefactos de prueba. La publicación en GitHub Releases se activa con etiquetas `v*` y exige una clave de Android en los secretos de GitHub Actions. El archivo de firma se proporciona como `ANDROID_KEYSTORE_BASE64` junto con el alias y las dos contraseñas `LOGROS_*` indicadas arriba.

</details>

## Licencia

[MIT](LICENSE).
