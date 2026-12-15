package app.hamsafar.android.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Finding-derivation privacy tests: evidence contains only
 * aggregates (never file names/paths/package names), and every
 * storage/file finding carries a canonical `recommendation`.
 */
class ScannerFindingFactoryTest {

    private val now = 1_700_000_000_000L

    @Test
    fun lowStorageEvidenceIsAggregateOnly() {
        val bundle = ScanBundle(
            storage = StorageSnapshot(listOf(VolumeSnapshot("internal", 100L, 7L))),
        )
        val findings = ScannerFindingFactory.findingsFrom(bundle, "s1", now)
        val finding = findings.single { it.category == "storage_pressure" }
        assertEqualsEvidenceKeys(finding, setOf("location", "free_percent"))
        assertTrue(finding.recommendation?.get("action") == "review_large_files")
    }

    @Test
    fun largeFileFindingNeverCarriesNameOrPath() {
        val bundle = ScanBundle(
            largeFiles = listOf(
                FileCandidate(42L, 2_000_000_000L, now - 1000L, "secret-name.mp4", "video/mp4")
            ),
        )
        val findings = ScannerFindingFactory.findingsFrom(bundle, "s1", now)
        val finding = findings.single { it.category == "large_file" }
        val evidenceText = finding.evidence.toString()
        assertFalse(evidenceText.contains("secret-name"))
        assertFalse(evidenceText.contains("42"))
        assertEqualsEvidenceKeys(finding, setOf("size_tier_gb", "shared_scope"))
        assertTrue(finding.recommendation?.get("action") == "review_file")
        assertTrue(finding.localOnlyRef == "mediastore:42")
    }

    @Test
    fun findingTitlesAndDescriptionsArePersian() {
        val bundle = ScanBundle(
            storage = StorageSnapshot(listOf(VolumeSnapshot("internal", 100L, 7L))),
            largeFiles = listOf(
                FileCandidate(42L, 2_000_000_000L, now - 1000L, "big.mp4", "video/mp4")
            ),
        )
        val findings = ScannerFindingFactory.findingsFrom(bundle, "s1", now)
        assertEquals(2, findings.size)
        findings.forEach { finding ->
            assertFalse(finding.title.contains("Storage"))
            assertFalse(finding.title.contains("Large"))
            assertFalse(finding.description.orEmpty().contains("was found"))
        }
        assertEquals("فضای ذخیره‌سازی کم است", findings.first { it.category == "storage_pressure" }.title)
        assertEquals("فایل رسانه‌ای بزرگ", findings.first { it.category == "large_file" }.title)
    }

    private fun assertEqualsEvidenceKeys(finding: ScannerFinding, expected: Set<String>) {
        val keys = finding.evidence?.keys.orEmpty()
        org.junit.Assert.assertEquals(expected, keys)
    }
}
