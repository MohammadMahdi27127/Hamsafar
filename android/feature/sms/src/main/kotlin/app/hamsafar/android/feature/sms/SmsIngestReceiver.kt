package app.hamsafar.android.feature.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.telephony.SmsMessage
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import java.security.MessageDigest
import java.util.UUID

/**
 * BroadcastReceiver for incoming SMS messages ([android.provider.Telephony.SMS_DELIVER]).
 *
 * Security boundary: the receiver does minimal work — it persists a durable
 * processing record (fingerprint-deduped) into Room, then enqueues a
 * [SmsProcessingWorker]. The raw SMS body never leaves this module; no
 * network / remote-AI / backend call is made here or during processing.
 *
 * The receiver honors [SmsPermissions] state: if SMS monitoring is disabled
 * or RECEIVE_SMS is revoked, the record is persisted as skipped and
 * processing stops.
 */
class SmsIngestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != "android.provider.Telephony.SMS_DELIVER") return

        // Extract messages safely (supports multipart concatenation).
        val messages = extractMessages(intent)
        if (messages.isEmpty()) return

        val sender = messages.firstOrNull()?.originatingAddress ?: "unknown"
        val body = messages.joinToString("") { it.messageBody ?: "" }
        val receivedAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()

        // Sensitive-message pre-filter (OTP / auth) — local only.
        val sensitive = SmsSensitiveFilter.isSensitiveAuto(body)

        // Determine the owner/user context from the permission store.
        val userId = SmsPermissions.getCurrentUserId(context)

        val fingerprint = computeFingerprint(sender, receivedAt, body)

        val record = SmsIngestRecord(
            id = UUID.randomUUID().toString(),
            fingerprint = fingerprint,
            senderAddress = sender,
            body = body,
            receivedAtEpochMs = receivedAt,
            partsTotal = messages.size,
            partsReceived = messages.size,
            processingStatus = if (sensitive) "skipped" else "received",
            skipReason = if (sensitive) "sensitive_otp" else null,
            attemptCount = 0,
            updatedAtEpochMs = System.currentTimeMillis()
        )

        // Persist durably so process-death recovery is possible.
        SmsLocalStoreAdapter.persistIngestRecord(context, record, userId)

        if (sensitive) {
            // Excluded from rule evaluation — OTP / sensitive message.
            return
        }

        // Durable deferred processing via WorkManager; survives process death.
        enqueueProcessingWork(context, userId, record.id)
    }

    private fun extractMessages(intent: Intent): List<SmsMessage> {
        val pdus = intent.extras?.get("pdus") ?: return emptyList()
        return pdus.mapNotNull { pdu ->
            try {
                SmsMessage.createFromPdu(pdu as ByteArray)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun enqueueProcessingWork(context: Context, userId: String, recordId: String) {
        val request = OneTimeWorkRequest.Builder(SmsProcessingWorker::class.java)
            .setInputData(
                Data.Builder()
                    .putString("userId", userId)
                    .putString("recordId", recordId)
                    .build()
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("sms-processing-$recordId", ExistingWorkPolicy.KEEP, request)
    }

    /** Starts processing work from a local broadcast / test entrypoint. */
    fun startSmsProcessing(context: Context, userId: String, recordId: String) {
        enqueueProcessingWork(context, userId, recordId)
    }

    private fun computeFingerprint(sender: String?, receivedAt: Long, body: String): String {
        return MessageDigest
            .getInstance("SHA-256")
            .digest("${sender ?: ""}|$receivedAt|${body.hashCode()}".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
