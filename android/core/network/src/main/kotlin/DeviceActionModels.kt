package app.hamsafar.android.core.network

/** Backend-owned Android action envelope. No server-provided code is accepted. */
data class DeviceAction(
    val invocationId: String,
    val runId: String,
    val conversationId: String,
    val deviceId: String,
    val toolName: String,
    val toolVersion: String,
    val inputSchemaVersion: String,
    val inputHash: String,
    val inputPayloadJson: String,
    val riskLevel: String,
    val claimId: String,
    val claimExpiresAt: String?,
    val expiresAt: String?,
)

data class DeviceActionPollResult(val actions: List<DeviceAction>)
