pluginManagement {
    includeBuild("build-logic")
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "stockpilot"

include(
    "stockpilot-common",
    "stockpilot-infrastructure:database",
    "stockpilot-infrastructure:redis",
    "stockpilot-infrastructure:kafka",
    "stockpilot-modules:authentication",
    "stockpilot-modules:subscription",
    "stockpilot-modules:marketdata",
    "stockpilot-modules:watchlist",
    "stockpilot-modules:signals",
    "stockpilot-api",
    "stockpilot-app",
)

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}
