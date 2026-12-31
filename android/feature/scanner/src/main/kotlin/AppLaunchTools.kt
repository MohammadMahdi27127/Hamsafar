package app.hamsafar.android.feature.scanner

import android.content.Context
import android.content.Intent
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import org.json.JSONObject

/** Outcome of one application-launch attempt; never carries payload data. */
enum class AppLaunchOutcome { LAUNCHED, NOT_FOUND, FAILED }

/**
 * Launches the main Activity of one installed package. Only a validated
 * package identifier ever crosses this boundary — no intent action, component
 * or URI can be supplied by the model.
 */
fun interface AppLauncher {
    fun launch(packageName: String): AppLaunchOutcome
}

/**
 * Android implementation behind `scanner.open_app`: the launch intent comes
 * exclusively from PackageManager resolution (visibility rules included), so
 * an invisible/uninstalled package is reported as not found instead of being
 * force-started through any other mechanism.
 */
class AndroidAppLauncher(context: Context) : AppLauncher {
    private val appContext = context.applicationContext

    override fun launch(packageName: String): AppLaunchOutcome {
        val intent = runCatching {
            appContext.packageManager.getLaunchIntentForPackage(packageName)
        }.getOrNull() ?: return AppLaunchOutcome.NOT_FOUND
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(intent)
            AppLaunchOutcome.LAUNCHED
        } catch (_: Exception) {
            AppLaunchOutcome.FAILED
        }
    }
}

/**
 * Android-side executor for `scanner.open_app` (Central Agent device tool).
 *
 * The registry, schema, permission and authorization gates live in
 * :core:tool-runtime and the device-action receiver; this class performs only
 * the real Android operation and returns the typed scanner result envelope the
 * backend manifest declares.
 */
class AppLaunchTools(
    private val launcher: AppLauncher,
    private val clockIso: () -> String,
) {

    fun executors(): List<LocalToolExecutor> = listOf(OpenAppExecutor())

    inner class OpenAppExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = TOOL_ID,
            schemaVersion = SCHEMA_VERSION,
            titleKey = "scanner_tool_open_app_title",
            descriptionKey = "scanner_tool_open_app_desc",
            requiresConfirmation = false,
            permissionIds = emptySet(),
            idempotent = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val packageName = runCatching {
                JSONObject(request.payloadJson.ifBlank { "{}" }).optString("package_name").trim()
            }.getOrNull()
            if (packageName.isNullOrBlank() || !isValidPackageName(packageName)) {
                return LocalToolResult.Failure(
                    AppError(
                        "INVALID_INPUT",
                        "package_name is required and must be a valid Android package identifier.",
                    ),
                )
            }
            return when (launcher.launch(packageName)) {
                AppLaunchOutcome.LAUNCHED -> LocalToolResult.Success(
                    JSONObject()
                        .put("status", "succeeded")
                        .put("observed_at", clockIso())
                        .put("coverage", JSONObject())
                        .put("limitations", org.json.JSONArray())
                        .put("opened", true)
                        .put("package_name", packageName)
                        .toString(),
                )
                AppLaunchOutcome.NOT_FOUND -> LocalToolResult.Failure(
                    AppError(
                        "APPLICATION_NOT_FOUND",
                        "The requested application is not installed, visible or launchable.",
                    ),
                )
                AppLaunchOutcome.FAILED -> LocalToolResult.Failure(
                    AppError("EXECUTION_FAILED", "The application could not be launched."),
                )
            }
        }
    }

    companion object {
        const val TOOL_ID = "scanner.open_app"
        const val SCHEMA_VERSION = 1

        /**
         * Android package-identifier shape: at least two dot-separated
         * non-empty segments of ASCII letters/digits/underscore. The real
         * visibility/launchability gate stays PackageManager, not this check.
         */
        fun isValidPackageName(value: String): Boolean {
            if (value.length !in 3..255 || value.startsWith('.') || value.endsWith('.')) return false
            val segments = value.split('.')
            if (segments.size < 2) return false
            return segments.all { segment ->
                segment.isNotEmpty() && segment.all { ch ->
                    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_'
                }
            }
        }
    }
}
