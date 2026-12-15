# Juegos prestados de Steam (Familia) — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que la lista de Steam incluya, sin configurar nada, los juegos que el usuario no posee pero en los que tiene logros (prestados por la Familia de Steam o jugados en otra biblioteca), y los que jugó en las últimas 2 semanas aunque no sean suyos.

**Architecture:** todo vive en el conector de Steam del core Rust. `fetch_games` suma a la biblioteca propia (1) los juegos de `GetRecentlyPlayedGames` que no están en ella y (2) los «prestados»: candidatos sacados de las bibliotecas públicas de los amigos (`GetFriendList` + `GetOwnedGames` de cada amigo) y confirmados en lote con `IPlayerService/GetTopAchievementsForGames` (≥ 1 logro desbloqueado). Recorrer los amigos cuesta ~30 s, así que se hace como mucho cada 24 h; la lista de prestados encontrados se guarda en un secreto JSON (como `psn.titleMap`) y entre recorridos solo se reconsulta esa lista (1 llamada por cada 100 juegos).

**Tech Stack:** Rust (crates `logros-connector-steam`, `logros-app`), `serde_json`, pruebas con `logros_http::testing::{MockTransport, MockReply, fixture, ManualClock}`.

**Spec:** este documento (decisión del 2026-12-14 con el dueño: «solo 1 y 2, me gusta que todo sea automatizado»). Diagnóstico: `GetOwnedGames` no devuelve los juegos prestados de la Familia; `GetPlayerAchievements` y `GetTopAchievementsForGames` sí leen sus logros con la clave de API; `IFamilyGroupsService` responde 401 con clave de API.

## Global Constraints

- Código, comentarios, mensajes de commit y documentación en español; commits **sin** líneas `Co-Authored-By`; nada de `push`.
- No cambia la interfaz de usuario ni la FFI (`crates/ffi` solo actualiza su fábrica falsa de pruebas).
- Nunca registrar ni incluir en errores la clave de API ni los SteamID de los amigos.
- Endpoints (todos con la clave en la cabecera `x-webapi-key`, como el resto de `SteamApi`):
  - `ISteamUser/GetFriendList/v1/?steamid=<id>&relationship=friend` → `friendslist.friends[].steamid`.
  - `IPlayerService/GetOwnedGames/v1/?steamid=<amigo>&include_appinfo=1&include_played_free_games=1` → igual que el propio; se usa `has_community_visible_stats` (bool o 0/1) para descartar juegos sin logros.
  - `IPlayerService/GetTopAchievementsForGames/v1/?steamid=<id>&max_achievements=10000&appids[0]=…&appids[1]=…` → `response.games[]`: `appid`, `total_achievements`, `achievements[]` (solo los **desbloqueados** por el usuario; ausente si ninguno). Lotes de **100** appids. Un perfil privado responde `{"response":{}}`.
- Intervalo entre recorridos de amigos: **24 h** (`86_400_000` ms).
- Secreto nuevo: `steam.borrowed`.

## Review Focus

- **Amigo con perfil privado o que falla** (`GetOwnedGames` → `Unauthorized`, red, 500): se salta ese amigo; el resto del recorrido sigue y Steam no termina en error. *(Prueba en Task 2.)*
- **Fallo de `GetFriendList` o de un lote de `GetTopAchievementsForGames`:** la sincronización de Steam sigue con biblioteca propia + recientes (+ prestados ya guardados sin contadores nuevos); la caché no se pisa ni se marca como recorrida. *(Prueba en Task 2.)*
- **Juego prestado que luego el usuario compra:** sale una sola vez (el propio gana) y se quita de la caché. *(Prueba en Task 2.)*
- **Otra cuenta de Steam vinculada después:** la caché de la cuenta anterior no se usa (guarda el `steam_id`) y desvincular Steam borra `steam.borrowed`. *(Pruebas en Tasks 2 y 3.)*
- **Vinculación:** `link_steam` no debe recorrer amigos (sería lento); usa el conector sin almacén. *(Prueba en Task 3.)*

---

### Task 1: API de Steam y almacén de prestados

**Files:**
- Modify: `core/crates/connectors/steam/src/api.rs`
- Create: `core/crates/connectors/steam/src/borrowed.rs`
- Modify: `core/crates/connectors/steam/src/lib.rs`, `core/crates/connectors/steam/Cargo.toml` (añadir `serde_json` si hace falta para pruebas del almacén; `serde` ya está)
- Create fixtures: `core/fixtures/steam/friend_list.json`, `core/fixtures/steam/friend_owned_games.json`, `core/fixtures/steam/top_achievements.json`, `core/fixtures/steam/recently_played_borrowed.json`
- Test: `core/crates/connectors/steam/tests/borrowed_api.rs`

**Interfaces:**
- Produces (en `api.rs`, `pub(super)` como el resto):
  - `SteamRecentGameDto` con campos públicos `appid: Option<i64>`, `name: Option<String>`, `playtime_forever: Option<i64>`, `img_icon_url: Option<String>` además de `playtime_2weeks` (hoy `appid`/`name` son privados con `_`; `mapper.rs` sigue usando `playtime_2weeks`).
  - `SteamOwnedGameDto.has_community_visible_stats: Option<bool>` (acepta `true/false` y `0/1`).
  - `SteamApi::friend_ids(&self, steam_id: &str) -> Result<Vec<String>, ConnectorError>` (`401/403` → `private_profile()`; lista vacía si no hay `friendslist`).
  - `SteamApi::owned_games(&self, steam_id)` se reutiliza tal cual para los amigos.
  - `SteamApi::top_achievements(&self, steam_id: &str, app_ids: &[i64]) -> Result<HashMap<i64, BorrowedProgress>, ConnectorError>`: parte `app_ids` en lotes de 100, una petición por lote; solo entran al mapa los juegos con `total_achievements > 0`.
- Produces (en `borrowed.rs`, re-exportado desde `lib.rs`):
  ```rust
  #[derive(Debug, Clone, Copy, PartialEq, Eq)]
  pub struct BorrowedProgress { pub earned: i32, pub total: i32 }

  #[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
  pub struct BorrowedGame { pub app_id: i64, pub name: Option<String>, pub icon_hash: Option<String> }

  #[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
  pub struct BorrowedCache { pub steam_id: String, pub scanned_at_ms: Option<i64>, pub games: Vec<BorrowedGame> }

  #[async_trait]
  pub trait SteamBorrowedStore: Send + Sync {
      async fn load(&self) -> Option<BorrowedCache>;
      async fn save(&self, cache: BorrowedCache);
  }

  #[derive(Default)]
  pub struct MemorySteamBorrowedStore { /* Mutex<Option<BorrowedCache>> */ }
  impl MemorySteamBorrowedStore { pub fn new(initial: Option<BorrowedCache>) -> Self; pub fn current(&self) -> Option<BorrowedCache>; }
  ```
  `BorrowedProgress` vive en `borrowed.rs` y `api.rs` lo importa.

- [ ] **Step 1: Fixtures.** `friend_list.json` con 2 amigos (`"76561190000000001"`, `"76561190000000002"`). `friend_owned_games.json` con 4 juegos: `359870` «FINAL FANTASY X/X-2 HD Remaster» (`has_community_visible_stats: true`), `4108000` «Machine Party» (`true`), `620` «Portal 2» (`true`, ya está en `owned_games.json` propio), `10` «Counter-Strike» (`has_community_visible_stats` ausente). `top_achievements.json`: `359870` con `total_achievements: 69` y 34 entradas en `achievements`, `4108000` con `total_achievements: 15` y **sin** `achievements`, `10` sin `total_achievements`. `recently_played_borrowed.json`: `4108000` «Machine Party», `playtime_forever: 127`, `playtime_2weeks: 127`, `img_icon_url: "abc"`. Revisa `recently_played.json` y `owned_games.json` actuales para no romper `tests/profile.rs` ni `tests/games.rs`.

- [ ] **Step 2: Pruebas que fallan** en `tests/borrowed_api.rs`. Como `SteamApi` es `pub(super)`, prueba a través de un módulo `#[cfg(test)]` dentro de `api.rs` si no es accesible desde `tests/`; usa el mismo patrón `MockTransport` de `tests/games.rs`:
  - `friend_ids_lee_la_lista`: devuelve los 2 SteamID y la URL lleva `relationship=friend`.
  - `top_achievements_cuenta_desbloqueados`: con `[359870, 4108000, 10]` → `{359870: (34, 69), 4108000: (0, 15)}`; `10` no aparece; la URL lleva `max_achievements=10000`, `appids[0]=359870`, `appids[2]=10`.
  - `top_achievements_parte_en_lotes_de_100`: 250 appids → 3 peticiones; la tercera lleva `appids[0]=<id 201>` y `appids[49]` como último índice.
  - `top_achievements_sin_respuesta_es_mapa_vacio`: `{"response":{}}` → mapa vacío, sin error.
  - `memory_store_guarda_y_lee` y `cache_ida_y_vuelta_json` (serializa con `serde_json` y vuelve a leer igual).
  - `owned_dto_lee_has_community_visible_stats` acepta `true` y `1` como `Some(true)`, `0` como `Some(false)`.

- [ ] **Step 3: Ejecutar y ver que fallan.** `cargo test -p logros-connector-steam` → FAIL (no existen los métodos y tipos).

- [ ] **Step 4: Implementar** lo de Interfaces. Usa los deserializadores tolerantes ya existentes en `api.rs` (`lenient_i64`, `deserialize_lenient_string`, `deserialize_optional_objects`); para el bool tolerante añade `lenient_bool` junto a ellos.

- [ ] **Step 5: Verificar.** `cargo test -p logros-connector-steam` y `cargo clippy -p logros-connector-steam --all-targets -- -D warnings` → PASS, sin avisos.

- [ ] **Step 6: Commit.** `git commit -m "feat(steam): API de amigos, logros en lote y almacén de juegos prestados"`

### Task 2: `fetch_games` con recientes y prestados

**Files:**
- Modify: `core/crates/connectors/steam/src/connector.rs`, `core/crates/connectors/steam/src/mapper.rs`
- Test: `core/crates/connectors/steam/tests/borrowed_games.rs`; ajustar `tests/games.rs` y `tests/profile.rs` (el helper debe servir `GetRecentlyPlayedGames`, ahora también pedido por `fetch_games`).

**Interfaces:**
- Consumes: todo lo producido en Task 1.
- Produces:
  - `SteamConnector::new(http, steam_id, api_key)` sin cambios: **sin** almacén no recorre amigos (sí suma los recientes no propios).
  - `SteamConnector::with_borrowed(self, store: Arc<dyn SteamBorrowedStore>, clock: Arc<dyn Clock>) -> Self` (`Clock` de `logros_http`).
  - `pub const BORROWED_RESCAN_MS: i64 = 86_400_000;` en `connector.rs`, re-exportada.

**Algoritmo de `fetch_games` (el orden importa):**
1. `owned = api.owned_games(self.steam_id)?` — sus errores se propagan como hoy. `owned_ids` = **todos** los appid propios (jugados o no). Resúmenes propios = filtro actual (`playtime_forever > 0 || rtime_last_played > 0`).
2. `recent = optional(api.recently_played(..))` (`Unauthorized` se propaga; el resto → vacío). `recent_extra` = recientes cuyo appid no está en `owned_ids`.
3. Sin almacén → devolver propios + `recent_extra` (resumen con `playtime_minutes = playtime_forever`, sin `last_played_at`, `earned/total = None`, portada e icono como los propios).
4. Con almacén: `cache = store.load()` descartada si `cache.steam_id != self.steam_id`. Recorrer amigos si no hay caché o `now - scanned_at_ms >= BORROWED_RESCAN_MS`:
   - `friend_ids` falla (cualquier error) → no hay recorrido esta vez; seguir como sin recorrido.
   - Para cada amigo, `owned_games(amigo)`; **cualquier** error → saltar ese amigo. Candidatos = juegos con `has_community_visible_stats == Some(true)` y appid fuera de `owned_ids`, deduplicados, guardando nombre e `img_icon_url`.
   - Sin recorrido → candidatos = `cache.games`.
5. `probe = top_achievements(self.steam_id, candidatos ∪ recent_extra)`. `Unauthorized` se propaga; otro error → devolver propios + `recent_extra` + `cache.games` (no propios) sin contadores y **no** guardar la caché.
6. Prestados = candidatos con `earned ≥ 1` en `probe`, más todo `recent_extra`, más `cache.games` aunque hoy tengan 0 (un juego encontrado no desaparece). Un mismo appid sale una sola vez: toma la duración jugada de `recent_extra` y `earned/total` de `probe`. Resumen: `earned = Some(e)`, `total = Some(t)` si `probe` lo trae (así el motor solo vuelve a pedir el detalle cuando cambian los contadores); si no, `None`.
7. Guardar `BorrowedCache { steam_id, scanned_at_ms: now si hubo recorrido completo, si no el anterior, games: prestados no propios }`.
8. Añadir los títulos de los prestados a `self.titles` (el detalle los usa).

- [ ] **Step 1: Pruebas que fallan** en `tests/borrowed_games.rs` (`ManualClock`, `MemorySteamBorrowedStore`, transport que cuenta peticiones por endpoint y responde según el `steamid` pedido):
  - `sin_almacen_suma_recientes_no_propios`: devuelve los 2 propios de `owned_games.json` + `4108000` con `playtime_minutes == Some(127)`; ninguna petición a `GetFriendList`.
  - `recorre_amigos_y_suma_prestados_con_logros`: almacén vacío → incluye `359870` con `earned == Some(34)`, `total == Some(69)` y título «FINAL FANTASY X/X-2 HD Remaster»; **no** incluye `10` (sin estadísticas) ni repite `620`; `4108000` sale una vez con `playtime_minutes == Some(127)`. La caché guardada tiene `steam_id == STEAM_ID`, `scanned_at_ms == Some(now)` y contiene `359870` y `4108000`.
  - `no_repite_el_recorrido_antes_de_24_h`: con caché de `now - 1h` → 0 peticiones a `GetFriendList` y 1 a `GetTopAchievementsForGames`; `359870` sigue en la lista.
  - `repite_el_recorrido_a_las_24_h`: con caché de `now - BORROWED_RESCAN_MS` → 1 petición a `GetFriendList`.
  - `amigo_privado_se_salta`: el primer amigo responde `owned_games_private.json` → el resultado sigue incluyendo `359870` del segundo.
  - `fallo_de_lista_de_amigos_no_rompe_steam`: `GetFriendList` responde 500 → `Ok`, con los propios + recientes; la caché no queda con `scanned_at_ms` nuevo.
  - `fallo_del_lote_conserva_la_cache`: `GetTopAchievementsForGames` responde 500 con caché previa → `Ok`; la caché guardada es igual a la previa.
  - `juego_comprado_sale_una_vez`: caché con `620` → `620` aparece una sola vez (el propio, `earned == None`) y desaparece de la caché guardada.
  - `cache_de_otra_cuenta_se_ignora`: caché con `steam_id` distinto y `scanned_at_ms` reciente → sí recorre amigos.

- [ ] **Step 2: Ejecutar y ver que fallan.** `cargo test -p logros-connector-steam --test borrowed_games` → FAIL.

- [ ] **Step 3: Implementar** el algoritmo. El resumen de un prestado se construye en `mapper.rs` con una función `borrowed_summary(app_id: i64, name: Option<String>, icon_hash: Option<String>, playtime_minutes: Option<i64>, progress: Option<BorrowedProgress>) -> GameSummary`, que reutiliza `cover_url`/`icon_url`. Ningún `warn!`/error lleva SteamID ni la clave.

- [ ] **Step 4: Verificar.** `cargo test -p logros-connector-steam` (incluidas `games.rs` y `profile.rs`) y `cargo clippy -p logros-connector-steam --all-targets -- -D warnings` → PASS.

- [ ] **Step 5: Commit.** `git commit -m "feat(steam): incluye juegos prestados y recientes que no son tuyos"`

### Task 3: Conexión en la app (secreto, fábrica, vincular y desvincular)

**Files:**
- Modify: `core/crates/app/src/secrets.rs`, `core/crates/app/src/factory.rs`, `core/crates/app/src/sources.rs`, `core/crates/app/src/link.rs`, `core/crates/app/src/lib.rs` (re-export si aplica)
- Modify: `core/crates/app/tests/common/mod.rs`, `core/crates/ffi/tests/common/mod.rs` (fábricas falsas)
- Test: `core/crates/app/tests/sources.rs`, la prueba de desvinculación existente en `core/crates/app/tests/`

**Interfaces:**
- Consumes: `SteamBorrowedStore`, `BorrowedCache`, `SteamConnector::with_borrowed` (Tasks 1–2).
- Produces:
  - `secret_keys::STEAM_BORROWED = "steam.borrowed"`.
  - `pub struct SecretSteamBorrowed(pub Arc<dyn SecretStore>)` que implementa `SteamBorrowedStore` como `SecretPsnTitleMap` (JSON; ilegible → `None`; fallo al guardar → `tracing::warn!` sin datos).
  - `ConnectorFactory::steam(&self, steam_id: &str, api_key: &str, borrowed: Option<Arc<dyn SteamBorrowedStore>>) -> Arc<dyn PlatformConnector>`; `HttpConnectorFactory` llama `.with_borrowed(store, Arc::clone(&self.clock))` cuando es `Some`.

- [ ] **Step 1: Pruebas que fallan.**
  - En `tests/sources.rs`: las fuentes construyen Steam con `borrowed` `Some` (la fábrica falsa registra un `bool` en `BuiltCall::Steam { …, borrowed: bool }`).
  - Prueba de vinculación de Steam: `link_steam` llama a la fábrica con `borrowed == false`.
  - Prueba de desvinculación de Steam: tras `unlink(Platform::Steam)`, `steam.borrowed` ya no está en el `MemorySecretStore`.
  - `secret_steam_borrowed_ida_y_vuelta` y `secret_steam_borrowed_ilegible_es_none` en `secrets.rs` (`#[cfg(test)]`) o en `tests/`.
- [ ] **Step 2: Ejecutar y ver que fallan.** `cargo test -p logros-app` → FAIL.
- [ ] **Step 3: Implementar.** `sources.rs` pasa `Some(Arc::new(SecretSteamBorrowed(Arc::clone(&self.secrets))))`; `link.rs` pasa `None` y añade `STEAM_BORROWED` a `platform_secret_keys(Platform::Steam)`; actualizar ambas fábricas falsas.
- [ ] **Step 4: Verificar el workspace.** Desde `core/`: `cargo test --workspace` y `cargo clippy --workspace --all-targets -- -D warnings` → PASS. `cargo fmt --all -- --check` → sin cambios.
- [ ] **Step 5: Commit.** `git commit -m "feat(app): guarda los juegos prestados de Steam y los borra al desvincular"`
