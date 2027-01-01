package app.hamsafar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DeviceActionSummary security tests (final Stage 1 closure).
 *
 * Redaction must be naming-convention independent, must never leak message
 * content through nested containers/arrays, must apply its limits before
 * rendering, and must fail closed for unsupported payloads. Leakage
 * assertions check the complete returned summary — not a slice of it.
 */
class DeviceActionSummaryTest {

    @Test
    fun camelCaseSensitiveKeysAreRedacted() {
        val secrets = mapOf(
            "refreshToken" to "rt-secret-1",
            "accessToken" to "at-secret-2",
            "clientSecret" to "cs-secret-3",
            "apiKey" to "ak-secret-4",
            "smsBody" to "sms-secret-5",
            "messageBody" to "mb-secret-6",
            "sessionId" to "sess-secret-7",
            "privateKey" to "pk-secret-8",
            "authorizationHeader" to "ah-secret-9",
        )
        val payload = secrets.entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }
        val summary = DeviceActionSummary.summary("guarded", "{$payload}")
        for (secret in secrets.values) {
            assertFalse("leaked $secret in: $summary", summary.contains(secret))
        }
        assertTrue(summary.contains("«محرمانه»"))
        assertEquals(secrets.size, Regex("«محرمانه»").findAll(summary).count())
    }

    @Test
    fun pascalCaseKebabAndUpperCaseKeysAreRedacted() {
        val summary = DeviceActionSummary.summary(
            "guarded",
            """{"RefreshToken":"p1","ClientSecret":"p2","APIKey":"p3","AccessToken":"p4",""" +
                """"refresh-token":"k1","client-secret":"k2","PRIVATE_KEY":"u1","ACCESS_TOKEN":"u2"}""",
        )
        for (secret in listOf("p1", "p2", "p3", "p4", "k1", "k2", "u1", "u2")) {
            assertFalse("leaked $secret", summary.contains(secret))
        }
    }

    @Test
    fun nestedSensitiveValuesAreRedacted() {
        val summary = DeviceActionSummary.summary(
            "scanner.open_app",
            """{"config":{"refreshToken":"nested-secret","package_name":"com.example.app"}}""",
        )
        assertFalse(summary.contains("nested-secret"))
        assertTrue(summary.contains("package_name=com.example.app"))
    }

    @Test
    fun nestedArraysCannotLeakRawMessageBodies() {
        val summary = DeviceActionSummary.summary(
            "sms.read_messages",
            """{"messages":["سلام، رمز ورود من ۱۲۳۴ است"],"smsMessages":[{"body":"متن خصوصی"}],""" +
                """"contents":["private-content"],"rawTexts":["raw-private"]}""",
        )
        for (secret in listOf("رمز ورود", "متن خصوصی", "private-content", "raw-private")) {
            assertFalse("leaked $secret in: $summary", summary.contains(secret))
        }
    }

    @Test
    fun genericContainerArraysExposeOnlyCounts() {
        val summary = DeviceActionSummary.summary(
            "guarded",
            """{"data":["private-sms-content"],"items":[{"token":"x","body":"y"}],""" +
                """"matrix":[["deep-secret"]]}""",
        )
        assertFalse(summary.contains("private-sms-content"))
        assertFalse(summary.contains("deep-secret"))
        assertFalse(summary.contains("y"))
        assertTrue(summary.contains("[1 مورد؛ محتوا نمایش داده نشد]"))
    }

    @Test
    fun objectsContainingArraysKeepSafeTargetsAndRedactSecrets() {
        val summary = DeviceActionSummary.summary(
            "scanner.open_app",
            """{"config":{"packages":["com.example.one","com.example.two"],"refreshToken":"tkn"}}""",
        )
        assertFalse(summary.contains("tkn"))
        assertTrue(summary.contains("com.example.one"))
    }

    @Test
    fun objectKeyCountIsLimitedBeforeRendering() {
        val keys = (1..40).joinToString(",") { "\"k$it\":\"value$it\"" }
        val summary = DeviceActionSummary.summary("guarded", "{$keys}")
        assertTrue(summary.contains("کلید نمایش داده نشد"))
        // At most 12 rendered parameters plus the safe identity prefix.
        assertTrue(Regex("k\\d+=").findAll(summary).count() <= 12)
        assertTrue(summary.length <= 330)
    }

    @Test
    fun safeArrayItemCountIsLimited() {
        val packages = (1..7).joinToString(",") { "\"com.example.app$it\"" }
        val summary = DeviceActionSummary.summary("guarded", """{"packages":[$packages]}""")
        assertTrue(summary.contains("com.example.app1"))
        assertTrue(summary.contains("(+2 مورد)"))
        assertFalse(summary.contains("com.example.app7"))
    }

    @Test
    fun recursionDepthIsLimited() {
        val summary = DeviceActionSummary.summary(
            "guarded",
            """{"a":{"b":{"c":{"d":"hidden-value"}}}}""",
        )
        assertFalse(summary.contains("hidden-value"))
        assertTrue(summary.contains("{…}"))
    }

    @Test
    fun longValuesAreBoundedWithMarkers() {
        val longValue = "x".repeat(500)
        val summary = DeviceActionSummary.summary("scanner.open_app", """{"note":"$longValue"}""")
        assertFalse(summary.contains(longValue))
        assertTrue(summary.contains("…+"))
        assertTrue(summary.length <= 330)
    }

    @Test
    fun malformedJsonFailsClosed() {
        for (payload in listOf("not-a-json-object", "{broken", "", "   ")) {
            val summary = DeviceActionSummary.summary("scanner.open_app", payload)
            assertTrue(summary.contains("scanner.open_app"))
            assertFalse(summary.contains("not-a-json-object"))
            assertFalse(summary.contains("{broken"))
        }
    }

    @Test
    fun unsupportedPayloadStructuresFailClosed() {
        for (payload in listOf("""["raw","array"]""", """"plain-string"""", "42", "true")) {
            val summary = DeviceActionSummary.summary("scanner.open_app", payload)
            assertTrue(summary.contains("scanner.open_app"))
            assertFalse(summary.contains("raw"))
            assertFalse(summary.contains("plain-string"))
        }
    }

    @Test
    fun operationIdentityRemainsVisible() {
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
    fun safeTargetInformationRemainsVisible() {
        val summary = DeviceActionSummary.summary(
            "sms.read_messages",
            """{"mode":"latest","limit":3,"since_hours":24,"sender_contains":"912345"}""",
        )
        assertTrue(summary.contains("mode=latest"))
        assertTrue(summary.contains("limit=3"))
        assertTrue(summary.contains("since_hours=24"))
        // User-entered filter phrases are never shown.
        assertFalse(summary.contains("912345"))
    }

    @Test
    fun realisticCombinedPayloadNeverLeaksSensitiveValues() {
        val summary = DeviceActionSummary.summary(
            "sms.read_messages",
            """{"mode":"latest","body_contains":"رمز ۱۲۳۴","limit":2,""" +
                """"messages":["پیام خصوصی"],"conversationHistory":["تاریخچه"],""" +
                """"notificationContent":"اعلان خصوصی","data":["محتوا-خصوصی-abc"],"packages":["com.example.app"]}""",
        )
        for (secret in listOf("رمز ۱۲۳۴", "پیام خصوصی", "تاریخچه", "اعلان خصوصی", "محتوا-خصوصی-abc")) {
            assertFalse("leaked $secret in: $summary", summary.contains(secret))
        }
        assertTrue(summary.contains("mode=latest"))
        assertTrue(summary.contains("com.example.app"))
        // Generic arrays expose only an explicit, content-free count marker.
        assertTrue(summary.contains("محتوا نمایش داده نشد"))
        // No raw JSON syntax ever appears in the rendered summary.
        assertFalse(summary.contains("\""))
    }
}
