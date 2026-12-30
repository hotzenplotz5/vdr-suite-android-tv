pluginManagement {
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
}

rootProject.name = "vdr-suite-android-tv"

include(
    ":app",
    ":core:domain",
    ":core:security",
    ":core:network",
    ":core:player",
    ":core:ui",
    ":feature:home",
    ":feature:live",
    ":feature:recordings",
    ":feature:timers",
    ":feature:settings",
)
