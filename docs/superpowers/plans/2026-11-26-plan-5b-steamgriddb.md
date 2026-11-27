# Plan 5b — Arte de SteamGridDB

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Si el usuario puso su clave de SteamGridDB en Ajustes, cada sincronización busca para sus juegos una **panorámica**, un **logo** y una **portada vertical**. Las URL se guardan en la base local para que el Inicio, Juegos, el detalle y los perfiles (planes 5c–5e) las usen.

**Architecture:**
- El conector nuevo `:shared:connectors:steamgriddb` habla con la API.
- `:shared:core` define `ArtSource` y `GameArt`; el conector implementa `SteamGridDbArtSource`.
- `:shared:data` guarda el arte en una tabla nueva (`game_art`) con `SqlGameArtRepository`.
- `SyncEngine` añade una fase de arte al final de cada sincronización; esa fase no lanza errores.
- La UI solo **lee** URLs de la base (Coil descarga las imágenes). Así se cumple que la UI no pide a la red nada que no sean imágenes.

**Tech Stack:** Ktor (con `apiGet` de `:shared:connectors:common`), kotlinx.serialization y SQLDelight, como los demás conectores.

**Spec:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md` (secciones 2 y 4.4–4.5) y la parte de SteamGridDB de `docs/superpowers/specs/2026-11-25-rediseno-ui-iisu-design.md` (sección 7.8), que sigue vigente salvo en los tipos de arte.

## Global Constraints

- Todo lo de Global Constraints del Plan 5a sigue vigente (paquete `dev.logros`, Gradle con `"-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr"`, español, **commits sin `Co-Authored-By` ni atribución**, nunca borrar ramas).
- **API:** base `https://www.steamgriddb.com/api/v2`, cabecera `Authorization: Bearer <clave>`; la clave nunca aparece en registros, `toString` ni mensajes.
- **Endpoints:**
  - `GET /games/steam/{appId}` → `data.id` (juegos de Steam);
  - `GET /search/autocomplete/{término codificado}` → `data[0].id` (resto de plataformas);
  - `GET /grids/game/{id}?dimensions=600x900&types=static&nsfw=false&humor=false&epilepsy=false` → portada vertical;
  - `GET /heroes/game/{id}?types=static&nsfw=false&humor=false&epilepsy=false` → panorámica;
  - `GET /logos/game/{id}?types=static&nsfw=false&humor=false&epilepsy=false` → logo.

  De cada lista se toma el `url` del primer elemento.
- **Errores:**
  - 401 o 403 → clave no válida: se corta la fase de arte y se guarda el estado `INVALID_KEY`;
  - 404 → no encontrado;
  - 429 → se corta la fase de arte de esta sincronización, sin esperar;
  - error de red → se corta la fase sin marcar nada.
- **Qué se busca en cada sincronización:**
  - solo juegos sin arte guardado, o con «no encontrado» de hace más de **30 días**;
  - como máximo **40 juegos** por sincronización, primero los de actividad más reciente;
  - en serie, con una pausa de 250 ms entre juegos.
- **Sin clave guardada (`SecretKeys.SGDB_API_KEY`) no se llama a nada.**
- **Limpieza del título antes de buscar:**
  - se quitan `™`, `®` y `©`;
  - se quitan los bloques `~…~` y `[…]`; en RetroAchievements sirve para las etiquetas como `~Hack~` y `[Subset - Bonus]`;
  - se quitan los sufijos ` - PS4`, ` - PS5`, ` (PS4)`, ` (PS5)`, ` PS4`, ` PS5` al final;
  - se recortan los espacios repetidos.

  Si el resultado queda vacío, el juego cuenta como «no encontrado».

## Review Focus

- La clave deja de ser válida (401): no debe seguir haciendo 40 llamadas fallidas, y Ajustes debe decirlo. → Tarea 4 (`invalidKeyStopsArtPhaseAndRecordsStatus`) y Tarea 5 (`settingsShowsInvalidKeyStatus`).
- La fase de arte falla a mitad (red caída): la sincronización de logros ya terminó y su resultado no cambia. → Tarea 4 (`artFailureDoesNotChangePlatformResults`).
- Vincular o desvincular durante la fase de arte: la fase se detiene igual que la de logros, y no deja arte de una plataforma desvinculada. → Tarea 4 (`stopRequestHaltsArtPhase`) y Tarea 3 (`clearPlatformRemovesItsArt`).
- Un título que tras limpiarlo queda vacío o es muy raro: no se llama a la API con un término vacío. → Tarea 2 (`blankCleanTitleIsNotFound`).
- La clave nunca aparece en `toString` ni en mensajes de error. → Tarea 1 (`keyNeverAppearsInErrorsOrToString`).

---

### Task 1: Conector de la API de SteamGridDB

**Files:**
- Modify: `settings.gradle.kts` (`include(":shared:connectors:steamgriddb")`)
- Create: `shared/connectors/steamgriddb/build.gradle.kts` (igual que el de `steam`, con `namespace = "dev.logros.connectors.steamgriddb"`)
- Create: `shared/connectors/steamgriddb/src/commonMain/kotlin/dev/logros/connectors/steamgriddb/SteamGridDbApi.kt`
- Test: `shared/connectors/steamgriddb/src/desktopTest/kotlin/dev/logros/connectors/steamgriddb/SteamGridDbApiTest.kt` (con `MockEngine`, como `SteamGamesTest`)

**Interfaces:**
- Produces:
  - `class SteamGridDbApi(http: HttpClient, apiKey: String, baseUrl: String = "https://www.steamgriddb.com/api/v2")`;
  - `suspend fun gameIdForSteamApp(appId: String): Long?`, `suspend fun searchGameId(term: String): Long?`;
  - `suspend fun portraitUrl(gameId: Long): String?`, `suspend fun heroUrl(gameId: Long): String?`, `suspend fun logoUrl(gameId: Long): String?`;
  - `null` = 404, o 200 con lista vacía o `success = false`;
  - lanza `ConnectorError.Unauthorized` (401/403), `ConnectorError.RateLimited` (429) y `ConnectorError.Network`, siguiendo las clases que ya usan los demás conectores;
  - `toString()` no incluye la clave.

- [ ] **Step 1: Pruebas que fallan:**
  - `sendsBearerKeyAndParsesSteamGame`: el `MockEngine` comprueba `Authorization == "Bearer k"` y la ruta `/games/steam/620`, y responde `{"success":true,"data":{"id":5254,"name":"Portal 2"}}` → `5254`.
  - `searchEncodesTermAndTakesFirst`: `searchGameId("Metro 2033 Redux")` pide `/search/autocomplete/Metro%202033%20Redux` → el `id` del primer elemento.
  - `portraitAsksPortraitFilters`: la petición lleva `dimensions=600x900`, `types=static`, `nsfw=false`, `humor=false` y `epilepsy=false`; devuelve el `url` del primero.
  - `emptyListAndNotFoundAreNull`: `data: []` → `null`; 404 → `null`.
  - `unauthorizedAndRateLimitedThrow`: 401 → `ConnectorError.Unauthorized`; 429 → `ConnectorError.RateLimited`.
  - `keyNeverAppearsInErrorsOrToString`: con la clave `secreta123`, ni `toString()` de la API ni el mensaje de las excepciones contienen `secreta123`.
- [ ] **Step 2:** `./gradlew … :shared:connectors:steamgriddb:desktopTest` → FAIL.
- [ ] **Step 3:** Implementar con `apiGet` y DTOs `@Serializable`, ignorando las claves desconocidas.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(sgdb): cliente de la API de SteamGridDB`

### Task 2: Fuente de arte y limpieza de títulos

**Files:**
- Create: `shared/core/src/commonMain/kotlin/dev/logros/core/art/Art.kt`
- Create: `shared/connectors/steamgriddb/src/commonMain/kotlin/dev/logros/connectors/steamgriddb/SteamGridDbArtSource.kt`, `TitleCleaner.kt`
- Test: `shared/connectors/steamgriddb/src/desktopTest/kotlin/dev/logros/connectors/steamgriddb/SteamGridDbArtSourceTest.kt`, `TitleCleanerTest.kt`

**Interfaces:**
- Produces (en core):
  - `data class GameArt(val sgdbId: Long?, val heroUrl: String?, val logoUrl: String?, val portraitUrl: String?)`;
  - `interface ArtSource { suspend fun find(game: Game): GameArt? }`. Devuelve `null` si no encontró el juego y propaga `ConnectorError`.
- Produces (en el conector):
  - `fun cleanTitleForSearch(title: String): String`, con las reglas de Global Constraints;
  - `class SteamGridDbArtSource(api: SteamGridDbApi) : ArtSource`. En Steam usa `gameIdForSteamApp(key.externalId)` y, si no lo encuentra, busca por título limpio. En las demás plataformas busca por título limpio. Con el id pide las tres URLs.

- [ ] **Step 1: Pruebas que fallan:**
  - `TitleCleanerTest.cleans`, caso por caso:
    - `"~Hack~ Super Mario World [Subset - Bonus]"` → `"Super Mario World"`;
    - `"Marvel's Spider-Man 2™"` → `"Marvel's Spider-Man 2"`;
    - `"Like a Dragon: Pirate Yakuza in Hawaii - PS5"` → `"Like a Dragon: Pirate Yakuza in Hawaii"`;
    - `"DEAD OR ALIVE 5 PLUS (PS4)"` → `"DEAD OR ALIVE 5 PLUS"`;
    - `"  Metro   2033  "` → `"Metro 2033"`.
  - `SteamGridDbArtSourceTest.steamUsesAppIdThenTitle`: con una API falsa en la que el appId no se encuentra pero la búsqueda sí, devuelve el arte de la búsqueda.
  - `SteamGridDbArtSourceTest.psnSearchesByCleanTitle`: la búsqueda recibe el título limpio.
  - `SteamGridDbArtSourceTest.blankCleanTitleIsNotFound`: con el título `"™"` → `null` y ninguna llamada a la API.
  - `SteamGridDbArtSourceTest.partialArtIsKept`: con panorámica pero sin logo → `GameArt(id, hero, null, portrait)`.
- [ ] **Step 2:** `./gradlew … :shared:connectors:steamgriddb:desktopTest` → FAIL.
- [ ] **Step 3:** Implementar. Para las pruebas, la API se puede sustituir con un `MockEngine` o con una interfaz pequeña interna; usar lo más simple.
- [ ] **Step 4:** la misma orden → PASS.
- [ ] **Step 5: Commit** — `feat(sgdb): fuente de arte con limpieza de títulos`

### Task 3: Tabla de arte en la base

**Files:**
- Create: `shared/data/src/commonMain/sqldelight/dev/logros/data/db/3.sqm`. Crea la tabla `game_art(platform TEXT NOT NULL, game_id TEXT NOT NULL, sgdb_id INTEGER, hero_url TEXT, logo_url TEXT, portrait_url TEXT, fetched_at INTEGER NOT NULL, found INTEGER NOT NULL, PRIMARY KEY(platform, game_id))`. Las consultas van en `Logros.sq` y el esquema `databases/4.db` se regenera (en una invocación aparte de la verificación).
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/art/GameArtRepository.kt`
- Modify: `SqlAchievementRepository.clearPlatform` (borra también el arte de esa plataforma) y `SharedModule.kt` (Koin)
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/art/SqlGameArtRepositoryTest.kt`

**Interfaces:**
- Consumes: `GameArt`, `Game`, `GameKey`.
- Produces:
  - `interface GameArtRepository` con:
    - `fun observeArt(): Flow<Map<GameKey, GameArt>>`, que solo incluye las filas con `found = 1`;
    - `suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: Duration, limit: Int): List<Game>`. Devuelve los juegos de la tabla `game` sin fila de arte o con `found = 0` y `fetched_at` más viejo que `now - retryNotFoundAfter`, ordenados por `last_activity_at` y después `last_played_at`, descendente con nulos al final;
    - `suspend fun saveFound(key: GameKey, art: GameArt, at: Instant)` y `suspend fun saveNotFound(key: GameKey, at: Instant)`.
  - `class SqlGameArtRepository(db: LogrosDatabase, dispatcher: CoroutineDispatcher)`, que usa la misma base compartida de Koin.

- [ ] **Step 1: Pruebas que fallan:**
  - `savedArtIsObserved`: tras `saveFound`, `observeArt()` lo contiene.
  - `needingArtOrdersByActivityAndLimits`: con tres juegos y `limit = 2` → los dos más recientes.
  - `notFoundIsRetriedAfter30Days`: un «no encontrado» de hace 10 días no aparece; uno de hace 31 días sí.
  - `foundIsNeverRetried`.
  - `clearPlatformRemovesItsArt`: `clearPlatform(PSN)` borra el arte de PSN y conserva el de Steam.
  - `migrationFromVersion3KeepsData`: el esquema 3 con datos se migra a 4 sin perder nada (mismo patrón que la prueba de migración del 5a).
- [ ] **Step 2:** `./gradlew … :shared:data:desktopTest --tests "dev.logros.data.art.*"` → FAIL.
- [ ] **Step 3:** Implementar; `:shared:data:verifyCommonMainLogrosDatabaseMigration` debe pasar.
- [ ] **Step 4:** `./gradlew … :shared:data:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(data): tabla de arte de los juegos`

### Task 4: Fase de arte en la sincronización

**Files:**
- Modify: `shared/data/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt`
- Create: `shared/data/src/commonMain/kotlin/dev/logros/data/art/ArtStatus.kt`
- Test: `shared/data/src/desktopTest/kotlin/dev/logros/data/sync/SyncEngineArtTest.kt`

**Interfaces:**
- Consumes: `ArtSource`, `GameArtRepository`, `SettingsStore` (del 5a).
- Produces:
  - `enum class ArtStatus { OK, INVALID_KEY }`, guardado con `SettingsStore` en la clave `sgdb.status` (sin valor = sin datos todavía);
  - nuevos parámetros de `SyncEngine` con valor por defecto: `artSource: suspend () -> ArtSource? = { null }`, `artRepo: GameArtRepository? = null`, `settings: SettingsStore? = null`.

  Las llamadas actuales siguen compilando sin cambios.
- **Comportamiento** (dentro del mismo `lock`, después de todas las plataformas y antes del `finally` que reinicia el progreso):
  - **Sin fase:** no hace nada si `artSource()` devuelve `null`, si no hay `artRepo` o si se pidió parar.
  - **Recorrido:** por cada juego de `gamesNeedingArt(now, 30.days, 40)`:
    1. comprueba la parada (`checkStop` sin propagar a los resultados de las plataformas);
    2. llama a `find`: si devuelve un `GameArt`, guarda `saveFound`; si devuelve `null`, guarda `saveNotFound`;
    3. espera 250 ms con el `sleep` inyectado.
  - **Errores:**
    - `Unauthorized` → guarda `sgdb.status = INVALID_KEY` y termina la fase;
    - `RateLimited` o `Network` → termina la fase sin guardar nada más;
    - si alguna llamada fue bien, guarda `sgdb.status = OK`.
  - **Progreso:** `SyncProgress(null, i, n)` durante la fase.
  - **Aislamiento:** ninguna excepción de la fase cambia el mapa de resultados que devuelve `syncAll`.

- [ ] **Step 1: Pruebas que fallan:**
  - `artPhaseSavesFoundAndNotFound`.
  - `noArtSourceDoesNothing`.
  - `invalidKeyStopsArtPhaseAndRecordsStatus`: el primer `find` lanza `Unauthorized` → solo una llamada y `sgdb.status == "INVALID_KEY"`.
  - `artFailureDoesNotChangePlatformResults`: un `find` que lanza `Network` → `syncAll` devuelve el mismo `Ok` de las plataformas.
  - `stopRequestHaltsArtPhase`: un `runExclusive` lanzado durante la fase la corta antes del siguiente juego.
  - `respectsLimitAndPacing`: con 50 juegos pendientes se hacen 40 llamadas y 40 esperas de 250 ms con el `sleep` falso.
- [ ] **Step 2:** `./gradlew … :shared:data:desktopTest --tests "dev.logros.data.sync.SyncEngineArtTest"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew … :shared:data:desktopTest` → todo PASS.
- [ ] **Step 5: Commit** — `feat(data): la sincronización busca el arte de los juegos`

### Task 5: Cableado y estado en Ajustes

**Files:**
- Modify: `shared/ui/build.gradle.kts` (`api(project(":shared:connectors:steamgriddb"))`), `shared/ui/src/commonMain/kotlin/dev/logros/ui/di/SharedModule.kt`
- Modify: `shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt` y `AppRoot.kt`
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/settings/SettingsScreenTest.kt`, `shared/ui/src/desktopTest/kotlin/dev/logros/ui/di/ConnectorsFromSecretsTest.kt`

**Interfaces:**
- Consumes: todo lo anterior.
- Produces:
  - `suspend fun artSourceFromSecrets(secrets: SecretStore, http: HttpClient): ArtSource?` en `SharedModule.kt` (sin clave → `null`), pasado a `SyncEngine` junto con `GameArtRepository` y `SettingsStore` desde Koin.
  - `SettingsScreen(…, sgdbStatus: ArtStatus?, onSgdbKeyChanged: () -> Unit)`:
    - bajo el campo se muestra `Clave no válida` en `danger` si el estado es `INVALID_KEY`, o `Clave guardada` en `textMuted` si hay clave;
    - tras `Guardar` o `Quitar` se llama a `onSgdbKeyChanged`. `AppContent` la conecta a `syncController.syncNow()` tras guardar, y al quitar limpia `sgdb.status`.
  - `AppContent` obtiene el estado con `settings.observe("sgdb.status")`.
  - El arte guardado **no se usa todavía** en las pantallas; eso es de los planes 5c–5e, que leerán `GameArtRepository.observeArt()`.

- [ ] **Step 1: Pruebas que fallan:**
  - `ConnectorsFromSecretsTest.artSourceOnlyWithKey`: sin clave → `null`; con clave → no `null`.
  - `SettingsScreenTest.settingsShowsInvalidKeyStatus`: `sgdbStatus = INVALID_KEY` → se ve `Clave no válida`.
  - `SettingsScreenTest.savingKeyCallsBack`: `Guardar` con una clave → `onSgdbKeyChanged()` se llama una vez.
- [ ] **Step 2:** `./gradlew … :shared:ui:desktopTest --tests "dev.logros.ui.settings.*" --tests "dev.logros.ui.di.*"` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** `./gradlew … :shared:ui:desktopTest :shared:data:desktopTest :shared:connectors:steamgriddb:desktopTest :androidApp:assembleDebug` → todo PASS.
- [ ] **Step 5: Commit** — `feat(ui): la clave de SteamGridDB activa la búsqueda de arte`

### Task 6: Verificación

- [ ] **Step 1:** Todas las suites (`:shared:*:desktopTest`, `:shared:connectors:*:desktopTest`) y `:androidApp:assembleDebug` → PASS.
- [ ] **Step 2:** La comprobación con la API real necesita la clave del dueño: él la pega en Ajustes y sincroniza. Las pruebas usan `MockEngine`. Anotar aquí el resultado cuando el dueño lo pruebe.

---

## Resultado de la ejecución (2026-11-26)

- Tareas 1–5 hechas y revisadas; revisión del plan completo y una tanda de correcciones:
  - un juego con respuesta rara ya no bloquea el arte de los demás;
  - una coincidencia sin imágenes cuenta como «no encontrado» y se reintenta;
  - se prefiere el resultado de búsqueda con nombre exacto;
  - los títulos con «/» ya se pueden buscar;
  - se aceptan más tamaños de portada;
  - se guarda la miniatura de la portada (migración `4.sqm`, esquema v5);
  - al cambiar la clave se borra el aviso y se sincroniza en cuanto termina la sincronización en curso.
- Suites en verde: steamgriddb 25, core 26, data 96, ui 299; `verifyCommonMainLogrosDatabaseMigration` y `:androidApp:assembleDebug` pasan.
- **Pendiente:** comprobación con la API real cuando el dueño pegue su clave. Atención a qué devuelve un 403 (posible cortafuegos) y a si los títulos con «/» se encuentran.

### Decisiones tomadas durante la ejecución
1. Cada tarea termina con todas las suites tocadas en verde.
2. Las pruebas usan respuestas simuladas; no hay llamada real sin la clave del dueño.
3. Una respuesta con un formato inesperado cuenta como fallo de ese juego (se marca «no encontrado») y la fase solo se corta tras 3 fallos seguidos.
4. La columna de la miniatura llega por una migración nueva (`4.sqm`) para que ninguna instalación tenga que borrar su base. Quien haya instalado en Android un APK de los commits `1b234fa`–`353e84d` (13 minutos de la rama) tendría que borrar los datos de la app una vez.

### Trasladado al Plan 5c
- **Caso que aún no funciona:** si la sincronización en curso la lanzó `SyncController` (botón Y o «Sincronizar ahora»), la sincronización tras guardar una clave nueva puede perderse. Hay que esperar también a su indicador `running`. Va en la Tarea 4 del 5c, que toca `AppRoot`.
- Los fallos por juego durante una caída de SteamGridDB marcan «no encontrado» 30 días. Conviene un reintento corto (≈1 día) para esos fallos. Va en la Tarea 1 del 5c, que toca el repositorio.
