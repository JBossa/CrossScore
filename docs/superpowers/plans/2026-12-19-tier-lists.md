# Tier lists de juegos — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Añadir una sección «Tier lists» en Windows y en Android. En ella el usuario crea tier lists
de sus juegos (jugados, al 100 %, platinos o por plataforma), con niveles personalizables, arrastrar
y soltar, exportar e importar en archivo y compartir como imagen.

**Architecture:** El core en Rust guarda las listas en tablas nuevas (esquema v12) y calcula el reparto
entre niveles y Sin clasificar a partir de `game_list()`. Expone la API por UniFFI con un tema de cambio
`TierLists`. Cada app pone su UI nativa encima: WinUI 3 en C# y Compose en Kotlin. La imagen se
compone en cada app con sus propias herramientas.

**Tech Stack:** Rust (rusqlite, serde_json, uniffi 0.32.2), C# .NET / WinUI 3 (uniffi-bindgen-cs, xUnit),
Kotlin Multiplatform + Compose (Koin, desktopTest).

**Spec:** `docs/superpowers/specs/2026-12-19-tier-lists-design.md`

## Global Constraints

- `SCHEMA_VERSION` pasa de 11 a 12. La migración 11 → 12 solo crea `tier_list`, `tier_list_tier` y
  `tier_list_entry` tal como las define el spec. Esas tablas se añaden también al camino de instalación
  nueva.
- Las claves foráneas no están activas (no hay `PRAGMA foreign_keys`), así que los borrados en cascada
  se hacen en el código, dentro de la misma transacción.
- Niveles por defecto, en este orden: S `#FF7F7F`, A `#FFBF7F`, B `#FFDF7F`, C `#BFFF7F` y D `#7FBFFF`.
- Validación:
  - Nombre de la lista: se recorta, no puede quedar vacío y admite hasta 80 caracteres.
  - Nombre de un nivel: se recorta, no puede quedar vacío y admite hasta 24 caracteres.
  - Color: `#RRGGBB`, que se guarda en mayúsculas.
  - Número de niveles: entre 1 y 20.
- Orígenes: `PLAYED` (base.earned > 0 o playtime_minutes > 0), `COMPLETED`
  (`metrics::is_completed`), `PLATINUM` (`platinum_at` presente) y `MANUAL` (ningún juego por filtro).
  `source_platform` es opcional.
- Archivo: `"format": "logros.tierlist"`, `"version": 1`, extensión `.tierlist.json`. Importar siempre
  crea una lista nueva; si el nombre ya existe, se le añade el sufijo « (importada)».
- Textos de la UI, idénticos en las dos apps:
  - Sección: «Tier lists». Galería: «Nueva tier list» e «Importar».
  - Estado vacío: «Aún no tienes tier lists» y «Crea una para valorar tus juegos: tus platinos, tus
    100 % o todo lo que has jugado.»
  - Orígenes: «Jugados», «Completados al 100 %», «Platinos» y «Solo los que añada a mano».
  - Plataformas: «Todas», «PlayStation», «Steam», «RetroAchievements» y «Xbox».
  - Resumen del origen: «Platinos · PlayStation», o solo «Jugados» cuando la plataforma es Todas.
  - Recuento: «{r} de {t} clasificados»; con t = 0, «Sin juegos todavía». Bandeja:
    «Sin clasificar ({n})».
  - Acciones: «Editar niveles», «Añadir nivel», «Añadir juego», «Compartir imagen», «Guardar PNG…»,
    «Copiar imagen», «Exportar archivo», «Editar lista», «Eliminar», «Mover a», «Quitar de la lista» y
    «Abrir ficha».
  - Avisos:
    - Archivo inválido: «El archivo no es una tier list válida.»
    - Juegos omitidos al importar: «{n} juegos no están en este dispositivo y se omitieron.» (con n = 1:
      «1 juego no está en este dispositivo y se omitió.»)
    - Confirmar el borrado: «¿Eliminar «{nombre}»? No se puede deshacer.»
    - Borrar un nivel con juegos: «Los juegos de este nivel volverán a Sin clasificar.»
- La imagen tiene unos 1200 px de ancho, siempre el mismo. Lleva el título, una fila por nivel con
  todas sus portadas y un pie con «CrossScore» y la fecha. No incluye Sin clasificar.
- Las portadas se resuelven como en la biblioteca de cada app: primero el arte encontrado (SteamGridDB)
  y, si no hay, `cover_url`. En Windows se usa el control `CoverImage`; en Android, el mapa de
  `GameArtRepository.observeArt()`.
- Los juegos completados llevan el sello de completado pequeño que ya existe (`CompletionSeal` en
  Windows, `design/Completion.kt` en Android). Nunca una píldora «100 %».
- Comprobaciones:
  - Rust, desde `core/`: `cargo fmt --check`, `cargo clippy --workspace --all-targets --all-features
    -- -D warnings` y `cargo test --workspace`.
  - Windows: `dotnet test apps/windows/Logros.slnx -p:Platform=x64` y
    `dotnet build apps/windows/src/Logros.App/Logros.App.csproj -p:Platform=x64`, con 0 advertencias.
  - Android: `cd apps/android; .\gradlew.bat :core-bindings:desktopTest :shared:ui:desktopTest
    :androidApp:assembleDebug --console=plain`.
- Commits en español, sin `Co-Authored-By` y sin push. Rama `feat/tier-lists`.

## Review Focus

1. **Un juego clasificado deja de cumplir el filtro**, por ejemplo porque sale un DLC y el 100 % cae:
   sigue en su nivel y no vuelve a Sin clasificar (Task 1, `ranked_game_stays_when_filter_no_longer_matches`).
2. **Se desvincula una cuenta con juegos clasificados**: la vista no los muestra y no falla. Si se vuelve
   a vincular, recuperan su nivel (Task 1, `entries_of_missing_games_are_hidden_not_deleted`).
3. **Soltar un juego en un índice fuera de rango o en un nivel de otra lista**: el índice se ajusta al
   límite, y el nivel ajeno da un error tipado sin pánico ni corrupción (Task 1,
   `place_clamps_index_and_rejects_foreign_tier`; Task 3, `place_with_unknown_tier_returns_not_found`).
4. **Importar un archivo de Android en Windows**, o al revés, con juegos que ese dispositivo no tiene:
   la lista se crea con lo que hay y se informa de los omitidos (Task 2,
   `import_skips_missing_games_and_counts_them`).
5. **La imagen se genera antes de que carguen las portadas**: el PNG no puede salir con huecos grises.
   Se espera a las imágenes o se usa la caché (Tasks 6 y 9, con prueba manual descrita).

---

### Task 1: Store — esquema v12, persistencia y reparto

**Files:**
- Modify: `core/crates/store/src/schema.rs`: las tablas en `CREATE_SCHEMA_SQL`, `MIGRATION_11_TO_12`,
  `MIGRATIONS` y `SCHEMA_VERSION = 12`.
- Create: `core/crates/store/src/tier_lists.rs`.
- Modify: `core/crates/store/src/lib.rs` (`mod` y `pub use`), `core/crates/store/src/error.rs` y
  `core/crates/store/src/notify.rs`.
- Modify: `core/crates/store/Cargo.toml`: añade `logros-metrics.workspace = true` para `is_completed`.
  Comprueba que no se forma un ciclo, porque metrics depende solo de model y chrono.
- Test: `core/crates/store/tests/tier_lists.rs` y `core/crates/store/tests/migrations.rs`.

**Interfaces:**
- Produces (todo en `logros_store`):
  - `ChangeTopic::TierLists`, una variante nueva.
  - Errores nuevos en `StoreError`:
    - `TierListNotFound(i64)` y `TierNotFound(i64)`;
    - `InvalidTierList(String)`, para nombre vacío o demasiado largo, color mal formado o un número
      de niveles fuera de 1..=20.
  - `enum TierListSourceKind { Played, Completed, Platinum, Manual }`. Se guarda en la base como
    `"PLAYED"`, `"COMPLETED"`, `"PLATINUM"` o `"MANUAL"` (`as_str` y `FromStr`, como `SyncInterval`).
  - `struct TierListSource { kind: TierListSourceKind, platform: Option<Platform> }`.
  - `struct TierListGame { game: Game, completed: bool }`.
  - `struct TierListTier { id: i64, name: String, color: String, games: Vec<TierListGame> }`.
  - `struct TierListView { id: i64, name: String, source: TierListSource, tiers: Vec<TierListTier>, unranked: Vec<TierListGame> }`.
  - `struct TierListSummary { id: i64, name: String, source: TierListSource, ranked: u32, total: u32, preview: Vec<Game> }`.
    `preview` lleva como máximo 5 juegos, sacados de los niveles en orden de nivel y de posición.
  - `struct TierDraft { id: Option<i64>, name: String, color: String }`.
  - Métodos de `Store`. Todas las escrituras usan una transacción y avisan `ChangeTopic::TierLists`;
    `now` es del tipo `Timestamp` de la store:
    - `tier_lists(&self) -> Result<Vec<TierListSummary>, StoreError>`, en orden de `position`.
    - `tier_list(&self, id: i64) -> Result<Option<TierListView>, StoreError>`.
    - `create_tier_list(&self, name: &str, source: &TierListSource, now: Timestamp) -> Result<i64, StoreError>`.
      Crea los niveles por defecto y deja la lista en `position = 0`, desplazando las demás.
    - `update_tier_list(&self, id: i64, name: &str, source: &TierListSource, now: Timestamp) -> Result<(), StoreError>`.
    - `delete_tier_list(&self, id: i64) -> Result<(), StoreError>`: borra también sus niveles y entradas.
    - `set_tier_list_tiers(&self, id: i64, tiers: &[TierDraft], now: Timestamp) -> Result<(), StoreError>`.
    - `place_tier_list_game(&self, id: i64, key: &GameKey, tier_id: Option<i64>, index: u32, now: Timestamp) -> Result<(), StoreError>`.
    - `add_tier_list_game(&self, id: i64, key: &GameKey, now: Timestamp) -> Result<(), StoreError>`.
    - `remove_tier_list_game(&self, id: i64, key: &GameKey, now: Timestamp) -> Result<(), StoreError>`.

Reglas que hay que aplicar, tal como están en el spec:

- **Reparto:** se calcula sobre `self.game_list()`.
  - Un nivel contiene sus entradas con `excluded = 0` cuyo juego existe, ordenadas por `position`.
  - Sin clasificar = (juegos que cumplen el filtro ∪ juegos con `manual = 1`) − excluidos − juegos con
    nivel. Se ordena por la fecha más reciente de `platinum_at`, `last_unlock_at` y `last_played_at`,
    de la más nueva a la más antigua; los empates se resuelven por título sin distinguir mayúsculas.
  - `completed` = `metrics::is_completed(base, platinum_at.is_some(), ra_award)`.
- **Posiciones:** son compactas, de 0 a n−1 dentro de cada nivel, y se reescriben en cada `place`.
- **`place` con `tier_id = None`:** quita el nivel de la entrada. Si la entrada se queda sin nivel y
  sin `manual` ni `excluded`, se borra la fila.
- **`set_tier_list_tiers`:**
  - Un `id` que no es de esa lista da `TierNotFound`.
  - Un nivel que no aparece en la lista nueva se borra, y sus entradas pasan a `tier_id = NULL`.
  - Los niveles nuevos se insertan.
  - `position` sigue el orden recibido.

- [ ] **Step 1: Escribir las pruebas que fallan** en `tests/tier_lists.rs`. Usa los ayudantes de
  `tests/repository.rs` para guardar juegos con progreso y platino. Cada prueba es una afirmación
  concreta:
  - `create_uses_default_tiers_and_goes_first`: crea «A» y después «B»; `tier_lists()` devuelve
    `["B", "A"]`, y la vista de «B» tiene los niveles `S, A, B, C, D` con los colores por defecto en
    mayúsculas.
  - `platinum_source_fills_unranked_newest_first`: dos juegos de PSN con platino en t1 < t2 y uno sin
    platino. Origen `Platinum`. `unranked` contiene exactamente los dos con platino, primero el de t2.
  - `played_source_uses_unlocks_or_playtime`: un juego con 0 logros y 30 min, uno con 1 logro y 0 min,
    y uno con 0 logros y 0 min. `Played` incluye los dos primeros.
  - `completed_source_uses_is_completed`: un juego al 100 % del base sin platino, uno con platino al
    90 %, y uno de RA con premio `Mastered` y base incompleto. Entran los tres.
  - `platform_filter_restricts_source`: con `Played` y `Some(Steam)`, solo aparecen juegos de Steam.
  - `place_moves_between_tiers_and_keeps_positions_compact`: coloca x, y, z en S en los índices 0, 1 y
    2; luego `place(y, A, 0)` y `place(z, S, 0)`. S queda `[z, x]` y A queda `[y]`.
  - `place_clamps_index_and_rejects_foreign_tier`: `place(x, S, 99)` lo deja el último de S. Un
    `tier_id` de otra lista da `TierNotFound`, y la entrada no cambia.
  - `place_none_returns_to_unranked`.
  - `ranked_game_stays_when_filter_no_longer_matches`: se clasifica un juego completado. Después se
    guarda un progreso base incompleto. Sigue en su nivel y no aparece en `unranked`.
  - `entries_of_missing_games_are_hidden_not_deleted`: se clasifica un juego y se borran los juegos de
    su plataforma con el método que usa la desvinculación. La vista no lo muestra. Al volver a guardar
    el juego, reaparece en el mismo nivel.
  - `manual_add_includes_game_outside_filter` y `remove_excludes_game_even_if_filter_matches`. Tras un
    `remove`, `add` lo vuelve a incluir.
  - `set_tiers_renames_reorders_adds_and_deletes`: cambia el nombre de S a «Obra maestra», pone D
    delante, borra C (que tenía un juego) y añade «F» `#aabbcc`. El juego de C pasa a `unranked`, el
    color de F se guarda como `#AABBCC` y el orden es correcto.
  - `set_tiers_validates`: `[]`, 21 niveles, nombre `"   "`, color `"rojo"` y un `id` de otra lista dan
    error. La lista no cambia.
  - `delete_removes_tiers_and_entries`: después de borrar, `tier_list(id)` es `None` y las tablas
    hijas no tienen filas de ese `list_id`.
  - `summary_counts_and_preview`: 7 juegos clasificados repartidos en S y A, y 3 sin clasificar.
    Resultado: `ranked = 7`, `total = 10`, y `preview` son los 5 primeros en orden.
  - `writes_notify_tier_lists_topic`: usa un listener como el de las pruebas existentes de `notify`.
- En `tests/migrations.rs`: `migrates_v11_to_v12_creating_tier_tables`, con una base v11 con datos que
  conserva todas las filas y pasa a `user_version = 12`. Ajusta también cualquier prueba que fije la
  versión 11.
- [ ] **Step 2:** `cargo test -p logros-store --test tier_lists` → FAIL (no compila).
- [ ] **Step 3:** Implementa el esquema, los tipos y los métodos con las reglas de arriba.
- [ ] **Step 4:** `cargo test -p logros-store` → PASS. fmt y clippy limpios.
- [ ] **Step 5:** Commit: `feat(core): tablas y reparto de las tier lists (esquema v12)`.

### Task 2: Store — exportar e importar archivo

**Files:**
- Create: `core/crates/store/src/tier_list_file.rs`.
- Modify: `core/crates/store/src/lib.rs` y `core/crates/store/src/error.rs`.
- Test: `core/crates/store/tests/tier_list_file.rs`.

**Interfaces:**
- Consumes: lo que produce la Task 1.
- Produces:
  - `StoreError::InvalidTierListFile(String)`.
  - `struct TierListImport { list_id: i64, skipped: u32 }`.
  - `Store::export_tier_list(&self, id: i64) -> Result<String, StoreError>`: devuelve JSON con sangría,
    con el formato del spec. `tiers[].games`, `added` (entradas con `manual = 1` y sin nivel) y
    `excluded` llevan `{platform, id, title}`.
  - `Store::import_tier_list(&self, json: &str, now: Timestamp) -> Result<TierListImport, StoreError>`.

Reglas:

- Se usa `serde_json::Value`, o derive si añades `serde` con `derive`; las dos opciones valen.
- `platform` usa los nombres con los que el store guarda `Platform`.
- Un juego que no está en la tabla `game` se omite y suma 1 a `skipped`; esto vale para niveles,
  `added` y `excluded`.
- Un juego que aparece repetido cuenta solo la primera vez.
- El orden de los niveles y de sus juegos se conserva.
- El nombre recibe el sufijo « (importada)» si ya existe una lista con ese nombre.
- Todo ocurre en una transacción: si algo falla, no se crea nada.

- [ ] **Step 1: Pruebas que fallan:**
  - `export_then_import_roundtrip_in_other_db`: la base A tiene una lista con 2 niveles editados, un
    juego manual y uno excluido. Se exporta y se importa en la base B, que tiene los mismos juegos.
    La vista de B es igual a la de A salvo `id` e ids de nivel. `skipped = 0`.
  - `import_skips_missing_games_and_counts_them`: en B faltan 3 de los juegos del archivo. La lista se
    crea con el resto y `skipped = 3`.
  - `import_never_overwrites_and_suffixes_name`: se importa dos veces en la misma base. Quedan dos
    listas nuevas: «Mis platinos (importada)» y otra con el mismo nombre. No se exige un número.
  - `import_rejects_invalid_files`: deben dar `InvalidTierListFile` y no crear ninguna lista:
    - texto que no es JSON;
    - un `format` distinto;
    - `version: 2`;
    - un nivel con color `"rojo"`;
    - ningún nivel;
    - una plataforma desconocida.
- [ ] **Step 2:** `cargo test -p logros-store --test tier_list_file` → FAIL.
- [ ] **Step 3:** Implementa los dos métodos.
- [ ] **Step 4:** `cargo test -p logros-store` → PASS. fmt y clippy limpios.
- [ ] **Step 5:** Commit: `feat(core): exportar e importar tier lists en archivo`.

### Task 3: FFI — API de tier lists, tema y errores; bindings de las dos apps compilando

**Files:**
- Modify: `core/crates/ffi/src/types.rs` (records y enums), `core/crates/ffi/src/core.rs` (una sección
  «Tier lists»), `core/crates/ffi/src/listener.rs` (`DataTopic::TierLists`) y
  `core/crates/ffi/src/error.rs`.
- Test: `core/crates/ffi/tests/tier_lists.rs`, usando los ayudantes de `tests/common`.
- Modify: el manejo de `CoreException` y `DataTopic` en C# y Kotlin, donde haya `switch`/`when`
  exhaustivos. Búscalos con grep: `DataTopic.` en `apps/android/core-bindings` y `apps/windows/src`,
  y `CoreException.` / `CoreError` en los dos.

**Interfaces:**
- Consumes: lo que producen las Tasks 1 y 2.
- Produces (UniFFI):
  - `CoreError::NotFound` y `CoreError::InvalidInput { message: String }`.
    - `TierListNotFound` y `TierNotFound` → `NotFound`.
    - `InvalidTierList(m)` → `InvalidInput { message: m }`.
    - `InvalidTierListFile(_)` → `InvalidInput { message: "El archivo no es una tier list válida." }`.
  - `DataTopic::TierLists`.
  - `enum TierListSourceKind { Played, Completed, Platinum, Manual }` y
    `record TierListSource { kind, platform: Option<Platform> }`.
  - `record TierListGame { game: Game, completed: bool }`,
    `record TierListTier { id: i64, name, color, games: Vec<TierListGame> }` y
    `record TierListView { id: i64, name, source, tiers, unranked }`.
  - `record TierListSummary { id: i64, name, source, ranked: u32, total: u32, preview: Vec<Game> }`,
    `record TierDraft { id: Option<i64>, name, color }` y `record TierListImport { list_id: i64, skipped: u32 }`.
  - Métodos de `LogrosCore`. Siguen el patrón `run_sync` y toman `now` del reloj del core:
    - `tier_lists() -> Result<Vec<TierListSummary>, CoreError>`;
    - `tier_list(id: i64) -> Result<Option<TierListView>, CoreError>`;
    - `create_tier_list(name: String, source: TierListSource) -> Result<i64, CoreError>`;
    - `update_tier_list(id: i64, name: String, source: TierListSource) -> Result<(), CoreError>`;
    - `delete_tier_list(id: i64) -> Result<(), CoreError>`;
    - `set_tier_list_tiers(id: i64, tiers: Vec<TierDraft>) -> Result<(), CoreError>`;
    - `place_tier_list_game(id: i64, key: GameKey, tier_id: Option<i64>, index: u32) -> Result<(), CoreError>`;
    - `add_tier_list_game(id: i64, key: GameKey) -> Result<(), CoreError>`;
    - `remove_tier_list_game(id: i64, key: GameKey) -> Result<(), CoreError>`;
    - `export_tier_list(id: i64) -> Result<String, CoreError>`;
    - `import_tier_list(json: String) -> Result<TierListImport, CoreError>`.

- [ ] **Step 1: Pruebas que fallan** en `ffi/tests/tier_lists.rs`:
  - `create_place_and_read_back`.
  - `place_with_unknown_tier_returns_not_found`.
  - `invalid_tiers_return_invalid_input_with_message`.
  - `import_invalid_file_returns_spanish_message`.
  - `writes_emit_tier_lists_data_topic`, con un `CoreListener` de prueba.
- [ ] **Step 2:** `cargo test -p logros-ffi --test tier_lists` → FAIL.
- [ ] **Step 3:** Implementa los tipos, las conversiones y los métodos.
- [ ] **Step 4:** `cargo test --workspace` → PASS. fmt y clippy limpios.
- [ ] **Step 5:** Regenera los bindings y compila las dos apps sin tocar todavía la UI:
  `dotnet build apps/windows/src/Logros.App/Logros.App.csproj -p:Platform=x64` → 0 advertencias, y
  `.\gradlew.bat :core-bindings:desktopTest :androidApp:assembleDebug --console=plain` → BUILD
  SUCCESSFUL. Corrige los `switch`/`when` exhaustivos para que traten `NotFound` e `InvalidInput`
  igual que `Storage` en las pantallas que ya existen.
- [ ] **Step 6:** Commit: `feat(core): API de tier lists en la FFI`.

---

Las Tasks 4–6 (Windows) y 7–9 (Android) dependen solo de la Task 3. Los dos bloques pueden avanzar en
paralelo.

### Task 4: Windows — sección, galería, crear/editar lista e importar/exportar archivo

**Files:**
- Modify (navegación):
  - `apps/windows/src/Logros.Presentation/Navigation/Dest.cs`: `Dest.TierLists` y
    `Dest.TierListEditor(long Id)`.
  - `apps/windows/src/Logros.Presentation/Shell/ShellLogic.cs`: `Section.TierLists`, después de
    `Backlog`.
  - `apps/windows/src/Logros.Presentation/Navigation/Navigator.cs`: `SectionOf`.
  - `apps/windows/src/Logros.App/MainWindow.xaml`: un `NavigationViewItem` «Tier lists» después de
    Backlog, con un icono de línea (glifo de filas o podio de Segoe Fluent Icons).
  - `apps/windows/src/Logros.App/MainWindow.xaml.cs`: el manejador y el mapa de sección a elemento.
  - `apps/windows/src/Logros.App/Navigation/NavigationService.cs`.
- Create:
  - `apps/windows/src/Logros.Presentation/TierLists/TierListTexts.cs`: textos y formatos puros.
  - `apps/windows/src/Logros.Presentation/TierLists/TierListsViewModel.cs`: la galería, que recarga
    con `DataTopic.TierLists`, `Games` y `Achievements` siguiendo el patrón `LiveReload` existente.
  - `apps/windows/src/Logros.App/Views/TierListsPage.xaml(.cs)`.
  - `apps/windows/src/Logros.App/Views/TierListFormDialog.xaml(.cs)`: crear y editar.
- Test:
  - `apps/windows/tests/Logros.Presentation.Tests/TierListTextsTests.cs`.
  - `apps/windows/tests/Logros.Presentation.Tests/TierListsViewModelTests.cs`, con un core de prueba de
    `TestCores`.
  - `NavigatorTests.cs` y `ShellLogicTests.cs`, ampliadas.

**Interfaces:**
- Consumes: la API FFI de la Task 3, a través de `CoreHost`.
- Produces:
  - `static class TierListTexts`:
    - `string SourceLabel(TierListSource s)`;
    - `string CountLabel(uint ranked, uint total)`;
    - `string UnrankedLabel(int n)`;
    - `string SkippedMessage(uint n)`;
    - `string DeleteConfirm(string name)`;
    - `bool UsesDarkText(string hexColor)`: luminancia relativa > 0.5 → texto oscuro.
    - Los textos exactos están en las Global Constraints.
  - `TierListsViewModel`:
    - propiedad `Items` (filas con `Id`, `Name`, `SourceText`, `CountText` y `PreviewCovers`) e
      `IsEmpty`;
    - `Task<long> CreateAsync(string name, TierListSource source)`;
    - `Task UpdateAsync(long id, string name, TierListSource source)`;
    - `Task DeleteAsync(long id)`;
    - `Task<string> ExportAsync(long id)`;
    - `Task<TierListImport> ImportAsync(string json)`.
    - Los errores `InvalidInput` llegan como mensaje para la UI y nunca como una excepción sin capturar.

- [ ] **Step 1: Pruebas que fallan:**
  - `SourceLabel_OmitsPlatformWhenAll`: «Jugados».
  - `SourceLabel_JoinsPlatform`: «Platinos · PlayStation».
  - `CountLabel_ZeroTotal`: «Sin juegos todavía».
  - `SkippedMessage_Singular` y `SkippedMessage_Plural`.
  - `UsesDarkText_ForDefaultPalette`: los cinco colores por defecto → `true`; `#1E1B2E` → `false`.
  - `Create_AppearsFirstInGallery`.
  - `Import_InvalidFile_ReportsSpanishMessage`.
  - `Navigator_TierListEditorBelongsToTierListsSection`.
- [ ] **Step 2:** `dotnet test apps/windows/Logros.slnx -p:Platform=x64 --filter TierList` → FAIL.
- [ ] **Step 3:** Implementa la lógica, la navegación, la galería y el diálogo, tal como describe el
  spec (sección Windows). En el diálogo, al elegir «Platinos» la plataforma se fija en PlayStation y se
  deshabilita. Importar y exportar usan `FileOpenPicker` y `FileSavePicker` con `.tierlist.json`; la
  ventana se inicializa con el HWND, como en los pickers que ya existen, si los hay. Al pulsar una
  tarjeta se navega a `Dest.TierListEditor(id)`; hasta la Task 5, esa página puede ser un marcador con
  el nombre de la lista.
- [ ] **Step 4:** Tests → PASS. Build de la app con 0 advertencias.
- [ ] **Step 5:** Commit: `feat(windows): sección de tier lists con galería e importar/exportar`.

### Task 5: Windows — editor con arrastrar y soltar, niveles y añadir juego

**Files:**
- Create:
  - `apps/windows/src/Logros.Presentation/TierLists/TierListEditorViewModel.cs`;
  - `apps/windows/src/Logros.Presentation/TierLists/TierDrop.cs`: el cálculo puro del índice donde
    se suelta;
  - `apps/windows/src/Logros.App/Views/TierListEditorPage.xaml(.cs)`;
  - `apps/windows/src/Logros.App/Views/TierEditorDialog.xaml(.cs)`;
  - `apps/windows/src/Logros.App/Views/TierListAddGameDialog.xaml(.cs)`.
- Test: `TierListEditorViewModelTests.cs` y `TierDropTests.cs`.

**Interfaces:**
- Consumes: la Task 4 (`TierListTexts`, la navegación) y la FFI de la Task 3.
- Produces:
  - `TierListEditorViewModel(long id, …)`:
    - `Tiers`: filas con `Id`, `Name`, `Color`, `UsesDarkText` y `Games`;
    - `Unranked`, `UnrankedFilter` (filtra por título sin distinguir mayúsculas ni acentos) y `Title`;
    - `Task MoveAsync(GameKey key, long? tierId, int index)`, con actualización optimista y recarga
      cuando llega `DataTopic.TierLists`;
    - `Task RemoveAsync(GameKey key)` y `Task AddAsync(GameKey key)`;
    - `Task SaveTiersAsync(IReadOnlyList<TierDraft> tiers)`;
    - `TierListView? CurrentView`: el último `TierListView` leído, que la Task 6 usa para la imagen.
  - `static int TierDrop.IndexFor(IReadOnlyList<Rect> itemBounds, Point pointer, bool sameRow, int draggedIndex)`:
    el índice de inserción en una fila que se ajusta al ancho. Si se suelta en la misma fila después
    de su posición actual, el índice tiene en cuenta que el juego arrastrado sale de la fila.

- [ ] **Step 1: Pruebas que fallan:**
  - `MoveAsync_MovesBetweenTiers`.
  - `MoveAsync_ToNullReturnsToUnranked`.
  - `UnrankedFilter_IgnoresCaseAndAccents`: «pokemon» encuentra «Pokémon».
  - `SaveTiers_DeletingTierSendsGamesToUnranked`.
  - `IndexFor_EmptyRowIsZero`.
  - `IndexFor_RightHalfOfItemInsertsAfter`.
  - `IndexFor_SecondLineOfWrappedRow`.
  - `IndexFor_SameRowAfterOwnPositionCompensates`.
- [ ] **Step 2:** Tests → FAIL.
- [ ] **Step 3:** Implementa la página según el spec.
  - **Arrastre:** usa `CanDragItems`, `DragItemsStarting` y `AllowDrop`/`Drop` en cada fila y en la
    bandeja, con el `GameKey` en el `DataPackage`. Mientras se arrastra, muestra un indicador de
    inserción.
  - **Menú contextual de cada portada:** «Mover a ▸ (niveles) / Sin clasificar», «Quitar de la lista»
    y «Abrir ficha» (`Dest.GameDetail`).
  - **Barra de acciones:** «Editar niveles», «Añadir juego», «Exportar archivo», «Editar lista» y
    «Eliminar». La acción «Compartir imagen» llega en la Task 6.
  - **Editar niveles:** paleta de 12 colores más un campo hexadecimal libre. Al borrar un nivel con
    juegos, muestra el aviso «Los juegos de este nivel volverán a Sin clasificar.»
  - **Portadas:** se muestran con `CoverImage` y el `CompletionSeal` pequeño si `completed`, y el
    título va en un tooltip.
- [ ] **Step 4:** Tests → PASS. Build con 0 advertencias. Comprueba a mano que arrastrar funciona
  entre dos filas, dentro de una fila y desde y hacia la bandeja. Mira también el tema claro y el
  oscuro.
- [ ] **Step 5:** Commit: `feat(windows): editor de tier lists con arrastrar y soltar`.

### Task 6: Windows — compartir como imagen

**Files:**
- Create: `apps/windows/src/Logros.App/Controls/TierListImage.xaml(.cs)`, el control de render.
- Create: `apps/windows/src/Logros.App/Views/TierListImageExporter.cs`.
- Modify: `TierListEditorPage`, para añadir la acción «Compartir imagen», con «Guardar PNG…» y
  «Copiar imagen».
- Test: `apps/windows/tests/Logros.Presentation.Tests/TierListImageLayoutTests.cs`, solo si sacas a
  `Logros.Presentation` la maquetación pura (portadas por fila según el ancho).

**Interfaces:**
- Consumes: `TierListEditorViewModel.CurrentView` (Task 5).
- Produces:
  - `static Task<byte[]> TierListImageExporter.RenderPngAsync(TierListView view, XamlRoot root)`:
    devuelve los bytes del PNG.
  - El control se monta fuera de la vista, con 1200 px de ancho. Antes de llamar a
    `RenderTargetBitmap`, espera a que todas las portadas hayan cargado o fallado (con un límite de
    10 s). Si una portada falla, deja el título del juego sobre un fondo neutro.

- [ ] **Step 1:** Si extraes la maquetación, escribe primero la prueba
  `CoversPerRow_At1200WithLabelColumn`, que da el número de portadas por fila a 1200 px.
- [ ] **Step 2:** Implementa el render: título, filas con la etiqueta de color, todas las portadas y el
  pie «CrossScore · {fecha dd/MM/yyyy}». No incluye Sin clasificar. Escribe el PNG con
  `BitmapEncoder`. «Guardar PNG…» usa `FileSavePicker` con el nombre de la lista como nombre de archivo
  propuesto. «Copiar imagen» usa `Clipboard.SetContent` con un `RandomAccessStreamReference`.
- [ ] **Step 3:** Build con 0 advertencias y tests → PASS. Comprobación manual: con una lista de 30
  juegos, abre la vista recién arrancada la app y pulsa «Guardar PNG…» al momento. El PNG tiene todas
  las portadas y ningún hueco gris, y mide lo mismo con la ventana maximizada que estrecha.
- [ ] **Step 4:** Commit: `feat(windows): compartir tier list como imagen`.

### Task 7: Android — repositorio, sección, galería, crear/editar e importar/exportar

**Files:**
- Create: `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/repo/TierListRepository.kt`
  (interfaz y modelos Kotlin, como `AchievementRepository.kt`).
- Modify:
  - `apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/RustCore.kt`, para exponer
    `val tierLists: TierListRepository`;
  - `Mappers.kt`, con el mapeo FFI ↔ Kotlin.
- Create:
  - `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/tierlists/TierListTexts.kt`;
  - `TierListsViewModel.kt`, `TierListsScreen.kt` y `TierListFormSheet.kt`;
  - `apps/android/shared/ui/src/androidMain/kotlin/dev/logros/ui/tierlists/TierListFiles.kt`:
    `CreateDocument`/`OpenDocument`.
- Modify (navegación y registro):
  - `nav/Navigator.kt`: `Dest.TierLists`, `Dest.TierListEditor(id: Long)` y `Section.TierLists`;
  - `shell/Sidebar.kt` y `shell/Sections.kt`;
  - `AppRoot.kt`;
  - `di/SharedModule.kt`.
- Test:
  - `core-bindings/src/desktopTest/.../RustCoreTest.kt`, con el caso de tier lists;
  - `shared/ui/src/desktopTest/kotlin/dev/logros/ui/tierlists/TierListTextsTest.kt` y
    `TierListsViewModelTest.kt`;
  - `shell/AppNavigationTest.kt`, ampliado.

**Interfaces:**
- Consumes: la FFI de la Task 3.
- Produces:
  - `interface TierListRepository`:
    - `fun observeLists(): Flow<List<TierListSummary>>`;
    - `fun observeList(id: Long): Flow<TierListView?>`;
    - `suspend fun create(name: String, source: TierListSource): Long`;
    - `suspend fun update(id: Long, name: String, source: TierListSource)`;
    - `suspend fun delete(id: Long)`;
    - `suspend fun setTiers(id: Long, tiers: List<TierDraft>)`;
    - `suspend fun place(id: Long, key: GameKey, tierId: Long?, index: Int)`;
    - `suspend fun add(id: Long, key: GameKey)` y `suspend fun remove(id: Long, key: GameKey)`;
    - `suspend fun export(id: Long): String`;
    - `suspend fun import(json: String): TierListImport`.
  - `observe…` usan `live.observe(DataTopic.TIER_LISTS, DataTopic.GAMES, DataTopic.ACHIEVEMENTS)`.
    Los modelos Kotlin reflejan los de la FFI, con `GameKey` y `Game` del modelo Kotlin.
  - `object TierListTexts`: las mismas funciones y textos que la versión de Windows (Task 4).
  - `TierListsViewModel`: `state: StateFlow<TierListsState>` (con `items` e `isEmpty`) y las acciones
    `create`, `update`, `delete`, `export` e `import`. `InvalidInput` se convierte en un mensaje de UI.

- [ ] **Step 1: Pruebas que fallan:**
  - Las de textos, iguales a las de la Task 4: `sourceLabelOmitsPlatformWhenAll`,
    `sourceLabelJoinsPlatform`, `countLabelZeroTotal`, `skippedMessageSingularAndPlural` y
    `usesDarkTextForDefaultPalette`.
  - `createdListAppearsFirst`.
  - `importInvalidFileReportsSpanishMessage`.
  - `tierListEditorBelongsToTierListsSection`.
  - `RustCoreTest`, con el caso `tierListsRoundTripThroughRepository`.
- [ ] **Step 2:** `.\gradlew.bat :core-bindings:desktopTest :shared:ui:desktopTest --console=plain` → FAIL.
- [ ] **Step 3:** Implementa el repositorio, la navegación, la galería y la hoja de crear y editar.
  En la hoja, «Platinos» fija la plataforma en PlayStation. Importar y exportar usan los contratos de
  documentos del sistema con el tipo MIME `application/json` y el nombre propuesto
  `{nombre}.tierlist.json`. El editor puede ser un marcador hasta la Task 8.
- [ ] **Step 4:** Tests → PASS y `:androidApp:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit: `feat(android): sección de tier lists con galería e importar/exportar`.

### Task 8: Android — editor con arrastre entre filas, «Mover a…», niveles y añadir juego

**Files:**
- Create:
  - `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/tierlists/TierListEditorViewModel.kt`;
  - `TierListEditorScreen.kt`;
  - `TierDrag.kt`: el estado de arrastre entre varios contenedores, generalizando `BacklogDrag.kt`
    sin cambiar este;
  - `TierMoveSheet.kt`, `TierEditorSheet.kt` y `TierListAddGameSheet.kt`.
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/tierlists/TierListEditorViewModelTest.kt` y
  `TierDragTest.kt`.

**Interfaces:**
- Consumes: el `TierListRepository` y `TierListTexts` de la Task 7.
- Produces:
  - `TierListEditorViewModel(id: Long, …)`:
    - `state: StateFlow<TierListEditorState>`, con `title`, `tiers` (cada uno con `id`, `name`,
      `color`, `usesDarkText` y `games`), `unranked`, `unrankedFilter` y `view: TierListView?` para la
      imagen;
    - `move(key, tierId: Long?, index: Int)`, `remove(key)`, `add(key)`, `saveTiers(List<TierDraft>)` y
      `setUnrankedFilter(String)`.
  - `class TierDragState`:
    - `fun start(key: GameKey, from: TierSlot, pointer: Offset)`, `fun moveTo(pointer: Offset)`,
      `fun drop(): TierDropResult?` y `fun cancel()`;
    - registro de las cajas de cada contenedor y de cada elemento:
      `fun registerContainer(slot: TierSlot, bounds: Rect)` y
      `fun registerItem(slot: TierSlot, index: Int, bounds: Rect)`;
    - `sealed interface TierSlot { data class Tier(val id: Long) ; data object Unranked }`;
    - `data class TierDropResult(val key: GameKey, val target: TierSlot, val index: Int)`.

- [ ] **Step 1: Pruebas que fallan:**
  - `moveBetweenTiers` y `moveToUnranked`.
  - `unrankedFilterIgnoresCaseAndAccents`.
  - `saveTiersDeletingTierSendsGamesToUnranked`.
  - `dropOnEmptyTierGivesIndexZero`.
  - `dropRightHalfInsertsAfter`.
  - `dropOnSecondLineOfWrappedGrid`.
  - `dropOutsideAnyContainerReturnsNull`.
  - `sameRowAfterOwnPositionCompensates`.
- [ ] **Step 2:** Tests → FAIL.
- [ ] **Step 3:** Implementa la pantalla.
  - Los niveles van como filas de cuadrícula que se ajustan, con la etiqueta de color a la izquierda,
    y Sin clasificar en una bandeja inferior desplegable con buscador.
  - La pulsación larga inicia el arrastre (`detectDragGesturesAfterLongPress`), con la portada
    flotando bajo el dedo y un indicador de inserción.
  - Si el dedo se acerca a los bordes de la lista vertical durante el arrastre, la lista hace scroll
    sola.
  - Un toque abre `TierMoveSheet`: botones grandes con el color de cada nivel, «Sin clasificar»,
    «Quitar de la lista» y «Abrir ficha».
  - `TierEditorSheet` tiene la misma paleta de 12 colores que Windows, con subir, bajar y borrar, y el
    aviso al borrar un nivel con juegos.
  - Portadas con el sello de completado pequeño.
- [ ] **Step 4:** Tests → PASS y `assembleDebug` → BUILD SUCCESSFUL. Prueba manual en el emulador o en
  el teléfono: arrastrar entre filas con scroll y usar «Mover a…».
- [ ] **Step 5:** Commit: `feat(android): editor de tier lists con arrastre y menú «Mover a»`.

### Task 9: Android — compartir como imagen

**Files:**
- Create: `apps/android/shared/ui/src/androidMain/kotlin/dev/logros/ui/tierlists/TierListImage.kt`,
  que dibuja en un `Bitmap`.
- Create: `apps/android/shared/ui/src/androidMain/kotlin/dev/logros/ui/tierlists/TierListSharing.kt`,
  que comparte con `ACTION_SEND` y `FileProvider` y guarda en la galería con `MediaStore`.
- Create: `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/tierlists/TierListImageLayout.kt`,
  con la maquetación pura.
- Modify: `TierListEditorScreen.kt`, para añadir la acción «Compartir imagen». Si hace falta, añade
  también la ruta del `FileProvider` en `androidApp/src/main/res/xml`, reutilizando la del envío de
  registros si existe.
- Test: `shared/ui/src/desktopTest/kotlin/dev/logros/ui/tierlists/TierListImageLayoutTest.kt`.

**Interfaces:**
- Consumes: `TierListEditorState.view` (Task 8) y las portadas de `GameArtRepository.observeArt()`.
- Produces:
  - `fun tierListImageLayout(view: TierListView, widthPx: Int = 1200): TierListImageLayout`, que
    devuelve las cajas del título, de cada etiqueta y de cada portada y la altura total.
  - `suspend fun renderTierListImage(context, view, covers: Map<GameKey, String?>): Bitmap`: descarga
    o lee de la caché todas las portadas antes de dibujar, con un límite de 10 s. Si una falla, dibuja
    el título sobre un fondo neutro.

- [ ] **Step 1: Pruebas que fallan:**
  - `layoutWrapsCoversAt1200`.
  - `emptyTierStillGetsARow`.
  - `heightGrowsWithRows`.
  - `unrankedIsNotIncluded`.
- [ ] **Step 2:** Tests → FAIL.
- [ ] **Step 3:** Implementa el render con el mismo diseño que Windows: título, filas, todas las
  portadas y el pie «CrossScore · {fecha dd/MM/yyyy}». Hay dos acciones: compartir (chooser del
  sistema) y «Guardar en la galería». Para dibujar, sigue el estilo de `WidgetCanvas.kt` y
  `WidgetImages.kt` si ya resuelven la carga de imágenes a `Bitmap`.
- [ ] **Step 4:** Tests → PASS y `assembleDebug` → BUILD SUCCESSFUL. Comprobación manual: compartir
  por WhatsApp una lista de 30 juegos. La imagen sale completa y sin huecos.
- [ ] **Step 5:** Commit: `feat(android): compartir tier list como imagen`.
