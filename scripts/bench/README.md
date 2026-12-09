# Arnés de rendimiento de Rust y Kotlin

El arnés compara la revisión actual de Rust con la implementación Kotlin del commit `c830446ab7d3fbf3121bffe071f1968c344de54d`. Mide el núcleo (SQLite y métricas), la app de Windows y el arranque en frío de Android. Usa un clon con historial completo para que el script encuentre el commit de Kotlin.

## Componentes

- `core/tools/bench` (`logros-bench`): binario Rust (crate del workspace con `publish = false`) que mide `logros-store` y `logros-metrics` directamente, sin red ni `SecretStore`. También puede generar bases sintéticas de esquema v6 (`--synthetic <N>x<M>`).
- `scripts/bench/kotlin/BenchMain.kt`: arnés JVM que se copia al worktree temporal de Kotlin para medir las mismas operaciones sobre `SqlAchievementRepository` y `buildStatsReport`.
- `scripts/bench/run.ps1`: orquestador compatible con Windows PowerShell 5.1 y PowerShell 7.

## Qué mide

### 1. Capa núcleo (mediana y p95 en ms)

Todas las operaciones usan una copia aislada y consistente de la base de datos (creada con `VACUUM INTO` en modo solo lectura —segura si la app real tiene la BD abierta en modo WAL—, con respaldo de copia de `-wal`/`-shm`) en `%TEMP%\logros-bench\data\logros\logros.db`, con `sync.interval = MANUAL`. **Nunca** se copia `secrets.bin` ni se toca `%APPDATA%\logros`.

| Métrica | Rust (`logros-store` / `logros-metrics`) | Kotlin (`shared/data` / `shared/core`) |
|---|---|---|
| `open_migrate` | Copia BD a temporal y mide `Store::open` | Copia BD a temporal y mide `openVersionedDriver` + `LogrosDatabase` |
| `game_list` | `Store::game_list()` | `SqlAchievementRepository.observeGameList().first()` |
| `game_detail_top20` | Suma de 20 llamadas `Store::game_detail` sobre los 20 juegos con más logros | Suma de 20 llamadas `observeGameDetail(key).first()` sobre los mismos 20 juegos |
| `recent_unlocks_50` | `Store::recent_unlocks(50)` | `observeRecentUnlocks(50).first()` |
| `stats_report` | `build_stats_report` (cálculo puro sobre entradas precargadas, UTC) | `buildStatsReport` (cálculo puro sobre entradas precargadas, UTC) |
| `unlock_stats` | `Store::unlock_stats(None)` | `observeUnlockStats(null).first()` |
| `database_stats` | `Store::database_stats()` | `observeDatabaseStats().first()` |

### 2. Capa app Windows (opcional, omitible con `-SkipApps`)

Compara `dist/windows/publish/CrossScore.exe` (o el ejecutable que genera `dotnet publish -c Release` en una carpeta temporal si no existe) con el distribuible `logros.exe` de `desktopApp` de Kotlin (`./gradlew :desktopApp:createDistributable`).

- Antes de empaquetar `desktopApp`, configura todos los módulos del JDK en el `build.gradle.kts` del worktree temporal para incluir `java.net.http`.
- Antes de medir cada app regenera `%TEMP%\logros-bench\data\logros\logros.db` (con `sync.interval = MANUAL`, sin `secrets.bin`) para que ninguna herede archivos WAL, cachés o registros de la otra.
- Lanza cada app `AppRuns` veces con `APPDATA=%TEMP%\logros-bench\data`.
- Mide el tiempo desde el lanzamiento hasta que detecta una ventana principal con título en el proceso lanzado o en uno de sus descendientes. Espera 10 ms entre sondeos.
- Tras 10 s en reposo suma `WorkingSet64` y `PrivateMemorySize64` del proceso lanzado y de todos sus descendientes (incluyendo WebView2). Cierra la ventana con `CloseMainWindow` en el proceso que la abrió.

### 3. Capa Android (opcional, omitible con `-SkipAndroid`)

Por defecto, el arnés solo selecciona emuladores en estado `device`. Verifica que el serial empiece por `emulator-` y que `ro.kernel.qemu` o `ro.boot.qemu` valga `1`. Si no encuentra un emulador que cumpla esas condiciones, omite Android con un aviso.

Usa `-AndroidSerial <serial>` para elegir un destino concreto. Para usar un dispositivo físico también debes pasar `-AllowPhysicalDevice`. El arnés avisa antes de desinstalar CrossScore y borrar su base de datos, sus cuentas y los demás datos locales de la app. Todas las operaciones sobre el dispositivo se dirigen al serial seleccionado.

Con un destino válido:

- Compila el APK de release de Kotlin y el de la revisión actual (`:androidApp:assembleRelease`).
- Verifica cada APK con `apksigner verify` (desde `build-tools` del SDK de Android). Si alguno viene sin firmar (`*-unsigned.apk`), lo firma en una copia temporal con `~/.android/debug.keystore` (alias `androiddebugkey`, contraseñas `android`; lo crea con `keytool` si no existe) y vuelve a verificarlo con `apksigner verify`.
- Solo toca el dispositivo si **ambos** APKs quedan firmados y verificados; si algo falla, emite un aviso y omite la capa Android sin desinstalar nada.
- Mide el **arranque en frío con instalación vacía** de cada versión por turnos: desinstala, instala y ejecuta `1` iteración inicial de calentamiento (dexopt, descartada) más `AppRuns` iteraciones medidas; antes de cada lanzamiento ejecuta `adb -s <serial> shell pm clear dev.logros.android` (deja instalación vacía) + `adb -s <serial> shell am force-stop dev.logros.android` y luego `adb -s <serial> shell am start -W -n dev.logros.android/.MainActivity`, registrando `TotalTime`.
- Al terminar (en `finally`) reinstala el APK firmado de la rama; si la reinstalación falla, avisa de forma visible (`Write-Warning`).

## Uso

### Solo capa núcleo con BD sintética (2 000 juegos × 30 logros)

```powershell
powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Synthetic 2000x30 -Runs 30 -SkipApps -SkipAndroid
```

### Solo capa núcleo sobre una BD concreta

```powershell
powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Db "$env:APPDATA\logros\logros.db" -Runs 30 -SkipApps -SkipAndroid
```

### Completo (núcleo + Windows + Android si hay emulador)

```powershell
powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Db "$env:APPDATA\logros\logros.db" -Runs 30 -AppRuns 10
```

### Ejecutar solo el binario Rust

```powershell
cargo run --manifest-path core/Cargo.toml --release -p logros-bench -- --db core/fixtures/db/6.db --runs 30 --warmup 5 --out scripts/bench/out/rust.json
cargo run --manifest-path core/Cargo.toml --release -p logros-bench -- --synthetic 2000x30 --runs 30 --warmup 5 --out scripts/bench/out/rust.json
```

## Salida y limpieza

- Los JSON intermedios (`rust.json`, `kotlin.json`) y el resumen combinado (`results.json`) se guardan en `scripts/bench/out/`, ignorado por git.
- Por la salida estándar se imprime una tabla Markdown con medianas, p95, variación porcentual y estado (`OK` / `REGRESION (>10%)` / `Referencia`).
- El worktree temporal `..\tracker-achievements-bench-main` se elimina siempre en el bloque `finally` del script.
