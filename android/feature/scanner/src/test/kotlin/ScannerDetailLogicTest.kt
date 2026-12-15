package app.hamsafar.android.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure detail-screen logic tests: search/filter/sort over real collected
 * records, unknown values always last (never zero), permission grouping
 * by real permission names.
 */
class ScannerDetailLogicTest {

    private val alpha = AppSummary(
        "com.example.alpha", "Alpha", "1.0",
        versionCode = 10L, storageBytes = 500L,
    )
    private val beta = AppSummary(
        "com.example.beta", "Beta", "2.0",
        versionCode = 20L, storageBytes = null,
    )
    private val gamma = AppSummary(
        "org.other.gamma", "Gamma", "3.0",
        versionCode = 30L, storageBytes = 100L,
    )
    private val apps = listOf(alpha, beta, gamma)

    private val perms = mapOf(
        "com.example.alpha" to AppPermissionsSnapshot(
            "com.example.alpha",
            listOf("android.permission.CAMERA", "android.permission.INTERNET"),
            grantedDangerousCount = 1,
            grantedPermissions = listOf("android.permission.CAMERA", "android.permission.INTERNET"),
            dangerousPermissions = listOf("android.permission.CAMERA"),
        ),
        "com.example.beta" to AppPermissionsSnapshot(
            "com.example.beta", listOf("android.permission.INTERNET"),
            grantedDangerousCount = 0,
            grantedPermissions = listOf("android.permission.INTERNET"),
        ),
    )
    private val usage = mapOf(
        "com.example.beta" to UsageEntry("com.example.beta", 3_600_000L, 9_000L),
        "org.other.gamma" to UsageEntry("org.other.gamma", 60_000L, 5_000L),
    )

    private fun filter(
        query: String = "",
        filter: ScannerDetailLogic.AppFilter = ScannerDetailLogic.AppFilter.ALL,
        sort: ScannerDetailLogic.AppSort = ScannerDetailLogic.AppSort.NAME,
    ) = ScannerDetailLogic.filterApps(apps, query, filter, sort, perms, usage)

    @Test
    fun appSearchMatchesNameAndPackage() {
        assertEquals(listOf(alpha), filter(query = "alp"))
        assertEquals(listOf(gamma), filter(query = "org.other"))
        assertEquals(2, filter(query = "example").size) // alpha+beta by package fragment
    }

    @Test
    fun appStorageSortKeepsUnknownLastBothWays() {
        val desc = filter(sort = ScannerDetailLogic.AppSort.STORAGE_DESC)
        assertEquals(listOf(alpha, gamma, beta), desc)
        val asc = filter(sort = ScannerDetailLogic.AppSort.STORAGE_ASC)
        assertEquals(listOf(gamma, alpha, beta), asc)
    }

    @Test
    fun appUsageSortKeepsMissingUsageLast() {
        val byUsage = filter(sort = ScannerDetailLogic.AppSort.USAGE_DESC)
        assertEquals(listOf(beta, gamma, alpha), byUsage)
        val byLastUsed = filter(sort = ScannerDetailLogic.AppSort.LAST_USED_DESC)
        assertEquals(listOf(beta, gamma, alpha), byLastUsed)
    }

    @Test
    fun appPermissionFiltersUseJoinedSnapshot() {
        assertEquals(
            listOf(alpha),
            filter(filter = ScannerDetailLogic.AppFilter.DANGEROUS_GRANTED),
        )
        assertEquals(
            listOf(beta),
            filter(filter = ScannerDetailLogic.AppFilter.UNKNOWN_STORAGE),
        )
        assertEquals(
            listOf(gamma),
            filter(filter = ScannerDetailLogic.AppFilter.NO_PERMISSION_DATA),
        )
    }

    @Test
    fun fileFilterAndSort() {
        val big = DiscoveredFileUi(
            FileCandidate(1L, 3_000L, 300L, "big.mp4", "video/mp4"), isLarge = true, isOld = false,
        )
        val old = DiscoveredFileUi(
            FileCandidate(2L, 100L, 100L, "old.jpg", "image/jpeg"), isLarge = false, isOld = true,
        )
        val both = DiscoveredFileUi(
            FileCandidate(3L, 2_000L, 200L, "both.bin", null), isLarge = true, isOld = true,
        )
        val files = listOf(big, old, both)
        assertEquals(
            listOf(big, both),
            ScannerDetailLogic.filterFiles(
                files, "", ScannerDetailLogic.FileFilter.LARGE, ScannerDetailLogic.FileSort.SIZE_DESC,
            ),
        )
        assertEquals(
            listOf(old, both, big),
            ScannerDetailLogic.filterFiles(
                files, "", ScannerDetailLogic.FileFilter.ALL, ScannerDetailLogic.FileSort.OLDEST_FIRST,
            ),
        )
        assertEquals(
            listOf(big),
            ScannerDetailLogic.filterFiles(
                files, "big", ScannerDetailLogic.FileFilter.ALL, ScannerDetailLogic.FileSort.SIZE_DESC,
            ),
        )
    }

    @Test
    fun permissionGroupingAndRecords() {
        assertEquals("camera", ScannerDetailLogic.permissionGroupKey("android.permission.CAMERA"))
        assertEquals("location", ScannerDetailLogic.permissionGroupKey("android.permission.ACCESS_FINE_LOCATION"))
        assertEquals("notifications", ScannerDetailLogic.permissionGroupKey("android.permission.POST_NOTIFICATIONS"))
        assertEquals("other", ScannerDetailLogic.permissionGroupKey("android.permission.VIBRATE"))

        val records = ScannerDetailLogic.permissionRecords(perms.values.toList())
        assertEquals(3, records.size)
        val camera = records.first { it.permission.endsWith("CAMERA") }
        assertTrue(camera.granted && camera.dangerous)
        assertEquals("camera", camera.groupKey)

        val deniedOrDangerous = ScannerDetailLogic.filterPermissions(
            records, "", null, ScannerDetailLogic.PermissionStatusFilter.DANGEROUS,
            labelForPackage = { null },
        )
        assertEquals(listOf(camera), deniedOrDangerous)

        val byAppLabel = ScannerDetailLogic.filterPermissions(
            records, "alpha", null, ScannerDetailLogic.PermissionStatusFilter.ALL,
            labelForPackage = { pkg -> if (pkg.endsWith("alpha")) "Alpha" else null },
        )
        assertEquals(2, byAppLabel.size)
    }

    @Test
    fun permissionLabelsArePersianForKnownPermissions() {
        assertEquals("دوربین", ScannerDetailLogic.permissionLabelFa("android.permission.CAMERA"))
        assertEquals("ضبط صدا", ScannerDetailLogic.permissionLabelFa("android.permission.RECORD_AUDIO"))
        assertEquals(
            "موقعیت مکانی دقیق",
            ScannerDetailLogic.permissionLabelFa("android.permission.ACCESS_FINE_LOCATION"),
        )
        assertEquals(
            "خواندن مخاطبین",
            ScannerDetailLogic.permissionLabelFa("android.permission.READ_CONTACTS"),
        )
        // Unknown permissions keep only their short technical suffix.
        assertEquals("لرزش", ScannerDetailLogic.permissionLabelFa("android.permission.VIBRATE"))
        assertEquals(
            "CUSTOM_THING",
            ScannerDetailLogic.permissionLabelFa("com.example.CUSTOM_THING"),
        )
    }

    @Test
    fun fileKindByMimeThenExtension() {
        assertEquals("audio", ScannerDetailLogic.fileKind("audio/mpeg", "song.mp3"))
        assertEquals("video", ScannerDetailLogic.fileKind("video/mp4", "clip.mp4"))
        assertEquals("image", ScannerDetailLogic.fileKind("image/jpeg", "photo.jpg"))
        assertEquals("pdf", ScannerDetailLogic.fileKind("application/pdf", "doc.pdf"))
        assertEquals("text", ScannerDetailLogic.fileKind("text/plain", "notes.txt"))
        assertEquals("archive", ScannerDetailLogic.fileKind("application/zip", "backup.zip"))
        // MIME missing/unknown: display-name extension is the fallback.
        assertEquals("audio", ScannerDetailLogic.fileKind(null, "voice.m4a"))
        assertEquals("video", ScannerDetailLogic.fileKind("application/octet-stream", "movie.mkv"))
        assertEquals("other", ScannerDetailLogic.fileKind(null, "mystery.bin"))
        assertEquals("other", ScannerDetailLogic.fileKind(null, null))
    }

    @Test
    fun fileTypeFaLabels() {
        assertEquals("صوتی", ScannerDetailLogic.fileTypeFa("audio/mpeg"))
        assertEquals("ویدیویی", ScannerDetailLogic.fileTypeFa("video/mp4"))
        assertEquals("تصویر", ScannerDetailLogic.fileTypeFa("image/png"))
        assertEquals("نوع نامشخص", ScannerDetailLogic.fileTypeFa(null, null))
    }

    @Test
    fun formattingHonesty() {
        assertNull(ScannerDetailLogic.formatBytes(null))
        assertEquals("500 B", ScannerDetailLogic.formatBytes(500L))
        assertEquals("1.0 KB", ScannerDetailLogic.formatBytes(1024L))
        assertNull(ScannerDetailLogic.formatDurationMs(null))
        assertEquals("1h 0m", ScannerDetailLogic.formatDurationMs(3_600_000L))
        assertEquals("۰۱۲۳", ScannerDetailLogic.toFaDigits("0123"))
    }
}
