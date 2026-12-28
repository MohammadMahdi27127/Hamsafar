package app.hamsafar.android.feature.sms

import java.security.MessageDigest

/**
 * Deterministic, collision-resistant local identities for SMS records.
 *
 * IDs are SHA-256 digests of length-framed inputs: an opaque ingestion record
 * id plus the rule id, namespaced by owner and record type. The raw SMS body is
 * never an input (the ingestion id itself is an opaque random UUID), so these
 * IDs are safe to keep locally and stable across retries/process death.
 */
object SmsIdentity {
    private const val MATCH_NAMESPACE = "hamsafar.sms.match.v1"
    private const val EXECUTION_NAMESPACE = "hamsafar.sms.execution.v1"
    private const val PROPOSAL_NAMESPACE = "hamsafar.sms.proposal.v1"
    private const val DELIVERY_NAMESPACE = "hamsafar.sms.delivery.v1"
    private const val SENSITIVE_NAMESPACE = "hamsafar.sms.sensitive.v1"
    private const val OWNER_TAG_NAMESPACE = "hamsafar.sms.owner-tag.v1"

    fun analysisId(recordId: String): String = digest("hamsafar.sms.analysis.v1", recordId)

    fun matchId(ownerKey: String, recordId: String, ruleId: String): String =
        digest(MATCH_NAMESPACE, ownerKey, recordId, ruleId)

    fun executionId(ownerKey: String, recordId: String, ruleId: String): String =
        digest(EXECUTION_NAMESPACE, ownerKey, recordId, ruleId)

    fun proposalId(ownerKey: String, matchId: String, ruleId: String): String =
        digest(PROPOSAL_NAMESPACE, ownerKey, matchId, ruleId)

    fun notificationDeliveryId(ownerKey: String, matchId: String): String =
        digest(DELIVERY_NAMESPACE, ownerKey, matchId)

    fun sensitiveFingerprint(ownerKey: String, recordId: String): String =
        digest(SENSITIVE_NAMESPACE, ownerKey, recordId)

    /** Stable positive Android notification id derived from the stable match id. */
    fun notificationId(matchId: String): Int {
        val bytes = MessageDigest.getInstance("SHA-256").digest(matchId.toByteArray(Charsets.UTF_8))
        val value = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        return (value and 0x7FFFFFFF).coerceAtLeast(1)
    }

    /** Safe WorkManager tag scoped to one owner key (no raw account id leak in tags). */
    fun ownerTag(ownerKey: String): String =
        "sms-owner-" + digest(OWNER_TAG_NAMESPACE, ownerKey).take(24)

    private fun digest(vararg parts: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            val length = bytes.size
            md.update((length ushr 24).toByte())
            md.update((length ushr 16).toByte())
            md.update((length ushr 8).toByte())
            md.update(length.toByte())
            md.update(bytes)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
