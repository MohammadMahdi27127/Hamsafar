package app.hamsafar.android.feature.scanner

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sync serialisation for Scanner (Phase 7). Payloads are built ONLY
 * from the synced-mirror fields of [ScannerSession]/[ScannerFinding]:
 * `localOnlyRef`, labels, package names and file names have no path
 * into these builders (the backend additionally rejects any finding
 * whose evidence carries local-only keys, §B.11).
 */
object ScannerJson {

    fun sessionCreateBody(session: ScannerSession): String {
        val body = JSONObject()
        body.put("device_id", session.deviceId ?: JSONObject.NULL)
        body.put("report_type", session.reportType.wire)
        body.put("status", session.status.wire)
        body.put("summary", session.summary?.let { toJsonObject(it) } ?: JSONObject.NULL)
        body.put("started_at", session.startedAt ?: JSONObject.NULL)
        body.put("completed_at", session.completedAt ?: JSONObject.NULL)
        return body.toString()
    }

    fun sessionSyncBody(status: ScanStatus, findings: List<ScannerFinding>): String {
        val body = JSONObject()
        body.put("status", status.wire)
        val array = JSONArray()
        findings.forEach { finding -> array.put(findingJson(finding)) }
        body.put("findings", array)
        return body.toString()
    }

    fun findingJson(finding: ScannerFinding): JSONObject {
        val obj = JSONObject()
        obj.put("id", finding.id)
        obj.put("report_id", finding.reportId)
        obj.put("category", finding.category)
        obj.put("severity", finding.severity.wire)
        obj.put("title", finding.title)
        obj.put("description", finding.description ?: JSONObject.NULL)
        obj.put("evidence", finding.evidence?.let { toJsonObject(it) } ?: JSONObject.NULL)
        obj.put("confidence", finding.confidence ?: JSONObject.NULL)
        obj.put("remediation", finding.remediation?.let { toJsonObject(it) } ?: JSONObject.NULL)
        obj.put("status", finding.status)
        return obj
    }

    /** Parses `{accepted, rejected}` from a sync response body. */
    fun parseSyncOutcome(bodyJson: String?): ScanSyncOutcome {
        if (bodyJson.isNullOrBlank()) return ScanSyncOutcome(0, 0)
        val obj = JSONObject(bodyJson)
        return ScanSyncOutcome(
            accepted = obj.optInt("accepted", 0),
            rejected = obj.optInt("rejected", 0),
        )
    }

    fun toJsonObject(map: Map<String, Any?>): JSONObject {
        val obj = JSONObject()
        map.forEach { (key, value) -> obj.put(key, toJsonValue(value)) }
        return obj
    }

    private fun toJsonValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> {
            val obj = JSONObject()
            value.forEach { (k, v) -> obj.put(k.toString(), toJsonValue(v)) }
            obj
        }
        is List<*> -> JSONArray(value.map { toJsonValue(it) })
        is Number, is Boolean, is String -> value
        else -> value.toString()
    }
}
