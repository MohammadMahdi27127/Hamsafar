plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.hamsafar.android.core.network"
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
    implementation(project(":core:security"))
    implementation(libs.kotlinx.coroutines.android)
    // ArvanChatCompletionProvider's public constructor exposes
    // OkHttpClient (for test injection), so OkHttp must be part of this
    // module's API for consumers (:app) to resolve that signature.
    api(libs.okhttp)

    testImplementation(libs.junit)
    // JVM org.json for provider parser tests (android.jar is stubbed).
    testImplementation(libs.org.json)
}
