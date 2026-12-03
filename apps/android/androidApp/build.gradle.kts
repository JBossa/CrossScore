plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
}

val releaseSigning = listOf(
    "LOGROS_KEYSTORE",
    "LOGROS_KEYSTORE_PASSWORD",
    "LOGROS_KEY_ALIAS",
    "LOGROS_KEY_PASSWORD",
).associateWith { name ->
    providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
}
val missingReleaseSigning = releaseSigning.filterValues { it == null }.keys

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

    signingConfigs.create("release") {
        storeFile = releaseSigning["LOGROS_KEYSTORE"]?.let { rootProject.file(it) }
        storePassword = releaseSigning["LOGROS_KEYSTORE_PASSWORD"]
        keyAlias = releaseSigning["LOGROS_KEY_ALIAS"]
        keyPassword = releaseSigning["LOGROS_KEY_PASSWORD"]
    }

    buildTypes.getByName("release").apply {
        signingConfig = if (missingReleaseSigning.isEmpty()) {
            signingConfigs.getByName("release")
        } else {
            logger.warn("Release firmado con la clave de depuración: faltan ${missingReleaseSigning.joinToString()}")
            signingConfigs.getByName("debug")
        }
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
