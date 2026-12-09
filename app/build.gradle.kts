import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// AI credentials are read from the developer-local local.properties file.
// They are injected into DEBUG only; RELEASE builds forcibly disable direct client credentials.
val hamsafarLocalProperties = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) localFile.inputStream().use { load(it) }
}
fun String.toBuildConfigLiteral(): String = "\"" +
    replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "") + "\""
val aiEnabled = hamsafarLocalProperties.getProperty("hamsafarAiEnabled", "false").toBoolean()
val aiBaseUrl = hamsafarLocalProperties.getProperty("hamsafarAiBaseUrl", "").trim()
val aiApiKey = hamsafarLocalProperties.getProperty("hamsafarAiApiKey", "").trim()
val aiModel = hamsafarLocalProperties.getProperty("hamsafarAiModel", "").trim()
val aiBaleCloudEnabled = hamsafarLocalProperties.getProperty("hamsafarAiCloudBaleAnalysisEnabled", "false").toBoolean()

android {
    namespace = "com.hamsafar.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hamsafar.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 38
        versionName = "0.9.26"
        val diagnosticsBaseUrl = providers.gradleProperty("hamsafarDiagnosticsBaseUrl").orElse("").get()
        buildConfigField("String", "DIAGNOSTICS_BASE_URL", "\"${diagnosticsBaseUrl}\"")
        buildConfigField("Boolean", "ARVAN_AI_ENABLED", aiEnabled.toString())
        buildConfigField("String", "ARVAN_AI_BASE_URL", aiBaseUrl.toBuildConfigLiteral())
        buildConfigField("String", "ARVAN_AI_API_KEY", aiApiKey.toBuildConfigLiteral())
        buildConfigField("String", "ARVAN_AI_MODEL", aiModel.toBuildConfigLiteral())
        buildConfigField("Boolean", "ARVAN_AI_BALE_ANALYSIS_ENABLED", aiBaleCloudEnabled.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Never package a developer's personal AIaaS key in a distributable release APK.
            buildConfigField("Boolean", "ARVAN_AI_ENABLED", "false")
            buildConfigField("String", "ARVAN_AI_BASE_URL", "\"\"")
            buildConfigField("String", "ARVAN_AI_API_KEY", "\"\"")
            buildConfigField("String", "ARVAN_AI_MODEL", "\"\"")
            buildConfigField("Boolean", "ARVAN_AI_BALE_ANALYSIS_ENABLED", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    // Per-service WebView profiles isolate cookies and web storage between connectors.
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")

    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // Google Identity Services authorization (not the deprecated Google Sign-In API).
    implementation("com.google.android.gms:play-services-auth:22.0.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
