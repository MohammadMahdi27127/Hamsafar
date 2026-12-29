package app.hamsafar.android.feature.voice

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun VoiceCompanionScreen(controller: VoiceCompanionController, onRequestMicrophonePermission: () -> Unit, onBack: () -> Unit) {
    val state by controller.state.collectAsState()
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Voice Companion", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(checked = state.enabled, onCheckedChange = { if (it) controller.enable() else controller.disable() })
        }
        Text("این قابلیت اختیاری است و بدون فعال‌سازی صریح کاربر روشن نمی‌شود.")
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("وضعیت: ${phaseLabel(state.phase)}", fontWeight = FontWeight.SemiBold)
            Text(state.presenceMessage, fontSize = 13.sp)
            Text("آماده‌باش فقط در وضعیت unlocked مجاز است؛ قفل شدن دستگاه باید جلسه را متوقف کند.", fontSize = 12.sp)
        } }
        state.error?.let { Text(it, fontSize = 13.sp) }
        if (state.transcript.isNotBlank()) Text("شما: ${state.transcript}", fontSize = 15.sp)
        if (state.assistantText.isNotBlank()) Text("هم‌سفر: ${state.assistantText}", fontSize = 15.sp)
        if (state.phase == VoiceCompanionPhase.WAITING_CONFIRMATION && state.confirmationPrompt != null) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("این عملیات به تأیید صریح شما نیاز دارد", fontWeight = FontWeight.SemiBold)
                Text(state.confirmationPrompt!!, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = controller::confirmPendingAction) { Text("تأیید") }
                    OutlinedButton(onClick = controller::rejectPendingAction) { Text("رد") }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRequestMicrophonePermission) { Icon(Icons.Default.Mic, null); Text(" اجازه میکروفون") }
            Button(onClick = controller::startExplicitTurn, enabled = state.enabled) { Icon(Icons.Default.Mic, null); Text(" صحبت") }
            OutlinedButton(onClick = controller::stop) { Icon(Icons.Default.Stop, null); Text(" توقف") }
        }
        OutlinedButton(onClick = onBack) { Icon(Icons.Default.Lock, null); Text(" بازگشت") }
    }
}

private fun phaseLabel(phase: VoiceCompanionPhase): String = when (phase) {
    VoiceCompanionPhase.DISABLED -> "خاموش"
    VoiceCompanionPhase.ELIGIBILITY_CHECK -> "بررسی شرایط"
    VoiceCompanionPhase.ARMED -> "آماده‌باش"
    VoiceCompanionPhase.WAKE_CANDIDATE -> "تشخیص بیدارباش"
    VoiceCompanionPhase.SPEAKER_VERIFY -> "احراز هویت صوتی"
    VoiceCompanionPhase.SESSION_STARTING -> "شروع جلسه"
    VoiceCompanionPhase.STANDBY -> "آماده شنیدن"
    VoiceCompanionPhase.LISTENING -> "در حال شنیدن"
    VoiceCompanionPhase.TRANSCRIBING -> "در حال تبدیل گفتار"
    VoiceCompanionPhase.AGENT_PROCESSING -> "در حال پردازش توسط Central Agent"
    VoiceCompanionPhase.WAITING_PERMISSION -> "در انتظار مجوز"
    VoiceCompanionPhase.WAITING_CONFIRMATION -> "نیازمند تأیید کاربر"
    VoiceCompanionPhase.EXECUTING -> "در حال اجرا"
    VoiceCompanionPhase.SPEAKING -> "در حال پاسخ صوتی"
    VoiceCompanionPhase.RECOVERING -> "بازیابی"
    VoiceCompanionPhase.ERROR -> "خطا"
    VoiceCompanionPhase.ENDING -> "پایان جلسه"
    VoiceCompanionPhase.CLOSED -> "بسته"
}
