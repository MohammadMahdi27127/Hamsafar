plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.hamsafar.android.core.database"
    compileSdk = 35

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    api(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // Host-side SQLite executes the exact exported schema DDL and migration SQL.
    testImplementation(libs.sqlite.jdbc)
}

// Approved: Room schema export to versioned output; migrations are explicit
// versioned Migration objects (no destructive fallback).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
