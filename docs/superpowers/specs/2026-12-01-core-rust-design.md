# Diseño — Core en Rust con apps nativas (Windows y Android)

**Fecha:** 2026-12-01
**Rama:** `feat/core-rust` (desde `main`)
**Estado:** aprobado por el dueño para ejecutar (opción A para Android).

## 1. Intención

Sacar toda la lógica de la app (conectores, base de datos, sincronización, métricas) de Kotlin Multiplatform y rehacerla como un **core en Rust**, independiente de cualquier interfaz. Encima del core van **apps nativas por plataforma**, cada una con su propia interfaz:

- **Windows:** WinUI 3 (C#), una app de Windows de verdad (Fluent, Mica), no un webview ni Compose sobre la JVM.
- **Android:** se conservan las pantallas Compose actuales (opción A) y se conectan al core en Rust.

Por qué: mejor rendimiento y menos memoria (sin JVM en escritorio) y una base única que cualquier interfaz nativa pueda usar (C#, Kotlin y, más adelante, Swift).

## 2. Objetivos, no-objetivos y anti-objetivos

**Objetivos (en este orden):**
1. Esqueleto del repositorio bien organizado y una cadena de compilación que funcione de punta a punta (Rust → Android y Rust → Windows).
2. Core en Rust con **paridad funcional** con el core Kotlin actual, con sus pruebas portadas.
3. Android funcionando sobre el core en Rust, con la misma interfaz de hoy.
4. App de Windows en WinUI 3 funcional con todas las pantallas actuales, con estilo Fluent estándar.
5. Estabilidad: pruebas en verde, ningún pánico que cruce la frontera, registros sin secretos y empaquetado.

**No-objetivos (por ahora):** rediseño UI/UX (va al final), iOS y macOS, funciones nuevas, backend propio.

**Anti-objetivos (sería un fracaso aunque “funcione”):**
- Que el usuario pierda sus cuentas vinculadas o su historial al pasar a la versión nueva.
- Que aparezcan claves, tokens o URLs con claves en registros o mensajes de error.
- Que la app nueva sea menos estable que la actual.

## 3. Restricciones

- Android mínimo **API 29** (SQLite 3.22): nada de `UPSERT` (`ON CONFLICT … DO UPDATE`); se usa `INSERT OR REPLACE` / `INSERT OR IGNORE` + `UPDATE`.
- Invariantes de datos actuales (ver plan 6, §0): `unlocked_at = 0` para hora de desbloqueo desconocida, reglas de completado de RetroAchievements, rareza nula agrupada como desconocida.
- **Versiones fijadas:** `uniffi = 0.32.x` porque `uniffi-bindgen-cs v0.12.0+v0.32.0` solo soporta esa versión. Las dos se suben juntas.
- Toolchain disponible: Rust 1.100 (MSVC), NDK 27/28/30, .NET SDK 11, Visual Studio 2026 Community (sin el workload de WinUI; se compila con `dotnet` y los paquetes NuGet del Windows App SDK).
- Commits en español y sin líneas de atribución. Sin `push` ni borrado de ramas sin permiso.

## 4. Enfoques considerados

| Enfoque | Ventajas | Inconvenientes | Decisión |
|---|---|---|---|
| **Core en Rust + UniFFI** (Kotlin y C#) | Un solo mecanismo de bindings para todas las plataformas; sin JVM en Windows; Swift sale gratis después | Reescribir unas 5.600 líneas y sus pruebas; generador de C# de terceros | **Elegido** |
| Core KMP + WinUI con Kotlin/Native como biblioteca en C | Reutiliza el core actual | La API en C de Kotlin/Native es incómoda; hay que escribir a mano un puente C → C# | Descartado |
| Core KMP + Compose Desktop | Cero trabajo | No es nativo de Windows; sigue la JVM | Descartado (es lo que hay hoy) |

Para Android, el dueño eligió la **opción A**: reutilizar las pantallas Compose actuales en lugar de escribir una app nueva antes del rediseño.

## 5. Organización del repositorio (objetivo)

```
logros/
├─ core/                          Workspace de Cargo (Rust)
│  ├─ Cargo.toml                  versiones compartidas, lints, perfiles
│  ├─ crates/
│  │  ├─ model/                   logros-model: tipos de dominio y errores
│  │  ├─ http/                    logros-http: cliente HTTP, respuestas, saneo de errores, ritmo de peticiones
│  │  ├─ connectors/
│  │  │  ├─ retroachievements/    logros-connector-ra
│  │  │  ├─ steam/                logros-connector-steam
│  │  │  ├─ psn/                  logros-connector-psn
│  │  │  ├─ xbox/                 logros-connector-xbox
│  │  │  └─ steamgriddb/          logros-connector-steamgriddb
│  │  ├─ store/                   logros-store: SQLite, migraciones, repositorio, avisos de cambio
│  │  ├─ metrics/                 logros-metrics: métricas y estadísticas puras
│  │  ├─ sync/                    logros-sync: motor de sincronización
│  │  ├─ app/                     logros-app: secretos, conectores desde secretos y vinculación
│  │  └─ ffi/                     logros-ffi: fachada UniFFI (cdylib) — lo único que ven las apps
│  ├─ tools/uniffi-bindgen/       binario para generar los bindings de Kotlin
│  └─ fixtures/                   JSON de prueba por plataforma y snapshots de la BD
├─ apps/
│  ├─ android/                    proyecto Gradle (app + interfaz Compose + core-bindings KMP)
│  └─ windows/                    solución WinUI 3 (C#)
│     ├─ Logros.slnx              solución x64
│     ├─ src/
│     │  ├─ Logros.App/           ventana, navegación, páginas XAML y composición
│     │  ├─ Logros.Presentation/ ViewModels, estado, formato y lógica de presentación
│     │  └─ Logros.Core/          bindings UniFFI, CoreHost, rutas y almacén DPAPI
│     └─ tests/                   Logros.Core.Tests y Logros.Presentation.Tests
├─ scripts/                       compilar el core por plataforma y generar bindings
└─ docs/
```

Reglas de dependencias del core (de abajo arriba): `model` ← `http` ← `connectors/*` ; `model` ← `store` ; `model` ← `metrics` ; `connectors/*` + `store` + `metrics` ← `sync` ; `connectors/*` + `store` + `sync` ← `app` ← `ffi` (y `metrics` ← `ffi`). Ningún crate excepto `ffi` conoce UniFFI. Ningún conector conoce la base de datos.

Durante la migración, el proyecto Gradle se movió a `apps/android/` con `git mv` (conserva historial). Desde la fase 5, `apps/android/core-bindings` es un módulo KMP que expone los bindings UniFFI, el dominio Kotlin y el adaptador `RustCore`; los módulos Kotlin `shared/core`, `shared/data` y `shared/connectors` ya no existen (se borraron al pasar Android y la interfaz Compose al core en Rust). `desktopApp` (Compose) sigue hasta que Windows nativo tenga paridad (fase 7).

En Windows, `Logros.App` compone las dependencias y adapta el despachador de WinUI para `Logros.Presentation`. Presentación depende de `Logros.Core`, que genera los bindings C# al compilar y ejecuta las llamadas bloqueantes de la interfaz mediante `CoreHost` y `Task.Run`. Las dos bibliotecas se prueban sin abrir una ventana WinUI.

## 6. Arquitectura del core

### 6.1 Frontera con las apps (`logros-ffi`)

- Un objeto `LogrosCore` creado con: configuración (ruta de la BD, carpeta de caché), una implementación de **`SecretStore`** que da la plataforma y un **`CoreListener`** para avisos.
- **Funciones bloqueantes, no `async` en la frontera.** Por dentro el core usa su propio runtime de `tokio`; cada función hace `block_on`. Kotlin las llama dentro de `withContext(Dispatchers.IO)` y C# dentro de `Task.Run`. Motivo: es el modelo más portable entre generadores (el soporte `async` del generador de C# es más joven) y el más fácil de depurar.
- **Lecturas:** funciones que devuelven registros ya preparados para cada pantalla (lista de juegos, detalle, perfiles, estadísticas).
- **Datos “en vivo”:** el core no envía resultados en streaming; avisa qué cambió con `CoreListener.on_data_changed(temas)` (cuentas, juegos, logros, estado de sincronización, arte…), y la app vuelve a consultar. En Kotlin se envuelve en un `Flow` (`callbackFlow` + nueva consulta) para que los ViewModels sigan igual; en C# es un evento.
- **Sincronización:** `sync_all()` corre en un hilo del core; el progreso llega por `CoreListener.on_sync_progress(snapshot)`; `cancel_sync()` la detiene. Solo una sincronización a la vez (como el `SyncEngine` actual).
- **Errores:** un `CoreError` (no autorizado, límite de peticiones, red, inesperado) que llega como excepción tipada. Los mensajes nunca llevan URLs, claves ni tokens.
- **Pánicos:** UniFFI los convierte en error interno; además, en la fachada no puede haber `unwrap()` ni `expect()` (lint).

### 6.2 Lo que queda en cada plataforma

| Necesidad | Android | Windows |
|---|---|---|
| Interfaz | Compose (la actual) | WinUI 3 + CommunityToolkit.Mvvm |
| Almacén de secretos | Tink/Keystore (el `AndroidSecretStore` actual, adaptado a la interfaz del core) | DPAPI desde C#, **mismo formato de archivo** que el `DpapiSecretStore` actual |
| Login web de PSN | WebView (el actual) | WebView2 |
| Sincronización en segundo plano | WorkManager llama a `sync_all()` | Al abrir y con temporizador mientras la app está abierta |
| Imágenes | Coil | `Image` de WinUI con caché |

### 6.3 Detalles técnicos del core

- **HTTP:** `reqwest` con `rustls` y raíces `webpki-roots` (sin OpenSSL ni JNI en Android).
- **JSON:** `serde` / `serde_json`.
- **BD:** `rusqlite` con SQLite incluido (`bundled`), para tener la misma versión en todas partes.
- **Registros:** `tracing`; el core los reenvía a la plataforma (Logcat o depuración de Windows) con saneo de secretos.
- **Continuidad de datos:** el core abre el **mismo archivo de BD** que usa la app actual (esquema de SQLDelight, versión en `PRAGMA user_version`) y sigue la numeración de migraciones desde ahí. La app de Windows busca la BD en la misma ruta que la app Compose de escritorio. Las claves de secretos (`SecretKeys`) se conservan.

## 7. Pruebas y criterio de “estable”

- Se portan las pruebas Kotlin del core, datos y conectores (712 `@Test` en total, contando las de interfaz) a pruebas de Rust con los mismos fixtures JSON.
- Las migraciones se prueban contra los snapshots de esquema existentes (`1.db` … `6.db`).
- Pruebas de humo de la frontera desde Kotlin (JVM) y desde C# (xUnit).
- Cada fase termina con: `cargo test` y `cargo clippy -- -D warnings` en verde, las apps compilan y se ejecutan, y se actualiza la lista de paridad.

## 8. Fases

| Fase | Entregable | Hecho cuando |
|---|---|---|
| **1. Esqueleto y cadena de herramientas** | Carpetas de §5; Gradle movido a `apps/android/`; workspace de Rust con todos los crates; `logros-model` portado; función `core_version()` llamada desde Android y desde una ventana WinUI mínima; scripts de compilación | `cargo test`, `gradlew assembleDebug` y `dotnet build` en verde; las dos apps muestran la versión del core |
| **2. Conectores** | `http` + los 5 conectores con pruebas portadas | Pruebas de conectores en verde con los fixtures |
| **3. Almacenamiento** | `store`: esquema, migraciones, repositorio, avisos de cambio | Abre BDs reales de la versión actual sin pérdida de datos |
| **4. Lógica** | `metrics`, `sync`, arte (SteamGridDB), preferencias | Paridad con `SyncEngine` y métricas |
| **5. Android sobre Rust** | Fachada completa; ViewModels consumen el core; se borra el core Kotlin | La app Android hace todo lo que hace hoy |
| **6. Windows nativo** | App WinUI 3 con todas las pantallas (Fluent estándar), vinculación de cuentas, sincronización | La app de Windows hace todo lo que hace la de escritorio actual |
| **7. Estabilización** | Registros, manejo de fallos, empaquetado, medición de rendimiento contra la versión Kotlin y retirada del escritorio Compose | **Hecha el 2026-12-03.** [Paridad completa](../../paridad-core-rust.md) y [resultados de rendimiento](../../rendimiento-core-rust.md) |
| **8. Después** | Plan 6 (ajustes y motor de estadísticas) en Rust; rediseño UI/UX por plataforma | — |

Cada fase tiene su propio plan en `docs/superpowers/plans/`.

## 9. Decisiones tomadas por Claude (corregibles)

- WinUI 3 en C# con **.NET 10 (LTS)** y ejecución sin empaquetar durante el desarrollo (`dotnet run`). Desde la fase 7, la distribución usa un instalador de Velopack por usuario y actualizaciones desde GitHub Releases. La propuesta de MSIX quedó descartada en el [diseño de estabilización](2026-12-03-fase7-estabilizacion-design.md#41-empaquetado-de-windows).
- `uniffi 0.32` fijado por compatibilidad con el generador de C#.
- Frontera bloqueante con avisos de cambio en lugar de `async` y streaming (ver §6.1).
- El plan 6 se rehace en Rust después de alcanzar la paridad, no antes, para no mezclar migración con funciones nuevas.
- Destinos de Android: `arm64-v8a` (dispositivos) y `x86_64` (emulador).

## 10. Abierto para el constructor

- Cómo exponer los bindings a la interfaz KMP de Android (fase 5). Preferencia: los ViewModels dependen de interfaces Kotlin en `commonMain` implementadas sobre UniFFI en un source set compartido por Android y JVM, para que las pruebas de interfaz sigan corriendo en la JVM.
- Estructura interna de cada crate y nombres de funciones de la fachada.
