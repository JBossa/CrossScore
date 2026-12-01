# Plan 7 — Rediseño UX, Assets, Ajustes 3c, Estadísticas, Perfiles y Detalle de juego

**Fecha:** 2026-12-01  
**Base:** `feat/plan-6-core-ajustes-estadisticas` (consume directamente `UserPreferencesRepository`, `SyncEngine.runSnapshot`, `DatabaseStats`, `Stats.kt` y `StatsViewModel`).

---

## 0. Objetivos (los 10 puntos de feedback del usuario)

1. **Assets vectoriales propios** para las 4 plataformas (PlayStation, Steam, RetroAchievements, Xbox) y los 4 tipos de trofeo PSN (Platino, Oro, Plata, Bronce), reemplazando los recuadros de texto `PS`/`ST`/`RA`/`XB` y los bordes finos difíciles de distinguir.
2. **Ajustes — SteamGridDB y controles 3c:**
   - Hipervínculo directo a la página de API key de SteamGridDB (`https://www.steamgriddb.com/profile/preferences/api`).
   - Clave guardada colapsada («Clave vinculada» + botones «Cambiar clave» y «Quitar», igual que las cuentas vinculadas) en lugar de dejar el campo expuesto permanentemente.
   - Descarga dedicada de arte (`SyncEngine.syncArtOnly()` con lote completo, no limitado a 40 juegos) con botón **«Descargar carátulas ahora»** y progreso en vivo (`Arte X/Y`), ejecutándose directamente al guardar la clave sin esperar a re-sincronizar todas las cuentas.
   - Exponer los ajustes del Plan 6 ya implementados: intervalo de sincronización, cuenta principal, expositor de Steam (hasta 4 juegos elegibles), progreso detallado por plataforma y diagnóstico de la base de datos local.
3. **Inicio equilibrado y sin banners intrusivos:**
   - Igualar la altura visual entre la tarjeta de *Actividad reciente* (izquierda) y la columna de *Resumen por plataforma + Próximo objetivo* (derecha).
   - Quitar el banner rojo de sesión vencida (p. ej. token de PSN) del Inicio y mantenerlo en **Ajustes → Cuentas**, añadiendo un punto indicador discreto en el elemento **Ajustes** de la barra lateral cuando exista alguna cuenta con error.
   - Mejorar la gráfica de actividad en Inicio al estilo *Tiempo en pantalla* (eje Y con escala, línea punteada de promedio, etiquetas de semanas, total y promedio del periodo, e interacción/acceso directo a Estadísticas).
4. **Detalle de juego — Métricas reales y logros ocultos sin spoilers:**
   - Renombrar/hacer evidente el acceso a métricas («Métricas» en lugar de «Detalles» ambiguo) y enriquecer el panel/hoja con: gráfica de avance con **ejes X (fechas) e Y (logros y %)** y líneas guía, desglose por rareza, desglose por tipo/trofeo, ritmo de desbloqueos, logro más raro ganado y duración hasta completado.
   - Logros ocultos: hacer clic o enfocar un logro oculto **solo lo selecciona** (no lo revela al instante); en el panel de detalle aparece un botón explícito **«Revelar logro»** / **«Ocultar logro»**, y en la barra superior un botón global **«Revelar ocultos» / «Ocultar spoilers»**.
5. **Pantalla dedicada de Estadísticas (`Section.STATS`):**
   - Entrada propia en la barra lateral (`Inicio`, `Juegos`, `Estadísticas`, `Perfiles`, `Ajustes`).
   - Filtro **General / por plataforma**, tarjetas KPI destacadas, actividad estilo *Tiempo en pantalla* con selector de periodo (semanal/mensual/anual), progresión acumulada, donas/barras de distribución (rareza, completado, rangos S–F, plataformas/subplataformas), récords (racha más larga, completado más rápido/lento, top 5 más raros), desglose específico por plataforma e historial de nivel PSN.
6. **Perfiles enriquecidos por plataforma:**
   - Pestañas dentro del perfil: **Resumen y métricas** (stats nativos únicos de cada API + métricas de `StatsReport` de esa plataforma + expositor en Steam + actividad reciente) y **Todos los juegos** (lista completa de juegos de esa plataforma filtrable/ordenable y navegable al detalle).

---

## 1. Fases de implementación y commits

### Fase 1 — Assets vectoriales de plataformas y trofeos
- **Crear:** `shared/ui/src/commonMain/kotlin/dev/logros/ui/design/BrandIcons.kt`
  - Vectores `ImageVector` propios y nítidos (`PlatformLogo(platform)`, `TrophyTierIcon(tier)`):
    - `PlatformIcons`: PlayStation (emblema PS estilizado), Steam (biela/rueda característica), Xbox (esfera con X), RetroAchievements (escudo/trofeo retro).
    - `TrophyTierIcons`: copas diferenciadas con silueta y color propios para Platino (copa corona/diamante celeste), Oro (copa clásica dorada), Plata (copa plateada) y Bronce (copa bronce).
- **Modificar:**
  - `PlatformTag.kt`: mostrar el icono vectorial sobre el color de marca de la plataforma (conservando `contentDescription = platformLabel(platform)`).
  - `FramedIcon.kt`: reemplazar texto en la esquina por el icono vectorial compacto de la plataforma.
  - `AchievementGrid.kt` y `AchievementPanel.kt`: mostrar insignia de trofeo vectorial clara en esquina inferior derecha de cada logro de PSN (además del borde sutil) y junto al rótulo del tipo en el panel de detalle.
  - `DetailHero.kt` y `ProfileStats.kt`: usar `TrophyTierIcon` en los contadores de trofeos en lugar del carácter `●`.
- **Tests:** actualizar `PlatformTagTest.kt`, `FramedIconTest.kt` y añadir pruebas de `BrandIcons`.

### Fase 2 — Ajustes 3c, SteamGridDB mejorado y descarga dedicada de arte
- **Motor de arte dedicado (`SyncEngine.kt` + `SyncController.kt`):**
  - Añadir `SyncEngine.syncArtOnly(batchLimit: Int = Int.MAX_VALUE)` (mismo mutex `lock`, respeta `runExclusive`, actualiza `runSnapshot.art` en tiempo real para toda la biblioteca pendiente en lotes continuos sin cortar a 40 juegos).
  - Añadir `SyncController.syncArtNow()` para lanzar solo la descarga de arte desde Ajustes con estado visible.
- **SteamGridDB (`SettingsScreen.kt`):**
  - Botón/enlace «Obtener clave en SteamGridDB» que abre `https://www.steamgriddb.com/profile/preferences/api` con `LocalUriHandler`.
  - Cuando existe clave guardada y no se está editando: vista colapsada («Clave vinculada» + botones «Cambiar clave», «Descargar carátulas ahora» y «Quitar»). Al pulsar «Cambiar clave» se abre el campo de entrada + «Guardar» + «Cancelar».
  - Barra/texto de progreso en vivo cuando `runSnapshot.art.active` es `true` (`Arte X/Y`).
  - Al guardar nueva clave en `AppRoot.kt`: disparar `syncController.syncArtNow()` en lugar de una sincronización completa de todas las cuentas.
- **Controles Plan 6 en `SettingsScreen.kt`:**
  - Tarjeta **Sincronización:** selector de `SyncInterval` (`30 min`, `1 h`, `2 h`, `6 h`, `12 h`, `Manual`), progreso por plataforma (`runSnapshot.platforms`) y botón «Sincronizar ahora».
  - Tarjeta **Preferencias de perfil:** selector de cuenta principal (`Automático` o plataforma vinculada) y resumen/edición del expositor de Steam (selección de hasta 4 juegos completados).
  - Tarjeta **Base de datos local:** conteos de `DatabaseStats` (cuentas, juegos totales/con detalle/con carátula, logros, desbloqueos).
- **Tests:** actualizar y ampliar `SettingsScreenTest.kt`, `AppNavigationTest.kt` y añadir test de `SyncEngine.syncArtOnly()` en `SyncEngineArtTest.kt`.

### Fase 3 — Pulido de Inicio y traslado de alertas de token a Ajustes
- **Alertas de sesión caducada (`HomeScreen.kt`, `Sidebar.kt`, `AppShell.kt`, `AppRoot.kt`):**
  - Quitar las `AlertCard` rojas del cuerpo de `HomeScreen` (manteniendo `HomeUi.alerts` disponible en lógica y mostrando las alertas accionables en **Ajustes → Cuentas**).
  - Añadir indicador discreto (`settingsAlert: Boolean`) en el elemento **Ajustes** de `Sidebar` cuando haya cualquier error en `syncErrors`.
- **Alineación visual en Inicio (`HomeScreen.kt`):**
  - En disposición de 2 columnas, usar `Row(Modifier.height(IntrinsicSize.Min))` para que la columna derecha (*Resumen por plataforma* + *Próximo objetivo*) iguale la altura de *Actividad reciente* (y distribuir limpiamente el espacio / limitar filas de actividad a 6 para que ambas columnas queden balanceadas sin hueco muerto).
- **Gráfica de actividad estilo *Tiempo en pantalla* (`ActivityChart.kt`, `ProgressCard.kt`, `HomeScreen.kt`):**
  - Añadir línea punteada de promedio semanal, etiquetas en eje Y (`0`, `max`) y eje X (semanas/meses), cabecera con total de las 12 semanas y promedio semanal, tooltip/selección interactiva al tocar/enfocar una barra, y botón/acción para abrir **Estadísticas**.
- **Tests:** actualizar `HomeScreenTest.kt`, `HomePartsTest.kt`, `SidebarTest.kt` y `AppNavigationTest.kt`.

### Fase 4 — Detalle de juego: Métricas con ejes y logros ocultos sin spoilers
- **Logros ocultos (`GameDetailViewModel.kt`, `GameDetailLogic.kt`, `GameDetailScreen.kt`, `AchievementPanel.kt`):**
  - Hacer clic en un logro oculto de la cuadrícula **solo lo selecciona/enfoca** (no llama a `toggleReveal` automáticamente).
  - En `AchievementPanel`: botón explícito **«Revelar logro»** cuando está oculto y botón **«Ocultar logro»** cuando es un logro oculto revelado manualmente.
  - En `GameDetailViewModel` y barra superior de `GameDetailScreen`: acción global `toggleRevealAllHidden(keys)` → chip **«Revelar ocultos» / «Ocultar spoilers»** (visible solo cuando existen logros ocultos sin ganar en el juego).
- **Métricas del juego (`ProgressChart.kt`, `DetailsSheet.kt`, `GameDetailLogic.kt`, `GameDetailScreen.kt`):**
  - Renombrar el botón de la barra superior de «Detalles» a **«Métricas»** (con icono de analítica) para hacerlo descubrible de inmediato.
  - Añadir `GameMetricsSummary` a `DetailUi`: distribución por rareza de ganados/totales, desglose por tipo/trofeo, ritmo medio (logros/día o semana), logro más raro ganado, fecha de primer y último desbloqueo, y tiempo hasta completado.
  - Mejorar `ProgressChart`: ejes X (fecha inicial, intermedia y final) y eje Y (`0`, punto medio y total de logros + `%`), rejilla horizontal tenue, relleno degradado bajo la curva y leyenda clara.
- **Tests:** actualizar y ampliar `GameDetailScreenTest.kt`, `DetailSheetTest.kt`, `DetailPartsTest.kt`, `GameDetailLogicTest.kt` y `GameViewModelsTest.kt`.

### Fase 5 — Pantalla dedicada de Estadísticas (`StatsScreen`)
- **Navegación (`Navigator.kt`, `Sections.kt`, `Sidebar.kt`, `AppRoot.kt`):**
  - Añadir `Dest.Stats` y `Section.STATS` en el orden `HOME, GAMES, STATS, PROFILES, SETTINGS`, con icono de analíticas en `LogrosIcons.Stats` y elemento propio en la barra lateral.
- **Componentes de gráficas reutilizables (`shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/`):**
  - `ScreenTimeActivityCard.kt`: gráfica de barras interactiva estilo *Tiempo en pantalla* con selector de periodo (`Últimos 6 meses`, `Último año`, `Todo`), línea punteada de promedio, ejes X/Y etiquetados, selección de barra con desglose (logros + completados del mes) y tarjetas de total / promedio / mejor mes.
  - `CumulativeLineChart.kt`: curva de progresión acumulada con ejes X/Y y área degradada.
  - `DistributionCards.kt`: barras/donas de Rareza (incluyendo desconocida aparte), Buckets de completado, Rangos `S–F`, y Juegos/Desbloqueos por plataforma o subplataforma.
  - `PsnTimelineCard.kt`: curva de evolución de nivel PSN con hitos recientes y nota transparente de trofeos sin fecha cuando existan.
  - `HighlightsAndRecords.kt`: tarjetas KPI, racha máxima en días, completado más rápido y más lento, top 5 logros más raros y desglose nativo por plataforma.
- **Pantalla principal:** `shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsScreen.kt` consumiendo `StatsViewModel`.
- **Tests:** crear `StatsScreenTest.kt` y actualizar `NavigatorTest.kt`, `ShellLogicTest.kt`, `SidebarTest.kt`.

### Fase 6 — Perfiles completos (Resumen + Métricas + Todos los juegos)
- **Lógica y ViewModel (`ProfileLogic.kt`, `ProfileViewModel.kt`):**
  - Añadir `allGames: List<GameRowUi>` (todos los juegos de esa plataforma) y `metrics: StatsReport?` (calculado con `buildStatsReport` para esa plataforma) al estado del perfil, más stats nativos adicionales disponibles por API (PSN: progreso de nivel, desglose de trofeos y completado medio; Steam: nivel, XP restante, insignias, horas 2 semanas y expositor; RA: puntos hardcore/softcore, masterizados, completados y beaten; Xbox: Gamerscore, completados y media de completado).
- **UI (`ProfileScreen.kt`):**
  - Pestañas claras bajo el banner: **Resumen**, **Métricas** (distribución de rareza, rangos, actividad mensual y récords de esa plataforma) y **Todos los juegos (N)** (con ordenación rápida y clic para abrir el detalle).
- **Tests:** actualizar `ProfileLogicTest.kt` y `ProfileScreenTest.kt`.

---

## 2. Verificación obligatoria al finalizar

```bash
./gradlew "-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr" \
  :shared:data:verifyCommonMainLogrosDatabaseMigration \
  :shared:core:desktopTest \
  :shared:data:desktopTest \
  :shared:connectors:steamgriddb:desktopTest \
  :shared:ui:desktopTest \
  :desktopApp:compileKotlinJvm \
  :androidApp:assembleDebug
```
