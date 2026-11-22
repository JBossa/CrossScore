# Tracker de logros multiplataforma — Documento de diseño

*Fecha: 2026-11-22 · Estado: borrador para aprobación · Nombre del proyecto: provisional*

Bocetos de referencia (abrir en navegador):
- `bocetos/horizontal-v2.html` — las 4 pantallas aprobadas, en horizontal.
- `bocetos/widgets-y-vertical-v1.html` — widgets de Android y primera versión vertical (la vertical quedó descartada como diseño principal).

---

## 1. Qué es y por qué

Una app **nativa, personal y de código abierto** que junta en un solo lugar tus juegos, logros y trofeos de **PlayStation (PSN), Steam, RetroAchievements (RA) y Xbox**. Es lo que hoy hacen Exophase y PSNProfiles en la web, pero:

- **nativa**, pensada sobre todo para una **consola Android portátil en horizontal (AYN Thor)** y para PC con Windows, con iOS más adelante;
- con **widgets** para ver tu avance sin abrir la app;
- **sin servidor ni cuenta propia**: vinculas tus cuentas una vez y listo;
- con una UI/UX al nivel de la app de PlayStation, que es la referencia visual del dueño.

Lo que el dueño más revisa hoy, y por tanto lo que la app debe dejar a mano:
- porcentaje de completado y cantidad de juegos completados (PSNProfiles);
- **cuánto tardó en sacar el platino** de cada juego (PSNProfiles);
- diferenciar el **juego base de los packs de DLC**, cada uno con su propio conteo (PSNProfiles);
- la pantalla de un juego al estilo app de PS: ganados / disponibles, trofeos por tipo, tu nombre y **fecha y hora** de cada trofeo;
- la **personalización del perfil** al estilo Steam: fondo animado (GIF/video), insignias, nivel;
- las **estadísticas** de PSNProfiles (donas, progresión, actividad mensual, historial de nivel), aunque no las mire a diario.

## 2. Objetivos, no-objetivos y anti-objetivos

**Objetivos (v1)**
1. Vincular PSN, Steam, RA y Xbox con el menor esfuerzo posible y sincronizar todo su historial.
2. Cuatro pantallas principales: **Inicio unificado**, **Perfil propio por plataforma**, **Detalle de juego**, **Estadísticas**, más la **Lista de juegos**.
3. Diseño **horizontal primero** (1920×1080), navegable **con mando y con táctil**.
4. Cuatro **widgets de Android**: anillo de completado, juego actual, últimos desbloqueos y tarjeta de estadísticas.
5. App de escritorio para Windows con las mismas pantallas.
6. Arquitectura lista para sumar iOS y más plataformas (GOG, etc.) sin rehacer nada.

**No-objetivos (fuera de la v1)**
- iOS (la arquitectura lo permite; se construye después).
- Soporte para la **segunda pantalla** de la AYN Thor.
- GOG, Epic, Google Play Games, Nintendo, Ubisoft, EA.
- Funciones sociales: amigos, comparaciones, rankings mundiales o por país (necesitarían datos de otros usuarios).
- Guías o "trophy advisor".
- Sincronizar ajustes o tema entre dispositivos; cada dispositivo se configura por su cuenta.
- Notificaciones push de nuevos logros.
- Panel de widgets de Windows 11.

**Anti-objetivos (si pasa esto, fracasó aunque funcione)**
- Que haga falta montar o pagar un servidor.
- Que vincular una cuenta exija pasos técnicos confusos sin guía clara dentro de la app.
- Guardar claves o tokens en texto plano.
- Que se sienta como un panel web genérico en vez de una app de consola: debe ser fluido, oscuro, con carátulas grandes y estilo app de PS.
- Que en la AYN Thor haya que tocar la pantalla para algo: **todo debe poder hacerse con el mando**.

## 3. Restricciones

- **Uso personal y código abierto.** Cada usuario aporta sus propias credenciales y claves. Ninguna clave va dentro del código ni del binario.
  - *Aclaración (propuesta mía):* esta regla aplica a los **secretos del usuario**: clave de Steam, clave de RA, NPSSO y tokens. **No** aplica a los **client IDs públicos de OAuth**, que pueden ir en el código:
    - el client ID de la app de Sony que usan `psn-api` y todos los clientes de PSN, sin el cual el intercambio NPSSO → token no funciona;
    - un registro de app de Azure del propio proyecto para el login de Microsoft/Xbox, como cliente público sin secreto, con device code flow o redirect local, como hacen otros proyectos libres.
- **Distribución (propuesta mía):** solo **GitHub Releases**: APK firmado con la clave del propio proyecto, instalado a mano en la AYN Thor, y un instalador o zip para Windows sin firma de código. **Fuera de Play Store y F-Droid**: la Play Store probablemente rechazaría el login de PSN y F-Droid exige otras condiciones. Con licencia MIT, se evitan dependencias GPL.
- **Formato de pantalla en v1 (propuesta mía):**
  - **Android:** fijo en horizontal 16:9, sin vertical ni versión para teléfono por ahora.
  - **Windows:** ventana redimensionable con tamaño mínimo 1280×720. La misma maquetación horizontal se estira; no hay una disposición distinta.
  - El vertical queda para después, junto con iOS.
- **Sin backend.** Cada dispositivo consulta las APIs directamente, guarda todo en una base local y los widgets leen de esa base.
- **PSN no tiene API pública.** Se usa la API interna que usa la app oficial (la misma que usan Exophase, PSNProfiles y la librería `psn-api`), autenticando con el token NPSSO del propio usuario. Está en zona gris de los términos de Sony y puede romperse. El dueño lo acepta para uso personal. El conector debe quedar aislado para poder arreglarlo sin tocar el resto.
- **Steam** requiere una clave de Steam Web API del usuario (gratis) y que su perfil tenga públicos los "detalles de juego".
- **Steam no separa logros de DLC** en su API: todos vienen juntos en un solo set. Solo PSN (grupos de trofeos) y RA (sets por juego o subsets) permiten distinguir base y DLC.
- **Pantalla principal:** AYN Thor, Android, 1920×1080 en horizontal, con controles integrados (D-pad, A/B/X/Y, L1/R1, sticks).

## 4. Enfoques considerados

| Enfoque | A favor | En contra |
|---|---|---|
| **A. Kotlin Multiplatform + Compose Multiplatform** ✅ **elegido** | Un solo lenguaje para el núcleo (conectores, base de datos, sincronización) y la UI de Android y PC. Los widgets de Android (Glance) usan el núcleo directamente y pueden sincronizarse solos. iOS reutiliza el núcleo desde SwiftUI. | El escritorio corre sobre la JVM, así que pesa más. Compose en iOS es más joven. |
| B. Flutter (Dart) | Es la forma más rápida de pulir la UI y las animaciones. | Los widgets van aparte en Kotlin y Swift y no pueden reutilizar la lógica de Dart. La actualización en segundo plano es frágil. Los widgets son centrales al proyecto. |
| C. Núcleo en Rust + UI nativa por plataforma (UniFFI) | Lo más nativo, con los mejores widgets. | Tres interfaces que mantener. Desproporcionado para un proyecto personal. |

Se descartaron Electron/Tauri, React Native y .NET MAUI: con ninguno salen bien los widgets nativos ni el trabajo en segundo plano.

**Decisión del dueño: A.**

## 5. Lo que el dueño decidió

- **Plataformas v1:** PSN, Steam, RetroAchievements y Xbox. GOG y otras después, como módulos.
- **Sin servidor**; cada usuario pone sus propias claves.
- **Monorepo**, con varios lenguajes si hace falta (Kotlin + Swift para widgets de iOS más adelante).
- **Tecnología:** Kotlin Multiplatform + Compose Multiplatform.
- **Horizontal primero**, para la AYN Thor. La segunda pantalla queda para después.
- **Estructura híbrida:**
  - **Inicio global**: es la vista por defecto cuando no hay una plataforma seleccionada. Muestra tus números sumados de todas las cuentas, tus 4 perfiles (cada uno con **su foto y su usuario reales**) y **jugado recientemente de todas las plataformas mezclado, con la plataforma marcada claramente en cada juego** (insignia sobre la carátula: PS5, PS4, Steam, RA + consola, Xbox).
  - Al entrar a una plataforma se ve **su perfil propio con estilo nativo**: Steam con su fondo, nivel, insignias y expositor; PSN con nivel y trofeos por tipo; RA con puntos y masterizados; Xbox con Gamerscore.
- **Las cuatro pantallas de `bocetos/horizontal-v2.html` quedaron aprobadas:** Inicio, Perfil de plataforma, Detalle de juego, Estadísticas.
- **Widgets de Android:** los cuatro (anillo de completado, juego actual, últimos desbloqueos, tarjeta de stats).

## 6. Diseño

### 6.1 Arquitectura

```
┌──────────────── App (Android / Windows / iOS después) ─────────────────┐
│  UI Compose Multiplatform  (pantallas, tema, navegación por mando)     │
│        │                                                               │
│  ViewModels / estado  ── lee ──►  Repositorio local (SQLite)  ◄─ lee ─ Widgets
│        │                               ▲                               │
│        └─► Motor de sincronización ────┘                               │
│                 │                                                      │
│     ┌───────────┼───────────┬───────────┐                              │
│   Conector    Conector    Conector    Conector     (interfaz común)    │
│     PSN        Steam        RA         Xbox                            │
└─────┼───────────┼───────────┼───────────┼──────────────────────────────┘
      ▼           ▼           ▼           ▼
   API PSN    Steam Web    RA Web API   Xbox Live
  (interna)      API                   (o OpenXBL)
```

- **Local primero.** La UI y los widgets nunca llaman a la red; solo leen la base local. Solo el motor de sincronización habla con las APIs.
- **Conectores** detrás de una interfaz común, más o menos así: `vincular()`, `perfil()`, `juegos(desde)`, `logrosDeJuego(id)`, `rarezas(id)`. Cada uno traduce su API al modelo común. Sumar GOG después es escribir un conector nuevo.

### 6.2 Estructura del monorepo (propuesta mía)

```
/shared
  /core        modelos de dominio, normalización, cálculos (completado, rango, tiempo al platino, nivel PSN)
  /data        base de datos, motor de sync, almacenamiento seguro (expect/actual)
  /connectors  psn/, steam/, retroachievements/, xbox/
  /ui          pantallas Compose Multiplatform, tema, componentes, gráficas
/androidApp    app Android + widgets Glance + WorkManager
/desktopApp    app Windows (Compose Desktop) + bandeja del sistema + mini ventana flotante
/iosApp        (después) app iOS + widgets SwiftUI/WidgetKit
/docs
```

### 6.3 Vinculación de cuentas

Hay un asistente de primer uso: eliges la plataforma y sigues pasos guiados, con capturas o instrucciones dentro de la app. Las credenciales van al almacén seguro del sistema (Android Keystore, Windows Credential Manager/DPAPI y, más adelante, iOS Keychain).

| Plataforma | Qué pone el usuario | Cómo funciona |
|---|---|---|
| **PSN** | Inicia sesión en Sony una vez | **Android:** WebView embebido con el login de Sony; al terminar, la app lee el NPSSO y lo cambia por access + refresh token, que se renueva solo (el refresh dura unos 2 meses; al vencer, la app pide volver a iniciar sesión). **Windows:** como Compose Desktop no trae WebView, se abre el navegador con una guía para copiar el NPSSO y pegarlo (o se usa un WebView embebido si el constructor lo integra sin complicaciones). |
| **Steam** | Usuario o URL de perfil + clave de Steam Web API | La app resuelve el SteamID desde el usuario o la URL. Enlace directo a la página para obtener la clave y aviso si el perfil no es público. |
| **RA** | Usuario + clave web | Enlace directo a la configuración de RA donde está la clave. |
| **Xbox** | Login de Microsoft (preferido) u OpenXBL con clave gratis | El constructor elige según lo que resulte más estable. |

### 6.4 Modelo de datos común (esbozo)

- **Cuenta**: plataforma, id externo, usuario, avatar, datos nativos del perfil (nivel PSN, nivel e insignias de Steam, fondo equipado de Steam, puntos de RA, Gamerscore), estado del token y última sincronización.
- **Juego**: plataforma, id externo, título, carátula, subplataforma (PS4/PS5/PS3/Vita, SNES/GBA…, Xbox Series…), última vez jugado y horas si existen.
- **Grupo de logros**: pertenece a un juego. Puede ser `base` o un DLC con su nombre. En Steam y Xbox hay un solo grupo, porque la API no los separa.
- **Logro**: grupo, nombre, descripción, ícono, tipo o valor (platino/oro/plata/bronce en PSN, puntos en RA más hardcore/softcore, Gamerscore en Xbox, ninguno en Steam), rareza global en %, y si está oculto.
- **Desbloqueo**: logro, fecha y hora exactas.
- **Instantánea de perfil**: fecha + valores (nivel, totales), guardada en cada sincronización para el historial.

### 6.5 Métricas calculadas

- **Completado de un juego** = ganados / disponibles. Se calcula aparte para el juego base y para cada DLC.
- **Completado medio** = promedio del % de los juegos con al menos un logro ganado. Así lo hace PSNProfiles y así lo quiere el dueño. Se ve global y por plataforma.
- **Juego completado:** 100% del juego base. Si tiene platino, cuenta el platino.
- **RetroAchievements (decidido por el dueño):**
  - Un logro cuenta como ganado si se obtuvo en **hardcore o en softcore**. Si se obtuvo en los dos, se usa la fecha más antigua.
  - Se guardan ambas fechas, para que la app pueda mostrar las insignias "Hardcore" y "Masterizado".
  - Para cada juego se guardan los estados de RA: beaten (softcore o hardcore), completado (100% en softcore) y masterizado (100% en hardcore).
  - Para el completado, los rangos y las métricas, *beaten* **no** cuenta como juego completado *(propuesta mía)*. Se muestra aparte como "Terminados (beaten): N" en el perfil de RA y en Estadísticas.
  - El equivalente a "platino" en RA es completado o masterizado.
- **Tiempo al platino / al 100%** = desde el primer desbloqueo del juego hasta el platino o el último logro del set base. Se muestra como "3 semanas, 2 días".
- **Rango S–F por juego** *(propuesta mía, PSNProfiles usa datos de otros jugadores que no tenemos)*: según tu % de completado del juego base. S = 100%, A ≥ 80%, B ≥ 60%, C ≥ 40%, D ≥ 20%, E > 0%, F = 0%. Los umbrales se pueden ajustar.
- **Rareza:** la categoría (Ultra raro < 5%, Muy raro < 10%, Raro < 20%, Poco común < 50%, Común ≥ 50%) sale del % global de cada plataforma.
- **Historial de nivel PSN:** se **reconstruye hacia atrás** desde las fechas de los trofeos, con los puntos de Sony (bronce 15, plata 30, oro 90, platino 300) y su tabla de niveles. Desde ahí se mantiene con las instantáneas. Para cada nivel alcanzado se guarda el trofeo que lo subió (como en PSNProfiles).
- **Progresión y actividad mensual:** se calculan desde las fechas de desbloqueo, así que el historial completo está disponible desde la primera sincronización.

### 6.6 Sincronización

- **Primera sincronización:** completa, con barra de progreso por plataforma. Puede tardar varios minutos (cientos de juegos). Si se interrumpe, se retoma desde donde quedó.
- **Siguientes:** incrementales, solo juegos con actividad nueva (PSN ordena por última actualización; Steam usa juegos recientes y horas jugadas; RA usa logros recientes; Xbox usa su historial).
- **Cuándo se sincroniza:**
  - **Android:** WorkManager cada ~2 h, configurable, y botón "Sincronizar" (Y en el mando).
  - **Windows:** mientras la app o la bandeja esté abierta, con el mismo intervalo.
- Se respetan los límites de cada API: cola con pausas y reintento con espera creciente.
- Si un conector falla, por ejemplo con un token vencido, **no bloquea a los demás**. La plataforma afectada se marca en Inicio con un aviso y un botón para volver a vincular.

### 6.7 Pantallas (ver `bocetos/horizontal-v2.html`)

Para todas las pantallas:
- Tema oscuro con tarjetas redondeadas, al estilo de la app de PS.
- Riel de navegación a la izquierda: Inicio, Juegos, Estadísticas, Ajustes y accesos directos a cada plataforma.
- Barra inferior con los botones del mando disponibles.
- **Foco visible** (borde blanco y halo) en el elemento activo.
- L1/R1 cambian de sección o pestaña, A abre, B vuelve, X ordena o filtra, Y sincroniza.
- El táctil funciona igual.

1. **Inicio (vista global).**
   - Banner con el tema del usuario (imagen, GIF o video animado).
   - Avatar y nombre, más KPIs globales: completado medio, platinos/100%, completados y logros totales.
   - Tarjetas de **tus perfiles**, cada una con la foto y el usuario reales de esa plataforma. Al pulsarla entras al perfil propio.
   - Carrusel **Jugado recientemente**, mezclado de todas las plataformas, con la insignia de plataforma sobre cada carátula y barra de progreso.
2. **Perfil propio de plataforma.**
   - Estilo nativo de cada una.
   - Steam: fondo equipado (incluso el animado), nivel, insignias, expositor de completista, juegos, % medio y actividad reciente.
     - *Fuente de datos (propuesta mía): **sin scraping de steamcommunity.com**.* Todo sale de la Web API:
       - nivel e insignias: `GetSteamLevel` y `GetBadges`;
       - fondo y marco equipados: `IPlayerService/GetProfileItemsEquipped`;
       - juegos y horas: `GetOwnedGames` y `GetRecentlyPlayedGames`.
     - La "media de obtención", los juegos al 100% y los "N raros" (logros ganados con menos del 10% global) **se calculan localmente**.
     - El **expositor** muestra por defecto tus juegos al 100% más raros, y puedes elegir cuáles desde la app. No copia el que configuraste en Steam, porque la API no lo expone.
   - PSN: nivel con su progreso, trofeos por tipo y jugados recientemente al estilo app de PS.
   - RA: puntos (hardcore y softcore), juegos masterizados y beaten, y consola de cada juego.
   - Xbox: Gamerscore y juegos completados.
3. **Lista de juegos.**
   - Todas las plataformas o filtrada por una.
   - Orden: reciente, % completado, rareza o alfabético. Filtros: en progreso, completados, sin empezar.
   - Cada fila muestra carátula, plataforma, progreso, trofeos por tipo, rango y **"Platino en X"** cuando aplica.
   - Los DLC aparecen como subconteo bajo el juego.
4. **Detalle de juego (dos columnas).**
   - **Izquierda, fija:** arte, ganados / disponibles con anillo, trofeos por tipo, "Platino en X" con fechas de primer trofeo y platino, rango y gráfica de avance en el tiempo.
   - **Derecha:** pestañas **Juego base / cada DLC** (L1/R1) con la lista de logros: ícono, nombre, descripción, tipo, **fecha y hora**, % y categoría de rareza.
   - Se ordena por fecha, rareza o tipo, y se pueden ocultar los ganados.
   - Los no ganados se ven atenuados. Los ocultos muestran "Logro oculto" con opción de revelar.
   - Arriba de la lista va el **trofeo más raro ganado**.
5. **Estadísticas.**
   - Filtro: Todo / PS / Steam / RA / Xbox.
   - Arriba, donas de juegos por plataforma o subplataforma, logros por tipo (o puntos), distribución de rareza, distribución de completado por tramos y distribución de rangos.
   - Abajo, **progresión acumulada**, **actividad mensual** e **historial de nivel PSN**.
   - Al pulsar A sobre una gráfica se amplía a pantalla completa con zoom.
6. **Ajustes:** cuentas vinculadas, intervalo de sincronización, tema (color de acento y fondo animado propio o el de Steam) y estado de la base de datos.

### 6.8 Widgets

**Android (Glance), leen la base local:**
- **Anillo de completado** (2×2): % medio global.
- **Juego actual** (4×2): último juego con actividad, progreso, logros que faltan y el **siguiente logro más fácil**, que es el no ganado con mayor % global.
- **Últimos desbloqueos** (4×2): feed de todas las plataformas con insignia y "hace X".
- **Tarjeta de stats** (4×2): platinos, completados, % medio y nivel PSN.

Al tocar un widget se abre la pantalla correspondiente. Los widgets se refrescan al terminar cada sincronización.

**Windows:** *(propuesta mía)* una **mini ventana flotante** opcional, siempre encima y con el tema del usuario, que muestra el anillo y el juego actual. Se abre desde la bandeja del sistema. Va en la v1 con prioridad baja.

### 6.9 Tecnologías (propuestas mías, el constructor puede ajustar)

- Kotlin Multiplatform y Compose Multiplatform (Android + Desktop JVM; iOS después).
- Ktor Client (HTTP), kotlinx.serialization y kotlinx.coroutines.
- SQLDelight o Room KMP para la base local.
- Coil 3 para imágenes, incluidos GIF animados. Para fondos en video (webm/mp4 de Steam) hace falta un reproductor por plataforma: ExoPlayer/Media3 en Android y, en escritorio, una opción sin licencia GPL (no VLCJ). Si en escritorio complica, se usa un fondo estático, que es el primer fotograma.
- Gráficas con Vico (si su versión multiplataforma alcanza) o dibujadas a mano con Canvas.
- Glance y WorkManager en Android.
- Koin para inyección de dependencias.
- Licencia: **MIT** *(propuesta mía)*.

### 6.10 Navegación con mando

- **Android:** Compose maneja el foco con el D-pad y las teclas `BUTTON_A/B/X/Y/L1/R1`. Cada pantalla define un foco inicial y un orden de foco lógico, y ningún elemento puede quedar inalcanzable.
- **Windows:** v1 con teclado y ratón. El mando en PC queda fuera de la v1.

## 7. Lo que queda a criterio del constructor

- La librería exacta de base de datos, gráficas y almacenamiento seguro.
- Los endpoints exactos de cada API y cómo paginar.
- Xbox: login de Microsoft directo u OpenXBL.
- PSN en Windows: pegar el NPSSO o un WebView embebido.
- Animaciones y transiciones, siguiendo el estilo de la app de PS.
- La reproducción de fondos animados en escritorio, si se complica.
- El orden de construcción. Sugerencia: núcleo y modelo → conector RA (el más simple) → Steam → PSN → Xbox → pantallas → widgets → escritorio.
