# logros

Seguidor de logros y trofeos (PSN, Steam, RetroAchievements, Xbox), de código abierto y escrito en Kotlin Multiplatform. Funciona en Android (solo horizontal) y en escritorio (Windows). Nombre provisional.

## Compilar y ejecutar

Requiere el SDK de Android (`apps/android/local.properties` con `sdk.dir`, no se versiona) y un JDK 21 para el daemon de Gradle.

- El JDK del daemon está fijado de forma portable en `apps/android/gradle/gradle-daemon-jvm.properties` (`./gradlew updateDaemonJvm --jvm-version=21`). Gradle puede lanzarse con cualquier JDK 17+ (por ejemplo, el 25 del sistema): el daemon arranca siempre con un JDK 21.
- Si Gradle no encuentra un JDK 21 instalado, lo descarga solo (plugin `foojay-resolver-convention` en `settings.gradle.kts`).
- Para usar uno que ya tengas y Gradle no detecta (por ejemplo, el JBR de Android Studio), indícalo fuera del repositorio, en `~/.gradle/gradle.properties` o en la línea de comandos:

  ```
  org.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr
  ```

  No pongas `org.gradle.java.home` en el `gradle.properties` del proyecto: es una ruta de una máquina concreta.
- La distribución de Gradle del wrapper se valida con `distributionSha256Sum`.

```
cd apps/android
./gradlew :androidApp:assembleDebug   # APK de Android
./gradlew :desktopApp:run             # app de escritorio
./gradlew :shared:core:desktopTest    # pruebas de un módulo shared
```

## Módulos

`:shared:core`, `:shared:data`, `:shared:connectors:retroachievements`, `:shared:ui`, `:androidApp`, `:desktopApp`.

## Licencia

MIT.
