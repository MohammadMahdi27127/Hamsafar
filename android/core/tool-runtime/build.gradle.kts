plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.hamsafar.android.core.toolruntime"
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
    implementation(project(":core:tool-api"))
    implementation(project(":core:common"))
    implementation(project(":core:permissions"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    // JVM unit tests need the real org.json implementation; Android local-test stubs throw.
    testImplementation(libs.org.json)
}