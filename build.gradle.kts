// Los alias de AGP y KGP con `apply false` y build-logic (que pone esos plugins en el classpath con
// libs.versions.agp y libs.versions.kotlin) deben usar las mismas versiones del catálogo
// gradle/libs.versions.toml: Gradle rechaza pedir con otra versión un plugin que ya está en el classpath.
plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinAndroid) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
}
