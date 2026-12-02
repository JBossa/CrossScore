pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com.android.*")
                includeGroupByRegex("com.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Permite a Gradle descargar el JDK 21 del daemon (gradle/gradle-daemon-jvm.properties) y de los toolchains.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com.android.*")
                includeGroupByRegex("com.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "logros"

include(":shared:core")
include(":shared:data")
include(":shared:connectors:common")
include(":shared:connectors:retroachievements")
include(":shared:connectors:psn")
include(":shared:connectors:xbox")
include(":shared:connectors:steam")
include(":shared:connectors:steamgriddb")
include(":shared:ui")
include(":core-bindings")
include(":androidApp")
include(":desktopApp")
