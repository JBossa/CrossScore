# Plan 1 — Fundación + RetroAchievements de punta a punta

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dejar el monorepo Kotlin Multiplatform funcionando con modelo de dominio, métricas, base local, almacén seguro, motor de sincronización y el conector de RetroAchievements. Al terminar, en la AYN Thor y en Windows se vincula una cuenta de RA y se ven sus juegos sincronizados.

**Architecture:** Arquitectura local primero, como dice la sección 6.1 del diseño. Los conectores traducen cada API a un modelo común. El `SyncEngine` escribe en SQLite (SQLDelight) y la UI y los widgets solo leen la base. En este plan la UI es mínima, una pantalla de vincular y una lista de depuración; la UI real llega en el Plan 3.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Ktor Client, kotlinx.serialization, kotlinx.coroutines, kotlinx-datetime, SQLDelight, Koin, Tink (Android) y JNA (Windows DPAPI), WorkManager.

**Spec:** `docs/superpowers/specs/2026-11-22-tracker-logros-design.md`

### Hoja de ruta (el diseño se divide en 5 planes, cada uno deja software que funciona)

1. **Este plan:** fundación + RetroAchievements de punta a punta.
2. Conectores Steam, PSN (incluye login con WebView y cálculo de nivel PSN) y Xbox.
3. UI real horizontal: tema, navegación por mando y las 5 pantallas de `bocetos/horizontal-v2.html` más Ajustes.
4. Widgets de Android (Glance).
5. Escritorio: bandeja del sistema, mini ventana flotante y empaquetado para GitHub Releases.

## Global Constraints

- Nombre en clave del proyecto: `logros`, con paquete raíz `dev.logros`. Es provisional y se puede renombrar después.
- Módulos: `:shared:core`, `:shared:data`, `:shared:connectors:retroachievements`, `:shared:ui`, `:androidApp`, `:desktopApp`. iOS todavía no existe, pero ningún módulo `shared` debe usar APIs exclusivas de JVM en `commonMain`.
- Targets KMP de cada módulo `shared`: `androidTarget()` y `jvm("desktop")`. Las pruebas de `commonTest` se corren con `:<modulo>:desktopTest`.
- Herramientas: Gradle corre con un JDK 21 fijado de forma portable en `gradle/gradle-daemon-jvm.properties` (con foojay para descargarlo si falta). **Nunca** se versiona `org.gradle.java.home`. En una máquina local se puede apuntar al JDK 21 de Android Studio con `org.gradle.java.installations.paths` en `~/.gradle/gradle.properties` (ver README). El SDK de Android va en `local.properties`, que no se versiona. *(Actualizado tras la revisión final: la versión original de esta línea fijaba la ruta de la máquina y rompía otros clones.)*
- Versiones Android: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`.
- Versiones de librerías: la última estable de cada una al momento de ejecutar, todas en `gradle/libs.versions.toml`.
- Licencia MIT. **No se permiten dependencias GPL.**
- Ningún secreto del usuario (clave de RA, NPSSO, tokens) va en el código, en logs ni en texto plano en disco. Todo pasa por `SecretStore`.
- La UI y los widgets nunca hacen llamadas de red. Solo `SyncEngine` usa los conectores.
- Android solo en horizontal (`sensorLandscape`). La ventana de Windows tiene un mínimo de 1280×720.
- Intervalo de sincronización por defecto: 2 horas.
- RetroAchievements: un logro cuenta como ganado si se obtuvo en hardcore **o** softcore, con la fecha más antigua de las dos. Un juego cuenta como completado solo con el premio `completed` o `mastered`. `beaten` se guarda pero **no** cuenta como completado.
- Textos de cara al usuario en español.

## Review Focus

1. **Clave de RA inválida o usuario inexistente.** La API responde 401 o un JSON vacío. Debe aparecer el error "Usuario o clave de RetroAchievements inválidos", la app no se cae y las demás plataformas siguen sincronizando. *(Prueba en la Tarea 6 y la Tarea 7.)*
2. **Juego sin logros (`MaxPossible = 0`).** No debe dividir por cero. Queda fuera del completado medio y se muestra sin porcentaje. *(Prueba en la Tarea 3.)*
3. **Sincronización interrumpida a mitad, porque se cerró la app.** Al retomar no se duplican filas y se continúa desde el primer juego pendiente. *(Prueba en la Tarea 7.)*
4. **Sin conexión o API caída.** La sincronización termina con `Failed(Network)`, los datos en caché siguen visibles y no hay excepciones sin capturar. *(Prueba en la Tarea 7.)*
5. **Fechas de RA sin zona horaria**, como `"2023-01-15 18:23:12"`, que son UTC. Se guardan como `Instant` UTC y se muestran en la hora local, para no correr las fechas por la zona. *(Prueba en la Tarea 6.)*

---

### Task 1: Monorepo KMP que compila en Android y escritorio

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, wrapper de Gradle
- Create: `shared/core/build.gradle.kts`, `shared/data/build.gradle.kts`, `shared/connectors/retroachievements/build.gradle.kts`, `shared/ui/build.gradle.kts`
- Create: `androidApp/build.gradle.kts`, `androidApp/src/main/AndroidManifest.xml`, `androidApp/src/main/kotlin/dev/logros/android/MainActivity.kt` (muestra un texto "logros")
- Create: `desktopApp/build.gradle.kts`, `desktopApp/src/main/kotlin/dev/logros/desktop/Main.kt` (ventana con un texto "logros")
- Create: `.gitignore` (incluye `local.properties`, `.superpowers/`, `build/`, `.gradle/`, `*.jks`), `LICENSE` (MIT), `README.md` (qué es y cómo compilar)

**Interfaces:**
- Produce: los módulos y targets de Global Constraints, sobre los que se apoyan todas las tareas siguientes.

- [ ] **Step 1:** `git init`. Generar la base con el asistente KMP de JetBrains (Android + Desktop, UI compartida) y reorganizarla en los módulos de Global Constraints. El `MainActivity` declara `android:screenOrientation="sensorLandscape"`.
- [ ] **Step 2: Verificar.** Run: `./gradlew :androidApp:assembleDebug :desktopApp:run`. Expected: `BUILD SUCCESSFUL` y se abre una ventana que dice "logros".
- [ ] **Step 3: Commit** `chore: monorepo KMP con módulos shared, android y desktop`

### Task 2: Modelo de dominio

**Files:**
- Create: `shared/core/src/commonMain/kotlin/dev/logros/core/model/Model.kt`
- Test: `shared/core/src/commonTest/kotlin/dev/logros/core/model/ModelTest.kt`

**Interfaces:**
- Produce (todo `data class` o `enum` inmutable, con `kotlinx.datetime.Instant` para fechas):
  - `enum class Platform { PSN, STEAM, RETROACHIEVEMENTS, XBOX }`
  - `enum class Tier { PLATINUM, GOLD, SILVER, BRONZE }`
  - `enum class RaAwardKind { BEATEN_SOFTCORE, BEATEN_HARDCORE, COMPLETED, MASTERED }`
  - `data class GameKey(val platform: Platform, val externalId: String)`
  - `data class AchievementKey(val game: GameKey, val externalId: String)`
  - `data class Account(val platform: Platform, val externalId: String, val username: String, val avatarUrl: String?, val nativeStats: Map<String, String>)`
  - `data class Game(val key: GameKey, val title: String, val coverUrl: String?, val iconUrl: String?, val subPlatform: String?, val lastPlayedAt: Instant?, val playtimeMinutes: Int?)`
  - `data class AchievementGroup(val game: GameKey, val groupId: String, val name: String, val isBase: Boolean)`. La constante `BASE_GROUP_ID = "base"` vive en el mismo archivo.
  - `data class Achievement(val key: AchievementKey, val groupId: String, val name: String, val description: String, val iconUrl: String?, val tier: Tier?, val points: Int?, val globalRarityPercent: Double?, val hidden: Boolean, val displayOrder: Int)`
  - `data class Unlock(val achievement: AchievementKey, val unlockedAt: Instant, val hardcoreAt: Instant?)`
  - `data class RaGameAward(val kind: RaAwardKind, val at: Instant)`

- [ ] **Step 1: Prueba que falla.** `gameKeyEquality`: `GameKey(RETROACHIEVEMENTS,"1") == GameKey(RETROACHIEVEMENTS,"1")`, y `AchievementKey` con distinto `game` pero mismo `externalId` debe ser distinto.
- [ ] **Step 2:** Run `./gradlew :shared:core:desktopTest`. Expected: FAIL (no compila).
- [ ] **Step 3:** Implementar los tipos de arriba.
- [ ] **Step 4:** Run `./gradlew :shared:core:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): modelo de dominio`

### Task 3: Métricas

**Files:**
- Create: `shared/core/src/commonMain/kotlin/dev/logros/core/metrics/Metrics.kt`, `.../metrics/DurationFormat.kt`
- Test: `shared/core/src/commonTest/kotlin/dev/logros/core/metrics/MetricsTest.kt`, `.../DurationFormatTest.kt`

**Interfaces:**
- Consume: los tipos de la Tarea 2.
- Produce:
  - `data class Progress(val earned: Int, val total: Int) { val percent: Double? }`. `percent` es `null` cuando `total == 0`.
  - `fun groupProgress(achievements: List<Achievement>, unlocked: Set<AchievementKey>): Progress`
  - `fun meanCompletion(progresses: List<Progress>): Double?`: promedio de `percent` de los juegos con `earned ≥ 1` y `total > 0`; devuelve `null` si no queda ninguno.
  - `fun isCompleted(base: Progress, platinumEarned: Boolean, raAward: RaAwardKind?): Boolean`
  - `enum class Rank { S, A, B, C, D, E, F }` y `fun rank(basePercent: Double): Rank`
  - `enum class Rarity { ULTRA_RARE, VERY_RARE, RARE, UNCOMMON, COMMON }` y `fun rarity(globalPercent: Double): Rarity`
  - `fun timeToCompletion(firstUnlock: Instant, completedAt: Instant): Duration`
  - `fun formatDurationEs(d: Duration): String`

- [ ] **Step 1: Pruebas que fallan** (valores del diseño, sección 6.5):
  ```kotlin
  assertNull(Progress(0, 0).percent)                                  // juego sin logros
  assertEquals(75.0, meanCompletion(listOf(Progress(1,2), Progress(5,5), Progress(0,10), Progress(0,0))))  // ignora 0 ganados y sin logros
  assertNull(meanCompletion(listOf(Progress(0,10))))
  assertTrue(isCompleted(Progress(10,10), false, null))
  assertTrue(isCompleted(Progress(3,10), true, null))                 // platino cuenta
  assertTrue(isCompleted(Progress(8,10), false, RaAwardKind.MASTERED))
  assertTrue(isCompleted(Progress(8,10), false, RaAwardKind.COMPLETED))
  assertFalse(isCompleted(Progress(8,10), false, RaAwardKind.BEATEN_HARDCORE))   // beaten no cuenta
  assertEquals(Rank.S, rank(100.0)); assertEquals(Rank.A, rank(80.0)); assertEquals(Rank.B, rank(79.9))
  assertEquals(Rank.B, rank(60.0)); assertEquals(Rank.C, rank(40.0)); assertEquals(Rank.D, rank(20.0))
  assertEquals(Rank.E, rank(0.1)); assertEquals(Rank.F, rank(0.0))
  assertEquals(Rarity.ULTRA_RARE, rarity(4.99)); assertEquals(Rarity.VERY_RARE, rarity(5.0))
  assertEquals(Rarity.RARE, rarity(10.0)); assertEquals(Rarity.UNCOMMON, rarity(20.0)); assertEquals(Rarity.COMMON, rarity(50.0))
  assertEquals("3 semanas, 2 días", formatDurationEs(23.days))
  assertEquals("1 mes, 3 semanas", formatDurationEs(51.days))
  assertEquals("1 día", formatDurationEs(1.days))
  assertEquals("5 horas", formatDurationEs(5.hours))
  assertEquals("menos de 1 hora", formatDurationEs(20.minutes))
  ```
  Regla de `isCompleted`: si `raAward != null`, decide solo con el premio (`COMPLETED` o `MASTERED` cuentan; `BEATEN_*` no). Si es `null`, decide con `platinumEarned || base.earned == base.total && base.total > 0`. En RA esto es consistente porque un juego al 100% en softcore siempre recibe el premio `COMPLETED`.
- [ ] **Step 2:** Run `./gradlew :shared:core:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar las funciones. `formatDurationEs` toma las **dos** unidades no nulas más grandes de mes (30 días), semana, día y hora, y usa singular y plural en español. Si la duración es menor a 1 hora, devuelve "menos de 1 hora".
- [ ] **Step 4:** Run `./gradlew :shared:core:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): métricas de completado, rango, rareza y duración`

### Task 4: Base de datos local y repositorio

**Files:**
- Create: `shared/data/src/commonMain/sqldelight/dev/logros/data/db/Logros.sq` (tablas `account`, `game`, `achievement_group`, `achievement`, `unlock`, `ra_award`, `sync_state`)
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/repo/AchievementRepository.kt`, `.../repo/SqlAchievementRepository.kt`
- Create: `shared/data/src/{androidMain,desktopMain}/kotlin/dev/logros/data/db/DriverFactory.kt` (`expect`/`actual`)
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/repo/SqlAchievementRepositoryTest.kt` (con `JdbcSqliteDriver.IN_MEMORY`)

**Interfaces:**
- Consume: Tareas 2 y 3.
- Produce:
  ```kotlin
  data class GameWithProgress(val game: Game, val base: Progress, val platinumEarned: Boolean, val raAward: RaGameAward?, val lastActivityAt: Instant?)
  interface AchievementRepository {
    suspend fun upsertAccount(a: Account)
    suspend fun saveGameSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?)
    suspend fun saveGameDetail(game: GameKey, groups: List<AchievementGroup>, achievements: List<Achievement>, unlocks: List<Unlock>, syncedAt: Instant)  // una transacción
    suspend fun detailSyncedAt(game: GameKey): Instant?
    suspend fun storedLastActivity(game: GameKey): Instant?
    fun observeAccounts(): Flow<List<Account>>
    fun observeGames(platform: Platform?, limit: Int? = null): Flow<List<GameWithProgress>>  // orden: lastActivityAt desc
    suspend fun syncState(p: Platform): Instant?
    suspend fun setSyncState(p: Platform, lastSuccessAt: Instant)
  }
  ```
  La clave primaria de cada tabla es la clave natural (`platform` + `externalId`…). Los `upsert` usan `INSERT OR REPLACE`, para que repetir una operación nunca duplique filas.

- [ ] **Step 1: Pruebas que fallan.**
  - `saveDetailTwiceDoesNotDuplicate`: guardar el mismo detalle 2 veces y verificar que `observeGames` devuelve 1 juego con el `Progress` correcto.
  - `progressCountsUnlocks`: 3 logros y 2 desbloqueos dan `Progress(2,3)`.
  - `orderedByLastActivity`: los juegos salen ordenados por `lastActivityAt` descendente.
  - `filtersByPlatform`: el filtro por plataforma devuelve solo los juegos de esa plataforma.
- [ ] **Step 2:** Run `./gradlew :shared:data:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar el esquema, el `DriverFactory` (en Android con `AndroidSqliteDriver`, en escritorio con un archivo en `%APPDATA%/logros/logros.db`) y `SqlAchievementRepository`.
- [ ] **Step 4:** Run `./gradlew :shared:data:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(data): base local SQLDelight y repositorio`

### Task 5: Almacén seguro de secretos

**Files:**
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/secrets/SecretStore.kt` (interfaz + `InMemorySecretStore` para pruebas)
- Create: `shared/data/src/androidMain/kotlin/dev/logros/data/secrets/AndroidSecretStore.kt` (Tink AEAD con la clave maestra en Android Keystore; el texto cifrado se guarda en DataStore)
- Create: `shared/data/src/desktopMain/kotlin/dev/logros/data/secrets/DpapiSecretStore.kt` (JNA `Crypt32Util.cryptProtectData`; archivo `%APPDATA%/logros/secrets.bin`)
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/secrets/DpapiSecretStoreTest.kt`

**Interfaces:**
- Produce: `interface SecretStore { suspend fun get(key: String): String?; suspend fun put(key: String, value: String); suspend fun remove(key: String) }`. Constantes: `SecretKeys.RA_USERNAME`, `SecretKeys.RA_API_KEY`.

- [ ] **Step 1: Pruebas que fallan.**
  - `roundTrip`: put y get devuelven el mismo valor.
  - `remove`: después de borrar, get devuelve null.
  - `fileDoesNotContainPlaintext`: leer `secrets.bin` como bytes y verificar que no contiene el valor guardado.
- [ ] **Step 2:** Run `./gradlew :shared:data:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar los tres almacenes.
- [ ] **Step 4:** Run `./gradlew :shared:data:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(data): almacén seguro (Keystore/Tink y DPAPI)`

### Task 6: Interfaz de conectores y conector de RetroAchievements

**Files:**
- Create: `shared/core/src/commonMain/kotlin/dev/logros/core/connector/PlatformConnector.kt`
- Create: `shared/connectors/retroachievements/src/commonMain/kotlin/dev/logros/connectors/ra/RaApi.kt` (DTOs + llamadas Ktor), `.../RaMapper.kt`, `.../RetroAchievementsConnector.kt`
- Test: `shared/connectors/retroachievements/src/commonTest/kotlin/dev/logros/connectors/ra/RetroAchievementsConnectorTest.kt` con Ktor `MockEngine` y fixtures JSON en `src/commonTest/resources/ra/` (`profile.json`, `completion_progress.json`, `game_progress.json`)

**Interfaces:**
- Consume: Tarea 2.
- Produce:
  ```kotlin
  data class GameSummary(val game: Game, val earned: Int, val total: Int, val lastActivityAt: Instant?, val raAward: RaGameAward?)
  data class GameDetail(val game: Game, val groups: List<AchievementGroup>, val achievements: List<Achievement>, val unlocks: List<Unlock>)
  sealed class ConnectorError(msg: String) : Exception(msg) {
    class Unauthorized(msg: String) : ConnectorError(msg); class RateLimited(val retryAfterSeconds: Long?) : ConnectorError("rate limited")
    class Network(cause: Throwable) : ConnectorError("network"); class Unexpected(msg: String) : ConnectorError(msg) }
  interface PlatformConnector {
    val platform: Platform
    suspend fun fetchProfile(): Account
    suspend fun fetchGames(): List<GameSummary>          // todos los juegos con actividad del usuario
    suspend fun fetchGameDetail(game: GameKey): GameDetail
  }
  class RetroAchievementsConnector(http: HttpClient, username: String, apiKey: String) : PlatformConnector
  ```
- Endpoints, en `https://retroachievements.org/API/` con los parámetros `u` (usuario) e `y` (clave):
  - `API_GetUserProfile.php` → `Account` (`User`, `UserPic`, `TotalPoints`, `TotalSoftcorePoints` en `nativeStats`).
  - `API_GetUserCompletionProgress.php` (paginado con `c=500`, `o=offset`) → `GameSummary`. Usa `MaxPossible`, `NumAwarded`, `MostRecentAwardedDate`, `HighestAwardKind` (`beaten-softcore|beaten-hardcore|completed|mastered`), `HighestAwardDate` y `ConsoleName` como `subPlatform`.
  - `API_GetGameInfoAndUserProgress.php?g=<id>&a=1` → `GameDetail`. Hay un solo grupo `BASE_GROUP_ID` con `isBase = true`. La rareza es `NumAwarded / NumDistinctPlayers * 100`. El `Unlock` usa `unlockedAt = min(DateEarned, DateEarnedHardcore)` y `hardcoreAt = DateEarnedHardcore`. `points = Points` y `tier = null`.
  - Las fechas vienen como `"yyyy-MM-dd HH:mm:ss"` en **UTC** y se parsean a `Instant` UTC.
  - Imágenes: `https://media.retroachievements.org` + ruta (`ImageIcon`, `ImageBoxArt`, `UserPic`). Íconos de logro: `https://media.retroachievements.org/Badge/<BadgeName>.png`.
  - HTTP 401/403 → `Unauthorized("Usuario o clave de RetroAchievements inválidos")`. 429 → `RateLimited` con el valor de `Retry-After`. `IOException` o timeout → `Network`.

- [ ] **Step 1: Pruebas que fallan.**
  - `mapsProfile`: el perfil se traduce a `Account`.
  - `paginatesCompletionProgress`: con 2 páginas de fixture, `fetchGames()` devuelve la suma de ambas.
  - `mapsAwardKinds`: `"beaten-hardcore"` → `BEATEN_HARDCORE` y `"mastered"` → `MASTERED`.
  - `unlockUsesEarliestOfSoftcoreAndHardcore`: con softcore `2023-01-10 10:00:00` y hardcore `2023-01-15 18:23:12`, `unlockedAt == Instant.parse("2023-01-10T10:00:00Z")`.
  - `datesAreUtc`: `"2023-01-15 18:23:12"` → `Instant.parse("2023-01-15T18:23:12Z")`.
  - `rarityFromDistinctPlayers`: 25 de 200 jugadores → `12.5`.
  - `unauthorizedOn401`: lanza `ConnectorError.Unauthorized`.
  - `rateLimitedOn429ReadsRetryAfter`: lanza `RateLimited(30)`.
- [ ] **Step 2:** Run `./gradlew :shared:connectors:retroachievements:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar los DTOs (`@Serializable`, con `ignoreUnknownKeys = true`), el mapper y el conector.
- [ ] **Step 4:** Run el mismo comando. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ra): conector de RetroAchievements`

### Task 7: Motor de sincronización

**Files:**
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt`
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/sync/SyncEngineTest.kt` con un `FakeConnector` y el repositorio real en memoria

**Interfaces:**
- Consume: `PlatformConnector` y `ConnectorError` (Tarea 6), `AchievementRepository` (Tarea 4).
- Produce:
  ```kotlin
  sealed interface PlatformSyncResult { data class Ok(val gamesUpdated: Int) : PlatformSyncResult; data class Failed(val error: ConnectorError) : PlatformSyncResult }
  data class SyncProgress(val platform: Platform?, val done: Int, val total: Int)
  class SyncEngine(private val connectors: () -> List<PlatformConnector>, private val repo: AchievementRepository, private val clock: Clock = Clock.System, private val sleep: suspend (Duration) -> Unit = { delay(it) }) {
    val progress: StateFlow<SyncProgress>
    suspend fun syncAll(): Map<Platform, PlatformSyncResult>
  }
  ```
- Algoritmo por conector, cada uno en su propio `try`, para que uno que falle no detenga a los demás:
  1. `upsertAccount(fetchProfile())`.
  2. Para cada `GameSummary` de `fetchGames()`, llamar `saveGameSummary(...)`.
  3. Pedir `fetchGameDetail` solo si `detailSyncedAt(game) == null` o si `lastActivityAt > storedLastActivity`. Con eso, una sincronización interrumpida se retoma donde quedó.
  4. Tras cada detalle, `saveGameDetail(..., syncedAt = clock.now())`.
  5. Al terminar, `setSyncState`.
  - Si llega `RateLimited`: esperar `retryAfterSeconds` o, si no viene, 2ⁿ segundos, y reintentar ese mismo llamado hasta 3 veces. Si sigue fallando, `Failed`.

- [ ] **Step 1: Pruebas que fallan.**
  - `oneFailingConnectorDoesNotStopOthers`: un conector lanza `Network` y el otro funciona; el resultado tiene `Failed` y `Ok`, y los juegos del segundo quedan guardados.
  - `resumesAfterInterruption`: el `FakeConnector` lanza una excepción en el detalle del juego 3 de 5. En la segunda corrida solo se piden los detalles 3, 4 y 5, y `observeGames` devuelve 5 juegos sin duplicados.
  - `skipsUnchangedGames`: en la segunda corrida sin actividad nueva no se pide ningún detalle.
  - `retriesOnRateLimit`: `RateLimited(1)` dos veces y luego éxito da `Ok`, y `sleep` se llamó 2 veces con 1 s.
  - `unauthorizedIsReportedNotThrown`: `Unauthorized` termina en `Failed(Unauthorized)` y `syncAll` no lanza.
- [ ] **Step 2:** Run `./gradlew :shared:data:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar `SyncEngine`.
- [ ] **Step 4:** Run `./gradlew :shared:data:desktopTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(data): motor de sincronización incremental y reanudable`

### Task 8: Apps mínimas en Android y escritorio (vincular RA → ver juegos)

**Files:**
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkScreen.kt`. Tiene los campos usuario y clave, un texto con enlace a `https://retroachievements.org/settings` ("Tu clave web está en Configuración → Keys"), el botón "Vincular" y el mensaje de error.
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/debug/DebugGamesScreen.kt`. Lista con título, `subPlatform`, `earned/total`, `percent` y el premio RA, más un botón "Sincronizar".
- Create: `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt` (muestra la pantalla de vincular si no hay clave, si no la lista) y `.../di/SharedModule.kt` (Koin: repositorio, `SyncEngine` y fábrica de conectores que lee `SecretStore`)
- Create: `androidApp/src/main/kotlin/dev/logros/android/sync/SyncWorker.kt` (`CoroutineWorker` que llama `syncAll()`) y su registro periódico cada 2 h con la restricción `NetworkType.CONNECTED` (`ExistingPeriodicWorkPolicy.KEEP`)
- Modify: `androidApp/.../MainActivity.kt` y `desktopApp/.../Main.kt` para mostrar `AppRoot`. En escritorio, ventana mínima de 1280×720 y una corrutina que llama `syncAll()` al abrir y luego cada 2 h.
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/link/RaLinkViewModelTest.kt`

**Interfaces:**
- Consume: Tareas 4 a 7.
- Produce: `class RaLinkViewModel(secrets: SecretStore, connectorFactory: (String, String) -> PlatformConnector, onLinked: suspend () -> Unit)` con `suspend fun link(username: String, apiKey: String): LinkResult`. `sealed interface LinkResult { object Ok; data class Error(val message: String) }`. El ViewModel valida llamando a `fetchProfile()` **antes** de guardar los secretos.

- [ ] **Step 1: Pruebas que fallan.**
  - `linkSavesSecretsOnlyWhenProfileFetchSucceeds`: con un fake que lanza `Unauthorized`, el resultado es `Error("Usuario o clave de RetroAchievements inválidos")` y `SecretStore` sigue vacío.
  - `linkSuccessSavesAndTriggersSync`: si el perfil responde, se guardan ambos secretos y se llama `onLinked`.
- [ ] **Step 2:** Run `./gradlew :shared:ui:desktopTest`. Expected: FAIL.
- [ ] **Step 3:** Implementar las pantallas, el ViewModel, la inyección de dependencias, el worker y las dos apps.
- [ ] **Step 4:** Run `./gradlew :shared:ui:desktopTest`. Expected: PASS.
- [ ] **Step 5: Verificación manual en escritorio.** Run `./gradlew :desktopApp:run`, vincular una cuenta real de RA y pulsar Sincronizar. Expected: aparecen los juegos con sus porcentajes. Cerrar la app a mitad de la sincronización, volver a abrir, y verificar que retoma sin duplicados.
- [ ] **Step 6: Verificación manual en Android.** Run `./gradlew :androidApp:installDebug`, en la AYN Thor o en un emulador horizontal. Expected: el mismo resultado, y la app no rota a vertical. Con el modo avión activo, "Sincronizar" muestra un error y los juegos guardados siguen visibles.
- [ ] **Step 7: Commit** `feat: vincular RetroAchievements y ver juegos sincronizados en Android y Windows`
