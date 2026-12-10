pluginManagement {
    includeBuild("build-logic")
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "minerva-alpha"

include(
    "common",
    "infrastructure:database",
    "infrastructure:redis",
    "infrastructure:kafka",
    "modules:authentication",
    "modules:subscription",
    "modules:marketdata",
    "modules:watchlist",
    "modules:signals",
    "modules:alerts",
    "modules:ai",
    "api",
    "app",
)

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}
