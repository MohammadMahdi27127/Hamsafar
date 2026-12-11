# Hamsafar Android (scaffold)

Modular Kotlin/Jetpack Compose app per Appendix D. `:app` + `:core:*` + `:feature:*`.
Each module currently contains only a README describing its boundary (see that README).

Build files are **intentionally absent**: namespace/applicationId and Kotlin/AGP/Gradle/Compose versions are BLOCKED/TBD (F.12 #5, B-08) and must be finalized by the architect / at bootstrap before any `build.gradle.kts` is created. Nothing here implements Planner, Scanner, Agent UI, permissions or sync.
