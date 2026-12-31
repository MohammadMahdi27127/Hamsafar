plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "app.hamsafar.android.feature.calendar"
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
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:tool-api"))
    implementation(project(":core:tool-runtime"))
    implementation(project(":core:permissions"))
    // Required (not transitive): Dispatchers in the local repository and
    // the tool executors; JUnit for JVM conversion/occurrence tests.
    implementation(libs.kotlinx.coroutines.android)
    // Reliable Persian/Hijri conversion (Smart Calendar spec: no
    // hand-written approximate conversion formulas).
    implementation(libs.time4j.base)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.junit)
    // JVM unit tests need the real org.json implementation; Android stubs throw.
    testImplementation(libs.org.json)
}
