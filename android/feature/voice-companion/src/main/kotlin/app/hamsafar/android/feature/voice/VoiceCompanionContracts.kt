package app.hamsafar.android.feature.voice

/** Authoritative lifecycle states for one Voice Companion instance. */
enum class VoiceCompanionPhase {
    DISABLED, ELIGIBILITY_CHECK, ARMED, WAKE_CANDIDATE, SPEAKER_VERIFY,
    SESSION_STARTING, STANDBY, LISTENING, TRANSCRIBING, AGENT_PROCESSING,
    WAITING_PERMISSION, WAITING_CONFIRMATION, EXECUTING, SPEAKING,
    RECOVERING, ERROR, ENDING, CLOSED,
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

/** Pure, deterministic state machine; Android callbacks must be fenced through its generation. */
class VoiceCompanionStateMachine(initial: VoiceCompanionState = VoiceCompanionState()) {
    var state: VoiceCompanionState = initial
        private set
    private var generationValue: Long = initial.sessionId
    val generation: Long get() = generationValue

    fun transition(to: VoiceCompanionPhase): Boolean {
        if (to !in (LEGAL_TRANSITIONS[state.phase] ?: emptySet())) return false
        state = state.copy(phase = to)
        return true
    }

    fun beginSession(): Long {
        generationValue += 1
        state = state.copy(sessionId = generationValue)
        return generationValue
    }

    fun accepts(callbackGeneration: Long): Boolean = callbackGeneration == generationValue

    fun cancel(): Boolean {
        generationValue += 1
        val target = if (state.enabled) VoiceCompanionPhase.ARMED else VoiceCompanionPhase.DISABLED
        state = state.copy(phase = target, sessionId = generationValue, confirmationPrompt = null)
        return true
    }

    fun terminate(): Boolean {
        if (state.phase == VoiceCompanionPhase.CLOSED) return true
        generationValue += 1
        state = state.copy(phase = VoiceCompanionPhase.CLOSED, sessionId = generationValue)
        return true
    }

    companion object {
        private val LEGAL_TRANSITIONS = mapOf(
            VoiceCompanionPhase.DISABLED to setOf(VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.ELIGIBILITY_CHECK to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ARMED to setOf(VoiceCompanionPhase.WAKE_CANDIDATE, VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.WAKE_CANDIDATE to setOf(VoiceCompanionPhase.SPEAKER_VERIFY, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKER_VERIFY to setOf(VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SESSION_STARTING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.STANDBY to setOf(VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.LISTENING to setOf(VoiceCompanionPhase.TRANSCRIBING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.TRANSCRIBING to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.AGENT_PROCESSING to setOf(VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_PERMISSION to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_CONFIRMATION to setOf(VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.EXECUTING to setOf(VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.RECOVERING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.ERROR to setOf(VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ENDING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.DISABLED, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.CLOSED to emptySet(),
        )
    }
}

interface WakeWordEngine {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit>
    fun stop()
}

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

interface VoiceProfileStore {
    suspend fun loadEncryptedProfile(): ByteArray?
    suspend fun saveEncryptedProfile(profile: ByteArray)
    suspend fun clear()
}

interface VoiceConversationGateway {
    fun streamResponse(transcript: String): kotlinx.coroutines.flow.Flow<VoiceConversationEvent>
    suspend fun resolveConfirmation(approve: Boolean): Boolean
}

sealed interface VoiceConversationEvent {
    data class Delta(val text: String) : VoiceConversationEvent
    data object Completed : VoiceConversationEvent
    data class Failed(val message: String) : VoiceConversationEvent
    data class ConfirmationRequired(val summary: String) : VoiceConversationEvent
}

class UnavailableWakeWordEngine : WakeWordEngine {
    override val isAvailable = false
    override val availabilityMessage = "مدل/SDK آفلاین تشخیص بیدارباش فارسی و نام سفارشی در مخزن موجود نیست."
    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> = Result.failure(IllegalStateException(availabilityMessage))
    override fun stop() = Unit
}

class UnavailableSpeakerVerificationEngine : SpeakerVerificationEngine {
    override val isAvailable = false
    override val availabilityMessage = "مدل/SDK واقعی speaker-embedding برای احراز هویت محلی در دسترس نیست."
    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult = SpeakerVerificationResult.ModelUnavailable
}

fun android.content.Context.isDeviceUnlocked(): Boolean =
    (getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isInteractive == true &&
        !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

fun android.content.Context.startVoiceCompanionService() {
    val intent = android.content.Intent(this, VoiceCompanionService::class.java).setAction(VoiceCompanionService.ACTION_ENABLE)
    if (android.os.Build.VERSION.SDK_INT >= 26) androidx.core.content.ContextCompat.startForegroundService(this, intent) else startService(intent)
}

fun android.content.Context.stopVoiceCompanionService() = startService(android.content.Intent(this, VoiceCompanionService::class.java).setAction(VoiceCompanionService.ACTION_DISABLE))
