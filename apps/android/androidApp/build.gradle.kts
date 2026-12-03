plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "dev.logros.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.logros.android"
        minSdk = 29
        targetSdk = 36
        versionCode = 700
        versionName = "0.7.0"
        // Solo las ABIs para las que se compila el core en Rust: si el APK trajera otras (JNA trae
        // armeabi-v7a, x86…), esos dispositivos instalarían la app y se caería al no hallar liblogros_ffi.so.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared:ui"))
    implementation(project(":core-bindings"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.koin.android)
}
