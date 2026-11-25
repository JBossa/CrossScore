# Rediseño de la UI al estilo iiSU (diseño)

Sustituye la parte visual de los diseños del Plan 3a y del Plan 3b (tema estilo PS, riel a la izquierda, barra de botones, lista de logros e Inicio en columnas). Lo que esos diseños deciden sobre **datos** (KPIs, "Platino en X", rangos, fechas, rareza, fondo animado de Steam, expositor) sigue vigente. Fecha: 2026-11-25.

## 1. Intención

La app ya funciona con las cuatro plataformas, pero al dueño le parece sosa y "hecha por IA": paneles oscuros genéricos, los mismos patrones de siempre. Quiere que tenga un diseño propio y reconocible, inspirado en el frontend **iiSU** (iisu.network; vídeo de referencia https://www.youtube.com/watch?v=YNbPxLVS6KI), y que la experiencia con el mando también mejore, no solo los colores.

Se toma el **lenguaje visual** de iiSU, no sus recursos: ni su logo, ni sus iconos de plataforma, ni su música, ni su degradado cian→lila. La app tiene que verse de la misma familia y a la vez ser claramente otra.

### Lo que define el estilo iiSU (de un análisis del vídeo fotograma a fotograma y de capturas)

- Base clara: gris casi blanco con una trama de puntos muy suave; paneles blancos de "vidrio" con un borde blanco de 1–2 px, sombra suave y un brillo interior; texto gris oscuro, nunca negro puro.
- Todo es rectángulo muy redondeado (≈12–16 dp) o pastilla completa. Nada anguloso.
- Barra superior de pastillas (título del elemento enfocado en el centro/izquierda, hora y batería a la derecha, avatar circular) y abajo tarjetas en las esquinas con los botones del mando ("(B) Back / (−) Details", "(A) Select / (+) Menu") y un dock central de secciones con etiquetas LB/RB pegadas a sus esquinas.
- Foco: el elemento crece un poco y lleva un borde grueso de degradado con un halo suave; lo no enfocado se apaga o desatura.
- Iconos de juego cuadrados dentro de un **marco del color de la plataforma** con su símbolo en la esquina.
- Vista de juego: tira vertical de iconos con el enfocado grande, título enorme al lado, pastillas de datos ("Playtime: 98 hours"), una tarjeta de logros ("🏆 38/49 (Y) Achievements") y el arte del juego de fondo aclarado con blanco.
- Logros: cuadrícula de insignias; ganadas a color con borde dorado, el resto en gris; al enfocar una, una burbuja con nombre, descripción, fecha y puntos.
- Inicio: páginas de mosaico con tarjetas de varios tamaños (1×1, 2×1, 2×2).
- Variante oscura: paneles de vidrio oscuro translúcido sobre el arte del juego difuminado.
- Tipografía: **Cal Sans** (licencia OFL) en títulos.

## 2. Objetivos

1. Un **sistema de diseño** propio (colores claro y oscuro, tipografía, formas, foco, componentes) del que salgan todas las pantallas.
2. **Modo claro y modo oscuro**; el claro es el principal. Por ahora sigue el tema del sistema.
3. **Navegación nueva** sin riel: barra superior, dock de secciones abajo y tarjetas de botones en las esquinas.
4. Rediseño de **todas** las pantallas: Inicio, Juegos, Detalle de juego, Perfiles, Cuentas y pantallas de vincular.
5. **Arte opcional de SteamGridDB** (iconos cuadrados, panorámicas y logos) con clave del usuario.

## 3. No-objetivos

Sonidos de navegación y vibración; una pantalla global de logros; widgets; Ajustes (incluido elegir claro/oscuro a mano); iiDB y ScreenScraper; temas descargables; mando en Windows.

## 4. Anti-objetivos

- Que se parezca tanto a iiSU que parezca una copia (mismos colores de acento, logo, iconos o textos).
- Que algo solo se pueda hacer con el táctil en la Thor, o que un elemento quede inalcanzable con el D-pad.
- Que la UI pida a la red algo que no sean imágenes (las búsquedas de SteamGridDB van en la sincronización).
- Que la app quede peor que hoy en legibilidad: descripciones de logros que no se lean, contraste bajo en modo claro.
- Que las animaciones o los difuminados hagan ir a tirones la Thor.
- Perder lo que ya funciona: foco que vuelve a su sitio al regresar, B que no cierra la app, pausa del vídeo de fondo, etc.

## 5. Restricciones

- Compose Multiplatform (Android solo horizontal + Windows), módulo `:shared:ui`. Se mantienen Coil 3, Compose Media Player, Koin y la navegación propia (`Navigator`).
- Mando de la AYN Thor en Android; teclado y ratón en Windows.
- Las pruebas de UI existentes (`desktopTest`) se actualizan con cada pantalla; ninguna fase se cierra con pruebas en rojo.
- La base de datos tiene migraciones (`1.sqm`); añadir una tabla es posible con una migración nueva.
- SteamGridDB: `https://www.steamgriddb.com/api/v2`, cabecera `Authorization: Bearer <clave>`, clave gratuita por usuario (steamgriddb.com/profile/preferences/api). No se publican límites de peticiones.

## 6. Enfoques considerados

- **A. Sistema de diseño primero y luego pantalla por pantalla (elegido por el dueño).** Se construye la base (tokens, componentes, barras y navegación) y se migra una pantalla cada vez; SteamGridDB va aparte en la capa de datos. Cada fase deja la app funcionando y con pruebas en verde. Coste: durante un tiempo conviven pantallas nuevas y viejas.
- B. Todo de golpe en una rama: coherente desde el principio, pero un cambio enorme, difícil de revisar y que rompe casi todas las pruebas a la vez.
- C. Solo cambiar colores y formas: barato, pero no consigue la navegación, la cuadrícula de logros ni el mosaico, que exigen cambiar la estructura.

Otras decisiones del dueño durante la conversación:

- Base de color: **claro con modo oscuro** (frente a solo claro).
- Navegación: **al estilo iiSU, sin riel** (frente a un riel rediseñado).
- Detalle de juego: **cuadrícula de logros con panel lateral** (frente a lista rediseñada o alternar ambas).
- Arte: **SteamGridDB opcional** (frente a solo el arte de las plataformas o SteamGridDB + iiDB).
- Inicio: **mosaico de tarjetas** (frente a tira vertical de recientes).
- Navegación entre secciones: **una pila por sección** que recuerda dónde te quedaste (frente a una pila única que se vacía al cambiar de sección).
- Aprobó en bloque las propuestas para Juegos, Perfiles, Cuentas, modo claro/oscuro y lo que queda fuera.

## 7. Diseño

Lo marcado *(propuesta mía)* lo propuso Claude y el dueño lo aprobó en bloque, sin discutirlo por separado.

### 7.1 Sistema de diseño

- **Fondo claro:** gris perla con trama de puntos muy fina. **Fondo oscuro:** grafito; en las pantallas de un juego o perfil, su arte muy difuminado detrás.
- **Paneles ("vidrio"):** relleno blanco translúcido (oscuro translúcido en modo oscuro), borde claro de 1 px, sombra suave, esquinas de 16 dp. Barras, chips y botones son pastillas completas. *(propuesta mía)* No se usa difuminado del fondo en tiempo real detrás de cada panel: el "vidrio" se logra con translucidez sobre un fondo ya difuminado una vez, por rendimiento.
- **Tipografía** *(propuesta mía)*: Cal Sans para títulos, números grandes y pastillas; una sans muy legible para descripciones y textos largos (propuesta: Inter). Ambas OFL, empaquetadas como recursos de Compose.
- **Acento propio** *(propuesta mía)*: un degradado de dos colores para el foco y lo destacado, distinto del cian→lila de iiSU (propuesta: menta→azul). Los colores de tipo de trofeo (platino, oro, plata, bronce) se mantienen. Cada plataforma tiene su color de marco (azul PS, azul oscuro Steam, ámbar RA, verde Xbox).
- **Foco:** el elemento crece ~5 %, lleva un borde con el degradado de acento y un halo suave; lo no enfocado de su grupo se atenúa ligeramente.
- **Movimiento** *(propuesta mía)*: al abrir un juego, su icono vuela a su sitio en el detalle; las secciones se deslizan al cambiar con L2/R2; un rebote corto al mover el foco. Si una animación compartida resulta cara o frágil, basta un fundido.
- **Componentes base:** panel de vidrio, pastilla, chip de dato, icono con marco de plataforma (cuadrado, con el símbolo de la plataforma en una esquina y barra fina de progreso opcional), barra de progreso, anillo, contadores por tipo, tarjeta de botones, hoja inferior (para "Detalles" y formularios).
- **Claro/oscuro:** sigue el tema del sistema. Todos los componentes toman sus colores de los tokens; ninguna pantalla usa colores fijos.

### 7.2 Navegación y barras

- **Barra superior:** a la izquierda, pastilla con el título de la pantalla o del elemento enfocado; a la derecha, pastilla con hora, fecha y estado de sincronización ("hace 5 min"), y el avatar de la cuenta principal (la misma regla de hoy: PSN o la primera vinculada).
- **Barra inferior:** en el centro, el dock de secciones **Inicio · Juegos · Perfiles · Cuentas** con etiquetas L2 y R2 en sus esquinas; a los lados, dos tarjetas con los botones que valen en ese momento (cambian por pantalla, como los `Hint` de hoy).
- **Perfiles** es un único hueco del dock; dentro, L1/R1 cambia de plataforma como hoy. Se abre en la última plataforma vista, o la primera vinculada. Sin cuentas vinculadas, el hueco se ve desactivado.
- **Controles:** L2/R2 cambian de sección desde cualquier pantalla; L1/R1 cambian pestañas internas; A abre; B vuelve; X ordena/filtra; Y sincroniza; (−)/Select abre "Detalles" donde exista. En el nivel superior de una sección, B no hace nada (no cierra la app), como hoy.
- **Windows:** RePág/AvPág = L1/R1; Ctrl+RePág/AvPág = L2/R2; el dock también responde al clic; F2/F5/Esc como hoy; una tecla para "Detalles" *(propuesta mía: F3)*.
- **Pila por sección (decidido por el dueño):** cada sección del dock (Inicio, Juegos, Perfiles, Cuentas) tiene su propia pila de pantallas y recuerda dónde te quedaste. Un juego o perfil abierto desde el Inicio pertenece al Inicio: el dock marca Inicio y B vuelve al Inicio (se mantiene lo arreglado en ec14d16). Lo mismo para un juego abierto desde un perfil (pertenece a Perfiles). Al cambiar de sección con L2/R2 y volver, sigues en la pantalla donde estabas, con el foco donde lo dejaste. La única excepción: un flujo de vincular a medio hacer (formulario o login web de PSN) se descarta al cambiar de sección. Elegir en el dock la sección en la que ya estás no hace nada *(propuesta mía)*.
- **Foco de respaldo:** si una pantalla no pone el foco, va a su primer elemento de contenido (ya no al riel, que desaparece).
- **L2/R2 y Select en la Thor** *(propuesta mía, decidida en la revisión)*: la primera tarea de la fase 2 es comprobar en la Thor cómo llegan. Si llegan como teclas (`BUTTON_L2/R2`, `BUTTON_SELECT`), basta ampliar `padActionOf`. Si los gatillos solo llegan como eje analógico, la actividad de Android traduce el eje a pulsación (umbral con histéresis). Si el sistema los reserva, el dock se alcanza moviendo el foco hacia abajo con el D-pad y "Detalles" pasa a Start. En todos los casos el dock también es enfocable con el D-pad.

### 7.3 Detalle de juego

- **Cabecera:** franja ancha con la panorámica del juego (aclarada en claro, oscurecida en oscuro). Encima: logo del juego si lo hay (si no, el título en Cal Sans) y pastillas con % completado, trofeos/logros por tipo, rango S–F y "Platino en X".
- **Pestañas:** pastillas Juego base / cada DLC, con L1/R1.
- **Cuadrícula (izquierda):** insignias de los logros. Ganadas a color con borde del color de su tipo (PSN: platino/oro/plata/bronce; RA: dorado si es hardcore, plateado si es softcore; Steam y Xbox: un borde blanco cálido sólido); no ganadas en gris. *(propuesta mía, decidida en la revisión)* El degradado de acento queda reservado al foco, para que el logro enfocado nunca se confunda con uno ganado. El logro más raro ganado lleva un brillo especial. Ocultos no ganados: insignia genérica con candado.
- **Panel lateral (derecha):** el logro enfocado: icono grande, nombre, descripción, tipo o puntos (Gamerscore, puntos RA, insignia "Hardcore"), fecha y hora ("17/8/2026 · 12:38 p. m." o "Fecha desconocida"), barra de rareza con % y categoría ("—" sin rareza). Oculto: "Logro oculto" y un botón para revelar.
- **Detalles (−):** hoja con la gráfica de avance en el tiempo, fecha del primer logro y del platino, y los datos que hoy están en la columna izquierda.
- **X:** ordenar (fecha, rareza, tipo) y ocultar ganados, como hoy. **Y:** sincronizar.
- Se conservan todas las reglas de datos del Plan 3a (sin fecha, sin rareza, "Platino en X", etc.).

### 7.4 Juegos

- Cuadrícula de iconos cuadrados con marco de plataforma y barra fina de progreso.
- Al enfocar un juego: su nombre en la pastilla superior y una tarjeta lateral con %, trofeos por tipo, rango, "Platino en X" y subconteo de DLC.
- Filtros y orden en pastillas arriba: plataforma (Todas, PS, Steam, RA, Xbox) con L1/R1; orden y estado (en progreso, completados, sin empezar) con X, como hoy.

### 7.5 Inicio (mosaico)

- Tarjeta grande **"Sigue donde lo dejaste"** (último juego jugado de cualquier plataforma: panorámica, título, % y barra). Tiene el foco inicial.
- Cuatro tarjetas 1×1 con los KPIs globales (definiciones del Plan 3b).
- Tarjeta de Steam con el vídeo del fondo animado, avatar y nivel; sin Steam, avatar de PSN sobre el degradado de acento. En modo oscuro el vídeo puede ir a pantalla completa detrás del mosaico *(propuesta mía)*. Se mantienen las reglas del vídeo del Plan 3b (silenciado, en bucle, caché, pausa al salir o en segundo plano).
- Fila de iconos con marco: jugados recientemente.
- Fila de pastillas de perfiles con foto y usuario; A abre el perfil.
- Avisos de sincronización: tarjeta de ancho completo arriba del todo, con "Volver a vincular".
- Sin cuentas: una tarjeta grande "Vincula una cuenta" que lleva a Cuentas.
- El foco se mueve por cercanía en la dirección pulsada; ninguna tarjeta queda inalcanzable.

### 7.6 Perfiles

La misma información del Plan 3b, con la estructura nueva: cabecera con avatar, usuario y la estadística principal en Cal Sans grande; datos en chips; expositor y actividad con iconos con marco. Cada plataforma usa su color de acento sobre la base clara u oscura (Steam con su vídeo de fondo, PS con su barra de nivel, RA con hardcore/softcore, Xbox con Gamerscore).

### 7.7 Cuentas y vincular

- Una tarjeta de vidrio por plataforma (estado, usuario, vincular/volver a vincular/desvincular) y una tarjeta nueva **"SteamGridDB (opcional)"** para pegar o quitar la clave.
- Los formularios de vincular se abren como hojas encima de Cuentas, con campos en pastilla; los flujos (incluido el login web de PSN) no cambian.

### 7.8 Arte de SteamGridDB

- **Clave:** opcional; se guarda en el `SecretStore` como las demás credenciales. Sin clave, nada de esto se ejecuta.
- **Cuándo:** durante la sincronización, después de los datos de cada plataforma, solo para juegos sin arte guardado (o con un "no encontrado" de hace más de 30 días *(propuesta mía)*), en serie y respetando `429`/`Retry-After`.
- **Cómo se busca el juego:** Steam por su appid (`/games/steam/{appid}`); el resto por título (`/search/autocomplete/{título}`), tomando el primer resultado. *(propuesta mía)* En RA se limpian del título las etiquetas tipo `~Hack~`, `[Subset]` antes de buscar.
- **Qué se pide:** un icono cuadrado (grids cuadradas; si no hay, `icons`), una panorámica (`heroes`) y un logo (`logos`), estáticos y sin contenido NSFW/humor/epilepsia.
- **Guardado:** una tabla nueva (migración `2.sqm`) con las URL por juego y la fecha del intento; las imágenes van a la caché de Coil.
- **Respaldo sin arte:** icono = carátula recortada al cuadrado; panorámica = carátula muy difuminada; logo = título en texto.
- **Crédito:** "Arte: SteamGridDB" en la tarjeta de Cuentas *(propuesta mía)*.

## 8. Orden de construcción (propuesto)

1. Sistema de diseño: tokens claro/oscuro, fuentes, componentes base.
2. Barras y navegación (L2/R2, dock, tarjetas de botones, foco de respaldo); se elimina el riel.
3. Detalle de juego.
4. Juegos.
5. Inicio.
6. Perfiles.
7. Cuentas y vincular.
8. SteamGridDB (datos), en un plan propio; puede ir en paralelo a 3–7 y las pantallas usan su arte cuando existe.

## 9. Lo que queda al constructor

Medidas exactas, colores exactos del acento y de cada token, curvas y duraciones de las animaciones, número de columnas de cada cuadrícula, cuántos recientes caben en el Inicio y la forma exacta de cada tarjeta, siguiendo este documento y el estilo descrito en la sección 1.
