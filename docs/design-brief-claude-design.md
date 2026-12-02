# Brief de Producto y Diseño Multiplataforma — **Logros**

> **Propósito de este documento:** Contexto completo y actualizado del aplicativo **Logros** para usarlo en **Claude Design** y diseñar una experiencia visual y de UX cohesiva, moderna y pulida en **Escritorio (Windows/macOS)**, **Android (teléfono vertical, tablet y consola portátil horizontal con mando)** e **iOS (iPhone, iPad y WidgetKit)**.

---

## 1. ¿De qué trata el aplicativo?

**Logros** *(nombre provisional)* es una aplicación **nativa, personal, de código abierto (MIT) y local-first** que reúne en un solo lugar todos tus videojuegos, logros y trofeos de múltiples ecosistemas:

- **PlayStation Network (PSN)**
- **Steam**
- **RetroAchievements (RA)**
- **Xbox**

Es el equivalente nativo a plataformas web como **Exophase** y **PSNProfiles**, pero diseñado con la estética inmersiva y cuidada de una app de consola moderna (referencia emocional: **PlayStation App** + personalización de **Steam**), sin depender de servidores externos ni crear una cuenta adicional.

### Propuesta de valor y principios clave
1. **Sin backend ni cuenta propia:** El usuario vincula sus cuentas una sola vez; la app consulta directamente las APIs, guarda todo en una base de datos SQLite local y cifra las credenciales en el almacén seguro del sistema (Keystore / DPAPI / Keychain).
2. **Local-first y rápido:** La interfaz y los widgets leen siempre desde la base local; la sincronización ocurre en segundo plano o bajo demanda.
3. **El arte del juego y del perfil son protagonistas:** Carátulas verticales (2:3), panorámicas (heroes), logos transparentes (vía **SteamGridDB** opcional) y fondos animados de perfil de Steam (video/GIF).
4. **Identidad híbrida:**
   - **Vista global unificada** (Inicio, Biblioteca, Estadísticas) donde conviven todas las plataformas claramente diferenciadas.
   - **Perfiles nativos por plataforma** que respetan el lenguaje y las métricas propias de cada ecosistema (nivel y trofeos en PSN, fondo animado y expositor en Steam, puntos hardcore y masterizados en RA, Gamerscore en Xbox).
5. **Multimodal de verdad:** Debe sentirse nativa y cómoda con **ratón y teclado** (Escritorio), **mando/D-pad** (consola portátil Android como AYN Thor) y **táctil a una mano** (smartphones Android y iPhone).
6. **Base tecnológica:** Monorepo en **Kotlin Multiplatform + Compose Multiplatform** (`:shared:core`, `:shared:data`, `:shared:connectors:*`, `:shared:ui`, `:androidApp`, `:desktopApp`, preparado para `:iosApp` y widgets nativos Glance / WidgetKit).

---

## 2. Ecosistemas integrados y particularidades de sus datos

El diseño debe acomodar con elegancia las diferencias entre plataformas sin romper la coherencia visual:

| Plataforma | Identidad visual base | Métrica principal | Particularidades clave |
|---|---|---|---|
| **PlayStation (PSN)** | Azul `#2D64E6` (trazo oscuro `#4F86F7`) | **Nivel de trofeos** + % al siguiente nivel | Trofeos por categoría: **Platino, Oro, Plata, Bronce**. Separa **Juego Base y DLCs** en grupos. Subplataformas (PS5, PS4, PS3, PS Vita). Historial de subida de nivel reconstruido por fechas. |
| **Steam** | Azul acero `#2A475E` (trazo oscuro `#66C0F4`) | **Nivel de Steam** + XP e insignias | Fondo de perfil equipado (**video animado MP4/WebM o imagen**). **Expositor de completista** (juegos al 100%). Horas jugadas. *La API no separa DLCs (un solo grupo) ni da rareza de tiers.* |
| **RetroAchievements (RA)** | Ámbar `#F2A33A` | **Puntos Hardcore** (y Softcore) | Distingue desbloqueos **Hardcore** vs **Softcore**. Estados de juego: **Masterizado** (100% HC), **Completado** (100% SC), **Terminado / Beaten** (no cuenta como 100%). Subplataforma = consola retro (SNES, GBA, PS1, N64, etc.). |
| **Xbox** | Verde `#1E9E3A` | **Gamerscore (G)** | Logros con valor numérico en G. Subplataformas (Xbox Series, Xbox One, 360, PC). Un solo grupo de logros por juego. |
| **SteamGridDB** *(opcional)* | — | Arte HD | Aporta **portadas verticales (2:3)**, **panorámicas/heroes** y **logos PNG transparentes** para cualquier juego, mejorando enormemente carátulas pixeladas o ausentes (especialmente en RA/Steam). |

---

## 3. Datos y métricas del dominio

Todo lo siguiente ya está calculado por el motor del núcleo (`:shared:core`) y disponible para mostrar en la UI:

- **Por juego:**
  - Progreso separado de **Juego base** y cada **DLC** (`ganados / totales` y `%`).
  - **Rango S–F** basado en el % del juego base (`S = 100%`, `A ≥ 80%`, `B ≥ 60%`, `C ≥ 40%`, `D ≥ 20%`, `E > 0%`, `F = 0%`).
  - **Tiempo al platino / al 100%** (ej. *"Platino en 3 semanas, 2 días"*), fecha del primer logro, ritmo medio y periodo activo.
  - **Logro más raro ganado** del juego.
  - **Gráfica de avance en el tiempo** (ejes X: fecha, Y: logros acumulados).
- **Por logro:**
  - Icono, nombre, descripción, estado (ganado / pendiente), fecha y hora exacta de desbloqueo (o *sin fecha* si la plataforma no la provee), badge **Hardcore** (RA), **Tier** (PSN) o **Puntos/G** (RA/Xbox).
  - **Rareza global (%) y categoría:** Ultra raro (`< 5%`), Muy raro (`< 10%`), Raro (`< 20%`), Poco común (`< 50%`), Común (`≥ 50%`).
  - **Protección contra spoilers:** Los logros ocultos no ganados muestran estado enmascarado (*"Logro oculto"*) con revelación individual o masiva explícita.
- **Globales y por plataforma:**
  - **Completado medio** (promedio del % de juegos con al menos 1 logro ganado, estilo PSNProfiles).
  - Total de **Platinos / Base 100%**, **Completados totales (Base + DLC)**, **Beaten (RA)**, **Logros totales**, **Juegos iniciados vs. totales**.
  - **Racha máxima** (días consecutivos ganando logros).
  - **Actividad semanal** (últimas 12 semanas) y **Actividad mensual interactiva** (6 meses, 12 meses, Todo) + **Progresión acumulada histórica**.
  - **Distribuciones:** Rareza, tramos de completado (`0%`, `1–24%`, `25–49%`, `50–74%`, `75–99%`, `100%`), rangos `S–F`, juegos por plataforma/subplataforma y logros por plataforma.
  - **Línea de tiempo de Nivel PSN:** Hitos de nivel con fecha y el trofeo exacto que subió de nivel.
  - **Récords y destacados:** Completado más rápido, más lento (con carátula) y Top 5 logros más raros (con icono).

---

## 4. Arquitectura de información y pantallas actuales

Actualmente la app cuenta con **5 secciones principales** (cada una conserva su propia pila de navegación) más **flujos modales/secundarios de vinculación**:

### 4.1 Armazón / Navegación actual
- **Barra lateral izquierda** (en ancho ≥ 1000 dp: expandida `232 dp`; por debajo: riel de iconos `76 dp`):
  1. Logo **Logros**
  2. **Inicio**
  3. **Juegos**
  4. **Estadísticas**
  5. Bloque **Perfiles** (una fila directa por cada cuenta vinculada con avatar + nombre + insignia de plataforma) + botón **+ Agregar perfil**
  6. Pie fijo: estado de **Sincronización** (punto de estado: OK / sincronizando / error / nunca + *"hace X min"*, clicable para sincronizar) y **Ajustes** (con punto rojo de alerta si hay errores de sincronización).
- **Línea discreta de pistas de botones** abajo a la derecha (en modo mando/teclado).

---

### 4.2 Inventario de pantallas

#### 1. **Inicio** *(Dashboard global)*
- **Estado vacío (sin cuentas):** Tarjeta centrada con llamada a la acción *"Vincula una cuenta para empezar"* → **Agregar perfil**.
- **Hero / Juego Destacado (a toda anchura):**
  - Muestra hasta los 5 últimos juegos jugados (navegables con L1/R1 o paginador).
  - Fondo panorámico (SteamGridDB hero → fallback fondo/video de Steam → degradado del acento) sobre escenario oscuro para garantizar contraste de logos.
  - Saludo personalizado (*"Hola, <usuario>"*) + resumen (*"N plataformas · sincronizado hace X"*), pastilla *"Sigue jugando"*, logo o título del juego, barra de progreso (`37% · 19/51`) y CTA principal **Ver logros**.
- **Panel de Progreso y Actividad semanal:**
  - Anillo de completado medio + 3 KPIs (Platinos/100%, Completados, Logros totales).
  - Gráfica compacta de actividad de las últimas 12 semanas (clicable para abrir **Estadísticas**).
- **Jugado recientemente:** Carrusel horizontal de portadas verticales (2:3) con plataforma, % y barra de progreso.
- **Bloque inferior (2 columnas en ancho, apilado en estrecho):**
  - **Actividad reciente:** Feed cronológico de los últimos logros desbloqueados en todas las plataformas (icono, nombre, juego · plataforma, tier/puntos, *"hace X"*).
  - **Resumen por plataforma:** Tarjetas compactas por cuenta vinculada (avatar, badge de plataforma, usuario, dato principal y barra de completado en color de marca) → abre el Perfil.
  - **Próximo objetivo:** El juego en progreso más cerca del 100% (*"Te faltan 2 logros para completar X"*) → abre el Detalle del juego.

#### 2. **Juegos** *(Biblioteca unificada)*
- **Cabecera:** Título *"Juegos"* + contador total filtrado (ej. *"248 juegos"*).
- **Barra de controles en pastillas (pills):**
  - Filtro de plataforma: `Todas` | `PS` | `Steam` | `RA` | `Xbox` (solo vinculadas).
  - Filtro de estado: `Todos` | `En progreso` | `Completados` | `Sin empezar`.
  - Selector de orden: `Reciente` | `% completado` | `Alfabético`.
  - *(Oportunidad para rediseño: evaluar añadir búsqueda rápida en escritorio/móvil sin estorbar al mando).*
- **Cuadrícula adaptativa de portadas verticales (2:3):**
  - Carátula HD, insignia circular de **Rango (S–F)** en una esquina (S en oro), título, subplataforma/plataforma, porcentaje y barra de progreso.

#### 3. **Detalle de Juego**
- **Hero panorámico superior** (siempre oscuro): Arte panorámico + logo/título + subtítulo + fila desplazable de pastillas: plataforma, `%`, `ganados/total`, puntos, desglose de trofeos por tier (PSN), rango y *"Platino en X"*.
- **Barra de pestañas y acciones:**
  - Pestañas de grupo: **Juego base** + cada **DLC** (PSN/RA).
  - Pastillas de acción: `Orden: Fecha / Rareza / Tipo`, `Revelar ocultos / Ocultar spoilers`, `Ocultar ganados`, y botón **Métricas**.
- **Zona principal (Maestro–Detalle):**
  - **Cuadrícula de insignias de logros:** Los no ganados aparecen atenuados; el logro más raro ganado lleva marca especial; los ocultos no ganados muestran candado/incógnita.
  - **Panel del logro seleccionado:** Lateral derecho (`300 dp`) en pantalla ancha, o franja compacta inferior en pantalla estrecha. Muestra icono grande, nombre, descripción, tier/puntos/Hardcore, fecha y hora exacta, barra + etiqueta de rareza y botón explícito `Revelar logro` / `Ocultar logro` para spoilers.
- **Hoja / Modal «Métricas»:**
  - Chips de hitos (Primer logro, Platino/100%, Ritmo medio, Periodo activo).
  - Gráfica de **Avance en el tiempo** con ejes X/Y.
  - Tarjeta de **Logro más raro obtenido**.
  - Barras de **Desglose por rareza** y **Trofeos por categoría (PSN)**.

#### 4. **Perfil de Plataforma** *(PSN, Steam, RA, Xbox)*
- **Banner panorámico** (siempre oscuro):
  - Fondo nativo (video animado o imagen equipada en Steam; avatar difuminado + resplandor del color de plataforma en PSN/RA/Xbox).
  - Avatar circular con anillo de color de plataforma + insignia, nombre de plataforma, nombre de usuario, pastillas extra (insignias en Steam, Beaten en RA) y bloque destacado con la **métrica principal** (Nivel circular + XP en Steam; Nivel + barra de progreso en PSN; Puntos HC en RA; Gamerscore en Xbox).
- **Tarjetas de métricas nativas** (con acento de la plataforma) + panel horizontal de **Trofeos por categoría** en PSN.
- **3 pestañas internas:**
  1. **Resumen:** Expositor de completista (carrusel de portadas al 100%, en Steam) + lista de **Actividad reciente** de esa plataforma.
  2. **Métricas:** Informe estadístico completo filtrado exclusivamente a esta plataforma.
  3. **Juegos (`N`):** Biblioteca completa de la plataforma con selector de orden (`Recientes`, `% Completado`, `A–Z`).

#### 5. **Estadísticas** *(Analíticas dedicadas)*
- **Cabecera + filtros por plataforma:** `General` + una pastilla por plataforma vinculada.
- **Cuerpo de analíticas (2 columnas en escritorio/horizontal ancho, 1 columna en móvil):**
  1. **Highlights / KPIs:** Anillo de completado medio + iniciados/totales + Platinos/Base 100%, Completados 100%, Logros totales, Racha máxima.
  2. **Actividad en el tiempo (estilo Screen Time):** Selector `6 meses` / `12 meses` / `Todo`, barras mensuales interactivas (tocar/enfocar muestra desbloqueos y completados del mes) con línea punteada de promedio.
  3. **Progresión acumulada:** Gráfica de línea histórica del crecimiento total de logros.
  4. **Tarjetas de distribución:** Rareza, Tramos de completado, Rangos S–F, Juegos por plataforma (o por subplataforma/consola al filtrar), Logros por plataforma.
  5. **Desglose específico por plataforma:** Trofeos y puntos PSN, Hardcore vs Softcore y premios RA, Gamerscore Xbox.
  6. **Línea de tiempo de Nivel PSN:** Evolución de niveles e hitos con el trofeo detonante.
  7. **Récords:** Platino/100% más rápido y más lento (con carátula clicable al juego) + Top 5 logros más raros (con icono clicable al juego).

#### 6. **Ajustes y Vinculación de Cuentas**
- **Columna de tarjetas en Ajustes:**
  1. **Apariencia:** Selector segmentado de modo (`Sistema` / `Claro` / `Oscuro`) + 6 muestras circulares de color de acento con vista previa en tiempo real.
  2. **Cuentas:** Lista de las 4 plataformas con estado (vinculada como `@usuario`, no vinculada o banner de error en rojo) y botones `Vincular / Volver a vincular` y `Desvincular`.
  3. **SteamGridDB (opcional):** Enlace directo para obtener clave, campo seguro colapsable cuando ya está guardada, botón `Descargar carátulas ahora` con barra de progreso dedicada, `Cambiar clave` y `Quitar`.
  4. **Sincronización:** Frecuencia automática (`30 min`, `1 h`, `2 h`, `6 h`, `12 h`, `Manual`), fecha de última sincronización, progreso detallado por plataforma en curso y botón `Sincronizar ahora`.
  5. **Base de datos local:** Chips informativos (cuentas, juegos con detalle/total, carátulas, logros, desbloqueos, sin fecha).
- **4 pantallas guiadas de vinculación (`LinkPsn`, `LinkSteam`, `LinkRa`, `LinkXbox`):**
  - **PSN:** WebView embebido de Sony en móvil/Android o guía paso a paso para pegar NPSSO en escritorio.
  - **Steam:** Usuario o URL de perfil + clave de Steam Web API (con enlace directo y aviso de privacidad).
  - **RetroAchievements:** Usuario + Web API Key (con enlace directo).
  - **Xbox:** Flujo OAuth de Microsoft (código de dispositivo con enlace + código copiable).

---

## 5. Sistema visual actual (punto de partida)

El diseño actual ya estableció una base personalizable y legible que puede evolucionarse y elevarse visualmente:

- **Modos:** `Sistema` (por defecto), `Oscuro` y `Claro`.
- **Base cromática actual:**
  - Oscuro: fondo `#0D0B14`, superficie vidrio `#171425` (88%), elevada `#1F1B31`, texto `#EEECF6`, atenuado `#A39EB8`.
  - Claro: fondo `#F5F4FA`, superficie vidrio `#FFFFFF` (92%), texto `#1C1930`, atenuado `#5B5670`.
- **6 Acentos predefinidos:**
  - **Morado** *(defecto)* `#7C3AED` / `#A78BFA`
  - **Azul** `#2563EB` / `#60A5FA`
  - **Cian** `#0E7490` / `#22D3EE`
  - **Verde** `#15803D` / `#4ADE80`
  - **Ámbar** `#B45309` / `#FBBF24`
  - **Rosa** `#BE185D` / `#F472B6`
- **Colores semánticos de trofeos:** Platino `#9FD3FF`, Oro `#E8B84A`, Plata `#C0C4CC`, Bronce `#D08A5A`.
- **Tipografía:** `Inter` (Regular, SemiBold, Bold).
- **Lenguaje de superficies:** Tarjetas tipo *glass* translúcidas con borde fino del acento; radios `16dp` (paneles), `14dp` (tiles), `50%` (pills).
- **Regla importante:** Las cabeceras con arte (**FeaturedHero**, **DetailHero**, **ProfileBanner**) y las insignias sobre portadas (**RankBadge**) mantienen siempre una **escena oscura** incluso en modo claro, para que los logos blancos de SteamGridDB y el arte cinematográfico nunca pierdan contraste.

### Oportunidades de mejora para el nuevo diseño
1. **Elevar la dirección artística:** Pasar de tarjetas glass funcionales pero algo uniformes a una jerarquía visual con mayor carácter editorial/gaming (profundidad, micro-interacciones, tipografía con cifras tabulares, mejor ritmo espacial y composición en gráficas y perfiles).
2. **Verdadero diseño adaptativo por plataforma:** Hoy el layout nace pensado solo para horizontal (16:9). Necesitamos una arquitectura visual nativa y cómoda para **smartphones en vertical (Android e iOS)**, **tablets/iPad**, **consola portátil horizontal con mando** y **escritorio amplio**.
3. **Pulir la densidad de información:** En pantallas ricas en datos (Detalle de juego, Estadísticas y Perfiles) lograr que sean escaneables de un vistazo sin sensación de saturación.
4. **Diseñar los Widgets** como extensión natural de la identidad de la app (Android Glance e iOS WidgetKit).

---

## 6. Requisitos de diseño por plataforma (Objetivo para Claude Design)

### A. Escritorio — Windows / macOS / Linux (`1280×720` mínimo hasta `4K / Ultrawide`)
- **Navegación:** Sidebar izquierda expandida (con opción de colapsar o adaptarse en ventanas medias), acceso directo a Inicio, Juegos, Estadísticas, Perfiles vinculados y estado de sincronización/Ajustes al pie.
- **Ergonomía desktop:**
  - Aprovechar el ancho para layouts maestro-detalle (en Detalle de juego: cuadrícula + inspector lateral fijo y generoso; en Estadísticas: grid bento equilibrado de 2–3 columnas).
  - Estados claros de `hover`, `active` y `focus` por teclado (navegable también con flechas, `Enter`, `Esc`, `F2`, `F3`, `F5`, `Ctrl+RePág/AvPág`).
  - Barras de filtros limpias en una sola línea, con posibilidad de búsqueda rápida de juegos/logros.
  - **Extra de escritorio (roadmap):** Mini ventana flotante siempre visible (overlay compacto con anillo de completado + juego actual) accesible desde la bandeja del sistema.

### B. Android — Consola Portátil Horizontal (ej. AYN Thor, `1920×1080` 16:9, mando integrado)
- **Navegación 100% con mando (sin tocar la pantalla):**
  - Riel lateral compacto de iconos y avatares (`~72–80 dp`) para maximizar el área útil horizontal.
  - **Foco visible inconfundible** (borde brillante + halo/glow y ligera elevación/escala) con suficiente margen entre elementos para no recortar el halo.
  - Controles: **D-pad / Stick** (mover foco), **A** (abrir/activar), **B** (volver; **nunca** cierra la app en raíces), **L1/R1** (destacados, plataformas o pestañas Base/DLC), **L2/R2** (cambiar sección), **X** (ordenar), **Y** (sincronizar), **Select/Start** (abrir Métricas).
  - Línea sutil de pistas de botones contextuales en la esquina inferior derecha.
- **Legibilidad a distancia de mano:** Tipografía cómoda, portadas y tarjetas proporcionadas a la altura disponible (evitar que una tarjeta quede cortada a medias al desplazar con D-pad) y animaciones ligeras a 60 fps sin blurs pesados en listas.

### C. Android — Teléfono Móvil (Vertical + Horizontal) y Tablet
- **Smartphone vertical (`360–430 dp` de ancho):**
  - **Navegación inferior (Bottom Bar):** 4–5 destinos claros (`Inicio`, `Juegos`, `Estadísticas`, `Perfiles` y acceso a `Ajustes` desde cabecera o tab). Los perfiles vinculados pueden seleccionarse mediante un carrusel/selector horizontal de avatares arriba de la vista de Perfiles.
  - **Inicio vertical:** Hero destacado en formato póster/panorámico adaptado, KPIs en grid 2×2 + anillo, carruseles horizontales con scroll suave para *Jugado recientemente* y *Resumen por plataforma*, feed vertical compacto para *Actividad reciente*.
  - **Juegos vertical:** Barra de búsqueda + chips deslizables horizontalmente para plataforma/estado/orden + cuadrícula de **2 o 3 columnas** de portadas 2:3.
  - **Detalle de juego vertical:** Cabecera colapsable con arte/logo, tabs deslizables Base/DLC, vista de lista detallada o cuadrícula de logros; tocar un logro abre un **Bottom Sheet** con toda su información (descripción, fecha, rareza, botón revelar spoiler). Botón/tab dedicado para **Métricas**.
  - **Estadísticas y Ajustes:** Tarjetas apiladas en una columna, gráficas táctiles con scrubbing/tap para ver valores exactos.
- **Tablet:** Rail lateral o sidebar en horizontal, 2 columnas en Inicio/Estadísticas y maestro-detalle en Juegos/Detalle.
- **Widgets de Android (Glance):**
  1. **Anillo de completado (2×2):** % medio global + total de platinos/100%.
  2. **Juego actual (4×2):** Carátula, progreso, logros restantes y el **siguiente logro más fácil** (no ganado con mayor % global).
  3. **Últimos desbloqueos (4×2):** Mini feed de los 3–4 logros más recientes de cualquier plataforma con badge y *"hace X"*.
  4. **Tarjeta de stats (4×2):** Platinos, completados, % medio y nivel PSN/métrica destacada.

### D. iOS — iPhone (Vertical), iPad y WidgetKit
- **Coherencia de marca + naturalidad iOS (HIG):**
  - Respetar **Safe Areas**, **Dynamic Island / Home Indicator**, objetivos táctiles ≥ `44×44 pt` y gestos nativos (swipe-back desde el borde izquierdo, pull-to-refresh para sincronizar, sheets con grabber superior).
  - **iPhone:** Tab Bar inferior traslúcida/flotante (estilo moderno iOS) con `Inicio`, `Juegos`, `Estadísticas`, `Perfiles` (+ icono de `Ajustes` y botón de sincronización con estado en la barra superior de Inicio o en Perfiles).
  - **iPad:** Sidebar adaptable / NavigationSplitView similar a escritorio, aprovechando el panel maestro-detalle en Detalle de Juego y Perfiles.
  - **Tipografía y microdetalles:** Mantener `Inter` (o emparejar armoniosamente con SF Pro en widgets/elementos nativos), cifras tabulares (`tabular-nums`) para porcentajes, puntos y conteos.
- **Widgets de iOS (WidgetKit):**
  - **SystemSmall:** Anillo de completado medio o Juego actual compacto.
  - **SystemMedium:** Juego actual + siguiente logro más fácil, o Últimos desbloqueos, o Tarjeta de KPIs.
  - **SystemLarge:** Mini dashboard (juego actual + últimos 3 logros + KPIs).
  - **Lock Screen (AccessoryCircular / Rectangular):** Anillo de % medio o contador de platinos/racha.

---

## 7. Estados clave, casos límite y restricciones de diseño

Para que el diseño funcione con datos reales (y no solo en un mockup ideal):

1. **Contraste garantizado en 12 combinaciones:** Modo Oscuro y Modo Claro × 6 colores de acento. Texto normal ≥ `4.5:1`; iconos, bordes interactivos y trazos de gráficas ≥ `3:1`.
2. **Fallbacks de arte elegantes:** Muchos usuarios no configurarán SteamGridDB al inicio, o algunos juegos retro/antiguos no tendrán panorámica ni logo. El diseño debe verse igual de bien usando solo carátula + degradado/glow del color de plataforma o acento.
3. **Estados vacíos y de carga:**
   - Primera apertura sin cuentas vinculadas (onboarding claro y atractivo).
   - Cuenta recién vinculada sincronizando por primera vez (progreso visible por plataforma y por descarga de carátulas).
   - Filtros sin resultados o juego sin logros sincronizados.
4. **Errores parciales no bloqueantes:** Si expira el token de PSN o falla la API de Xbox, el resto de plataformas sigue funcionando; mostrar indicador discreto en Ajustes y estado de error en la cuenta afectada sin romper el Inicio.
5. **Logros ocultos (anti-spoilers):** Nunca mostrar título, descripción ni icono revelador en miniaturas ni en el panel de inspección hasta que el usuario pulse explícitamente *Revelar*.
6. **Datos incompletos:** Algunos logros antiguos (PS3/Vita/Xbox) no tienen fecha de desbloqueo (`sin fecha`) o carecen de `% de rareza`. Las gráficas y chips deben indicar suavemente los elementos sin fecha sin distorsionar la línea temporal.
7. **Sin funciones sociales ni backend:** No incluir elementos de amigos, feeds globales de otros jugadores, rankings mundiales ni guías externas. Es un santuario personal de progreso gamer.

---

## 8. Qué pedirle a Claude Design (Guía de entregables)

Puedes usar este brief en Claude Design para solicitar iterativamente:

1. **Design System & Tokens:**
   - Sistema de color refinado (Oscuro + Claro + 6 acentos + colores de plataformas y trofeos), superficies *glass* con jerarquía clara, escala tipográfica con números tabulares, radios, espaciados, estados de foco para mando (glow/halo) y componentes clave (cover card 2:3, hero banner, pills, trophy chips, progress ring, barras de rareza, achievement tile).
2. **Pantallas en Escritorio (`1440×900`):**
   - Inicio, Biblioteca de Juegos, Detalle de Juego (con panel lateral + modal de Métricas), Perfil (ej. Steam con video/expositor y PSN con trofeos), Estadísticas, Ajustes + pantalla de vinculación.
3. **Pantallas en Consola Portátil Horizontal (`1920×1080` / `960×540 dp` con mando):**
   - Inicio, Juegos y Detalle de Juego mostrando el riel de iconos, el foco activo con halo y la barra de pistas de botones.
4. **Pantallas en Móvil Vertical — Android e iOS (`390×844`):**
   - Inicio, Juegos, Detalle de Juego (+ Bottom Sheet de logro y hoja de Métricas), Perfil, Estadísticas y Ajustes con navegación inferior nativa y variantes ligeras de ergonomía Android vs iOS.
5. **Suite de Widgets (Android Glance + iOS WidgetKit):**
   - Los 4 widgets principales en modo oscuro y claro.
