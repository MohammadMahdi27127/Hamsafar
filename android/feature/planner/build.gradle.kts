plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "app.hamsafar.android.feature.planner"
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
    implementation(project(":core:common"))
    implementation(project(":core:database"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    // Required (not transitive: core:network keeps coroutines internal):
    // Dispatchers/Mutex in the Room/in-memory stores. Test-only junit for
    // the JVM repository/wire-time tests.
    implementation(libs.kotlinx.coroutines.android)
    // Compose UI
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    // Design system tokens and theming
    implementation(project(":core:designsystem"))
    testImplementation(libs.junit)
}
