package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentRulesTest {

    @Test
    fun `images and pdf are supported`() {
        assertTrue(AttachmentRules.isSupported("image/jpeg"))
        assertTrue(AttachmentRules.isSupported("image/png"))
        assertTrue(AttachmentRules.isSupported(AttachmentRules.MIME_PDF))
        assertFalse(AttachmentRules.isSupported("text/plain"))
        assertFalse(AttachmentRules.isSupported("video/mp4"))
        assertFalse(AttachmentRules.isSupported(null))
    }

    @Test
    fun `validation rejects unsupported oversize and unknown sizes`() {
        assertEquals(
            AttachmentRejection.UNSUPPORTED_TYPE,
            AttachmentRules.validate("application/zip", 10L),
        )
        assertEquals(
            AttachmentRejection.TOO_LARGE,
            AttachmentRules.validate("image/png", AttachmentRules.MAX_BYTES + 1),
        )
        assertEquals(
            AttachmentRejection.UNKNOWN_SIZE,
            AttachmentRules.validate("image/png", null),
        )
        assertEquals(
            AttachmentRejection.UNKNOWN_SIZE,
            AttachmentRules.validate("image/png", 0L),
        )
        assertNull(AttachmentRules.validate("application/pdf", 2048L))
    }

    @Test
    fun `attachment count limit is enforced`() {
        assertNull(AttachmentRules.canAdd(0))
        assertNull(AttachmentRules.canAdd(AttachmentRules.MAX_ATTACHMENTS - 1))
        assertEquals(
            AttachmentRejection.TOO_MANY,
            AttachmentRules.canAdd(AttachmentRules.MAX_ATTACHMENTS),
        )
    }

    @Test
    fun `sizes render with persian digits and units`() {
        assertEquals("۵۱۲ بایت", AttachmentRules.formatSize(512L))
        assertEquals("۲ کیلوبایت", AttachmentRules.formatSize(2048L))
        assertEquals("۱٫۵ مگابایت", AttachmentRules.formatSize(1536L * 1024L))
        assertEquals("نامشخص", AttachmentRules.formatSize(null))
    }
}
