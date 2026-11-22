plugins {
    id("logros.kmp.library")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":shared:connectors:common"))
        }
    }
}

android {
    namespace = "dev.logros.connectors.steam"
}
