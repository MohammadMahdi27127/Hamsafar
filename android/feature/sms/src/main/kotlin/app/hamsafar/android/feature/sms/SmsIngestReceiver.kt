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
        val ownerKey = dependencies.currentOwnerKey()
        if (!SmsPermissions.hasMonitoringPermission(context) ||
            !SmsMonitoringPreferences.isEnabled(context, ownerKey)) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (dependencies.currentOwnerKey() != ownerKey) return@launch
                val store = dependencies.storeFor(ownerKey)
                val sender = messages.firstOrNull()?.originatingAddress ?: "unknown"
                val body = messages.joinToString("") { it.messageBody ?: "" }
                val receivedAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
                val sensitive = SmsSensitiveFilter.isSensitiveAuto(body)
                val spamDecision = SmsSpamFilter.classify(body, sender)
                if (spamDecision == SmsSpamFilter.Decision.HighConfidenceSpam) {
                    val skipId = UUID.randomUUID().toString()
                    if (dependencies.currentOwnerKey() != ownerKey) return@launch
                    store.insertIngestRecord(SmsIngestRecord(
                        id = skipId, fingerprint = skipId, senderAddress = "", body = "",
                        receivedAtEpochMs = receivedAt, partsTotal = messages.size, partsReceived = messages.size,
                        processingStatus = SmsRoomStore.STATUS_SKIPPED, skipReason = "spam_high_confidence",
                        attemptCount = 0, updatedAtEpochMs = System.currentTimeMillis(),
                    ))
                    return@launch
                }

                if (sensitive) {
                    // Sensitive/OTP messages never enter raw-body storage. Keep
                    // only opaque skip metadata (no sender, body or body-derived
                    // fingerprint) so the skip reason remains explainable.
                    val skipId = UUID.randomUUID().toString()
                    if (dependencies.currentOwnerKey() != ownerKey) return@launch
                    store.insertIngestRecord(
                        SmsIngestRecord(
                            id = skipId,
                            fingerprint = skipId,
                            senderAddress = "",
                            body = "",
                            receivedAtEpochMs = receivedAt,
                            partsTotal = messages.size,
                            partsReceived = messages.size,
                            processingStatus = SmsRoomStore.STATUS_SKIPPED,
                            skipReason = "sensitive_otp",
                            attemptCount = 0,
                            updatedAtEpochMs = System.currentTimeMillis(),
                        ),
                    )
                    return@launch
                }

                val fingerprint = computeFingerprint(sender, receivedAt, body)
                val record = SmsIngestRecord(
                    // Opaque row id: the body-derived fingerprint is only a
                    // dedup key and can be replaced if delayed filtering finds
                    // the message sensitive.
                    id = UUID.randomUUID().toString(),
                    fingerprint = fingerprint,
                    senderAddress = sender,
                    body = body,
                    receivedAtEpochMs = receivedAt,
                    partsTotal = messages.size,
                    partsReceived = messages.size,
                    processingStatus = SmsRoomStore.STATUS_RECEIVED,
                    skipReason = null,
                    attemptCount = 0,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )

                // Persist durable work only for eligible messages (fingerprint-deduped).
                if (dependencies.currentOwnerKey() != ownerKey) return@launch
                val inserted = store.insertIngestRecord(record)
                if (inserted) {
                    SmsScheduler.enqueueProcessing(appContext, record.id, ownerKey)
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
