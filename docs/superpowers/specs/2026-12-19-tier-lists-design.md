# Tier lists de juegos

Diseño completo (proyecto). Decidido en conversación el 2026-12-19. El dueño delegó el cómo
(«confío en tus recomendaciones»): lo marcado como **decisión propia** lo eligió el controlador.

## Por qué

El dueño quiere valorar los juegos que más le gustan con tier lists al estilo TierMaker, creadas a su
gusto. Por ejemplo: sus platinos, sus juegos al 100 %, todo lo que ha jugado o los juegos de una
plataforma. Las quiere en las dos apps (Windows y Android) y quiere poder compartirlas como imagen.

## Objetivos

- Una sección nueva, **Tier lists**, en Windows y en Android, con todas las listas que el usuario cree.
- Cada lista tiene un **origen**, un filtro que recuerda: jugados, completados al 100 % o platinos,
  todo ello con plataforma opcional. Los juegos que cumplen el filtro y aún no tienen nivel aparecen en
  **Sin clasificar**. Un platino nuevo aparece ahí solo, sin hacer nada.
- Niveles personalizables. Por defecto son S, A, B, C y D. Se puede cambiar su nombre y su color,
  añadir y quitar niveles y cambiar su orden.
- Mover juegos entre niveles y dentro de un nivel: arrastrando en las dos apps, y en Android además
  con un menú «Mover a…» al tocar el juego.
- Añadir a mano cualquier juego de la biblioteca aunque no cumpla el filtro, y quitar juegos de la
  lista para que no vuelvan a aparecer.
- **Exportar e importar** una lista como archivo, para llevarla de un dispositivo a otro.
- **Compartir como imagen**: un PNG con el título, las filas de colores y las portadas.

## No objetivos

- Sincronización entre dispositivos. Cada dispositivo guarda sus propias listas. Se descartó porque
  exige un servicio en la nube que no existe.
- Listas de cosas que no son juegos de la biblioteca: logros, juegos del backlog de IGDB o juegos
  inventados con una imagen subida.
- Plantillas públicas o una comunidad al estilo TierMaker.
- Mostrar el nivel de un juego en otras pantallas, como la ficha o la biblioteca.

## Anti-objetivos

- Que una valoración se pierda sola. Si un juego clasificado deja de cumplir el filtro (por ejemplo,
  sale un DLC y el 100 % baja), **se queda en su nivel**.
- Que se vea genérico. La sección usa el tema y el vidrio oscuro de la app; los colores de los
  niveles son del usuario.
- Que importar pise datos. Importar siempre crea una lista nueva.

## Restricciones

- La lógica y los datos van en el core en Rust. Las dos apps usan los mismos tipos de UniFFI 0.32.
- El esquema SQLite pasa de la versión 11 a la 12 con una migración nueva en
  `core/crates/store/src/schema.rs`.
- No hay ningún arrastre entre contenedores en ninguna de las dos apps. Solo existe el reordenado
  dentro de una lista del Backlog, en `BacklogPage.xaml` y en `BacklogDrag.kt`.
- Tampoco hay ninguna exportación de imágenes. Lo más parecido es `WidgetCanvas.kt` en Android, que
  dibuja en un `Bitmap`.
- Los commits van en español, sin `Co-Authored-By` y sin push.

## Enfoques

- **A. Tablas propias en el core y la UI nativa en cada app (elegido).** Hay un solo modelo y una sola
  lógica: el reparto entre niveles y Sin clasificar, el filtro y el formato del archivo. Así el archivo
  de Windows se importa en Android sin problemas y la lógica se prueba en Rust una sola vez. Cuesta
  una migración y una API de FFI nueva.
- B. Un JSON en `app_setting` por app, como el Backlog. No necesita migración, pero duplica la lógica
  en C# y en Kotlin, y el Backlog ya demuestra que acaban con claves y formatos distintos. Eso rompe
  exportar e importar entre dispositivos. Descartado.
- C. Generar la imagen en el core, dibujando en Rust. Haría falta un rasterizador y descargar las
  portadas dentro del core, cuando las apps ya tienen las portadas en caché. Descartado: cada app
  dibuja la imagen con sus propias herramientas.

## Diseño

### Modelo (store, esquema v12)

```sql
CREATE TABLE tier_list (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    source_kind TEXT NOT NULL,        -- 'PLAYED' | 'COMPLETED' | 'PLATINUM' | 'MANUAL'
    source_platform TEXT,             -- NULL = todas; si no, una plataforma del modelo
    position INTEGER NOT NULL,        -- orden en la galería
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);
CREATE TABLE tier_list_tier (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    list_id INTEGER NOT NULL REFERENCES tier_list(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    color TEXT NOT NULL,              -- '#RRGGBB'
    position INTEGER NOT NULL
);
CREATE TABLE tier_list_entry (
    list_id INTEGER NOT NULL REFERENCES tier_list(id) ON DELETE CASCADE,
    platform TEXT NOT NULL,
    external_id TEXT NOT NULL,
    tier_id INTEGER REFERENCES tier_list_tier(id) ON DELETE SET NULL,  -- NULL = sin nivel
    position INTEGER NOT NULL DEFAULT 0,
    manual INTEGER NOT NULL DEFAULT 0,   -- añadido a mano: está en la lista aunque no cumpla el filtro
    excluded INTEGER NOT NULL DEFAULT 0, -- quitado por el usuario: no aparece aunque cumpla el filtro
    PRIMARY KEY (list_id, platform, external_id)
);
```

(Si las claves foráneas no están activas en la conexión, el borrado en cascada se hace en el código.
Eso lo decide quien implemente, comprobando el `PRAGMA foreign_keys` actual.)

**Qué juegos cumple cada origen.** Se calcula con los mismos datos que usa `game_list`:

- `PLAYED`: al menos un logro del conjunto base desbloqueado, o `playtime_minutes > 0`.
- `COMPLETED`: `metrics::is_completed(base, platinum_earned, ra_award)`. Incluye los platinos, el
  premio completado o masterizado de RA y el 100 % del juego base.
- `PLATINUM`: el platino de PSN conseguido. Con otra plataforma da una lista vacía. En la UI, al elegir
  «Platinos», el selector de plataforma se fija en PSN.
- `MANUAL`: ningún juego por filtro; solo los que se añaden a mano.
- Con `source_platform` informado, además, solo los juegos de esa plataforma.

**Reparto de una lista** (lo calcula el core en una sola lectura):

- Cada nivel contiene sus entradas con `tier_id` igual a ese nivel y `excluded = 0`, en orden de
  `position`. Aparecen **aunque ya no cumplan el filtro**.
- Sin clasificar contiene los juegos que cumplen el filtro o que tienen `manual = 1`, menos los
  excluidos y los que ya tienen nivel. Se ordena por el último platino o desbloqueo, del más reciente
  al más antiguo, y después por título. *(Decisión propia: así lo último que has terminado sale lo
  primero, listo para clasificar.)*
- Una entrada que apunte a un juego que ya no está en la base (por ejemplo, tras desvincular una
  cuenta) no se muestra, pero no se borra. Si el juego vuelve, recupera su nivel.

**Niveles por defecto** al crear una lista: S `#FF7F7F`, A `#FFBF7F`, B `#FFDF7F`, C `#BFFF7F` y
D `#7FBFFF`. *(Decisión propia: es la paleta que todo el mundo reconoce de TierMaker.)*

### API del core (FFI)

Los nombres son orientativos; quien implemente puede ajustarlos siguiendo el estilo de `core.rs`.

- `tier_lists() -> Vec<TierListSummary>`: id, nombre, origen, número de juegos clasificados, número
  total (clasificados más sin clasificar) y hasta 5 portadas de los primeros niveles para la tarjeta de
  la galería.
- `tier_list(id) -> Option<TierListView>`: la lista, sus niveles con sus juegos (`TierListGame`: el
  `Game` completo con su clave, título, portada y plataforma, más `completed: bool`) y Sin clasificar.
- `create_tier_list(name, source) -> i64`: crea la lista con los niveles por defecto y la pone la
  primera de la galería.
- `update_tier_list(id, name, source)`: cambiar el origen no borra lo clasificado.
- `delete_tier_list(id)`.
- `set_tier_list_tiers(id, tiers: Vec<TierDraft { id: Option<i64>, name, color }>)`: reemplaza los
  niveles en el orden dado. Los que tienen `id` se conservan junto con sus juegos y los nuevos se
  crean. Los niveles que faltan se borran y sus juegos vuelven a Sin clasificar. Debe quedar al menos
  un nivel.
- `place_tier_list_game(id, key, tier_id: Option<i64>, index: u32)`: coloca el juego en ese nivel y
  en esa posición, recolocando los demás, o lo devuelve a Sin clasificar con `None`.
- `add_tier_list_game(id, key)` marca `manual = 1` y `excluded = 0`.
  `remove_tier_list_game(id, key)` marca `excluded = 1` y quita el nivel.
- `export_tier_list(id) -> String` e `import_tier_list(json) -> TierListImport { list_id, skipped }`
  (formato abajo).
- `DataTopic::TierLists` / `ChangeTopic::TierLists`: lo avisan todas las escrituras anteriores. Las
  lecturas también dependen de `Games` y `Achievements`, porque Sin clasificar cambia al sincronizar.
- Todas las escrituras van en una transacción. Un `id` o un `tier_id` inexistente da un error tipado
  y nunca provoca un pánico.

### Archivo de exportación

```json
{
  "format": "logros.tierlist",
  "version": 1,
  "name": "Mis platinos",
  "source": { "kind": "PLATINUM", "platform": "PSN" },
  "tiers": [
    { "name": "S", "color": "#FF7F7F",
      "games": [ { "platform": "PSN", "id": "NPWR12345_00", "title": "Bloodborne" } ] }
  ],
  "added":    [ { "platform": "STEAM", "id": "1245620", "title": "ELDEN RING" } ],
  "excluded": [ { "platform": "PSN", "id": "NPWR00000_00", "title": "…" } ]
}
```

- Las plataformas se escriben con los mismos nombres que usa el store. El campo `title` solo sirve
  para leer el archivo y no se usa al importar.
- En `tiers[].games[]`, la marca opcional `"manual": true` conserva los juegos añadidos a mano al devolverlos a Sin clasificar.
- Importar crea **siempre una lista nueva**. Si el nombre ya existe, se le añade « (importada)».
- Los juegos que no están en la biblioteca de ese dispositivo se omiten y se cuentan en `skipped`.
  La app lo avisa: «3 juegos no están en este dispositivo y se omitieron».
- Si el formato no se reconoce, la versión es mayor que la soportada o el JSON está mal, se devuelve
  un error tipado. La app muestra «El archivo no es una tier list válida».
- Extensión: `.tierlist.json`. *(Decisión propia: es un JSON legible y el sufijo lo distingue.)*

### Windows (WinUI 3)

- **Navegación:** `Dest.TierLists` y `Dest.TierListEditor(long id)`, la sección `Section.TierLists` y
  un elemento en la barra lateral después de Backlog, con un icono de línea de filas o podio. Se tocan
  `Dest.cs`, `ShellLogic.cs`, `Navigator.cs`, `MainWindow.xaml(.cs)` y `NavigationService.cs`. La
  lógica va en `Logros.Presentation/TierLists/` y las páginas en `Logros.App/Views/`.
- **Galería (`TierListsPage`):** tarjetas de vidrio con el nombre, el origen en texto («Platinos ·
  PSN»), el recuento («24 de 31 clasificados») y una tira de portadas. Arriba están los botones
  «Nueva tier list» e «Importar». Cuando no hay listas, se muestra un estado vacío que invita a crear
  la primera.
- **Diálogo de crear y editar:** nombre; «Qué juegos entran» (Jugados, Completados al 100 %, Platinos
  o Solo los que añada a mano); plataforma (Todas, PlayStation, Steam, RetroAchievements o Xbox).
- **Editor (`TierListEditorPage`):** una fila por nivel, con la etiqueta de color a la izquierda (el
  nombre en grande, con un color de texto legible sobre el fondo) y las portadas en filas que se
  ajustan al ancho. Debajo va la bandeja «Sin clasificar» con su contador y un buscador por título.
  - Se puede arrastrar entre filas, dentro de una fila y desde o hacia la bandeja, con un indicador
    de dónde caerá el juego.
  - El menú contextual de cada portada ofrece «Mover a ▸ (niveles) / Sin clasificar», «Quitar de la
    lista» y «Abrir ficha».
  - Barra de acciones: «Editar niveles», «Añadir juego», «Compartir imagen», «Exportar archivo»,
    «Editar lista» y «Eliminar», esta última con confirmación.
  - El nombre del juego aparece en un tooltip. Los juegos completados llevan el `CompletionSeal`
    pequeño en la esquina de la portada. *(Decisión propia: enlaza con el acabado de completado que ya
    tiene la app; nada de píldoras «100 %».)*
- **Editar niveles:** un diálogo con las filas de niveles. Cada una tiene un campo para el nombre, una
  muestra de color que abre una paleta de unos 12 colores más un selector libre, y botones para subir,
  bajar y borrar. Al final hay un botón «Añadir nivel». Si se borra un nivel con juegos, se avisa de
  que volverán a Sin clasificar.
- **Añadir juego:** un diálogo de búsqueda sobre la biblioteca local, por título y con la plataforma
  visible.
- **Compartir imagen:** se compone fuera de pantalla un control dedicado al render, siempre con el
  mismo ancho (unos 1200 px) y sin depender del zoom de la ventana. Contiene el título, las filas con
  todas sus portadas y un pie con el logo de la app y la fecha, y no incluye Sin clasificar. Se
  convierte en PNG con `RenderTargetBitmap`. Hay dos acciones: «Guardar PNG…» (`FileSavePicker`) y
  «Copiar imagen» (portapapeles). Antes de renderizar hay que esperar a que carguen las portadas, que
  se piden a la caché de imágenes existente.
- **Exportar e importar archivo:** `FileSavePicker` y `FileOpenPicker` con `.tierlist.json`.

### Android (Compose)

- **Navegación:** `Dest.TierLists` y `Dest.TierListEditor(id)`, la `Section` nueva, una entrada en
  `Sidebar.kt` y `Sections.kt`, y los cambios en `AppRoot.kt` y en el registro de Koin
  (`SharedModule.kt`). Hay un repositorio nuevo en `core-bindings`, `TierListRepository`, con
  `observe…` sobre `LiveQueries`, siguiendo el estilo de `RustAchievementRepository`.
- **Galería y editor:** el mismo contenido que en Windows, adaptado al móvil. Las filas de los niveles
  son una cuadrícula que se ajusta, y Sin clasificar va en una bandeja inferior desplegable.
  - **Pulsación larga y arrastre** entre filas y la bandeja: es una generalización de `BacklogDrag.kt`
    a varios contenedores.
  - **Un toque** abre una hoja «Mover a…» con los niveles como botones grandes de color, más
    «Sin clasificar», «Quitar de la lista» y «Abrir ficha».
- **Compartir imagen:** el mismo diseño que en Windows, dibujado en un `Bitmap`, ya sea capturando un
  composable fuera de pantalla o con Canvas como hace `WidgetCanvas.kt`. Se comparte con
  `ACTION_SEND` y `FileProvider`, como el envío de registros (`AndroidLogSharing.kt`). También se puede
  guardar en la galería.
- **Exportar e importar archivo:** con el selector de documentos del sistema
  (`CreateDocument`/`OpenDocument`).

## Lo que queda a quien implemente

- El icono exacto de la sección y la disposición fina de cada pantalla, dentro del tema actual.
- Cómo componer la imagen en cada plataforma, siempre que el resultado no dependa del tamaño de la
  ventana y espere a las portadas.
- Si los niveles y las entradas se recolocan con `position` dispersos o compactos.
- Los nombres finales de la API FFI.

## Verificación

- Core: pruebas de la migración (de v11 a v12, sin perder datos) y del reparto. Hay que cubrir:
  - un juego clasificado que deja de cumplir el filtro y sigue en su nivel;
  - un excluido que no vuelve;
  - un juego añadido a mano que no cumple el filtro;
  - borrar un nivel, cuyos juegos pasan a Sin clasificar;
  - `place` con índices fuera de rango, que se ajustan al límite;
  - exportar → importar en una base distinta con juegos que faltan;
  - un archivo inválido.
- Windows: pruebas de lógica en `Logros.Presentation.Tests`. Build con 0 advertencias.
- Android: pruebas en `desktopTest` de la lógica y del repositorio, más `assembleDebug`.
- Prueba manual del dueño en las dos apps: crear una lista de platinos, arrastrar, editar los niveles,
  compartir la imagen y llevar el archivo del PC al móvil.
