plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "app.hamsafar.android.feature.scanner"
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
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:tool-api"))
    implementation(project(":core:network"))
    implementation(project(":core:permissions"))
    implementation(project(":core:designsystem"))
    // Room-backed local store (entities/DAO/migration in :core:database)
    // and WorkManager jobs (Phase 7 completion).
    implementation(project(":core:database"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    // @Preview annotation lives in ui-tooling-preview; it must be available in
    // all variants (release included), unlike the debug-only renderer.
    implementation("androidx.compose.ui:ui-tooling-preview")

    testImplementation(libs.junit)
    // JVM org.json: android.jar's org.json is stubbed in unit tests.
    testImplementation(libs.org.json)
}
