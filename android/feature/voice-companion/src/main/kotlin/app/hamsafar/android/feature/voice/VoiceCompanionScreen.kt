package app.hamsafar.android.feature.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState

@Composable
fun VoiceCompanionScreen(
    controller: VoiceCompanionController,
    onRequestMicrophonePermission: () -> Unit,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Voice Companion", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(
                checked = state.enabled,
                onCheckedChange = { if (it) controller.enable() else controller.disable() },
            )
        }
        Text("این قابلیت اختیاری است و بدون فعال‌سازی صریح کاربر روشن نمی‌شود.")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("وضعیت: ${phaseLabel(state.phase)}", fontWeight = FontWeight.SemiBold)
                Text(state.presenceMessage, fontSize = 13.sp)
                Text("آماده‌باش فقط در وضعیت unlocked مجاز است؛ قفل شدن دستگاه باید جلسه را متوقف کند.", fontSize = 12.sp)
            }
        }
        if (state.error != null) {
            Text(state.error!!, fontSize = 13.sp)
        }
        if (state.transcript.isNotBlank()) {
            Text("شما: ${state.transcript}", fontSize = 15.sp)
        }
        if (state.assistantText.isNotBlank()) {
            Text("هم‌سفر: ${state.assistantText}", fontSize = 15.sp)
        }
        if (state.phase == VoiceCompanionPhase.CONFIRMATION_REQUIRED && state.confirmationPrompt != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("این عملیات به تأیید صریح شما نیاز دارد", fontWeight = FontWeight.SemiBold)
                    Text(state.confirmationPrompt!!, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { controller.confirmPendingAction() }) { Text("تأیید") }
                        OutlinedButton(onClick = { controller.rejectPendingAction() }) { Text("رد") }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRequestMicrophonePermission) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Text(" اجازه میکروفون")
            }
            Button(onClick = { controller.startExplicitTurn() }, enabled = state.enabled) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Text(" صحبت")
            }
            OutlinedButton(onClick = { controller.stop() }) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Text(" توقف")
            }
        }
        OutlinedButton(onClick = onBack) { Icon(Icons.Default.Lock, contentDescription = null); Text(" بازگشت") }
    }
}

private fun phaseLabel(phase: VoiceCompanionPhase): String = when (phase) {
    VoiceCompanionPhase.DISABLED -> "خاموش"
    VoiceCompanionPhase.READY -> "آماده"
    VoiceCompanionPhase.LISTENING -> "در حال شنیدن"
    VoiceCompanionPhase.TRANSCRIBING -> "در حال تبدیل گفتار"
    VoiceCompanionPhase.PROCESSING -> "در حال پردازش توسط Central Agent"
    VoiceCompanionPhase.SPEAKING -> "در حال پاسخ صوتی"
    VoiceCompanionPhase.CONFIRMATION_REQUIRED -> "نیازمند تأیید کاربر"
    VoiceCompanionPhase.RECOVERY -> "بازیابی"
    VoiceCompanionPhase.ERROR -> "خطا"
}

