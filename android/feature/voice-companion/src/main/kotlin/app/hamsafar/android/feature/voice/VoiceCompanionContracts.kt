package app.hamsafar.android.feature.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow

/** The authoritative lifecycle for the Voice Companion feature. */
enum class VoiceCompanionPhase {
    DISABLED, READY, LISTENING, TRANSCRIBING, PROCESSING, SPEAKING,
    CONFIRMATION_REQUIRED, RECOVERY, ERROR,
}

data class VoiceCompanionState(
    val phase: VoiceCompanionPhase = VoiceCompanionPhase.DISABLED,
    val enabled: Boolean = false,
    val transcript: String = "",
    val assistantText: String = "",
    val error: String? = null,
    val sessionId: Long = 0L,
    val confirmationPrompt: String? = null,
    val presenceMessage: String = "تشخیص بیدارباش و احراز هویت صوتی محلی هنوز در دسترس نیست.",
)

/** Local wake-word boundary. Implementations must never receive a network client. */
interface WakeWordEngine {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit>
    fun stop()
}

/** Local speaker-embedding verification boundary. */
interface SpeakerVerificationEngine {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun verify(audio: ByteArray): SpeakerVerificationResult
}

sealed interface SpeakerVerificationResult {
    data object Verified : SpeakerVerificationResult
    data object NotVerified : SpeakerVerificationResult
    data object LowConfidence : SpeakerVerificationResult
    data object ModelUnavailable : SpeakerVerificationResult
    data object ProfileNotEnrolled : SpeakerVerificationResult
}

/** A real encrypted local profile store; the embedding producer remains model-dependent. */
interface VoiceProfileStore {
    suspend fun loadEncryptedProfile(): ByteArray?
    suspend fun saveEncryptedProfile(profile: ByteArray)
    suspend fun clear()
}

/** Adapter to the existing Central Agent conversation path. */
interface VoiceConversationGateway {
    /** Streams the assistant answer for [transcript] through the Agent flow. */
    fun streamResponse(transcript: String): Flow<VoiceConversationEvent>

    /**
     * Approve or reject the most recent [VoiceConversationEvent.ConfirmationRequired].
     * Returns false when there is nothing to resolve or the Agent rejected it.
     */
    suspend fun resolveConfirmation(approve: Boolean): Boolean
}

sealed interface VoiceConversationEvent {
    data class Delta(val text: String) : VoiceConversationEvent
    data object Completed : VoiceConversationEvent
    data class Failed(val message: String) : VoiceConversationEvent
    data class ConfirmationRequired(val summary: String) : VoiceConversationEvent
}

/**
 * No fake wake-word or speaker verification is provided. The repository has no
 * approved local KWS or speaker-embedding model/SDK, so these implementations
 * fail closed and expose the external prerequisite explicitly.
 */
class UnavailableWakeWordEngine : WakeWordEngine {
    override val isAvailable = false
    override val availabilityMessage =
        "مدل/SDK آفلاین تشخیص بیدارباش فارسی و نام سفارشی در مخزن موجود نیست."
    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> =
        Result.failure(IllegalStateException(availabilityMessage))
    override fun stop() = Unit
}

class UnavailableSpeakerVerificationEngine : SpeakerVerificationEngine {
    override val isAvailable = false
    override val availabilityMessage =
        "مدل/SDK واقعی speaker-embedding برای احراز هویت محلی در دسترس نیست."
    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult =
        SpeakerVerificationResult.ModelUnavailable
}

/** Device unlocked check used by the service and session controller. */
fun Context.isDeviceUnlocked(): Boolean =
    (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true &&
        !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

fun Context.startVoiceCompanionService() {
    val intent = Intent(this, VoiceCompanionService::class.java)
        .setAction(VoiceCompanionService.ACTION_ENABLE)
    if (Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, intent)
    else startService(intent)
}

fun Context.stopVoiceCompanionService() {
    startService(Intent(this, VoiceCompanionService::class.java).setAction(VoiceCompanionService.ACTION_DISABLE))
}

