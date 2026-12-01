# Handoff — Reestructuración del Frontend (Planes 5a–5e)

Fecha: 2026-12-01  
Repositorio: `C:/Users/JuanBo/Projects/tracker-achievements`  
Rama activa: `feat/plan-5e-perfiles` (sacada desde `main` / `feat/plan-5-concepto-propio` en `5ddebaf`)

> **✅ Estado actual:** las 5 fases del rediseño (Planes **5a–5e**) están implementadas, compilando y con todas las suites en verde (`:shared:ui:desktopTest`, `:shared:data:desktopTest`, `:shared:core:desktopTest`, `:shared:connectors:steamgriddb:desktopTest`, `:desktopApp:compileKotlinJvm` y `:androidApp:assembleDebug`). `LegacyPanel` y `LogrosColors` ya fueron retirados por completo. Listo para pruebas manuales en escritorio y en la AYN Thor.

---

## 1. Dirección visual vigente (NO volver al estilo iiSU)

- **Especificación visual vigente:** `docs/superpowers/specs/2026-11-26-rediseno-concepto-propio-design.md`
- **Bocetos de referencia:**
  - `docs/superpowers/specs/bocetos/concepto-dueno-1-panel.png`
  - `docs/superpowers/specs/bocetos/concepto-dueno-2-destacado.png`
- **Comando Gradle (desde la raíz del repo):**
  - PowerShell: `.\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' <tareas>`
  - Bash / Git Bash: `./gradlew "-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr" <tareas>`
  - Ejecutar en escritorio: `.\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' :desktopApp:run`
  - Compilar APK debug (AYN Thor): `.\gradlew.bat '-Dorg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr' :androidApp:assembleDebug`

---

## 2. Estado general de la reestructuración (Planes 5a–5e)

| Plan | Alcance | Estado | Documento |
|---|---|---|---|
| **5a** | Tema personalizable (Sistema/Claro/Oscuro + 6 acentos), Armazón (barra lateral / riel), Ajustes | ✅ Terminado | `docs/superpowers/plans/2026-11-26-plan-5a-tema-armazon-ajustes.md` |
| **5b** | Conector y repositorio de arte SteamGridDB + ajuste de API key | ✅ Terminado | `docs/superpowers/plans/2026-11-26-plan-5b-steamgriddb.md` |
| **5c** | Inicio nuevo (destacado + panel) + cierre seguro del video nativo en escritorio | ✅ Terminado | `docs/superpowers/plans/2026-11-26-plan-5c-inicio.md` |
| **5d** | Juegos (cuadrícula de portadas) + Detalle de juego (héroe, pestañas, cuadrícula, panel lateral, hoja Detalles, memoria de foco/opciones) | ✅ Terminado (`322785e`..`5ddebaf`) | `docs/superpowers/plans/2026-11-30-plan-5d-juegos-detalle.md` |
| **5e** | Pantalla de Perfiles (banner con video/avatar, dato principal, tarjetas `glass`, expositor con `CoverCard`, actividad) + pantallas `Link*` en `glass` + retirada total de `LegacyPanel` y `LogrosColors` | ✅ Terminado en `feat/plan-5e-perfiles` | `docs/superpowers/plans/2026-12-01-plan-5e-perfiles.md` |

---

## 3. Checklist para probar ahora (escritorio + AYN Thor)

### Escritorio (`:desktopApp:run`)
1. **Inicio:** recorrer destacados con RePág/AvPág, probar el salto a Juegos y Perfiles desde las tarjetas y verificar el cierre limpio de la ventana con video de Steam activo.
2. **Juegos y Detalle:** cambiar filtros/orden (RePág/AvPág, F2), abrir un juego con DLC y logros ocultos, abrir/cerrar `Detalles` (F3 / Esc), cambiar de sección (Ctrl+AvPág/RePág) y comprobar que recuerda pestaña, orden y logro enfocado.
3. **Perfiles (nuevo en Plan 5e):**
   - Abrir cada perfil vinculado desde la barra lateral y cambiar entre ellos con RePág/AvPág.
   - Comprobar el banner de Steam (video de fondo + nivel + insignias + expositor de completista con portadas), PSN (nivel + barra + desglose de trofeos en oscuro y claro), RA (puntos hardcore + beaten) y Xbox (Gamerscore).
   - Comprobar modo **Claro** y **Oscuro** y los 6 colores de acento desde Ajustes (incluidas las pantallas de vincular `Link*`, ya sin `LegacyPanel`).
   - Verificar que `B`/`Esc` en la raíz de Perfiles no sale de la sección y que al volver desde un juego el foco regresa a la fila exacta.
4. **SteamGridDB con clave real:** pegar la clave en Ajustes → SteamGridDB, sincronizar y validar portadas/panorámicas/logos en Inicio, Juegos, Detalle y Perfiles.

### Hardware real (AYN Thor — APK en `androidApp/build/outputs/apk/debug/androidApp-debug.apk`)
- Recorrer el riel de iconos y L2/R2.
- Comprobar el ancho real en dp de la Thor para validar el umbral de `820.dp` de la tarjeta de progreso en Inicio y `680.dp` del banner de Perfiles.
- Verificar que `B` dentro del inicio de sesión web de PSN permita salir (botón «Cancelar») y nunca cierre la app.

---

## 4. Siguientes pasos después de tus pruebas

1. **Corregir cualquier detalle visual o de flujo** que encuentres en tus pruebas de escritorio / AYN Thor sobre `feat/plan-5e-perfiles`.
2. **Integrar `feat/plan-5e-perfiles` en `main`** (cuando apruebes las pruebas) y limpiar el worktree antiguo `t3/redisenar-pantalla-perfiles` (quedó en `3819739`, sin cambios).
3. **Pulido técnico opcional (deuda anotada en planes 5a–5d):**
   - `material-icons-extended` añade ~35 MB: copiar los iconos usados a `LogrosIcons` o activar R8 en release (Plan 5a).
   - Fijar tema oscuro de ventana en el manifiesto de Android para evitar destello claro al arrancar en frío (Plan 5a).
   - `PadButton` (Material) aún pinta velo gris al enfocar en Ajustes y pantallas de vincular (Plan 5c).
   - En Inicio: evitar el fotograma puntual con el destacado vecino al reordenar la lista exponiendo la clave del destacado en `HomeUi` (Plan 5c).
   - En Juegos: debounce opcional en `GameListViewModel` si la biblioteca crece mucho (Plan 5d).
   - Orden de paquetes menor: `design/PlatformTag` importa de `games` y `sync`; `AccountsCard` sigue en `AccountsScreen.kt` (Plan 5a).
   - Base de datos: índice en `unlock(unlocked_at)` si la biblioteca supera ~6000 filas (Plan 5c).
