# Cambiar la ficha de IGDB también rehace portada y banner

Diseño corto (cambio pequeño). Aprobado en conversación el 2026-12-15.

## Por qué

La portada y el banner del detalle salen de SteamGridDB, que fuera de Steam busca **por el título del juego**.
PSN entrega títulos traducidos («La ascensión del Ronin») y SteamGridDB devuelve otro juego («La Fuga»).
Hoy «Cambiar ficha de IGDB» solo guarda los metadatos de IGDB: el arte equivocado sigue ahí, y
SteamGridDB va antes que IGDB en la portada y en el banner.

Se quiere **un único gesto**: al elegir la ficha correcta de IGDB, la app vuelve a buscar la mejor
portada y banner en SteamGridDB con el nombre de esa ficha.

## Objetivos

- Al guardar una ficha manual de IGDB, buscar de inmediato el arte de SteamGridDB con `IgdbGame.Name`
  y reemplazar el arte guardado del juego.
- Recordar ese título de búsqueda: los reintentos automáticos (no encontrado → 30 días; fallo → 1 día)
  lo usan en lugar del título de la plataforma.
- Si SteamGridDB no encuentra nada con el nombre nuevo, el arte equivocado se borra igualmente
  (la portada cae a la de la plataforma o la de IGDB, según el orden actual).

## No objetivos

- Selector de juego o de imagen de SteamGridDB (descartado: se prefiere lo más simple).
- Cambiar el orden de prioridad de portada/banner en la UI.
- Usar el nombre de los emparejamientos **automáticos** de IGDB para el arte.
- Android.

## Enfoques

- **A. Título de búsqueda junto al arte, en el núcleo (elegido).** Columna nueva `search_title` en
  `game_art` (migración v8 → v9) y una operación del núcleo que rehace el arte de un juego con ese título.
  Todo vive donde ya vive SteamGridDB; cuesta una migración pequeña.
- B. Título como ajuste suelto (`app_setting`), como la preferencia «manual». Sin migración, pero la
  sincronización de arte dependería de claves de ajustes armadas a mano. Descartado por frágil.
- C. Hacerlo solo en Windows. Duplicaría cliente y clave de SteamGridDB en C#. Descartado.

## Diseño

**Store (`core/crates/store`)**

- Migración a `SCHEMA_VERSION = 9`: `ALTER TABLE game_art ADD COLUMN search_title TEXT;` y la columna
  en `CREATE_SCHEMA_SQL`.
- `save_art_found` / `save_art_not_found` / `save_art_failed` dejan de usar `INSERT OR REPLACE` sin más:
  conservan el `search_title` existente (upsert que no toca la columna).
- `games_needing_art` devuelve `title = COALESCE(a.search_title, g.title)`: el `ArtSource` no cambia.
- Operación nueva para fijar el título de búsqueda de un juego y dejarlo pendiente de arte
  (crea la fila si no existe).

**Sync / FFI**

- Operación nueva del núcleo, p. ej. `refresh_game_art(key, search_title, cancel)`: guarda el título
  **borrando el arte anterior y dejando el juego pendiente**, ejecuta `ArtSource::find` sobre el juego
  con ese título y guarda encontrado / no encontrado. Errores de red, límite o clave inválida se
  devuelven al llamador; el juego queda pendiente y la próxima sincronización lo reintenta con el
  título nuevo. `Unauthorized` guarda `ArtStatus::InvalidKey` como hace la fase de arte.
- Sin SteamGridDB configurado: guarda el título y termina sin error (lo usará la próxima sincronización).
- Steam sigue buscando primero por app id; el título solo entra si eso falla (comportamiento actual).

**Windows**

- `AlVincularIgdb` → tras `SaveManualMatchAsync`, llama a la operación nueva con `coincidencia.Name`.
  Mientras busca muestra «Buscando portada y banner…»; si falla, «No se pudo actualizar la portada.»
  sin deshacer la ficha.
- El banner personalizado (`windows.banner.*`) se respeta: no se toca.
- La UI ya escucha `DataTopic.GameArt`, así que portada y banner se refrescan solos.

## Queda al criterio de quien implemente

- Nombres exactos de funciones FFI y del método del motor.
- Si la búsqueda inmediata reutiliza el bloqueo del motor o corre fuera de él (un solo juego; una
  carrera con la fase de arte es inocua).
- Pruebas: store (migración, conservación de `search_title`, `COALESCE`), motor/FFI con el
  `FakeArtSource` existente, y la parte de Windows que sea comprobable en `Logros.Presentation`.
