import java.util.Properties
import org.gradle.api.GradleException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
}

// Temporary direct-Arvan development bridge (ADR:
// docs/architecture/TEMPORARY_DIRECT_ARVAN_DECISION.md). Keys/base URL/
// model are read ONLY from an uncommitted local.properties (the
// android/local.properties created by Android Studio wins over the
// repo-root copy used by some local tooling). Values are never logged
// or printed. A key placed in a debug BuildConfig is extractable from
// the debug APK and must never be distributed; release builds get
// empty/false fields and are actively blocked while a key is
// configured locally (see verifyNoDirectAiSecretsInRelease below).
val directAiProps = Properties().apply {
    val parentCopy = rootProject.file("../local.properties")
    val localCopy = rootProject.file("local.properties")
    if (parentCopy.exists()) parentCopy.inputStream().use { load(it) }
    if (localCopy.exists()) localCopy.inputStream().use { load(it) }
}

fun directAiProp(name: String): String =
    directAiProps.getProperty(name)?.trim().orEmpty()

fun quotedBuildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val directAiEnabledProp: Boolean =
    directAiProp("hamsafarAiEnabled").toBooleanStrictOrNull() ?: false
val directAiBaseUrl: String = directAiProp("hamsafarAiBaseUrl")
val directAiApiKey: String = directAiProp("hamsafarAiApiKey")
val directAiModel: String = directAiProp("hamsafarAiModel")
val directAiConfigured: Boolean = directAiApiKey.isNotBlank()
val directAiDebugEnabled: Boolean =
    directAiEnabledProp && directAiConfigured &&
        directAiBaseUrl.isNotBlank() && directAiModel.isNotBlank()

// Backend API base URL (non-secret deployment configuration, e.g.
// http://10.0.2.2:8000 for the Android emulator). Empty means no backend
// transport is constructed; nothing is hardcoded. Development session
// bootstrap is debug-only; release builds always keep it disabled.
val backendBaseUrl: String =
    directAiProps.getProperty("hamsafarBackendBaseUrl")?.trim().orEmpty()
val backendDevAuthEnabledProp: Boolean =
    directAiProps.getProperty("hamsafarDevAuthEnabled")?.trim()
        ?.toBooleanStrictOrNull() ?: false

android {
    namespace = "app.hamsafar.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.hamsafar.android"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Safe defaults; debug overrides below only when configured.
        buildConfigField("boolean", "DIRECT_AI_ENABLED", "false")
        buildConfigField("String", "DIRECT_AI_BASE_URL", quotedBuildConfigString(""))
        buildConfigField("String", "DIRECT_AI_API_KEY", quotedBuildConfigString(""))
        buildConfigField("String", "DIRECT_AI_MODEL", quotedBuildConfigString(""))
        buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(""))
        buildConfigField("boolean", "BACKEND_DEV_AUTH_ENABLED", "false")
    }

    buildTypes {
        debug {
            // Development-only direct provider. Present only in debug
            // artifacts of this machine's build; never ship this APK/AAB.
            buildConfigField("boolean", "DIRECT_AI_ENABLED", directAiDebugEnabled.toString())
            buildConfigField(
                "String",
                "DIRECT_AI_BASE_URL",
                quotedBuildConfigString(if (directAiDebugEnabled) directAiBaseUrl else ""),
            )
            buildConfigField(
                "String",
                "DIRECT_AI_API_KEY",
                quotedBuildConfigString(if (directAiDebugEnabled) directAiApiKey else ""),
            )
            buildConfigField(
                "String",
                "DIRECT_AI_MODEL",
                quotedBuildConfigString(if (directAiDebugEnabled) directAiModel else ""),
            )
            buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(backendBaseUrl))
            buildConfigField(
                "boolean",
                "BACKEND_DEV_AUTH_ENABLED",
                backendDevAuthEnabledProp.toString(),
            )
        }
        release {
            // Release never carries direct-provider mode or key material.
            buildConfigField("boolean", "DIRECT_AI_ENABLED", "false")
            buildConfigField("String", "DIRECT_AI_BASE_URL", quotedBuildConfigString(""))
            buildConfigField("String", "DIRECT_AI_API_KEY", quotedBuildConfigString(""))
            buildConfigField("String", "DIRECT_AI_MODEL", quotedBuildConfigString(""))
            buildConfigField("String", "BACKEND_BASE_URL", quotedBuildConfigString(backendBaseUrl))
            buildConfigField("boolean", "BACKEND_DEV_AUTH_ENABLED", "false")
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
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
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
}

// Build-time guard: refuse to create a release artifact while direct
// AI mode/a key is configured in the local development properties.
// Debug builds are unaffected; remove the local AI keys to release.
val verifyNoDirectAiSecretsInRelease = tasks.register<DefaultTask>(
    "verifyNoDirectAiSecretsInRelease",
) {
    group = "verification"
    description = "Blocks release packaging when a temporary direct AI key is configured."
    doLast {
        if (directAiEnabledProp || directAiConfigured) {
            throw GradleException(
                "Release build blocked: temporary direct Arvan AI configuration " +
                    "(hamsafarAiEnabled/hamsafarAiApiKey) is present in local.properties. " +
                    "Direct AI is debug-only; remove those local properties to build release.",
            )
        }
    }
}

tasks.matching {
    it.name == "preReleaseBuild" ||
        it.name == "assembleRelease" ||
        it.name == "bundleRelease" ||
        it.name == "packageRelease"
}.configureEach {
    dependsOn(verifyNoDirectAiSecretsInRelease)
}
