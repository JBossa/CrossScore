# Plan 3b — Inicio y perfiles por plataforma (diseño corto)

Complementa la spec `2026-11-22-tracker-logros-design.md` (secciones 6.5, 6.6, 6.7 puntos 1 y 2, y 6.10), el boceto aprobado `bocetos/horizontal-v2.html` (pantallas ① y ②) y el diseño del Plan 3a, cuya estructura (tema, riel, barra de botones, foco y mando) se reutiliza.

## Intención

La app ya muestra la Lista y el Detalle de juegos. El dueño quiere la portada y su perfil de cada plataforma, al estilo de la app de PS: ver de un vistazo sus números globales, sus cuatro cuentas con su foto y usuario reales, lo último que jugó en cualquier plataforma y, en Steam, su fondo animado equipado.

## Objetivos

1. **Inicio** (pantalla de arranque):
   - Banner con el **fondo animado de Steam** equipado (si no hay Steam vinculado, un degradado), avatar y nombre, estado de sincronización ("sincronizado hace 5 min").
   - KPIs globales: **completado medio**, **platinos/100%**, **completados** y **logros totales**.
   - **Tus perfiles:** una tarjeta por cuenta vinculada con foto, usuario, insignia de plataforma y un dato propio. A abre su perfil.
   - **Jugado recientemente:** carrusel mezclado de todas las plataformas con carátula, insignia y barra de progreso. A abre el detalle del juego.
   - **Avisos de sincronización:** si una plataforma falla, una tarjeta con el mensaje y el botón "Volver a vincular".
2. **Perfil de cada plataforma**, con su estilo:
   - **Steam:** fondo animado de pantalla completa, avatar, nivel y XP para el siguiente, número de insignias, juegos, al 100 %, media de obtención, horas de las últimas 2 semanas, **expositor de completista** y **actividad reciente**.
   - **PSN:** nivel con su barra de progreso y trofeos por tipo, y jugados recientemente al estilo app de PS.
   - **RA:** puntos hardcore y softcore, masterizados, completados y "Terminados (beaten): N", y consola de cada juego.
   - **Xbox:** Gamerscore y juegos completados, y jugados recientemente.
3. **Riel:** Inicio, Juegos, Cuentas y accesos a los perfiles de las plataformas vinculadas. L1/R1 cambia de plataforma dentro de un perfil, A abre, B vuelve, Y sincroniza.

## No-objetivos (van en 3c u otros planes)

Estadísticas, Ajustes (elegir cuenta principal, intervalo, tema, elegir los juegos del expositor), imágenes de insignias de Steam, fondo animado propio que no sea el de Steam, widgets.

## Anti-objetivos

- Que algo solo se pueda hacer con el táctil en la Thor.
- Que el video del fondo gaste datos o batería sin necesidad.
- Leer páginas de steamcommunity.com (sin scraping, como dice la spec).

## Decisiones

- **Reproductor de video (elegido por el dueño):** la librería Compose Media Player (MIT), que usa ExoPlayer en Android y Media Foundation en Windows. Se usa el **mp4** de Steam (Media Foundation no reproduce webm). La primera tarea es una prueba en las dos plataformas. **Si falla**, se pasa sin preguntar a ExoPlayer solo en Android y la imagen fija en Windows.
- **El video:** silenciado y en bucle; se descarga una vez a la caché de la app y se reutiliza mientras no cambie la URL; mientras carga o si falla se ve la imagen estática del fondo; se pausa al salir de la pantalla o al pasar la app a segundo plano.
- **Nombre y avatar del Inicio** *(propuesta mía)*: los de la cuenta de PSN; si no hay, la primera cuenta vinculada. En el 3c se podrá elegir en Ajustes.
- **Definiciones de los KPIs** (sección 6.5):
  - completado medio = `meanCompletion` del grupo base de todos los juegos;
  - platinos/100 % = juegos con platino, o con el juego base completo si su plataforma no tiene platino (RA: completado o masterizado);
  - completados = juegos con todos sus logros, base y DLC;
  - logros totales = desbloqueos guardados.
- **Expositor de Steam** *(propuesta mía)*: por defecto, los juegos de Steam al 100 % ordenados por rareza media ascendente, con "N logros · M raros" (raro = menos de 10 % global). Elegirlos desde la app queda para el 3c.
- **"Últimas 2 semanas" de Steam:** se suma `playtime_2weeks` de `GetRecentlyPlayedGames` al pedir el perfil y se guarda en `nativeStats`, sin cambiar el esquema.
- **Insignias de Steam:** solo el número (la Web API no da imágenes).
- **Pantalla inicial:** Inicio.

## Enfoques considerados (reproductor)

- **A. Compose Media Player (elegido):** un solo componente para Android y Windows; el texto se dibuja encima del video. Riesgo: librería joven, depende de Compose 1.11.1; se verifica en la Tarea 1.
- **B. ExoPlayer solo en Android, imagen fija en Windows:** lo más seguro; es el plan de respaldo.
- **C. ExoPlayer + JavaFX en Windows:** descartado (unos 40 MB más, sin webm y no deja dibujar Compose encima).

## Lo que queda al constructor

Medidas, animaciones y cuántos juegos muestra cada carrusel o lista, siguiendo los bocetos ① y ②.
