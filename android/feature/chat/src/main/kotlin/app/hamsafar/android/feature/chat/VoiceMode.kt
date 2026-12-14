package app.hamsafar.android.feature.chat

/**
 * Turn-based voice session states (never full-duplex).
 *
 * Safe cycle: IDLE -> LISTENING -> TRANSCRIBING -> SENDING ->
 * WAITING_FOR_AI -> SPEAKING -> READY_FOR_NEXT_TURN (tap to speak again).
 */
enum class VoiceModeState(val label: String) {
    IDLE("برای شروع، دکمه صحبت را بزنید"),
    LISTENING("در حال شنیدن…"),
    TRANSCRIBING("در حال تبدیل گفتار به متن…"),
    SENDING("در حال ارسال…"),
    WAITING_FOR_AI("هم‌سفر در حال پاسخ است…"),
    SPEAKING("هم‌سفر در حال صحبت است…"),
    READY_FOR_NEXT_TURN("برای صحبت بعدی بزنید"),
    STOPPED("گفتگوی صوتی پایان یافت"),
    PERMISSION_REQUIRED("برای گفتگو اجازه میکروفون لازم است"),
    RECOGNIZER_UNAVAILABLE("تشخیص گفتار روی این دستگاه در دسترس نیست"),
    TTS_UNAVAILABLE("پخش صوتی فارسی روی این دستگاه در دسترس نیست"),
    ERROR("گفتگوی صوتی انجام نشد"),
}

/** Pure helpers so the safe listen/send/speak cycle is unit-testable. */
internal object VoiceTurnLogic {

    fun canBeginListening(state: VoiceModeState): Boolean =
        state == VoiceModeState.IDLE ||
            state == VoiceModeState.READY_FOR_NEXT_TURN ||
            state == VoiceModeState.STOPPED ||
            state == VoiceModeState.ERROR

    fun micActive(state: VoiceModeState): Boolean =
        state == VoiceModeState.LISTENING || state == VoiceModeState.TRANSCRIBING

    fun aiPending(state: VoiceModeState): Boolean =
        state == VoiceModeState.SENDING || state == VoiceModeState.WAITING_FOR_AI

    fun speaking(state: VoiceModeState): Boolean = state == VoiceModeState.SPEAKING

    /** Final transcript arrived: stop the microphone, then send text. */
    fun afterFinalTranscript(state: VoiceModeState): VoiceModeState =
        if (state == VoiceModeState.LISTENING) VoiceModeState.TRANSCRIBING else state

    /** Request routed to the existing ChatRepository. */
    fun afterSend(state: VoiceModeState): VoiceModeState =
        if (state == VoiceModeState.TRANSCRIBING || state == VoiceModeState.SENDING) {
            VoiceModeState.WAITING_FOR_AI
        } else {
            state
        }

    /** Assistant text is complete: only then may device speech start. */
    fun afterAssistant(state: VoiceModeState, ttsAvailable: Boolean): VoiceModeState = when {
        state != VoiceModeState.WAITING_FOR_AI && state != VoiceModeState.SENDING -> state
        ttsAvailable -> VoiceModeState.SPEAKING
        else -> VoiceModeState.TTS_UNAVAILABLE
    }

    fun afterSpeech(state: VoiceModeState): VoiceModeState =
        if (state == VoiceModeState.SPEAKING) VoiceModeState.READY_FOR_NEXT_TURN else state
}
