# Plan 3a — Estructura de la app, Lista de juegos y Detalle de juego (diseño corto)

Complementa la spec `2026-11-22-tracker-logros-design.md` (secciones 6.5, 6.7.3, 6.7.4 y 6.10) y el boceto aprobado `bocetos/horizontal-v2.html` (pantalla ③). Aprobado por el dueño el 2026-11-22.

## Intención

El dueño ya tiene las cuatro plataformas sincronizadas, pero la app solo muestra una lista de depuración. Quiere entrar a un juego y ver los logros que ganó, con su fecha y hora, al estilo de la app de PS y manejable con el mando de la AYN Thor.

## Objetivos

1. **Estructura:** tema oscuro estilo PS (colores del boceto), riel de navegación a la izquierda, barra inferior con los botones disponibles y foco visible (borde blanco y halo).
2. **Mando (Android):** D-pad mueve el foco, A abre, B vuelve, L1/R1 cambian de pestaña, X ordena, Y sincroniza. **Windows:** teclado y ratón (Enter, Esc, RePág/AvPág, F5).
3. **Lista de juegos:** todas las plataformas o una; orden reciente, % completado o alfabético; filtros en progreso, completados y sin empezar. Cada fila: carátula, insignia de plataforma, avance, logros por tipo, rango S–F, "Platino en X" cuando aplica y subconteo de DLC.
4. **Detalle de juego (dos columnas):**
   - Izquierda: arte, ganados/disponibles con anillo, logros por tipo, "Platino en X" con fecha del primer logro y del platino, rango y gráfica de avance en el tiempo.
   - Derecha: pestañas Juego base / cada DLC (L1/R1). Cada logro: ícono, nombre, descripción, tipo, fecha y hora, % y categoría de rareza. Arriba, el logro más raro ganado. Orden por fecha, rareza o tipo; ocultar ganados; no ganados atenuados; ocultos con "Logro oculto" y opción de revelar.

## No-objetivos (van en 3b/3c)

Inicio, perfiles por plataforma, Estadísticas, Ajustes, orden por rareza en la lista, mando en Windows, fondos animados.

## Anti-objetivos

- Que algo solo se pueda hacer con el táctil en la Thor.
- Que un logro sin fecha aparezca como 1970.
- Que la UI llame a la red para algo que no sean imágenes (los datos salen solo de la base local).

## Decisiones (propuestas mías, aprobadas)

- **Tipo de logro por plataforma:** PSN muestra platino/oro/plata/bronce; RA muestra puntos y la insignia "Hardcore" cuando se ganó en hardcore; Xbox muestra Gamerscore; Steam solo el conteo.
- **Sin rareza** (Xbox): se muestra "—" y esos logros van al final al ordenar por rareza.
- **Sin fecha** (`UNKNOWN_UNLOCK_TIME`): "Fecha desconocida"; no cuenta para "primer logro", "Platino en X" ni la gráfica.
- **"Platino en X"** (6.5): desde el primer desbloqueo con fecha hasta el platino; sin platino, hasta el último logro del juego base cuando está al 100%; en RA, hasta la fecha del premio completado/masterizado.
- **Pantalla inicial:** la Lista de juegos (hasta que exista Inicio). El riel muestra solo Juegos y Cuentas.
- **Imágenes:** Coil 3 con el `HttpClient` de Ktor de la app. **Gráfica:** dibujada con Canvas.
- **Fechas:** hora local del dispositivo, formato "17/8/2026 · 12:38 p. m.", con kotlinx-datetime.
- **La pantalla de depuración se elimina**; sus textos de sincronización pasan a un archivo propio.
- **Sin cambios de esquema:** solo consultas nuevas sobre las tablas existentes.

## Enfoques considerados

- **Navegación propia por estado (elegido):** una pila de destinos en un `Navigator` probado con tests. Es lo que ya usa `AppRoot` y basta para 4–6 pantallas.
- Navigation Compose multiplataforma: más dependencias y configuración para lo mismo.
- Para el botón A en Android: traducir `BUTTON_A` a `DPAD_CENTER` en la actividad (elegido), para que todos los elementos clicables respondan sin código extra; la alternativa (manejar A en cada elemento) es más frágil.

## Lo que queda al constructor

Medidas exactas, animaciones, iconos del riel y la forma exacta de la gráfica, siguiendo el boceto.
