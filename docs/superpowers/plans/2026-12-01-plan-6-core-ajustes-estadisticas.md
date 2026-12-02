# Plan 6 — Core técnico: Ajustes de usuario (3c) y Motor de Estadísticas

> **Alcance deliberado:** este plan cubre exclusivamente **core, persistencia SQLite/SQLDelight, sincronización, preferencias, lógica pura y ViewModels**. **No incluye diseño visual ni pantallas Compose** (`SettingsScreen`, `StatsScreen`, gráficas ni navegación visual), que se retomarán en una etapa posterior consumiendo los `StateFlow` y modelos ya terminados y probados aquí.

**Fecha:** 2026-12-01  
**Base recomendada:** rama nueva `feat/plan-6-core-ajustes-estadisticas` creada desde `main` (`945d69d`).

---

## 0. Reglas técnicas y entorno de verificación

- **Arquitectura:** Local-first estricto. Ninguna lógica ni ViewModel llama a la red; todo sale de `AchievementRepository`, `SettingsStore` y `SyncEngine`.
- **SQLite mínimo:** Android 10 (SQLite 3.22). Evitar sintaxis `UPSERT` (`ON CONFLICT ... DO UPDATE`); mantener `INSERT OR REPLACE` / `INSERT OR IGNORE` + `UPDATE`.
- **Migraciones SQLDelight:** el esquema actual es **`5.db`** (`1.sqm`–`4.sqm`). Todo cambio de esquema va en **`5.sqm`** y exige regenerar **`6.db`** en una invocación separada antes de verificar migraciones:
  ```powershell
  # 1. Generar nuevo snapshot de esquema (6.db)
  .\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' :shared:data:generateCommonMainLogrosDatabaseSchema
  # 2. Verificar migraciones y compilar suites
  .\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' :shared:core:desktopTest :shared:data:desktopTest :shared:ui:desktopTest :desktopApp:compileKotlinJvm :androidApp:assembleDebug
  ```
- **Reglas de datos del proyecto (invariantes):**
  - `UNKNOWN_UNLOCK_TIME` se guarda en SQLite como `0` (`unlocked_at = 0`). **Nunca** entra en series temporales, promedios de tiempo ni `psnLevelHistory`, pero **sí** cuenta en totales de logros ganados y distribuciones atemporales (rareza, tipo, completado).
  - En RetroAchievements: `COMPLETED` y `MASTERED` cuentan como completado; `BEATEN_*` **no** cuenta como completado (se contabiliza aparte).
  - Sin rareza (`global_rarity_percent IS NULL`): nunca se aproxima ni se mete en `COMMON`; se agrupa explícitamente como desconocida.
- **Idioma y Git:** código/documentación/mensajes de commit en español, sin atribuciones (`Co-Authored-By`). No hacer `push` ni borrar ramas.

---

## 1. Inventario real de lo que ya existe en el repo

Antes de escribir código, tener presentes estas piezas ya implementadas y probadas:

| Pieza | Ubicación actual | Qué aporta ya |
|---|---|---|
| Métricas base | `shared/core/src/commonMain/kotlin/dev/logros/core/metrics/Metrics.kt` | `Progress`, `meanCompletion`, `isCompleted`, `Rank` (`S`–`F`), `Rarity` (`ULTRA_RARE`..`COMMON`), `timeToCompletion` |
| Historial PSN | `shared/core/src/commonMain/kotlin/dev/logros/core/metrics/PsnLevel.kt` | `psnTrophyPoints`, `psnLevel`, `psnPointsForLevel`, `psnLevelHistory(unlocks)` (ya excluye `UNKNOWN_UNLOCK_TIME`) |
| Ajustes clave/valor | `shared/data/src/commonMain/kotlin/dev/logros/data/settings/SettingsStore.kt` | Tabla `app_setting(key, value)` con `observe(key)` y `put(key, value?)` |
| Patrón de repositorio de preferencias | `shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/Appearance.kt` | `AppearanceRepository` sobre `SettingsStore` (`combine` + `distinctUntilChanged`) |
| Motor de sincronización | `shared/data/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt` | `Mutex`, `runExclusive`, `progress: StateFlow<SyncProgress>`, `isSyncing`, fase de arte |
| Sincronización periódica | `androidApp/.../sync/SyncWorker.kt` y `desktopApp/.../Main.kt` | Intervalo fijo actual de `2 horas` en ambos |
| Identidad principal | `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt` | `mainIdentity(accounts)` con orden fijo `PSN → STEAM → RA → XBOX` |
| Expositor de Steam | `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt` | `showcase(games, artByGame)` toma top 4 con `baseComplete()` por `meanRarity` ascendente |

---

## 2. Fase A — Ajustes y control del usuario (Plan 3c en core/data)

### Tarea A1: `UserPreferencesRepository` sobre `SettingsStore`

**Objetivo:** centralizar las preferencias de comportamiento del usuario en `shared/data` (para que sean accesibles desde `androidApp`, `desktopApp` y `shared/ui`, sin acoplarlas a Compose).

**Archivos a crear:**
- `shared/data/src/commonMain/kotlin/dev/logros/data/settings/UserPreferences.kt`
- `shared/data/src/desktopTest/kotlin/dev/logros/data/settings/UserPreferencesRepositoryTest.kt`

**Contratos exactos:**
```kotlin
package dev.logros.data.settings

enum class SyncInterval(val minutes: Long?) {
    MINUTES_30(30),
    HOURS_1(60),
    HOURS_2(120),   // valor por defecto
    HOURS_6(360),
    HOURS_12(720),
    MANUAL(null),   // desactiva la sincronización periódica automática
}

data class UserPreferences(
    val syncInterval: SyncInterval = SyncInterval.HOURS_2,
    /** null = orden automático (PSN, Steam, RA, Xbox). */
    val primaryPlatform: Platform? = null,
    /** Lista ordenada de externalId de juegos de Steam (máx. 4); vacía = modo automático por rareza. */
    val steamShowcaseGameIds: List<String> = emptyList(),
)

class UserPreferencesRepository(private val store: SettingsStore) {
    val preferences: Flow<UserPreferences>
    val syncInterval: Flow<SyncInterval>
    val primaryPlatform: Flow<Platform?>
    val steamShowcaseGameIds: Flow<List<String>>

    suspend fun setSyncInterval(interval: SyncInterval)
    suspend fun setPrimaryPlatform(platform: Platform?)
    suspend fun setSteamShowcase(gameIds: List<String>)
    suspend fun clearSteamShowcase()
}
```

**Reglas de implementación:**
- Claves en `app_setting`:
  - `"sync.interval"` → `interval.name`
  - `"profile.primary_platform"` → `platform?.name` (`null` borra la clave)
  - `"profile.steam.showcase"` → JSON de `List<String>` con `kotlinx.serialization` (si está vacía, `put(key, null)` para limpiar)
- **Resiliencia:** cualquier valor corrupto o enum desconocido en `app_setting` vuelve silenciosamente al valor por defecto sin lanzar excepción.
- **Límite del expositor:** `setSteamShowcase` normaliza con `.map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_STEAM_SHOWCASE)` donde `MAX_STEAM_SHOWCASE = 4`.
- **Inyección (Koin):** registrar `single { UserPreferencesRepository(get<SettingsStore>()) }` en `shared/ui/src/commonMain/kotlin/dev/logros/ui/di/SharedModule.kt`.

**Tests obligatorios (`UserPreferencesRepositoryTest`):**
1. Valores por defecto con almacén vacío (`HOURS_2`, `null`, `emptyList()`).
2. Persistencia y lectura de cada ajuste (`setSyncInterval`, `setPrimaryPlatform`, `setSteamShowcase`, `clearSteamShowcase`).
3. Deduplicación, recorte a 4 elementos y limpieza de strings vacíos en `setSteamShowcase`.
4. Tolerancia a valores corruptos en `SettingsStore` (enum inexistente, JSON malformado).

---

### Tarea A2: Intervalo de sincronización reactivo en Android y Desktop

**Objetivo:** reemplazar el `2 hours` codificado a mano por `UserPreferencesRepository.syncInterval`.

**Archivos a modificar:**
- `androidApp/src/main/kotlin/dev/logros/android/sync/SyncWorker.kt`
- `androidApp/src/main/kotlin/dev/logros/android/LogrosApplication.kt`
- `desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt`

**Especificación técnica:**
1. **Android (`SyncWorker.kt`):**
   - Añadir `fun applySchedule(context: Context, interval: SyncInterval)`:
     - Si `interval.minutes == null` (`MANUAL`): `WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)`.
     - Si no: `PeriodicWorkRequestBuilder<SyncWorker>(interval.minutes, TimeUnit.MINUTES)` con `NetworkType.CONNECTED` y política **`ExistingPeriodicWorkPolicy.UPDATE`** (así cambiar de 2 h a 30 min reprograma sin esperar al ciclo viejo ni duplicar workers).
   - Conservar `schedule(context)` llamando a `applySchedule(context, SyncInterval.HOURS_2)` solo si algún punto heredado lo necesita, o hacer que `LogrosApplication` observe `prefs.syncInterval` en `AppScope` y llame `applySchedule(this, interval)` cada vez que cambie (usando `distinctUntilChanged()`).
2. **Desktop (`Main.kt`):**
   - Reemplazar el `while (true) { engine.syncAll(); delay(2.hours) }` actual por un `LaunchedEffect(Unit)` que:
     1. Ejecute una sincronización inicial al abrir (o solo si `interval != MANUAL` — documentar comportamiento: **al abrir la app solo sincroniza automáticamente si `interval != MANUAL`**; en `MANUAL` el usuario dispara con `F5` / `Y`).
     2. Observe `prefs.syncInterval.collectLatest { interval -> ... }`: si `interval.minutes != null`, entre en el ciclo `while (true) { delay(interval.minutes.minutes); engine.syncAll() }` (al cambiar el ajuste, `collectLatest` cancela la espera anterior y aplica el nuevo intervalo de inmediato).

---

### Tarea A3: Cuenta principal configurable y expositor de Steam editable en lógica/ViewModels

**Objetivo:** conectar `primaryPlatform` y `steamShowcaseGameIds` en `HomeLogic`, `HomeViewModel`, `ProfileLogic`, `ProfileViewModel`, `AccountLinker` y `AppRoot`, manteniendo retrocompatibilidad con parámetros por defecto.

**Archivos a modificar:**
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeViewModel.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileViewModel.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/link/AccountLinker.kt`

**Especificación técnica:**
1. **`mainIdentity` en `HomeLogic.kt`:**
   ```kotlin
   fun mainIdentity(accounts: List<Account>, preferred: Platform? = null): Account? =
       preferred?.let { p -> accounts.firstOrNull { it.platform == p } }
           ?: PLATFORM_ORDER.firstNotNullOfOrNull { p -> accounts.firstOrNull { it.platform == p } }
   ```
   - Pasar `preferredPrimary: Platform? = null` a `buildHomeUi(...)` y observar `prefs?.primaryPlatform ?: flowOf(null)` en `HomeViewModel`.
   - En `AppRoot.kt`: usar `mainIdentity(accountList.orEmpty(), primaryPlatform)` al resolver `rootOf(Section.PROFILES)`.
2. **Expositor de Steam en `ProfileLogic.kt`:**
   - Añadir función pura pública para la futura UI de selección:
     ```kotlin
     /** Juegos de Steam completados en base (elegibles para el expositor), ordenados por rareza media ascendente. */
     fun eligibleSteamShowcaseGames(games: List<GameListEntry>): List<GameListEntry>
     ```
   - Extender `buildProfileUi(..., preferredShowcaseIds: List<String> = emptyList())`:
     - Si `preferredShowcaseIds` no está vacía: resolver en **ese mismo orden** los juegos presentes en `eligibleSteamShowcaseGames(games)` (`byId[id]`).
     - Si tras filtrar quedan elementos válidos, devolverlos (máx. 4).
     - Si ninguno de los IDs guardados sigue siendo elegible (o la lista está vacía), aplicar el modo automático actual (top 4 de `eligibleSteamShowcaseGames`).
   - En `ProfileViewModel`: aceptar `prefs: UserPreferencesRepository? = null` (valor por defecto `null` para no romper tests existentes) y combinar `prefs?.steamShowcaseGameIds ?: flowOf(emptyList())` solo cuando `platform == Platform.STEAM`.
3. **Limpieza al desvincular (`AccountLinker.kt`):**
   - Al desvincular una plataforma (`unlink(platform)`):
     - Si `platform == Platform.STEAM`, llamar `prefs?.clearSteamShowcase()`.
     - Si `prefs?.primaryPlatform?.first() == platform`, llamar `prefs.setPrimaryPlatform(null)` para que vuelva a automático limpiamente.

**Tests obligatorios:**
- `HomeLogicTest`: `mainIdentityRespectsPreferredAndFallsBackWhenMissing`.
- `ProfileLogicTest`: `steamShowcaseUsesPreferredOrderAndIgnoresInvalidOrIncomplete`, `steamShowcaseFallsBackToAutoWhenPreferredEmptyOrGone`, `eligibleSteamShowcaseGamesFiltersAndSorts`.
- `AccountLinkerTest`: desvincular limpia `primaryPlatform` y `steamShowcase` cuando corresponde.

---

### Tarea A4: Progreso detallado por plataforma en `SyncEngine`

**Objetivo:** exponer progreso granular por plataforma (especialmente valioso en la primera sincronización larga de Steam/PSN/Xbox) sin romper `SyncEngine.progress` ni `SyncController`.

**Archivos a modificar:**
- `shared/data/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt`
- `shared/data/src/desktopTest/kotlin/dev/logros/data/sync/SyncEngineTest.kt`
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/sync/SyncTexts.kt` (opcional: textos auxiliares puros)

**Contratos nuevos en `dev.logros.data.sync`:**
```kotlin
enum class SyncPhase {
    PENDING,
    PROFILE,
    GAMES,
    DETAILS,
    DONE,
    FAILED,
    STOPPED,
}

data class PlatformRunProgress(
    val platform: Platform,
    val phase: SyncPhase,
    val done: Int = 0,
    val total: Int = 0,
    val gamesUpdated: Int = 0,
    val skipped: Int = 0,
    val error: ConnectorError? = null,
)

data class ArtRunProgress(
    val active: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
)

data class SyncRunSnapshot(
    val running: Boolean = false,
    val activePlatform: Platform? = null,
    val platforms: Map<Platform, PlatformRunProgress> = emptyMap(),
    val art: ArtRunProgress = ArtRunProgress(),
)
```

**Reglas de emisión en `SyncEngine`:**
- Exponer `val runSnapshot: StateFlow<SyncRunSnapshot>`.
- Al entrar en `syncAllLocked()` tras obtener `list = connectors()`:
  - Inicializar `platforms` con todas las plataformas de `list` en `SyncPhase.PENDING` (en el mismo orden de ejecución).
- Dentro de `syncOne(c)`:
  - Actualizar a `PROFILE` antes de `fetchProfile()`.
  - Actualizar a `GAMES` antes de `fetchGames()`.
  - Actualizar a `DETAILS` con `done = 0, total = pending.size` antes del bucle de detalles, incrementando `done` y `gamesUpdated`/`skipped` en cada iteración.
  - Al terminar: `DONE`, `FAILED` (con `error`) o `STOPPED`.
- En `syncArt()`: actualizar `art = ArtRunProgress(active = true, done = ..., total = games.size)` y al salir `active = false`.
- Al finalizar `syncAllLocked()`: poner `running = false`, `activePlatform = null`, **conservando el último estado `platforms` de la corrida** (para que la UI pueda mostrar resumen del último ciclo si quiere, o resetearlo al iniciar el siguiente `syncAll()`).
- Mantener `progress: StateFlow<SyncProgress>` intacto para compatibilidad 100 % con `SyncController` actual.

**Tests obligatorios (`SyncEngineTest`):**
1. Verifica secuencia de fases `PENDING → PROFILE → GAMES → DETAILS (0..N) → DONE` con 2 plataformas.
2. Verifica que ante fallo de la primera plataforma, queda en `FAILED` con su `error` mientras la segunda completa en `DONE`.
3. Verifica que `runExclusive` deja la plataforma activa y las pendientes en `STOPPED`.
4. Verifica progreso de `art` (`active`, `done`, `total`).

---

### Tarea A5: Diagnóstico y estado de la base de datos local (`DatabaseStats`)

**Objetivo:** ofrecer en `AchievementRepository` una consulta reactiva del estado real de la base de datos local (para la sección de base de datos en Ajustes y detección de primera sincronización parcial).

**Archivos a modificar:**
- `shared/data/src/commonMain/sqldelight/dev/logros/data/db/Logros.sq`
- `shared/data/src/commonMain/kotlin/dev/logros/data/repo/AchievementRepository.kt`
- `shared/data/src/commonMain/kotlin/dev/logros/data/repo/SqlAchievementRepository.kt`
- `shared/data/src/desktopTest/kotlin/dev/logros/data/repo/SqlAchievementRepositoryTest.kt`

**Modelo y consulta:**
```kotlin
data class DatabaseStats(
    val accounts: Int,
    val gamesTotal: Int,
    val gamesWithDetail: Int,
    val gamesWithArt: Int,
    val achievementsTotal: Int,
    val unlocksTotal: Int,
    val unlocksUndated: Int,
)
```
En `Logros.sq`:
```sql
selectDatabaseStats:
SELECT
    (SELECT COUNT(*) FROM account) AS accounts,
    (SELECT COUNT(*) FROM game) AS games_total,
    (SELECT COUNT(*) FROM game WHERE detail_synced_at IS NOT NULL) AS games_with_detail,
    (SELECT COUNT(*) FROM game_art WHERE found = 1) AS games_with_art,
    (SELECT COUNT(*) FROM achievement) AS achievements_total,
    (SELECT COUNT(*) FROM unlock) AS unlocks_total,
    (SELECT COUNT(*) FROM unlock WHERE unlocked_at = 0) AS unlocks_undated;
```
En `AchievementRepository`:
```kotlin
fun observeDatabaseStats(): Flow<DatabaseStats>
```

---

## 3. Fase B — Motor de datos y lógica para la Pantalla de Estadísticas

### Tarea B1: Migración `5.sqm` — Índices de rendimiento y tabla `profile_snapshot`

**Objetivo:** garantizar que las consultas históricas de estadísticas sean rápidas incluso con >10.000 desbloqueos (resolviendo además la deuda técnica anotada en el Plan 5c) y habilitar el registro ligero de instantáneas de perfil tras cada sincronización.

**Archivos a crear/modificar:**
- Crear `shared/data/src/commonMain/sqldelight/dev/logros/data/db/5.sqm`
- Modificar `shared/data/src/commonMain/sqldelight/dev/logros/data/db/Logros.sq`
- Regenerar `shared/data/src/commonMain/sqldelight/databases/6.db`

**Contenido de `5.sqm`:**
```sql
CREATE INDEX IF NOT EXISTS idx_unlock_unlocked_at ON unlock(unlocked_at);
CREATE INDEX IF NOT EXISTS idx_unlock_platform_unlocked_at ON unlock(platform, unlocked_at);
CREATE INDEX IF NOT EXISTS idx_achievement_platform_game ON achievement(platform, game_id);

CREATE TABLE IF NOT EXISTS profile_snapshot (
    platform TEXT NOT NULL,
    at INTEGER NOT NULL,
    games_count INTEGER NOT NULL,
    completed_count INTEGER NOT NULL,
    unlocks_count INTEGER NOT NULL,
    mean_completion REAL,
    native_level INTEGER,
    native_points INTEGER,
    PRIMARY KEY (platform, at)
);
```

**Replicar exactamente las mismas declaraciones** (índices + `CREATE TABLE profile_snapshot`) en `Logros.sq` para que `verifyMigrations` pase contra `6.db`.

**Consultas nuevas en `Logros.sq` para Estadísticas:**
```sql
-- Fila proyectada ligera para estadísticas: evita cargar descripciones ni iconos innecesarios.
selectUnlockStats:
SELECT
    u.platform,
    u.game_id,
    u.achievement_id,
    g.title AS game_title,
    a.name AS achievement_name,
    a.tier,
    a.points,
    a.global_rarity_percent,
    u.unlocked_at,
    u.hardcore_at
FROM unlock u
JOIN achievement a
    ON a.platform = u.platform AND a.game_id = u.game_id AND a.external_id = u.achievement_id
JOIN game g
    ON g.platform = u.platform AND g.external_id = u.game_id
WHERE (:platform IS NULL OR u.platform = :platform);

insertProfileSnapshot:
INSERT OR REPLACE INTO profile_snapshot(
    platform, at, games_count, completed_count, unlocks_count, mean_completion, native_level, native_points
) VALUES (?, ?, ?, ?, ?, ?, ?, ?);

selectLatestProfileSnapshot:
SELECT * FROM profile_snapshot WHERE platform = ? ORDER BY at DESC LIMIT 1;

selectProfileSnapshots:
SELECT * FROM profile_snapshot
WHERE (:platform IS NULL OR platform = :platform)
ORDER BY at ASC;

deleteProfileSnapshotsOf:
DELETE FROM profile_snapshot WHERE platform = ?;
```
> **Importante:** añadir `q.deleteProfileSnapshotsOf(p.name)` dentro de `clearPlatform(p)` en `SqlAchievementRepository.kt` para no dejar datos huérfanos al desvincular una cuenta.

**Política de escritura de `profile_snapshot` (en `SyncEngine.syncOne`):**
- Al finalizar `syncOne` con éxito (después de `setSyncState`), guardar una instantánea **solo si no existe previa o si cambió alguno de los valores numéricos** (`gamesCount`, `completedCount`, `unlocksCount`, `nativeLevel`, `nativePoints` o `meanCompletion` difiere en ≥ 0.05). Así no se acumulan cientos de filas idénticas cuando no hubo actividad.

---

### Tarea B2: Exponer consultas estadísticas en `AchievementRepository`

**Archivos a modificar:**
- `shared/data/src/commonMain/kotlin/dev/logros/data/repo/AchievementRepository.kt`
- `shared/data/src/commonMain/kotlin/dev/logros/data/repo/SqlAchievementRepository.kt`
- `shared/data/src/desktopTest/kotlin/dev/logros/data/repo/StatsQueriesTest.kt` (nuevo)

**Modelos y métodos:**
```kotlin
/** Proyección ligera de un desbloqueo para agregaciones estadísticas (incluye los de fecha desconocida). */
data class UnlockStatRow(
    val key: AchievementKey,
    val gameTitle: String,
    val achievementName: String,
    val tier: Tier?,
    val points: Int?,
    val globalRarityPercent: Double?,
    /** UNKNOWN_UNLOCK_TIME cuando unlocked_at == 0. */
    val unlockedAt: Instant,
    val hardcoreAt: Instant?,
)

data class ProfileSnapshot(
    val platform: Platform,
    val at: Instant,
    val gamesCount: Int,
    val completedCount: Int,
    val unlocksCount: Int,
    val meanCompletion: Double?,
    val nativeLevel: Int?,
    val nativePoints: Int?,
)
```
En `AchievementRepository`:
```kotlin
fun observeUnlockStats(platform: Platform? = null): Flow<List<UnlockStatRow>>
suspend fun saveProfileSnapshotIfChanged(snapshot: ProfileSnapshot)
fun observeProfileSnapshots(platform: Platform? = null): Flow<List<ProfileSnapshot>>
```

**Tests obligatorios (`StatsQueriesTest`):**
1. `selectUnlockStats` devuelve logros con y sin fecha (`unlocked_at = 0` → `UNKNOWN_UNLOCK_TIME`), filtra bien por plataforma y conserva `hardcoreAt`, `tier`, `points` y `globalRarityPercent`.
2. `saveProfileSnapshotIfChanged` inserta la primera vez, ignora duplicados sin cambios, inserta cuando cambia algún valor y se borra en `clearPlatform`.
3. `verifyCommonMainLogrosDatabaseMigration` en verde de `5.db` → `6.db`.

---

### Tarea B3: Motor puro de agregaciones estadísticas en `shared/core`

**Objetivo:** implementar toda la matemática y agregación de la pantalla de Estadísticas como **funciones puras KMP en `shared/core`** (sin Compose, sin SQLite, 100 % deterministas y testeables).

**Archivos a crear:**
- `shared/core/src/commonMain/kotlin/dev/logros/core/metrics/Stats.kt`
- `shared/core/src/commonTest/kotlin/dev/logros/core/metrics/StatsTest.kt`

**Entradas desacopladas (modelos puros en `shared/core`):**
```kotlin
package dev.logros.core.metrics

/** Entrada mínima por juego para calcular estadísticas (se mapea trivialmente desde GameListEntry). */
data class StatGameInput(
    val key: GameKey,
    val title: String,
    val subPlatform: String?,
    val base: Progress,
    val dlc: Progress,
    val platinumAt: Instant?,
    val firstUnlockAt: Instant?,
    val lastBaseUnlockAt: Instant?,
    val raAward: RaGameAward?,
)

/** Entrada mínima por desbloqueo (se mapea trivialmente desde UnlockStatRow). */
data class StatUnlockInput(
    val key: AchievementKey,
    val gameTitle: String,
    val achievementName: String,
    val tier: Tier?,
    val points: Int?,
    val globalRarityPercent: Double?,
    val unlockedAt: Instant,
    val hardcoreAt: Instant?,
)
```

**Salidas estructuradas (listas para pintar donas, barras, líneas y tarjetas en cualquier UI):**
```kotlin
data class YearMonth(val year: Int, val month: Int) : Comparable<YearMonth> {
    override fun compareTo(other: YearMonth): Int =
        compareValuesBy(this, other, YearMonth::year, YearMonth::month)
}

data class DistributionSlice<K>(
    val key: K,
    val count: Int,
    /** En 0.0..1.0; 0.0 si el total es 0. */
    val fraction: Double,
)

enum class CompletionBucket {
    ZERO,        // 0 %
    LOW,         // (0, 25)
    MID_LOW,     // [25, 50)
    MID_HIGH,    // [50, 75)
    NEAR_FULL,   // [75, 100)
    COMPLETE,    // 100 %
}

data class RarityBreakdown(
    val slices: List<DistributionSlice<Rarity>>, // orden: ULTRA_RARE .. COMMON
    val unknownCount: Int,
)

data class MonthlyActivityPoint(
    val month: YearMonth,
    val unlocks: Int,
    /** Juegos completados/platinados con fecha en ese mes (PSN: platinumAt; RA: COMPLETED/MASTERED; resto: base 100% con lastBaseUnlockAt). */
    val completions: Int,
)

data class CumulativePoint(
    val month: YearMonth,
    val totalUnlocks: Int,
)

data class PsnLevelMilestone(
    val level: Int,
    val at: Instant,
    val trophyKey: AchievementKey,
    val trophyName: String,
    val gameTitle: String,
)

data class PsnLevelTimeline(
    val milestones: List<PsnLevelMilestone>,
    val currentFromDated: PsnLevel,
    val currentFromAll: PsnLevel,
    val undatedTrophies: Int,
)

data class CompletionRecord(
    val game: GameKey,
    val title: String,
    val duration: Duration,
)

data class RareUnlockHighlight(
    val key: AchievementKey,
    val achievementName: String,
    val gameTitle: String,
    val rarityPercent: Double,
    val unlockedAt: Instant,
)

data class StatsHighlights(
    val totalGames: Int,
    val startedGames: Int,
    val completedGames: Int,
    val platinumOrFullGames: Int,
    val raBeatenGames: Int,
    val totalUnlocks: Int,
    val datedUnlocks: Int,
    val undatedUnlocks: Int,
    val meanCompletion: Double?,
    val bestMonth: MonthlyActivityPoint?,
    val longestStreakDays: Int,
    val fastestCompletion: CompletionRecord?,
    val slowestCompletion: CompletionRecord?,
    val rarestUnlocks: List<RareUnlockHighlight>, // top 5 más raros ganados
)

data class PlatformSpecificBreakdown(
    val psnTrophies: Map<Tier, Int>,
    val psnPoints: Long,
    val raHardcoreUnlocks: Int,
    val raSoftcoreOnlyUnlocks: Int,
    val raHardcorePoints: Long,
    val raSoftcorePoints: Long,
    val raAwards: Map<RaAwardKind, Int>,
    val xboxGamerscoreEarned: Long,
)

data class StatsReport(
    val filter: Platform?,
    val highlights: StatsHighlights,
    /** Si filter == null, claves = Platform.name (o etiqueta); si filter != null, subPlatform (fallback "Otras"). */
    val gamesByCategory: List<DistributionSlice<String>>,
    val unlocksByPlatform: List<DistributionSlice<Platform>>,
    val rarity: RarityBreakdown,
    val completionBuckets: List<DistributionSlice<CompletionBucket>>,
    val ranks: List<DistributionSlice<Rank>>,
    val monthlyActivity: List<MonthlyActivityPoint>,
    val cumulativeProgression: List<CumulativePoint>,
    val psnLevelTimeline: PsnLevelTimeline?,
    val platformBreakdown: PlatformSpecificBreakdown,
)
```

**Reglas matemáticas obligatorias en `buildStatsReport(filter, games, unlocks, now, zone)`:**
1. **Filtrado consistente:** si `filter != null`, filtrar `games` y `unlocks` por `filter` antes de agregar.
2. **Sin agujeros en ejes temporales:**
   - Si existe al menos un desbloqueo fechado (`unlockedAt != UNKNOWN_UNLOCK_TIME`), `monthlyActivity` cubre **todos los meses consecutivos** desde el mes del primer desbloqueo hasta `max(mes del último desbloqueo, mes de now)` en `zone`, poniendo `unlocks = 0` en los meses vacíos.
   - Si no hay ningún desbloqueo fechado, `monthlyActivity` y `cumulativeProgression` son listas vacías.
3. **Progresión acumulada (`cumulativeProgression`):** suma acumulada sobre `monthlyActivity` (monótonamente creciente; el último valor coincide con `highlights.datedUnlocks`).
4. **Racha máxima (`longestStreakDays`):** conjunto ordenado de `LocalDate` únicos (en `zone`) de todos los desbloqueos fechados; calcular la longitud máxima de días consecutivos (`d2 == d1 + 1 día`). `0` si no hay desbloqueos fechados.
5. **Tiempos al platino / 100 % (`fastestCompletion` / `slowestCompletion`):**
   - Solo juegos completados (`isCompleted(...)`) cuya fecha de completado (`platinumAt`, `raAward.at` si `COMPLETED`/`MASTERED`, o `lastBaseUnlockAt`) y `firstUnlockAt` existan, sean distintas de `UNKNOWN_UNLOCK_TIME`, y cumplan `completedAt >= firstUnlockAt`.
   - Empates deterministas por `game.title` y `game.key.externalId`.
6. **Donas:**
   - `completionBuckets` y `ranks` solo incluyen juegos con `base.total > 0` (los juegos sin logros no distorsionan ni `Rank.F` ni `ZERO`).
   - `gamesByCategory` se ordena por `count DESC, key ASC`.
   - Todas las fracciones suman `1.0` (dentro de tolerancia flotante) cuando el total > 0.
7. **Historial de nivel PSN (`psnLevelTimeline`):**
   - Se calcula cuando `filter == null || filter == Platform.PSN` y existe al menos un desbloqueo de PSN con `tier != null` (en otro caso es `null`).
   - Reutiliza directamente `psnLevelHistory(...)`, `psnTrophyPoints(...)` y `psnLevel(...)` de `PsnLevel.kt` (cero duplicación de la tabla de bandas de Sony!).
   - Enlaza cada `PsnLevelUp.trophy` con `achievementName` y `gameTitle` desde el mapa de desbloqueos.
8. **Top 5 logros más raros (`rarestUnlocks`):**
   - Solo desbloqueos con `globalRarityPercent != null`, ordenados por `globalRarityPercent ASC, unlockedAt ASC, key.externalId ASC`, `take(5)`.

**Tests obligatorios (`StatsTest` en `shared/core`):**
1. Biblioteca vacía → listas vacías, `meanCompletion = null`, `psnLevelTimeline = null`, `longestStreakDays = 0`.
2. Distribución de rareza separa correctamente los 5 tramos y cuenta `unknownCount` aparte sin inflar `COMMON`.
3. `completionBuckets` y `ranks` excluyen juegos con `base.total == 0` y clasifican los bordes (`0.0`, `25.0`, `50.0`, `75.0`, `100.0`).
4. `monthlyActivity` rellena meses vacíos intermedios (incluyendo cambio de año `Dic → Ene`), ignora `UNKNOWN_UNLOCK_TIME` y `cumulativeProgression.last().totalUnlocks == datedUnlocks`.
5. `longestStreakDays`: racha con varios logros el mismo día (no suma doble), cambio de mes/año y huecos de 2 días.
6. `fastestCompletion` y `slowestCompletion`: ignora juegos incompletos, fechas desconocidas y fechas invertidas (`completedAt < firstUnlockAt`).
7. `psnLevelTimeline`: coincide con `psnLevelHistory`, reporta `undatedTrophies` y distingue `currentFromDated` vs `currentFromAll`.
8. `PlatformSpecificBreakdown`: conteo correcto de RA hardcore vs softcore-only (`hardcoreAt == null`), premios `MASTERED`/`COMPLETED`/`BEATEN_*`, puntos PSN y Gamerscore Xbox.
9. `gamesByCategory`: con `filter == null` agrupa por plataforma; con `filter == Platform.PSN` agrupa por `subPlatform` (`PS5`, `PS4`, fallback `"Otras"`).

---

### Tarea B4: `StatsViewModel` (capa reactiva desacoplada de la UI)

**Objetivo:** dejar lista la capa de estado reactivo para que la futura pantalla de Estadísticas solo tenga que coleccionar `vm.state` y llamar `vm.setPlatform(...)`.

**Archivos a crear:**
- `shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsViewModel.kt`
- `shared/ui/src/desktopTest/kotlin/dev/logros/ui/stats/StatsViewModelTest.kt`

**Contrato exacto:**
```kotlin
package dev.logros.ui.stats

class StatsViewModel(
    repo: AchievementRepository,
    scope: CoroutineScope,
    clock: Clock = Clock.System,
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val selectedPlatform: StateFlow<Platform?>
    val availablePlatforms: StateFlow<List<Platform>>
    val report: StateFlow<StatsReport?>

    fun setPlatform(platform: Platform?)
}
```

**Detalles técnicos clave:**
- Si la plataforma seleccionada en `selectedPlatform` se desvincula (sale de `availablePlatforms`), volver automáticamente a `null` (Todas).
- Ejecutar `buildStatsReport(...)` con `.flowOn(Dispatchers.Default)` y `.distinctUntilChanged()` para nunca bloquear el hilo principal ni recomponer innecesariamente.
- Aplicar `flatMapLatest` sobre `selectedPlatform` para que `repo.observeUnlockStats(platform)` solo lea de SQLite la plataforma activa cuando hay filtro.
- **No modificar `AppShell`, `Sidebar`, `Navigator` ni `AppRoot` todavía** (la entrada visual de Estadísticas entra en la etapa de diseño).

**Tests obligatorios (`StatsViewModelTest`):**
1. Con datos en `SqlAchievementRepository` en memoria (PSN + Steam + RA), `report` inicial (`null`) agrega todas las plataformas.
2. `setPlatform(Platform.PSN)` filtra el reporte a PSN y rellena `psnLevelTimeline`.
3. Al desvincular la plataforma actualmente filtrada (`repo.clearPlatform(Platform.PSN)`), el filtro vuelve a `null` sin quedarse en reporte vacío roto.

---

## 4. Fase C — Pulido técnico menor del core/ViewModels (opcional en la misma rama)

Aprovechando que se toca la capa técnica sin cambiar diseños:

1. **Debounce de arte en `GameListViewModel`:** añadir `debounce(150)` (o `sample`) sobre `artRepo.observeArt()` para evitar decenas de reordenamientos por segundo durante la fase de descarga masiva de SteamGridDB (verificar que `GameViewModelsTest` no pierda determinismo — si usa `StandardTestDispatcher`, usar parámetro `artDebounce: Duration = Duration.ZERO` en tests o solo `distinctUntilChanged()`).
2. **Clave del destacado en `HomeUi`:** exponer `val featuredKey: GameKey?` (o sincronizar `featured` + `featuredIndex` en un solo `StateFlow<HomeState>`) en `HomeViewModel` para eliminar el fotograma puntual con el destacado vecino al reordenar la lista tras una sincronización (deuda anotada en Plan 5c).
3. **Advertencia de Coil en `AppRoot.kt:137`:** añadir `@OptIn(coil3.annotation.ExperimentalCoilApi::class)` donde corresponda para dejar `compileKotlinDesktop` y `compileDebugKotlinAndroid` con 0 warnings.

---

## 5. Orden de ejecución y commits sugeridos

Ejecutar en una rama nueva `feat/plan-6-core-ajustes-estadisticas` desde `main`, siguiendo TDD en cada tarea:

1. **Commit 1 (`feat(data): preferencias de usuario para sincronización, cuenta principal y expositor`):** Tarea A1 (`UserPreferencesRepository` + DI + tests).
2. **Commit 2 (`feat(sync): intervalo configurable, progreso detallado por plataforma y estado de BD`):** Tareas A2, A4 y A5 (`SyncWorker`, `Main.kt`, `SyncEngine.runSnapshot`, `DatabaseStats` + tests).
3. **Commit 3 (`feat(ui): cuenta principal y expositor de Steam configurables en ViewModels`):** Tarea A3 (`HomeLogic`, `HomeViewModel`, `ProfileLogic`, `ProfileViewModel`, `AccountLinker`, `AppRoot` + tests).
4. **Commit 4 (`feat(data): migración 5 con índices de desbloqueos, profile_snapshot y consultas de estadísticas`):** Tareas B1 y B2 (`5.sqm`, `6.db`, `Logros.sq`, `AchievementRepository`, `SqlAchievementRepository` + tests + `verifyMigrations`).
5. **Commit 5 (`feat(core): motor puro de estadísticas y StatsViewModel`):** Tareas B3 y B4 (`Stats.kt`, `StatsTest.kt`, `StatsViewModel.kt`, `StatsViewModelTest.kt`).
6. **Commit 6 (`chore: pulido técnico de ViewModels y cierre de warnings`):** Fase C (si se incluye).

### Verificación final obligatoria antes de dar el plan por terminado

```powershell
.\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' `
  :shared:data:verifyCommonMainLogrosDatabaseMigration `
  :shared:core:desktopTest `
  :shared:data:desktopTest `
  :shared:connectors:steamgriddb:desktopTest `
  :shared:ui:desktopTest `
  :desktopApp:compileKotlinJvm `
  :androidApp:assembleDebug
```

Con todo en verde, la etapa posterior de diseño podrá enfocarse 100 % en la UI de **Ajustes 3c** y **Estadísticas** sin tocar migraciones, consultas ni lógica de dominio.
