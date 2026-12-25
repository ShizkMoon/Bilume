pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    // The version catalog is auto-imported from gradle/libs.versions.toml as `libs`.
}

rootProject.name = "Bilume"

include(":app")

// Core
include(":core:model")
include(":core:common")
include(":core:network")
include(":core:auth")
include(":core:datastore")
include(":core:database")
include(":core:data")
include(":core:player")
include(":core:player-media3")
include(":core:offline")
include(":core:danmaku")
include(":core:danmaku-ui")
include(":core:designsystem")
include(":core:ui")
include(":core:navigation")

// Features
include(":feature:home")
include(":feature:bangumi")
include(":feature:dynamic")
include(":feature:messages")
include(":feature:search")
include(":feature:video")
include(":feature:profile")
include(":feature:login")
include(":feature:settings")

// Performance
include(":benchmarks")
include(":baseline-profile")
