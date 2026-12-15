package app.hamsafar.android.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sync-payload privacy + canonical contract tests (Phase 7
 * completion): device_id is required for sync, the finding field is
 * `recommendation` (never `remediation`), local-only refs have no
 * path into sync JSON, and the local snapshot codec (Room-only)
 * round-trips without feeding any payload builder.
 */
class ScannerJsonTest {

    @Test
    fun sessionCreateBodyRequiresDeviceId() {
        val session = ScannerSession(
            id = "s1", deviceId = null, reportType = ScanReportType.HYGIENE,
            status = ScanStatus.COMPLETED,
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScannerJson.sessionCreateBody(session)
        }
        val body = ScannerJson.sessionCreateBody(session.copy(deviceId = "11111111-1111-1111-1111-111111111111"))
        assertTrue(body.contains("11111111-1111-1111-1111-111111111111"))
    }

    @Test
    fun findingJsonUsesCanonicalRecommendationAndLeaksNothingLocal() {
        val finding = ScannerFinding(
            id = "f1", reportId = "s1", category = "file_large",
            severity = FindingSeverity.MEDIUM, title = "Large file",
            evidence = mapOf("size_tier_gb" to 2),
            confidence = 0.99,
            recommendation = mapOf("action" to "review_file"),
            localOnlyRef = "mediastore:42",
        )
        val json = ScannerJson.findingJson(finding).toString()
        assertTrue(json.contains("\"recommendation\""))
        assertFalse(json.contains("remediation"))
        assertFalse(json.contains("mediastore:42"))
        assertFalse(json.contains("localOnlyRef"))
    }

    @Test
    fun snapshotCodecRoundTripsLocalDetail() {
        val snapshot = ScannerLocalSnapshot(
            device = DeviceSnapshot("Pixel", "Google", "14", 34, "2024-06-01"),
            memory = MemorySnapshot(8_000L, 4_000L, 512L, false),
            volumes = listOf(VolumeSnapshot("internal", 100L, 7L)),
            visibleApps = listOf(AppSummary("com.example.alpha", "Alpha", "1.0")),
            maxDangerousGranted = 3,
            coverages = listOf(ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "permission_required")),
        )
        val restored = ScannerJson.snapshotFromJson(ScannerJson.snapshotToJson(snapshot))
        assertNotNull(restored)
        assertEquals("Pixel", restored!!.device?.model)
        assertEquals(34, restored.device?.apiLevel)
        assertEquals(1, restored.visibleApps.size)
        assertEquals("com.example.alpha", restored.visibleApps[0].packageName)
        assertEquals(3, restored.maxDangerousGranted)
        assertEquals(CoverageStatus.UNAVAILABLE, restored.coverages[0].status)
        assertEquals("permission_required", restored.coverages[0].reason)
        assertNull(ScannerJson.snapshotFromJson(null))
        assertNull(ScannerJson.snapshotFromJson("not json"))
    }

    @Test
    fun snapshotCodecRoundTripsDetailFieldsAndToleratesOldJson() {
        val snapshot = ScannerLocalSnapshot(
            visibleApps = listOf(
                AppSummary(
                    "com.example.alpha", "Alpha", "1.0",
                    versionCode = 42L, firstInstallEpochMs = 100L,
                    lastUpdateEpochMs = 200L, storageBytes = 999L,
                ),
                AppSummary("com.example.beta", null, null),
            ),
            appPermissions = listOf(
                AppPermissionsSnapshot(
                    "com.example.alpha",
                    listOf("android.permission.CAMERA"),
                    grantedDangerousCount = 1,
                    grantedPermissions = listOf("android.permission.CAMERA"),
                    dangerousPermissions = listOf("android.permission.CAMERA"),
                )
            ),
            usage = UsageSnapshot(24, listOf(UsageEntry("com.example.alpha", 5_000L, 777L))),
            largeFiles = listOf(FileCandidate(42L, 2_000_000_000L, 111L, "big.mp4", "video/mp4")),
            oldFiles = listOf(FileCandidate(43L, 10L, 222L, "old.jpg", null)),
        )
        val restored = ScannerJson.snapshotFromJson(ScannerJson.snapshotToJson(snapshot))!!
        assertEquals(42L, restored.visibleApps[0].versionCode)
        assertEquals(999L, restored.visibleApps[0].storageBytes)
        assertNull(restored.visibleApps[1].storageBytes)
        assertEquals(1, restored.appPermissions.size)
        assertEquals(
            listOf("android.permission.CAMERA"),
            restored.appPermissions[0].dangerousPermissions,
        )
        assertEquals(777L, restored.usage?.entries?.first()?.lastUsedEpochMs)
        assertEquals(42L, restored.largeFiles[0].mediaStoreId)
        assertEquals("big.mp4", restored.largeFiles[0].localDisplayName)
        assertEquals("old.jpg", restored.oldFiles[0].localDisplayName)
        assertNull(restored.oldFiles[0].mimeType)

        // Old payloads (pre-detail fields) still parse with empty defaults.
        val legacy = """{"visibleApps":[{"packageName":"com.example.alpha","label":"Alpha","versionName":"1.0"}]}"""
        val legacyRestored = ScannerJson.snapshotFromJson(legacy)!!
        assertEquals("com.example.alpha", legacyRestored.visibleApps[0].packageName)
        assertNull(legacyRestored.visibleApps[0].storageBytes)
        assertTrue(legacyRestored.appPermissions.isEmpty())
        assertNull(legacyRestored.usage)
        assertTrue(legacyRestored.largeFiles.isEmpty())
    }

    @Test
    fun mapFromJsonRestoresEvidenceMaps() {
        val parsed = ScannerJson.mapFromJson("""{"free_percent":7,"nested":{"a":1}}""")
        assertEquals(7L, parsed?.get("free_percent"))
        assertTrue(parsed?.get("nested") is Map<*, *>)
        assertNull(ScannerJson.mapFromJson(null))
    }
}
