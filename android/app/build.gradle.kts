import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

// Development deployment configuration is read ONLY from an uncommitted
// local.properties (the android/local.properties created by Android Studio
// wins over the repo-root copy used by some local tooling). AI provider
// credentials and endpoints are server-side environment only and never enter
// Android BuildConfig.
val localProps = Properties().apply {
    val parentCopy = rootProject.file("../local.properties")
    val localCopy = rootProject.file("local.properties")
    if (parentCopy.exists()) parentCopy.inputStream().use { load(it) }
    if (localCopy.exists()) localCopy.inputStream().use { load(it) }
}

fun localProp(name: String): String =
    localProps.getProperty(name)?.trim().orEmpty()

fun quotedBuildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// Backend API base URL (non-secret deployment configuration, e.g.
// http://10.0.2.2:8000 for the Android emulator). Empty means no backend
// transport is constructed; nothing is hardcoded. Development session
// bootstrap is debug-only; release builds always keep it disabled.
val backendBaseUrl: String = localProp("hamsafarBackendBaseUrl")
val backendDevAuthEnabledProp: Boolean =
    localProp("hamsafarDevAuthEnabled").toBooleanStrictOrNull() ?: false
val backendResearchDeepEnabledProp: Boolean =
    localProp("hamsafarResearchDeepEnabled").toBooleanStrictOrNull() ?: false

android {
    sourceSets.getByName("main").assets.srcDir("../../.voice-assets/speech-models")
    // Local Tyni JNI bridge built from the downloaded Apache-2.0 tinyasr source.
    // The directory is intentionally ignored; release packaging must provide a
    // reviewed native artifact through the normal asset/toolchain process.
    sourceSets.getByName("main").jniLibs.srcDir("../../.voice-assets/tinyasr/jniLibs")
    namespace = "app.hamsafar.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.hamsafar.android"
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Safe defaults; debug overrides below only when configured.
        buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(""))
        buildConfigField("boolean", "BACKEND_DEV_AUTH_ENABLED", "false")
        buildConfigField("boolean", "BACKEND_RESEARCH_DEEP_ENABLED", "false")
    }

    buildTypes {
        debug {
            buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(backendBaseUrl))
            buildConfigField(
                "boolean",
                "BACKEND_DEV_AUTH_ENABLED",
                backendDevAuthEnabledProp.toString(),
            )
            buildConfigField(
                "boolean",
                "BACKEND_RESEARCH_DEEP_ENABLED",
                backendResearchDeepEnabledProp.toString(),
            )
        }
        release {
            buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(backendBaseUrl))
            buildConfigField("boolean", "BACKEND_DEV_AUTH_ENABLED", "false")
            buildConfigField("boolean", "BACKEND_RESEARCH_DEEP_ENABLED", "false")
        }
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
        buildConfig = true
    }
}

dependencies {
    implementation(files("../../.voice-assets/sherpa-onnx-1.13.8.aar"))
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:permissions"))
    implementation(project(":core:tool-runtime"))
    implementation(project(":core:tool-api"))
    implementation(project(":core:security"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:scanner"))
    implementation(project(":feature:planner"))
    implementation(project(":feature:chat"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:addtask"))
    implementation(project(":feature:mytasks"))
    implementation(project(":feature:calendar"))
    implementation(project(":feature:sms"))
    implementation(project(":feature:search"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:voice-companion"))
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime.ktx)
    // MainActivity launches coroutines for Planner create/complete actions.
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    testImplementation(libs.junit)
    // DeviceActionReceiver unit tests exercise the same JSON canonicalization
    // used by production; use the JVM org.json implementation instead of the
    // Android local-test stub.
    testImplementation(libs.org.json)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.rules)
}
