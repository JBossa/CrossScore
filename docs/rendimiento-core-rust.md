# Rendimiento del núcleo Rust frente a Kotlin

Medición del 3 de diciembre de 2026 en Windows 11 Pro (10.0.26300, compilación 26300), con un AMD Ryzen 7 7735HS de 8 núcleos y 16 hilos lógicos y 27,35 GiB de RAM física detectada por Windows.

| Versión | Commit medido | Fecha del commit |
|---|---|---|
| Kotlin, `main` | `c830446ab7d3fbf3121bffe071f1968c344de54d` | 1 de diciembre de 2026 |
| Rust, `feat/core-rust` | `66ed3e2c18583e14ee89647299856890885e8c2a` | 3 de diciembre de 2026 |

## Datos y método

El arnés usa copias consistentes de la base SQLite y fija la sincronización en manual. El núcleo se mide en release con 5 iteraciones de calentamiento y 30 medidas por operación. Cada capa de aplicaciones usa 10 arranques. La sincronización queda fuera del alcance de estas mediciones.

| BD | Juegos | Logros | Desbloqueos | Tamaño del archivo fuente (MB) |
|---|---:|---:|---:|---:|
| Real | 273 | 14 721 | 6 062 | 6,04 |
| Sintética `2000x30` | 2 000 | 60 000 | 35 700 | 17,74 |

Las tablas muestran la mediana y el percentil 95 de cada versión. El Δ se calcula sobre las medianas como `(Rust − Kotlin) / Kotlin × 100`. Un valor negativo indica que Rust tardó menos o usó menos memoria. El umbral de regresión para métricas equivalentes es Δ > 10 %.

El diseño de la fase 7 reserva `unlock_stats` y `database_stats` como referencia. El arnés actual también mide los observables Kotlin de ambas operaciones y permite comparar sus tiempos.

## Núcleo con la BD real

Resultados de la repetición con el emulador en pausa. Cada celda presenta mediana / p95 en ms.

| Métrica | Kotlin | Rust | Δ % |
|---|---:|---:|---:|
| `open_migrate` | 4,018 / 4,712 | 1,503 / 2,009 | −62,6 % |
| `game_list` | 512,387 / 688,853 | 24,288 / 41,647 | −95,3 % |
| `game_detail_top20` | 65,135 / 82,450 | 6,672 / 8,024 | −89,8 % |
| `recent_unlocks_50` | 1,328 / 2,301 | 0,203 / 0,225 | −84,7 % |
| `stats_report` | 17,726 / 30,383 | 1,756 / 2,077 | −90,1 % |
| `unlock_stats` (referencia) | 31,157 / 45,999 | 12,938 / 15,092 | −58,5 % |
| `database_stats` (referencia) | 1,472 / 2,055 | 0,121 / 0,140 | −91,8 % |

Ambas copias usan el esquema v6. `open_migrate` mide la apertura y la comprobación de versión en ese esquema.

## Núcleo con la BD sintética

Resultados con el emulador apagado. Cada celda presenta mediana / p95 en ms.

| Métrica | Kotlin | Rust | Δ % |
|---|---:|---:|---:|
| `open_migrate` | 3,794 / 4,393 | 1,180 / 1,351 | −68,9 % |
| `game_list` | 9 803,106 / 13 157,167 | 108,355 / 158,302 | −98,9 % |
| `game_detail_top20` | 43,353 / 54,833 | 4,343 / 5,781 | −90,0 % |
| `recent_unlocks_50` | 1,214 / 1,688 | 0,299 / 0,365 | −75,4 % |
| `stats_report` | 33,416 / 53,998 | 7,173 / 8,405 | −78,5 % |
| `unlock_stats` (referencia) | 143,881 / 188,505 | 96,970 / 105,208 | −32,6 % |
| `database_stats` (referencia) | 2,928 / 4,187 | 2,137 / 4,702 | −27,0 % |

## Apps de Windows

La medición empieza al lanzar cada ejecutable y termina cuando aparece una ventana principal con título. Los valores de memoria suman el proceso lanzado y sus descendientes tras 10 s, en MiB. El runtime de Compose se reconstruyó con todos los módulos del JDK. La ventana de Compose pertenece al proceso hijo que aloja la JVM. En la nueva app, WinUI, .NET y el núcleo Rust comparten el proceso principal. El flujo de vinculación de PlayStation inicializa WebView2 al abrir su visor y queda fuera de este arranque.

| Métrica (mediana / p95) | Kotlin | Rust | Δ % |
|---|---:|---:|---:|
| Arranque (ms) | 2 266,76 / 3 051,26 | 600,42 / 1 526,54 | −73,5 % |
| Working set a los 10 s (MiB) | 399,28 / 402,11 | 191,41 / 192,75 | −52,1 % |
| Memoria privada a los 10 s (MiB) | 648,88 / 655,76 | 117,61 / 118,72 | −81,9 % |

## App Android

Se midieron los APK de release verificados en `Pixel_7` (API 33) con firma de depuración e instalación vacía. La métrica es `TotalTime` de `adb shell am start -W`, con un arranque inicial descartado y `pm clear` y `am force-stop` antes de cada muestra.

| Métrica (mediana / p95) | Kotlin | Rust | Δ % |
|---|---:|---:|---:|
| Arranque en frío (ms) | 1 586,5 / 1 838,0 | 1 417,5 / 1 666,0 | −10,7 % |

El arnés completó los arranques y guardó `results.json`. La impresión de la tabla falló porque la salida de `adb install` quedó en el mismo valor que el resumen. Los tiempos de esta tabla proceden del objeto `cold_start_ms` guardado para cada versión. El resultado corresponde al emulador y al estado de instalación vacía.

## Optimización de `game_list`

El ensayo exploratorio sobre `2000x30` midió 13 673 ms en Rust y 14 806 ms en Kotlin. La comparación controlada de la optimización en Rust (10 ejecuciones, 2 de calentamiento) pasó de 7 140 ms de mediana y 7 354 ms de p95 a 142 ms y 176 ms, respectivamente. Una repetición en reposo dio 118 ms de mediana y 128 ms de p95. El cambio quedó integrado en `97055ba53d293964bb190ef3a24aea324ae1f2bc`.

La consulta original ejecutaba 17 subconsultas escalares correlacionadas por juego. En SQLite 3.53.4, `EXPLAIN QUERY PLAN` mostraba búsquedas por `(platform, unlocked_at)` en `idx_unlock_platform_unlocked_at` para las tres fechas de desbloqueo. El índice carece de `game_id`, por lo que SQLite podía recorrer todos los desbloqueos de una plataforma para buscar los de un juego, en particular al buscar un platino que no existía. Otras subconsultas volvían a recorrer los logros del juego hasta 13 veces.

El nuevo plan materializa `ach_agg`, `grp_agg` y `unlock_agg`. Cada agregado recorre una vez su tabla principal con un índice existente y agrupa por plataforma y juego. `ach_agg` busca el grupo y el desbloqueo de cada logro por clave primaria. La consulta final une las tres vistas agregadas y usa un árbol B temporal para la ordenación. Tres pruebas de equivalencia compararon los resultados de las dos consultas, incluidos los casos límite. El esquema sigue en la versión 6.

## Conclusiones

Todas las medianas de Rust mejoraron en las dos bases y en las capas de aplicaciones. `game_list` fue 21 veces más rápida en la base real y 90 veces en la sintética. Esta última quedó por debajo del objetivo de 200 ms. El p95 de `database_stats` en la base sintética subió de 4,187 a 4,702 ms, con una reducción del 27 % en la mediana.

En Windows, la reducción del 73,5 % corresponde al tiempo hasta la ventana con título. En el AVD, el arranque en frío bajó un 10,7 % con la instalación vacía.

## Cómo repetir la medición

Desde la raíz del repo, con las dos revisiones indicadas y sin compilaciones en segundo plano, usa el arnés de [scripts/bench](../scripts/bench/README.md). Para la capa de apps, copia `run.ps1` junto a él como `run.local.ps1` y aplica estos ajustes a la copia.

1. Añade `includeAllModules = true` en `nativeDistributions`, dentro del `desktopApp/build.gradle.kts` del worktree descartable, antes de `:desktopApp:createDistributable`. El runtime predeterminado omite `java.net.http` y la aplicación falla al crear el cliente Ktor.
2. En `Measure-DesktopApp`, comprueba el proceso lanzado y sus descendientes al buscar una ventana principal con título. El lanzador de Compose crea la ventana en un hijo. Registra el tiempo al detectar la ventana y usa su proceso para cerrarla.
3. En `Measure-AndroidApk`, envía la salida de `adb install` a `Out-Host` para que el valor devuelto contenga los tiempos. Con la salida original, extrae del JSON el elemento que tiene `cold_start_ms` en cada versión.

Para medir las apps, inicia `Pixel_9_Pro` o `Pixel_7` y comprueba `adb shell getprop sys.boot_completed`. Puedes pausar el AVD con `adb emu avd stop` durante la parte de Windows y reanudarlo con `adb emu avd start` al comenzar la fase Android. Apaga al terminar el AVD que arrancaste. Si existe `dist/windows/publish/Logros.exe`, verifica que sea de la revisión medida. El arnés publica WinUI en una carpeta temporal cuando falta ese binario.

```powershell
powershell -ExecutionPolicy Bypass -File scripts/bench/run.local.ps1 -Db "$env:APPDATA\logros\logros.db" -Runs 30 -AppRuns 10
powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Db "$env:APPDATA\logros\logros.db" -Runs 30 -SkipApps -SkipAndroid
powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Synthetic 2000x30 -Runs 30 -SkipApps -SkipAndroid
```

El arnés usa `VACUUM INTO` sobre la BD original abierta en modo de solo lectura. La copia queda fuera del repo, en `%TEMP%\logros-bench`, y se excluye `secrets.bin`. `scripts/bench/out/` está ignorado por Git. Sus JSON locales se sobrescriben en cada ejecución.
