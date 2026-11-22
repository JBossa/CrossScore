# logros

Seguidor de logros y trofeos (PSN, Steam, RetroAchievements, Xbox), de código abierto y escrito en Kotlin Multiplatform. Funciona en Android (solo horizontal) y en escritorio (Windows). Nombre provisional.

## Compilar y ejecutar

Requiere el JDK 21 (en esta máquina, el de Android Studio, fijado en `gradle.properties`) y el SDK de Android (`local.properties` con `sdk.dir`, no se versiona).

```
./gradlew :androidApp:assembleDebug   # APK de Android
./gradlew :desktopApp:run             # app de escritorio
./gradlew :shared:core:desktopTest    # pruebas de un módulo shared
```

## Módulos

`:shared:core`, `:shared:data`, `:shared:connectors:retroachievements`, `:shared:ui`, `:androidApp`, `:desktopApp`.

## Licencia

MIT.
