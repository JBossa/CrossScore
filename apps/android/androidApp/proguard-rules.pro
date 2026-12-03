# Conserva las líneas de la traza para reconstruirla con el mapa de R8.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# JNI y JNA resuelven nombres de clases, métodos y campos en tiempo de ejecución.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }

# UniFFI genera estructuras y callbacks que JNA inspecciona por reflexión.
-keep class dev.logros.core.ffi.** { *; }

# JNA incluye integraciones de escritorio que Android no utiliza.
-dontwarn java.awt.**
