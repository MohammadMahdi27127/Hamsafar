package app.hamsafar.android.core.network

/**
 * Lightweight diagnostics logger for the chat/chat-request path.
 *
 * Intentionally test-safe: no Android types are used so it never throws on
 * JVM unit tests, while still appearing in Android Studio Logcat via System.out.
 * Never log credentials, tokens, headers, API keys, or full message contents here.
 */
object ChatDiagnostics {
    private const val TAG = "HamsafarChat"

    fun d(message: String) = System.out.println("[$TAG] $message")
    fun w(message: String) = System.out.println("[$TAG] $message")
    fun e(message: String) = System.out.println("[$TAG] $message")
}
