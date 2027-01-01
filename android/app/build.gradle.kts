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
// Picovoice credentials are local-only. They are intentionally empty unless
// the developer supplies picovoiceAccessKey in ignored local.properties or
// PICOVOICE_ACCESS_KEY in the environment. Never commit the resulting value.
val picovoiceAccessKey: String =
    localProp("picovoiceAccessKey").ifBlank { System.getenv("PICOVOICE_ACCESS_KEY")?.trim().orEmpty() }

// ---------------------------------------------------------------------------
// Voice assets (Sherpa ONNX AAR + local models)
//
// These are large binaries that are never committed. They are acquired through
// the pinned, SHA-256 verified pipeline in scripts/voice-assets/. The lock file
// scripts/voice-assets/voice-assets.lock is the single source of truth for the
// URLs and digests.
//
// The checks below turn the previous cryptic failure
//   "ExtractAarTransform: .voice-assets/sherpa-onnx-1.13.8.aar (No such file...)"
// into an actionable message, and they refuse to package an APK whose models
// are missing instead of silently shipping an app that cannot listen.
// ---------------------------------------------------------------------------
val voiceAssetsDir: File = rootProject.file("../.voice-assets")
val sherpaAar: File = File(voiceAssetsDir, "sherpa-onnx-1.13.8.aar")

fun voiceAssetsHint(): String = buildString {
    appendLine("Fetch the pinned, checksum-verified assets first:")
    appendLine("  Windows : powershell -ExecutionPolicy Bypass -File scripts/voice-assets/fetch-voice-assets.ps1")
    appendLine("  Linux/CI: scripts/voice-assets/fetch-voice-assets.sh")
    appendLine("Pinned URLs and SHA-256 digests: scripts/voice-assets/voice-assets.lock")
}

fun requireVoiceAsset(file: File, why: String) {
    if (!file.exists()) {
        throw GradleException(
            "Missing voice asset required for $why:\n  ${file.absolutePath}\n${voiceAssetsHint()}",
        )
    }
}

/** Artifacts the app cannot function without; only enforced for packaging. */
val requiredModelAssets = listOf(
    "fa.tzf.gz" to "Persian Tyni ASR model",
    "silero_vad.onnx.gz" to "Silero VAD model",
    "3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx" to "speaker-verification model",
)

/** The real application APK/AAB tasks, and nothing else. */
val APPLICATION_PACKAGING = Regex("^(assemble|bundle)(Debug|Release)$")

// Runs after the task graph is built and before any task executes, so the
// dependency path is guaranteed valid before Gradle resolves the AAR.
gradle.taskGraph.whenReady {
    val appTasks = allTasks.filter { it.project == project }.map { it.name }
    val compilesOrTests = appTasks.any {
        it.startsWith("compile") || it.startsWith("lint") || it.contains("UnitTest")
    }
    // Only the real application APK/AAB needs the models. Test-only packaging
    // (unit-test and instrumentation APKs) and the classpath "bundle*Jar"
    // helpers must not require them, so CI can compile and test with just the
    // pinned AAR.
    val packagesApplication = appTasks.any { APPLICATION_PACKAGING.matches(it) }
    if (compilesOrTests || packagesApplication) {
        requireVoiceAsset(sherpaAar, "compiling and testing the app module")
    }
    if (packagesApplication) {
        requiredModelAssets.forEach { (name, description) ->
            requireVoiceAsset(File(voiceAssetsDir, "speech-models/$name"), "packaging the $description")
        }
    }
}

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
        buildConfigField("String", "PICOVOICE_ACCESS_KEY", quotedBuildConfigString(""))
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
            buildConfigField("String", "PICOVOICE_ACCESS_KEY", quotedBuildConfigString(picovoiceAccessKey))
        }
        release {
            buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(backendBaseUrl))
            buildConfigField("boolean", "BACKEND_DEV_AUTH_ENABLED", "false")
            buildConfigField("boolean", "BACKEND_RESEARCH_DEEP_ENABLED", "false")
            buildConfigField("String", "PICOVOICE_ACCESS_KEY", quotedBuildConfigString(""))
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
    implementation(libs.picovoice.porcupine.android)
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
