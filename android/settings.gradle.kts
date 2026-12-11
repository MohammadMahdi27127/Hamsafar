// Module includes per Appendix D §D.2. Build/plugin versions and namespaces are
// BLOCKED/TBD (F.12 #5): no version catalog entries were invented in scaffold.
// Add pluginManagement/version catalogs only after architect finalizes versions.
rootProject.name = "Hamsafar"
include(
    ":app",
    ":core:common", ":core:model", ":core:designsystem", ":core:database",
    ":core:datastore", ":core:network", ":core:security", ":core:sync",
    ":core:notifications", ":core:tool-api", ":core:tool-runtime",
    ":core:permissions", ":core:testing",
    ":feature:chat", ":feature:planner", ":feature:scanner",
    ":feature:extensions", ":feature:settings",
)
