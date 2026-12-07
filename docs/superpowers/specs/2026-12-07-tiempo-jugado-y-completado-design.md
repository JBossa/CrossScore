# Tiempo jugado y tiempo de completado — diseño

Fecha: 2026-12-07 · Alcance: core (Rust), app de Windows (C#/WinUI) y app de Android (Compose).

## Intención

El dueño quiere ver, para cada juego, **cuánto lo jugó** y **cuánto tardó en completarlo**, juntos, para
contrastarlos ("lo completé en 2 días pero solo lo jugué 5 h"). La referencia visual es PSNProfiles: una línea
por juego en el listado con la fecha y "Platinum in 5 years, 6 months" / "Completed in 2 weeks, 3 days".

## Qué existe hoy

- **Horas jugadas:** el modelo ya tiene `Game.playtime_minutes` (columna `games.playtime_minutes`). Solo lo
  rellenan Steam (`playtime_forever`) y RetroAchievements (`UserTotalPlaytime`). PSN y Xbox lo dejan en `None`.
  Las dos apps lo muestran en la ficha ("X h de juego", chip "Tiempo de juego"), no en los listados.
- **Tiempo de completado (base):** las dos apps ya calculan `Completion(kind, firstAt, doneAt)` en
  `Format.Completion` (C#, `apps/windows/src/Logros.Presentation/Common/Format.cs`) y `completion`
  (Kotlin, `apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt`) y muestran
  "Platino en X" / "100% en X" / "Masterizado en X" / "Completado en X" en la fila del listado y en la ficha.
  El texto `FULL` se oculta si el juego tiene DLC (`dlc.total > 0`).
- `GameListEntry` (store → FFI) ya trae `first_unlock_at`, `last_base_unlock_at`, `platinum_at`, `ra_award`,
  `base`, `dlc` y `game.playtime_minutes`. **No** trae el último desbloqueo de cualquier grupo.

## Objetivos

1. Descargar horas jugadas de **PSN** y **Xbox** en la sincronización y guardarlas en `playtime_minutes`.
2. Mostrar las horas jugadas **también en las filas del listado de juegos** de las dos apps.
3. Añadir el tiempo de **"Completado en X"** cuando la lista entera (base + DLC) está al 100 %, con la regla de
   PSNProfiles (abajo).
4. En la ficha, mostrar juntos: tiempo jugado, "Platino en X" (si aplica) y "Completado en X" (si aplica).

## No objetivos

- Horas jugadas "hasta el momento de completar": ninguna plataforma las da; se muestra el total.
- PS3/Vita y Xbox 360: sus APIs no dan horas; se quedan sin horas (no se inventa nada).
- Otras pantallas (Inicio, Perfiles, Estadísticas, widgets) no cambian, salvo que reutilicen `GameRowUi`
  y ganen la línea sin trabajo extra.
- No se cambia cómo se calcula "más rápido / más lento" en Estadísticas.

## Antiobjetivos

- Que una plataforma sin horas muestre "0 h": si no hay dato, no se muestra nada.
- Que una sincronización que no consigue horas (API caída, privacidad) **borre** horas guardadas antes.
- Que Windows y Android den cifras o textos distintos para el mismo juego.
- Que la sincronización se vuelva mucho más lenta o dispare límites de tasa por pedir horas juego a juego.

## Reglas de presentación (decididas con el dueño)

Tiempo de completado = desde el **primer desbloqueo con fecha** hasta el desbloqueo que cerró la lista.

| Caso | Fila del listado | Ficha |
|---|---|---|
| Base + DLC al 100 % (o juego sin DLC al 100 % y sin platino) | "Completado en X" (X hasta el último desbloqueo de cualquier grupo) | "Completado en X" y, si hay platino, también "Platino en Y" |
| Platino obtenido, DLC pendiente o sin DLC | "Platino en X" | "Platino en X" |
| Sin platino, base al 100 %, DLC pendiente | nada (como hoy) | "100% base en X" *(decisión del controlador)* |
| RA | sin cambios: "Masterizado en X" / "Completado en X" según el premio | igual |

Ejemplos reales del dueño: Reanimal (platino + DLC, todo al 100 %) → "Completado en 2 semanas, 6 días";
Sekiro (platino, sin DLC) → "Platino en 5 años, 6 meses"; Little Misfortune (sin platino, 100 %) → "Completado en…".

- El texto "100%" de `CompletionKind.FULL` pasa a "Completado" para casar con la tabla.
- RA no usa la regla de DLC: sus subsets se tratan como en RA (premio por set) y "Completado" ya es el premio
  softcore; mezclarlo confundiría *(decisión del controlador)*.
- Horas: formato existente (`formatOneDecimal(min/60) h`, p. ej. "42,3 h"), en la fila como
  "· 42,3 h jugadas" tras el texto de completado. Duraciones con `format_duration_es` del core (ya usado).

Boceto de fila (la línea de etiquetas existente — puntos, completado, DLC — gana las horas; **no** se añade
una fecha nueva a la fila, *decisión del controlador*):

```
Sekiro: Shadows Die Twice                      PS4
34/34 trofeos
Platino en 5 años, 6 meses · 42,3 h jugadas
```

## Enfoques considerados

1. **Datos en el core, cálculo de textos en cada app (elegido).** El core descarga las horas de PSN/Xbox y
   expone un dato nuevo, `last_unlock_at` (último desbloqueo con fecha de cualquier grupo), en `GameListEntry`.
   Cada app amplía su `Completion` existente. Se mantiene el patrón actual del repo (la lógica de presentación
   ya está duplicada a propósito entre `Format.kt` y `Format.cs`, con pruebas en las dos).
2. **Mover todo el cálculo de completado al core y exponerlo por FFI.** Se propuso primero; al revisar el código
   resultó que las dos apps ya tienen `Completion` con pruebas y todos los datos en la fila, así que moverlo sería
   una refactorización ajena al pedido. Descartado por coste/beneficio.
3. **Pedir horas desde las apps al abrir la ficha.** Duplica los clientes HTTP de PSN/Xbox en dos lenguajes y no
   sirve para el listado. Descartado.

El dueño aceptó el enfoque "datos en el core"; el ajuste de 1 frente a 2 es del controlador, por lo hallado.

## Datos: PSN

- Endpoint: `GET https://m.np.playstation.com/api/gamelist/v2/users/me/titles?categories=ps4_game,ps5_native_game&limit=…&offset=…`
  (no documentado oficialmente; referencia: librería `psn-api` `getUserPlayedGames`).
- Campos: `titleId` (p. ej. `CUSA01433_00`), `name`, `category`, `playDuration` (ISO 8601, horas como unidad
  mayor: `PT228H56M33S`, `PT21M18S`, `PT18H`), `concept.titleIds`, `firstPlayedDateTime`, `lastPlayedDateTime`.
- Paginado con `offset`/`nextOffset`/`totalItemCount`.
- **Emparejamiento con la lista de trofeos:** el gamelist usa `titleId`; los trofeos usan `npCommunicationId`.
  Traducir con `GET /trophy/v1/users/me/titles/trophyTitles?npTitleIds=<ids separados por coma>` (lote pequeño,
  ~5 ids por llamada). Guardar el mapeo `titleId → npCommunicationId` para no repetir llamadas en cada sync
  (dónde guardarlo: decisión del implementador; una tabla nueva en el store con migración es lo esperable).
- Si varios `titleId` (versión PS4 y PS5, regiones) caen en el mismo `npCommunicationId`, **sumar** sus duraciones.
- Si un `titleId` corresponde a **varias** listas de trofeos (colecciones, packs), no se asignan horas a ninguna:
  repartirlas o copiarlas inventaría cifras *(decisión del controlador)*. El mapeo es por tanto de uno a muchos
  en el almacenamiento, pero solo se usan los `titleId` con una única lista.
- El gamelist trae todos los juegos en unas pocas páginas, así que las horas de PSN se refrescan en cada sync.
- Si el endpoint falla o es privado: registrar un aviso sin datos sensibles y seguir la sync sin horas.

## Datos: Xbox

- Endpoint: `POST https://userstats.xboxlive.com/batch`, cabecera `x-xbl-contract-version: 2`, cuerpo
  `{"arrangebyfield":"xuid","xuids":["<xuid>"],"groups":[{"name":"Hero","titleId":"<id>"}],"stats":[{"name":"MinutesPlayed","titleId":"<id>"}]}`
  (referencia: `xbox-webapi-python` `get_stats_batch`). Valor en `statlistscollection[].stats[].value` como
  **cadena** con minutos.
- Usa el `titleId` que el conector ya recibe de titlehub. Agrupar varios títulos por petición si el servicio lo
  acepta (verificar); si no, una petición por título con la concurrencia y el límite de tasa ya existentes.
- Juegos de 360 (sin `MinutesPlayed`): sin horas.
- Qué títulos se consultan en cada sync: los que no tienen horas aún y los cuyo `lastTimePlayed` de titlehub
  avanzó desde la última sync, también si no ganaste logros nuevos *(decisión del controlador: horas al día sin
  pedir toda la biblioteca cada vez)*.
- El `UPSERT` de `games` ya usa `COALESCE(?, playtime_minutes)` (`core/crates/store/src/repo.rs`), así que una
  sync sin horas no borra las guardadas; mantenerlo y cubrirlo con una prueba.

## Decisiones del controlador

1. El mapa PSN `titleId → [npCommunicationId]` se guarda en el `SecretStore` existente bajo la clave `psn.titleMap` (JSON), mediante un trait nuevo inyectado al conector, en vez de una tabla nueva: los conectores no tienen acceso al `Store` y el mapa no cambia nunca. Solo se consultan los `titleId` que no están en el mapa; un `titleId` sin listas se guarda con lista vacía para no repetirlo.
2. Xbox: como el lote acepta toda la biblioteca, en cada sincronización se piden los minutos de **todos** los títulos no-360 en lotes de 100. Sustituye a "solo los que avanzaron" del diseño: es más simple y siempre está al día.

## Verificación previa obligatoria

Ninguna de las dos APIs está documentada. **Antes de cablear el conector**, la primera tarea es una prueba con
las cuentas reales del dueño (herramienta de desarrollo o prueba ignorada por defecto) que confirme forma de
respuesta, paginación, emparejamiento PSN y tamaño de lote Xbox. Las respuestas reales (anonimizadas) pasan a
`core/fixtures` para las pruebas del conector. Si alguna API no da el dato, se informa al dueño antes de seguir.

## Store y FFI

- `store::GameListEntry` y `ffi::GameListEntry`: añadir `last_unlock_at` / `last_unlock_at_ms`
  (MAX de `unlocked_at > 0` de cualquier grupo, igual que `last_base_unlock_at` sin el filtro `is_base`).
- La sync de PSN/Xbox **no debe pisar** `playtime_minutes` con `NULL` cuando no obtiene horas (ya garantizado
  por el `COALESCE` del `UPSERT`; añadir prueba).
- Regenerar los bindings uniffi para Kotlin y C# (uniffi 0.32) y actualizar los mapeadores
  (`apps/android/core-bindings/.../Mappers.kt`, `Model.kt`; lado C# en `Logros.Core`).

## Apps

- `Completion`: añadir un tipo para "completado total" (base + DLC al 100 % con `last_unlock_at`) y aplicar la
  tabla de reglas. Mismo comportamiento y mismas pruebas en `Format.cs`/`Format.kt`, `GameListLogic`,
  `GameDetailLogic` de cada app.
- Fila del listado: añadir texto de horas (`PlaytimeText`/`playtimeText`) en `GameRowUi` y pintarlo en
  `GamesPage.xaml` (Windows) y `GameListScreen` (Android).
- Ficha: mostrar "Platino en X" y "Completado en X" a la vez cuando apliquen (hoy solo hay un `CompletionText`).

## Restricciones

- Rama nueva `feat/tiempo-jugado` desde `feat/android-paridad-windows` (Android con paridad ya integrada).
- Commits en español, autor Juan Bossa, sin líneas de atribución; sin `push`.
- Implementación por subagentes de otros proveedores (Codex / Antigravity) y revisión por Claude (Opus en el
  conector PSN/Xbox y la revisión final), según la costumbre del proyecto.
- Errores de conectores sin URLs, claves ni tokens (regla existente de `ConnectorError`).

## Pruebas esperadas

- Rust: parseo de `playDuration` (incluidos `PT18H`, `PT21M18S`, vacío/mal formado → sin dato), suma de varios
  `titleId`, emparejamiento, Xbox `value` como cadena, fallo de endpoint que no borra horas, `last_unlock_at`.
- Apps: tabla de reglas con los tres ejemplos reales del dueño + RA + juego sin fechas, en C# y Kotlin.
- Manual: Windows y emulador Android con las cuentas reales.

## Queda para el implementador

Ubicación exacta del mapeo PSN en el store, tamaño de lote Xbox, nombres de campos nuevos y la disposición fina
de la ficha dentro del estilo actual de cada app.
