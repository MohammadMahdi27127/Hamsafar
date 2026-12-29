// Module includes per Appendix D §D.2. Versions/namespaces finalized by the
// architect (B-08 approved decisions): see gradle/libs.versions.toml (Gradle
// 8.9, AGP 8.7.2, Kotlin 2.1.21, KSP 2.1.21-2.0.2 (KSP2), Room 2.7.2, Coroutines
// 1.9.0; applicationId/namespace root app.hamsafar.android).
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Central dependency repositories for all modules. FAIL_ON_PROJECT_REPOS
// keeps modules from declaring their own repositories (none do), so
// resolution is governed solely from here.
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Hamsafar"
include(
    ":app",
    ":core:common", ":core:model", ":core:designsystem", ":core:database",
    ":core:datastore", ":core:network", ":core:security", ":core:sync",
    ":core:notifications", ":core:tool-api", ":core:tool-runtime",
    ":core:permissions", ":core:testing",
    ":feature:chat", ":feature:planner", ":feature:calendar", ":feature:scanner",
    ":feature:extensions", ":feature:settings", ":feature:addtask", ":feature:mytasks",
    ":feature:sms", ":feature:search", ":feature:auth", ":feature:voice-companion",
)
