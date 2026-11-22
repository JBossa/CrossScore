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
        versionCode = 1
        versionName = "0.1.0"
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
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.koin.android)
}

// Ktor 3.6.1 (ktor-client-okhttp) arrastra OkHttp 5.5.x, que exige compileSdk 37; con compileSdk 36 (AGP 8.13.2, R6) se fija 5.3.2.
configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "com.squareup.okhttp3") useVersion(libs.versions.okhttp.get())
    }
}
