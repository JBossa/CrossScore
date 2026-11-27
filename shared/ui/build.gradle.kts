plugins {
    id("logros.kmp.library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":shared:core"))
            api(project(":shared:data"))
            api(project(":shared:connectors:retroachievements"))
            api(project(":shared:connectors:steam"))
            api(project(":shared:connectors:psn"))
            api(project(":shared:connectors:xbox"))
            api(project(":shared:connectors:steamgriddb"))
            api(libs.koin.core)
            api(libs.ktor.client.core)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.icons.extended)
            implementation(libs.compose.components.resources)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.composemediaplayer)
            implementation(libs.okio)
        }
        androidMain.dependencies {
            // Motor HttpURLConnection de Android (R9): sin OkHttp, que en Ktor 3.6 exige compileSdk 37.
            implementation(libs.ktor.client.android)
            implementation(libs.androidx.activity.compose)
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.sqldelight.sqlite.driver)
                implementation(libs.compose.ui.test)
                implementation(compose.desktop.currentOs)
            }
        }
        val desktopMain by getting {
            dependencies {
                implementation(libs.ktor.client.java)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

android {
    namespace = "dev.logros.ui"
}

compose.resources {
    packageOfResClass = "dev.logros.ui.resources"
}
