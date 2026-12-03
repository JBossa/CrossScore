import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

// Convención de los módulos KMP de librería (Android + destino JVM `desktop` solo para pruebas). El namespace lo declara cada módulo.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
}

extensions.configure<KotlinMultiplatformExtension> {
    androidTarget()
    // Solo para las pruebas JVM; no hay app de escritorio desde la fase 7.
    jvm("desktop")
    jvmToolchain(21)
}

extensions.configure<LibraryExtension> {
    compileSdk = 36
    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
