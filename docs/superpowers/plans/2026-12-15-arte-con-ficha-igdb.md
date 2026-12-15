# Arte con la ficha de IGDB — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Al guardar una ficha manual de IGDB, la app borra el arte de SteamGridDB del juego y lo vuelve a buscar con el nombre de esa ficha, y recuerda ese nombre para los reintentos.

**Architecture:** `game_art` gana la columna `search_title` (esquema v9). La store la conserva en cada guardado y la usa como título en la cola de arte. El motor expone `refresh_game_art(key)` para un solo juego; la FFI lo envuelve en `refresh_game_art(key, search_title, cancel)`, y Windows lo llama justo después de `SaveManualMatchAsync`.

**Tech Stack:** Rust (rusqlite, tokio, uniffi 0.32), C# / WinUI 3 (.NET), xUnit.

**Spec:** `docs/superpowers/specs/2026-12-15-arte-con-ficha-igdb-design.md`

## Global Constraints

- `SCHEMA_VERSION` pasa de 8 a 9; la migración 8 → 9 es solo `ALTER TABLE game_art ADD COLUMN search_title TEXT;`.
- Un título vacío o solo espacios se guarda como `NULL` (vuelve al título de la plataforma).
- Steam sigue buscando primero por app id (no se toca `SteamGridDbArtSource`).
- El banner personalizado `windows.banner.*` no se toca.
- Textos de UI exactos: «Buscando portada y banner…» y «No se pudo actualizar la portada.»
- Rust: `cargo fmt --check` y `cargo clippy --workspace --all-targets --all-features -- -D warnings` limpios (desde `core/`).
- Windows: `dotnet build apps/windows/src/Logros.App/Logros.App.csproj -p:Platform=x64` con 0 advertencias.
- Commits en español, sin `Co-Authored-By`, sin push.

## Review Focus

1. **Base v8 con arte ya guardado:** tras migrar, `found_art()` devuelve las mismas filas y `search_title` es `NULL` (Task 1).
2. **Un guardado posterior no borra el título:** la fase de arte guarda «no encontrado» → la fila conserva `search_title` y, a los 30 días, se reintenta con él, no con el título en español (Task 1).
3. **Error de red al buscar:** la ficha queda guardada, el arte viejo ya no está, el juego sigue pendiente y no se marca «fallido» (Tasks 2 y 3).
4. **Sin clave de SteamGridDB:** la llamada termina sin error, guarda el título y borra el arte equivocado (Tasks 3 y 4).
5. **Salir de la ficha a mitad de búsqueda:** la cancelación no deja mensaje de error ni excepción sin capturar (Task 4).

---

### Task 1: Store — `search_title` en `game_art`

**Files:**
- Modify: `core/crates/store/src/schema.rs` (columna en `CREATE TABLE game_art`, `MIGRATION_8_TO_9`, `MIGRATIONS`, `SCHEMA_VERSION = 9`)
- Modify: `core/crates/store/src/art.rs`
- Test: `core/crates/store/tests/art.rs` (y ajustar cualquier prueba de esquema que fije la versión 8)

**Interfaces:**
- Produces:
  - `Store::set_art_search_title(&self, key: &GameKey, title: Option<&str>) -> Result<(), StoreError>`: hace upsert de la fila con todas las columnas de arte en `NULL`, `found = 0`, `fetched_at = 0` y `search_title` = título recortado (o `NULL` si queda vacío). Notifica `ChangeTopic::GameArt`.
  - `Store::game_for_art(&self, key: &GameKey) -> Result<Option<Game>, StoreError>`: la fila de `game` con `title = COALESCE(NULLIF(a.search_title, ''), g.title)`; `None` si el juego no existe.
  - `games_needing_art` usa el mismo `COALESCE` para `title`.
  - `save_art_found` / `save_art_not_found` / `save_art_failed` pasan a `INSERT … ON CONFLICT(platform, game_id) DO UPDATE SET …` sin tocar `search_title`.

- [ ] **Step 1: Escribir las pruebas que fallan** en `tests/art.rs`:
  - `search_title_replaces_title_in_art_queue`: guarda el juego «Juego 1»; `set_art_search_title(&k, Some("  Rise of the Ronin "))` → `games_needing_art(now(), …)` contiene `k` con `title == "Rise of the Ronin"`, y `game_for_art(&k)` da el mismo título.
  - `set_search_title_clears_found_art_and_makes_it_pending`: `save_art_found(&k, &some_art(), now())`, luego `set_art_search_title(&k, Some("X"))` → `found_art()` no contiene `k` y `needing_ids(&store, now(), 10)` sí lo contiene.
  - `saving_art_keeps_search_title`: `set_art_search_title(&k, Some("X"))`; `save_art_not_found(&k, now())`; a los `now() + days(31)` el juego vuelve a estar pendiente con `title == "X"`. Repetir con `save_art_found` → luego `save_art_failed` → título sigue siendo «X».
  - `blank_search_title_falls_back_to_platform_title`: `Some("   ")` → `title == "Juego 1"`.
  - `game_for_art_is_none_for_unknown_game`.
  - `migration_8_to_9_keeps_art_rows`: crea una BD v8 (con el patrón de fixtures v8 que ya usa el archivo; si no existe, `CREATE TABLE game_art` sin la columna + `PRAGMA user_version = 8`) con una fila encontrada → al abrir con `Store`, `found_art()` la devuelve y `PRAGMA user_version == 9`.
- [ ] **Step 2:** `cargo test -p logros-store --test art` → FAIL (métodos inexistentes).
- [ ] **Step 3: Implementar** la migración, la columna en `CREATE_SCHEMA_SQL`, los upserts, `COALESCE` en `games_needing_art`, `set_art_search_title` y `game_for_art`.
- [ ] **Step 4:** `cargo test -p logros-store` → PASS.
- [ ] **Step 5: Commit** — `feat(store): título de búsqueda de SteamGridDB por juego`

### Task 2: Motor — rehacer el arte de un juego

**Files:**
- Modify: `core/crates/sync/src/ports.rs` (trait `ArtRepository` + `impl for Store`)
- Modify: `core/crates/sync/src/engine.rs`
- Modify: `core/crates/sync/tests/common/mod.rs` (`FakeArtRepo`)
- Test: `core/crates/sync/tests/engine_art.rs`

**Interfaces:**
- Consumes: `Store::game_for_art` (Task 1).
- Produces:
  - `ArtRepository::game_for_art(&self, key: &GameKey) -> Result<Option<Game>, StoreError>`.
  - `SyncEngine::refresh_game_art(&self, key: &GameKey) -> Result<bool, ConnectorError>`: `Ok(false)` si no hay `art_repo`, no hay `art_source` o el juego no existe; si hay, `source.find(&game)` → `save_art_found` (`Ok(true)`) o `save_art_not_found` (`Ok(false)`). Un error de guardado → `Err(ConnectorError::Unexpected(..))`. Errores del `find` se devuelven tal cual **sin** `save_art_failed`; `Unauthorized` además guarda `ArtStatus::InvalidKey` en `settings`, igual que `sync_art`. No toma `run_exclusive` ni toca `progress` / `run_snapshot`.

- [ ] **Step 1: Pruebas que fallan** en `engine_art.rs` (`FakeArtRepo` gana `games: BTreeMap<GameKey, Game>` sembrable y `game_for_art`):
  - `refresh_game_art_saves_found_art_for_that_game`: repo con el juego `k`, fuente devuelve `sample_art()` → `Ok(true)`, `found[k] == sample_art()`, la fuente vio `game.title` del repo.
  - `refresh_game_art_saves_not_found`: fuente `Ok(None)` → `Ok(false)` y `not_found == [k]`.
  - `refresh_game_art_returns_network_error_without_marking`: fuente `Err(Network)` → `Err(Network)`; `failed`, `found` y `not_found` vacíos.
  - `refresh_game_art_unauthorized_stores_invalid_key`: `FakeSettings` recibe `ArtStatus::InvalidKey`.
  - `refresh_game_art_without_source_or_game_is_false`: sin fuente → `Ok(false)`; juego desconocido → `Ok(false)` y la fuente no se llamó.
- [ ] **Step 2:** `cargo test -p logros-sync --test engine_art refresh_game_art` → FAIL.
- [ ] **Step 3: Implementar** el método del trait y `refresh_game_art`.
- [ ] **Step 4:** `cargo test -p logros-sync` → PASS.
- [ ] **Step 5: Commit** — `feat(sync): rehacer el arte de un solo juego`

### Task 3: FFI — `refresh_game_art`

**Files:**
- Modify: `core/crates/ffi/src/sync.rs`
- Modify: `core/crates/ffi/tests/common/mod.rs` (`FakeArtSource` guarda los títulos recibidos: `pub fn titles(&self) -> Vec<String>`)
- Test: `core/crates/ffi/tests/sync.rs`

**Interfaces:**
- Consumes: `Store::set_art_search_title` (Task 1), `SyncEngine::refresh_game_art` (Task 2).
- Produces: `#[uniffi::export] LogrosCore::refresh_game_art(&self, key: GameKey, search_title: String, cancel: Arc<CancelToken>) -> Result<bool, CoreError>`. Primero `store.set_art_search_title(&key, Some(&search_title))` (bloqueante, como `run_sync`), luego `run_cancellable` con `engine.refresh_game_art(&key)` y el `ConnectorError` convertido con el `From` existente. En C# queda como `core.RefreshGameArt(GameKey, string, CancelToken) -> bool`.

- [ ] **Step 1: Pruebas que fallan** en `tests/sync.rs`, con el mismo montaje que `sync_art_only_through_facade_fetches_art_with_limit` (juego PSN «La ascensión del Ronin»):
  - `refresh_game_art_searches_with_given_title_and_saves`: fuente devuelve arte → `Ok(true)`, `factory.art().titles() == ["Rise of the Ronin"]`, `found_art()` contiene el juego con ese `hero_url`.
  - `refresh_game_art_clears_previous_art_on_network_error`: `save_art_found` previo; fuente `Err(Network)` → `Err(CoreError::Network)` y `found_art()` vacío; un `sync_art_only(None, …)` posterior vuelve a llamar a la fuente con «Rise of the Ronin».
  - `refresh_game_art_without_sgdb_key_only_stores_title`: sin `SGDB_API_KEY` → `Ok(false)`, la fuente no se llamó y el arte previo se borró.
- [ ] **Step 2:** `cargo test -p logros-ffi --test sync refresh_game_art` → FAIL.
- [ ] **Step 3: Implementar** `refresh_game_art`.
- [ ] **Step 4:** `cargo test --workspace` → PASS; fmt y clippy limpios.
- [ ] **Step 5: Commit** — `feat(ffi): rehacer el arte de un juego con otro título`

### Task 4: Windows — la ficha manual rehace portada y banner

**Files:**
- Modify: `apps/windows/src/Logros.Core/Hosting/CoreCalls.cs`
- Modify: `apps/windows/src/Logros.Presentation/Games/GameCatalogLoader.cs`
- Modify: `apps/windows/src/Logros.App/Views/GameDetailPage.Catalog.cs` (`AlVincularIgdb`)
- Test: `apps/windows/tests/Logros.Presentation.Tests/IgdbCatalogTests.cs`

**Interfaces:**
- Consumes: `LogrosCore.RefreshGameArt` (Task 3, binding generado al compilar `Logros.Core`).
- Produces:
  - `CoreHost.RefreshGameArtAsync(GameKey key, string searchTitle, CancellationToken ct = default) -> Task<bool>` vía `RunCancellableAsync`.
  - `GameCatalogLoader.RefreshArtAsync(GameKey key, string searchTitle, CancellationToken cancellationToken) -> Task<bool>`.

- [ ] **Step 1: Prueba que falla** `ManualMatchRefreshesArtWithTheIgdbName` en `IgdbCatalogTests.cs`: host temporal (sin clave SGDB), juego guardado, `core.SaveArtFound(game.Key, arte, ms)` previo; `await loader.RefreshArtAsync(game.Key, "Rise of the Ronin", token)` → devuelve `false` y `core.FoundArt()` ya no contiene `game.Key`.
- [ ] **Step 2:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64 --filter ManualMatchRefreshesArtWithTheIgdbName` → FAIL (no compila).
- [ ] **Step 3: Implementar** `RefreshGameArtAsync`, `RefreshArtAsync` y en `AlVincularIgdb`, después de guardar la ficha sin cancelación: `MostrarEstadoEditorial("Buscando portada y banner…")`, `await visita.Services.Catalog.RefreshArtAsync(clave, coincidencia.Name, cancelación)`, `MostrarEstadoEditorial(null)`. Ante `CoreException` (sin cancelación) → «No se pudo actualizar la portada.». `OperationCanceledException` con la cancelación pedida → silencio. La ficha guardada no se deshace.
- [ ] **Step 4:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64` → PASS; `dotnet build apps/windows/src/Logros.App/Logros.App.csproj -p:Platform=x64` → 0 advertencias, 0 errores.
- [ ] **Step 5: Commit** — `feat(windows): cambiar la ficha de IGDB rehace portada y banner`
