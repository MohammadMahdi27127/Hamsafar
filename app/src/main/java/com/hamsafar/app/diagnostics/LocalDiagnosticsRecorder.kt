package com.hamsafar.app.diagnostics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Local, bounded diagnostics journal. Never pass message bodies, credentials, or file contents here. */
class LocalDiagnosticsRecorder(context: Context) {
    private val file = File(context.filesDir, "diagnostics/hamsafar-diagnostics.jsonl")
    private val lock = Any()
    private val maxBytes = 256 * 1024L
    private val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)

    fun record(event: String, component: String, severity: String = "INFO", detail: String? = null) {
        val safeEvent = clean(event, 64)
        val safeComponent = clean(component, 48)
        val safeSeverity = clean(severity, 12)
        val safeDetail = detail?.let { clean(it, 180) }
        val line = buildString {
            append("{\"id\":\"").append(UUID.randomUUID()).append("\",")
            append("\"time\":\"").append(formatter.format(Date())).append("\",")
            append("\"elapsedMs\":").append(SystemClock.elapsedRealtime()).append(',')
            append("\"event\":\"").append(escape(safeEvent)).append("\",")
            append("\"component\":\"").append(escape(safeComponent)).append("\",")
            append("\"severity\":\"").append(escape(safeSeverity)).append("\"")
            if (safeDetail != null) append(",\"detail\":\"").append(escape(safeDetail)).append("\"")
            append("}\n")
        }
        synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                if (file.exists() && file.length() + line.toByteArray().size > maxBytes) {
                    val previous = File(file.parentFile, "hamsafar-diagnostics.previous.jsonl")
                    previous.delete()
                    file.renameTo(previous)
                }
                file.appendText(line, Charsets.UTF_8)
            }
        }
    }

    fun exportFile(): File? = synchronized(lock) { file.takeIf { it.exists() && it.length() > 0 } }

    fun deviceSnapshot(): Map<String, String> = mapOf(
        "manufacturer" to Build.MANUFACTURER.take(40),
        "model" to Build.MODEL.take(60),
        "android" to Build.VERSION.RELEASE.take(20),
        "sdk" to Build.VERSION.SDK_INT.toString()
    )

    private fun clean(value: String, max: Int): String = value
        .replace(Regex("(?i)(token|password|api[_-]?key|authorization)\\s*[:=]\\s*[^ ,;]+"), "[REDACTED]")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .take(max)

    private fun escape(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
}
