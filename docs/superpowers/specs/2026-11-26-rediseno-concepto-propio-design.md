# Rediseño según el arte conceptual del dueño (diseño)

Sustituye la parte **visual** de `2026-11-25-rediseno-ui-iisu-design.md` (estilo iiSU: base clara, barra superior, dock inferior, acento menta→azul). Lo que aquel diseño y los planes 3a/3b deciden sobre **datos y comportamiento** sigue vigente: rangos, «Platino en X», fechas, rareza, KPIs, cuadrícula de logros con panel lateral, pila de pantallas por sección, L2/R2, B nunca cierra la app, SteamGridDB opcional. Fecha: 2026-11-26.

Arte conceptual del dueño (manda sobre cualquier otra referencia):
- `bocetos/concepto-dueno-1-panel.png` — escritorio con barra lateral y panel de Inicio; abajo, la misma app en la consola con riel de iconos.
- `bocetos/concepto-dueno-2-destacado.png` — Inicio con juego destacado a toda anchura.

## 1. Intención

El dueño vio el resultado del Plan 4a y no le gustó: «todo se sigue viendo genérico» y «el tema no es personalizable». Hizo su propio arte conceptual. Quiere esa app: oscura con acento morado, barra lateral con perfiles, arte de los juegos y de sus perfiles como protagonista, y un tema que se pueda cambiar. Le dio a Claude libertad para mejorar a partir de sus ideas.

## 2. Decisiones del dueño

- **Tema = opción A:** se elige el **modo** (Sistema, Claro, Oscuro; por defecto **Sistema**) y el **color de acento** entre colores predefinidos. Nada más (sin fondos subidos por el usuario, sin temas exportables).
- **El resto del arte sale de sus perfiles o de SteamGridDB:** fondo de perfil de Steam (video o imagen), avatares, y panorámicas/logos/portadas de SteamGridDB.
- **Inicio = opción C:** juego destacado arriba (imagen 2) + el panel de la imagen 1 debajo.
- Aprobó en bloque las propuestas de la sección 4 («y listo, ejecuta»).

## 3. Lo que se conserva y lo que se va del Plan 4a

- **Se conserva:** tokens servidos por `CompositionLocal` (`Logros.palette`, `Logros.type`), vidrio, foco con halo, `Navigator` con una pila por sección, L2/R2/Select/Start y gatillos analógicos, poda al desvincular, expiración del aviso de sincronización, contraste probado con tests.
- **Se va:** paletas iiSU (gris perla, menta→azul), trama de puntos, Cal Sans, barra superior (título/hora/avatar), dock inferior y tarjetas de pistas en las esquinas, `ShellTitle`.

## 4. Diseño

### 4.1 Tema
- `ThemeMode { SYSTEM, LIGHT, DARK }` y `AccentColor` con 6 valores: **Morado** (por defecto), Azul, Cian, Verde, Ámbar, Rosa. La paleta se construye de (modo efectivo, acento).
- Cada acento tiene un tono de **relleno** (botones, elemento seleccionado; el texto encima ≥ 4,5:1) y un tono **brillante** para trazos, anillos y barras en modo oscuro (≥ 3:1 sobre el fondo). En modo claro los trazos usan el relleno.
- **Oscuro** (el del concepto): fondo casi negro azul-violeta, tarjetas de vidrio oscuro con borde del acento muy tenue y un resplandor suave del acento en el elemento seleccionado. **Claro:** la misma estructura con superficies blancas y el mismo acento.
- Tipografía: **Inter** (Regular, SemiBold, Bold) en toda la app; se quita Cal Sans.
- Iconos de línea (estilo del concepto) con la librería de iconos de Material (variante Outlined/Rounded). Las plataformas se marcan con insignias de color con su sigla (PS, ST, RA, XB), no con logos de marca.
- El modo y el acento se guardan en el equipo y se aplican al momento, sin reiniciar.

### 4.2 Armazón y navegación
- **Barra lateral** (ancho ≥ 1000 dp): logo «Logros»; **Inicio**; **Juegos**; encabezado **Perfiles** con una fila por cuenta vinculada (avatar, usuario, insignia); **+ Agregar perfil**; abajo, el estado de **sincronización** (punto de color + «hace 3 min»; A o Y sincroniza) y **Ajustes**.
- **Riel de iconos** (ancho < 1000 dp, el caso de la Thor): lo mismo solo con iconos y avatares.
- **Secciones** (L2/R2 y pila propia): Inicio, Juegos, Perfiles, Ajustes. La sección Cuentas desaparece: su contenido va a Ajustes. Las filas de perfil abren Perfiles en esa plataforma; «Agregar perfil» abre Ajustes en la parte de Cuentas.
- Sin barra superior. Cada pantalla tiene su propia cabecera. Las pistas de botones van en una línea discreta abajo a la derecha del contenido.
- **Fuera:** Logros (pantalla global), Colecciones, Estadísticas, búsqueda, notificaciones.

### 4.3 Ajustes
Una columna de tarjetas: **Apariencia** (modo en un selector de 3 y acento en 6 muestras, con vista previa en vivo), **Cuentas** (lo de la pantalla Cuentas actual: vincular, volver a vincular, desvincular), **SteamGridDB** (clave opcional y crédito «Arte: SteamGridDB»), **Sincronización** (sincronizar ahora y última sincronización).

### 4.4 Inicio (opción C)
- **Destacado** a toda anchura: el último juego jugado con su panorámica de SteamGridDB (si no hay, el fondo de perfil de Steam; si no, un degradado del acento). Encima: «Hola, <usuario>», «N plataformas · sincronizado hace X», pastilla «Sigue jugando», logo o título, avance («37 % · 19/51») y botón **Ver logros**. **L1/R1** recorre los 5 últimos juegos.
- **Tarjeta de progreso:** anillo de completado medio + Platinos/100 %, Completados, Logros totales; al lado, **gráfica de actividad** (logros por semana, últimas 12 semanas).
- **Jugado recientemente:** portadas verticales con % y barra.
- **Actividad reciente:** últimos logros de todas las plataformas (icono, nombre, juego · plataforma, puntos o tipo, «hace X»).
- **Resumen por plataforma:** una tarjeta por cuenta con su dato principal y barra del color de la plataforma; A abre el perfil.
- **Próximo objetivo:** el juego en progreso más cerca del 100 % («Te faltan 2 logros para completar X»); A lo abre.
- Avisos de sincronización en una franja arriba.

### 4.5 Juegos, detalle y perfiles
- **Juegos:** cuadrícula de portadas verticales; arriba, pastillas de filtro (plataforma y estado) y el orden.
- **Detalle:** panorámica y logo arriba con pastillas de %, tipos, rango y «Platino en X»; pestañas Base/DLC; cuadrícula de logros con panel lateral; la gráfica en una hoja «Detalles».
- **Perfil:** banner con el fondo de la cuenta (Steam: su video; el resto: avatar difuminado con el color de la plataforma); dato principal en grande; tarjetas con los demás datos; expositor y actividad.

## 5. Anti-objetivos
- Que se vea genérico o igual al estilo iiSU descartado.
- Texto con contraste bajo con cualquier acento o modo.
- Algo inalcanzable con el D-pad, o que B cierre la app.
- Animaciones o difuminados que hagan ir a tirones la Thor.
- Pedir a la red desde la UI algo que no sean imágenes o el video de fondo.

## 6. Enfoques
- **Elegido:** reconstruir sobre la rama del Plan 4a (su base técnica sirve) en planes cortos, cada uno dejando la app funcionando: **5a** tema + armazón + Ajustes; **5b** SteamGridDB (datos); **5c** Inicio; **5d** Juegos y detalle; **5e** Perfiles.
- Descartado: empezar de cero desde `main` (se perdería la pila por sección, la entrada del mando y el sistema de tokens ya probados).

## 7. Lo que queda al constructor
Valores exactos de color (pasando las pruebas de contraste), medidas, animaciones y número de columnas, siguiendo el arte conceptual.

## 8. Pendiente conocido
- El escritorio se cerró con un fallo nativo en `NativeVideoPlayer.dll` (Compose Media Player) el 2026-11-25 (`desktopApp/hs_err_pid32388.log`). Investigar en el 5c, que vuelve a usar el video.
