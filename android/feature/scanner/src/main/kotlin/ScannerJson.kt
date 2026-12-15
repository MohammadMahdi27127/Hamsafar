package app.hamsafar.android.feature.scanner

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sync serialisation for Scanner (Phase 7). Payloads are built ONLY
 * from the synced-mirror fields of [ScannerSession]/[ScannerFinding]:
 * `localOnlyRef`, labels, package names and file names have no path
 * into these builders (the backend additionally rejects any finding
 * whose evidence carries local-only keys, §B.11).
 *
 * The snapshot codec at the bottom is the opposite direction: it
 * persists LOCAL-ONLY detail into the on-device Room store for the
 * Scanner UI and must never feed a sync payload.
 */
object ScannerJson {

    fun sessionCreateBody(session: ScannerSession): String {
        val body = JSONObject()
        // Backend requires a valid registered device_id. Sessions are
        // only enqueued for sync once an authenticated device identity
        // exists; a null id here is a programming error, never sent.
        body.put(
            "device_id",
            requireNotNull(session.deviceId) { "Scanner session requires device_id for sync." },
        )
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
        obj.put("recommendation", finding.recommendation?.let { toJsonObject(it) } ?: JSONObject.NULL)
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

    fun toJsonValue(value: Any?): Any = when (value) {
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

    /** JSONObject -> Map (inverse of [toJsonObject]); used by the Room
     *  adapter to restore summary/evidence/recommendation maps. */
    fun valueFromJson(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> buildMap<String, Any?> {
            for (key in value.keys()) put(key, valueFromJson(value.get(key)))
        }
        is JSONArray -> (0 until value.length()).map { valueFromJson(value.get(it)) }
        is Number -> if (value is Double || value is Float) value.toDouble() else value.toLong()
        else -> value
    }

    fun mapFromJson(text: String?): Map<String, Any?>? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            valueFromJson(JSONObject(text)) as? Map<String, Any?>
        }.getOrNull()
    }

    // ---- Local-only snapshot codec (Room persistence; NEVER synced) --------

    fun snapshotToJson(snapshot: ScannerLocalSnapshot): String {
        val root = JSONObject()
        snapshot.device?.let { d ->
            root.put(
                "device", JSONObject().apply {
                    put("model", d.model ?: JSONObject.NULL)
                    put("manufacturer", d.manufacturer ?: JSONObject.NULL)
                    put("androidVersion", d.androidVersion ?: JSONObject.NULL)
                    if (d.apiLevel != null) put("apiLevel", d.apiLevel)
                    put("patchLevel", d.patchLevel ?: JSONObject.NULL)
                }
            )
        }
        snapshot.memory?.let { m ->
            root.put(
                "memory", JSONObject().apply {
                    if (m.totalBytes != null) put("totalBytes", m.totalBytes)
                    if (m.availableBytes != null) put("availableBytes", m.availableBytes)
                    if (m.thresholdBytes != null) put("thresholdBytes", m.thresholdBytes)
                    if (m.lowMemory != null) put("lowMemory", m.lowMemory)
                }
            )
        }
        root.put(
            "volumes", JSONArray().apply {
                snapshot.volumes.forEach { v ->
                    put(
                        JSONObject().apply {
                            put("locationKey", v.locationKey)
                            if (v.totalBytes != null) put("totalBytes", v.totalBytes)
                            if (v.availableBytes != null) put("availableBytes", v.availableBytes)
                        }
                    )
                }
            }
        )
        root.put(
            "visibleApps", JSONArray().apply {
                snapshot.visibleApps.forEach { a ->
                    put(
                        JSONObject().apply {
                            put("packageName", a.packageName)
                            put("label", a.label ?: JSONObject.NULL)
                            put("versionName", a.versionName ?: JSONObject.NULL)
                            if (a.versionCode != null) put("versionCode", a.versionCode)
                            if (a.firstInstallEpochMs != null) put("firstInstallEpochMs", a.firstInstallEpochMs)
                            if (a.lastUpdateEpochMs != null) put("lastUpdateEpochMs", a.lastUpdateEpochMs)
                            if (a.storageBytes != null) put("storageBytes", a.storageBytes)
                        }
                    )
                }
            }
        )
        root.put(
            "appPermissions", JSONArray().apply {
                snapshot.appPermissions.forEach { p ->
                    put(
                        JSONObject().apply {
                            put("packageName", p.packageName)
                            put("requestedPermissions", JSONArray(p.requestedPermissions))
                            put("grantedDangerousCount", p.grantedDangerousCount)
                            put("grantedPermissions", JSONArray(p.grantedPermissions))
                            put("dangerousPermissions", JSONArray(p.dangerousPermissions))
                        }
                    )
                }
            }
        )
        snapshot.usage?.let { u ->
            root.put(
                "usage", JSONObject().apply {
                    put("windowHours", u.windowHours)
                    put(
                        "entries", JSONArray().apply {
                            u.entries.forEach { e ->
                                put(
                                    JSONObject().apply {
                                        put("packageName", e.packageName)
                                        put("foregroundMs", e.foregroundMs)
                                        if (e.lastUsedEpochMs != null) put("lastUsedEpochMs", e.lastUsedEpochMs)
                                    }
                                )
                            }
                        }
                    )
                }
            )
        }
        fun JSONArray.putFiles(files: List<FileCandidate>) {
            files.forEach { f ->
                put(
                    JSONObject().apply {
                        put("mediaStoreId", f.mediaStoreId)
                        put("sizeBytes", f.sizeBytes)
                        put("modifiedAtEpochMs", f.modifiedAtEpochMs)
                        put("localDisplayName", f.localDisplayName ?: JSONObject.NULL)
                        put("mimeType", f.mimeType ?: JSONObject.NULL)
                    }
                )
            }
        }
        root.put("largeFiles", JSONArray().apply { putFiles(snapshot.largeFiles) })
        root.put("oldFiles", JSONArray().apply { putFiles(snapshot.oldFiles) })
        snapshot.maxDangerousGranted?.let { root.put("maxDangerousGranted", it) }
        root.put(
            "coverages", JSONArray().apply {
                snapshot.coverages.forEach { c ->
                    put(
                        JSONObject().apply {
                            put("area", c.area)
                            put("status", c.status.wire)
                            put("reason", c.reason ?: JSONObject.NULL)
                        }
                    )
                }
            }
        )
        return root.toString()
    }

    fun snapshotFromJson(text: String?): ScannerLocalSnapshot? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(text)
            val device = root.optJSONObject("device")?.let { d ->
                DeviceSnapshot(
                    model = d.optNullableString("model"),
                    manufacturer = d.optNullableString("manufacturer"),
                    androidVersion = d.optNullableString("androidVersion"),
                    apiLevel = if (d.has("apiLevel") && !d.isNull("apiLevel")) d.optInt("apiLevel") else null,
                    patchLevel = d.optNullableString("patchLevel"),
                )
            }
            val memory = root.optJSONObject("memory")?.let { m ->
                MemorySnapshot(
                    totalBytes = if (m.has("totalBytes")) m.optLong("totalBytes") else null,
                    availableBytes = if (m.has("availableBytes")) m.optLong("availableBytes") else null,
                    thresholdBytes = if (m.has("thresholdBytes")) m.optLong("thresholdBytes") else null,
                    lowMemory = if (m.has("lowMemory")) m.optBoolean("lowMemory") else null,
                )
            }
            val volumes = mutableListOf<VolumeSnapshot>()
            root.optJSONArray("volumes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.getJSONObject(i)
                    volumes += VolumeSnapshot(
                        locationKey = v.optString("locationKey"),
                        totalBytes = if (v.has("totalBytes")) v.optLong("totalBytes") else null,
                        availableBytes = if (v.has("availableBytes")) v.optLong("availableBytes") else null,
                    )
                }
            }
            val apps = mutableListOf<AppSummary>()
            root.optJSONArray("visibleApps")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val a = arr.getJSONObject(i)
                    apps += AppSummary(
                        packageName = a.optString("packageName"),
                        label = a.optNullableString("label"),
                        versionName = a.optNullableString("versionName"),
                        versionCode = if (a.has("versionCode") && !a.isNull("versionCode")) a.optLong("versionCode") else null,
                        firstInstallEpochMs = if (a.has("firstInstallEpochMs") && !a.isNull("firstInstallEpochMs")) a.optLong("firstInstallEpochMs") else null,
                        lastUpdateEpochMs = if (a.has("lastUpdateEpochMs") && !a.isNull("lastUpdateEpochMs")) a.optLong("lastUpdateEpochMs") else null,
                        storageBytes = if (a.has("storageBytes") && !a.isNull("storageBytes")) a.optLong("storageBytes") else null,
                    )
                }
            }
            val appPermissions = mutableListOf<AppPermissionsSnapshot>()
            root.optJSONArray("appPermissions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.getJSONObject(i)
                    fun JSONArray?.strings(): List<String> =
                        if (this == null) emptyList()
                        else (0 until length()).map { optString(it) }
                    appPermissions += AppPermissionsSnapshot(
                        packageName = p.optString("packageName"),
                        requestedPermissions = p.optJSONArray("requestedPermissions").strings(),
                        grantedDangerousCount = p.optInt("grantedDangerousCount"),
                        grantedPermissions = p.optJSONArray("grantedPermissions").strings(),
                        dangerousPermissions = p.optJSONArray("dangerousPermissions").strings(),
                    )
                }
            }
            val usage = root.optJSONObject("usage")?.let { u ->
                val entries = mutableListOf<UsageEntry>()
                u.optJSONArray("entries")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val e = arr.getJSONObject(i)
                        entries += UsageEntry(
                            packageName = e.optString("packageName"),
                            foregroundMs = e.optLong("foregroundMs"),
                            lastUsedEpochMs = if (e.has("lastUsedEpochMs") && !e.isNull("lastUsedEpochMs")) e.optLong("lastUsedEpochMs") else null,
                        )
                    }
                }
                UsageSnapshot(windowHours = u.optInt("windowHours"), entries = entries)
            }
            fun parseFiles(key: String): List<FileCandidate> {
                val out = mutableListOf<FileCandidate>()
                root.optJSONArray(key)?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.getJSONObject(i)
                        out += FileCandidate(
                            mediaStoreId = f.optLong("mediaStoreId"),
                            sizeBytes = f.optLong("sizeBytes"),
                            modifiedAtEpochMs = f.optLong("modifiedAtEpochMs"),
                            localDisplayName = f.optNullableString("localDisplayName"),
                            mimeType = f.optNullableString("mimeType"),
                        )
                    }
                }
                return out
            }
            val coverages = mutableListOf<ScanCoverage>()
            root.optJSONArray("coverages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    val status = CoverageStatus.entries.firstOrNull { it.wire == c.optString("status") }
                        ?: CoverageStatus.UNKNOWN
                    coverages += ScanCoverage(c.optString("area"), status, c.optNullableString("reason"))
                }
            }
            ScannerLocalSnapshot(
                device = device,
                memory = memory,
                volumes = volumes,
                visibleApps = apps,
                maxDangerousGranted = if (root.has("maxDangerousGranted")) root.optInt("maxDangerousGranted") else null,
                coverages = coverages,
                appPermissions = appPermissions,
                usage = usage,
                largeFiles = parseFiles("largeFiles"),
                oldFiles = parseFiles("oldFiles"),
            )
        }.onFailure { error ->
            // A decode failure must not be indistinguishable from
            // "no snapshot collected": surface it in logcat. Guarded
            // because android.util.Log is a stub in JVM unit tests.
            runCatching { android.util.Log.w("ScannerJson", "snapshot decode failed", error) }
        }.getOrNull()
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }
}
