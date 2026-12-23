package app.hamsafar.android.feature.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsMessage
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver for incoming SMS messages
 * ([Telephony.Sms.Intents.SMS_RECEIVED_ACTION]).
 *
 * A non-default SMS app receives `SMS_RECEIVED` (the `SMS_DELIVER` broadcast
 * is reserved for the user's default SMS app), so that is the action observed
 * here — monitoring works without becoming the default handler.
 *
 * Security boundary: the receiver does minimal work — it persists a durable,
 * fingerprint-deduped processing record into Room and enqueues a
 * [SmsProcessingWorker]. The raw SMS body never leaves the device; no network /
 * remote-AI / backend call is made here or during processing.
 *
 * Dependencies come from [SmsRuntime] (populated by :app at startup); if not yet
 * available the broadcast is dropped rather than fabricating a store.
 */
class SmsIngestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = extractMessages(intent)
        if (messages.isEmpty()) return
        val dependencies = SmsRuntime.dependencies ?: return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val sender = messages.firstOrNull()?.originatingAddress ?: "unknown"
                val body = messages.joinToString("") { it.messageBody ?: "" }
                val receivedAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
                val fingerprint = computeFingerprint(sender, receivedAt, body)
                val sensitive = SmsSensitiveFilter.isSensitiveAuto(body)

                val record = SmsIngestRecord(
                    id = fingerprint, // Use stable fingerprint as ID for idempotency
                    fingerprint = fingerprint,
                    senderAddress = sender,
                    body = if (sensitive) "[SENSITIVE_REDACTED]" else body, // Do not persist raw sensitive body
                    receivedAtEpochMs = receivedAt,
                    partsTotal = messages.size,
                    partsReceived = messages.size,
                    processingStatus = if (sensitive) SmsRoomStore.STATUS_SKIPPED else SmsRoomStore.STATUS_RECEIVED,
                    skipReason = if (sensitive) "sensitive_otp" else null,
                    attemptCount = 0,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )

                // Persist durably (fingerprint-deduped) for process-death recovery.
                val inserted = dependencies.store().insertIngestRecord(record)
                if (inserted && !sensitive) {
                    SmsScheduler.enqueueProcessing(appContext, record.id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun extractMessages(intent: Intent): List<SmsMessage> {
        val pdus = intent.extras?.get("pdus") as? Array<*> ?: return emptyList()
        val format = intent.getStringExtra("format")
        return pdus.mapNotNull { pdu ->
            val bytes = pdu as? ByteArray ?: return@mapNotNull null
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && format != null) {
                    SmsMessage.createFromPdu(bytes, format)
                } else {
                    @Suppress("DEPRECATION")
                    SmsMessage.createFromPdu(bytes)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun computeFingerprint(sender: String, receivedAt: Long, body: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest("$sender|$receivedAt|$body".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
