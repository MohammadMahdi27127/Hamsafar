package app.hamsafar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 1 closure: the pending device-action card must never display raw
 * payload content. Redaction happens before any display bound; malformed
 * payloads fail closed.
 */
class DeviceActionSummaryTest {

    @Test
    fun credentialsAndSecretsAreRedacted() {
        val summary = DeviceActionSummary.summary(
            "guarded",
            """{"token":"tok_live_123","access_token":"eyJ.payload.sig","password":"hunter2",""" +
                """"api_key":"sk-secret","authorization":"Bearer abc","session_id":"sess-9","user":"ali"}""",
        )
        for (secret in listOf("tok_live_123", "eyJ.payload.sig", "hunter2", "sk-secret", "Bearer abc", "sess-9")) {
            assertFalse("leaked: $secret", summary.contains(secret))
        }
        assertEquals(6, Regex("«محرمانه»").findAll(summary).count())
        assertTrue(summary.contains("user=ali"))
    }

    @Test
    fun nestedSensitiveValuesAreRedacted() {
        val summary = DeviceActionSummary.summary(
            "scanner.open_app",
            """{"config":{"token":"nested-secret","package_name":"com.example.app"}}""",
        )
        assertFalse(summary.contains("nested-secret"))
        assertTrue(summary.contains("package_name=com.example.app"))
    }

    @Test
    fun rawMessageContentAndFiltersAreSuppressed() {
        val summary = DeviceActionSummary.summary(
            "sms.read_messages",
            """{"mode":"exists","body":"رمز ورود شما ۱۲۳۴ است","sender_contains":"912345",""" +
                """"body_contains":"کد","limit":3}""",
        )
        assertFalse(summary.contains("رمز ورود"))
        assertFalse(summary.contains("912345"))
        assertFalse(summary.contains("کد"))
        // Non-sensitive operation spec stays visible.
        assertTrue(summary.contains("mode=exists"))
        assertTrue(summary.contains("limit=3"))
    }

    @Test
    fun longValuesAndTotalOutputAreBoundedWithMarkers() {
        val longValue = "x".repeat(500)
        val summary = DeviceActionSummary.summary("scanner.open_app", """{"note":"$longValue"}""")
        assertFalse(summary.contains(longValue))
        assertTrue(summary.contains("…+"))
        assertTrue(summary.length <= 330)

        val manyKeys = (1..40).joinToString(",") { "\"k$it\":\"value$it\"" }
        val bounded = DeviceActionSummary.summary("scanner.open_app", "{$manyKeys}")
        assertTrue(bounded.endsWith("…"))
        assertTrue(bounded.length <= 330)
    }

    @Test
    fun malformedPayloadsFailClosedWithoutRawText() {
        for (payload in listOf(
            "not-a-json-object",
            """["raw","array"]""",
            "{broken json",
            "",
            "   ",
        )) {
            val summary = DeviceActionSummary.summary("scanner.open_app", payload)
            assertTrue(summary.contains("scanner.open_app"))
            assertFalse(summary.contains("not-a-json-object"))
            assertFalse(summary.contains("raw"))
            assertFalse(summary.contains("{broken"))
        }
    }

    @Test
    fun operationIdentityAndSafeTargetAreShown() {
        val summary = DeviceActionSummary.summary(
            "scanner.open_app",
            """{"package_name":"com.example.app"}""",
        )
        assertTrue(summary.contains("اجرای برنامه"))
        assertTrue(summary.contains("scanner.open_app"))
        assertTrue(summary.contains("package_name=com.example.app"))
        assertTrue(summary.startsWith("ابزار دستگاه"))
    }

    @Test
    fun summaryNeverContainsRawJsonSyntax() {
        val summary = DeviceActionSummary.summary(
            "sms.read_messages",
            """{"mode":"latest","token":"secret-value"}""",
        )
        assertFalse(summary.contains("\""))
        assertFalse(summary.contains("secret-value"))
    }

    @Test
    fun nestedContainersAreDepthAndItemLimited() {
        val summary = DeviceActionSummary.summary(
            "guarded",
            """{"a":{"b":{"c":{"d":"hidden"}}},"items":["one","two","three","four","five","six","seven"]}""",
        )
        assertFalse(summary.contains("hidden"))
        assertTrue(summary.contains("{…}"))
        assertTrue(summary.contains("(+2 مورد)"))
    }
}
