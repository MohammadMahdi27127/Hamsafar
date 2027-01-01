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
        if ((state.phase == VoiceCompanionPhase.WAITING_CONFIRMATION || state.pendingDeviceAction != null) && state.confirmationPrompt != null) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val permissionPending = state.pendingDeviceAction?.kind == VoiceDeviceActionKind.PERMISSION
                Text(
                    if (permissionPending) "\u0645\u062c\u0648\u0632 \u0627\u0646\u062f\u0631\u0648\u06cc\u062f \u0644\u0627\u0632\u0645 \u0627\u0633\u062a"
                    else "\u062a\u0623\u06cc\u06cc\u062f \u0634\u0645\u0627 \u0644\u0627\u0632\u0645 \u0627\u0633\u062a",
                    fontWeight = FontWeight.SemiBold,
                )
                Text(state.confirmationPrompt!!, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = controller::confirmPendingAction) {
                        Text(if (permissionPending) "\u0627\u0639\u0637\u0627\u06cc \u0645\u062c\u0648\u0632" else "\u062a\u0623\u06cc\u06cc\u062f")
                    }
                    OutlinedButton(onClick = controller::rejectPendingAction) { Text("\u0631\u062f") }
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


@Composable
fun VoiceCompanionFloatingLauncher(
    controller: VoiceCompanionController,
    onRequestMicrophone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenVoiceScreen: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by controller.state.collectAsState()
    var explainOverlay by remember { mutableStateOf(false) }
    // Surface activation failures instead of leaving a red button that seems
    // to do nothing: the real Persian error from the controller is shown with
    // a retry action. Dismissing acknowledges the error.
    var errorShown by remember { mutableStateOf(false) }
    val startingPhases = setOf(
        VoiceCompanionPhase.ELIGIBILITY_CHECK,
        VoiceCompanionPhase.SESSION_STARTING,
        VoiceCompanionPhase.WAKE_CANDIDATE,
        VoiceCompanionPhase.SPEAKER_VERIFY,
        VoiceCompanionPhase.RECOVERING,
    )
    val sessionActive = state.enabled && state.phase !in setOf(
        VoiceCompanionPhase.DISABLED,
        VoiceCompanionPhase.ARMED,
        VoiceCompanionPhase.STANDBY,
        VoiceCompanionPhase.ERROR,
        VoiceCompanionPhase.ENDING,
        VoiceCompanionPhase.CLOSED,
    )
    Box(Modifier.fillMaxSize()) {
        androidx.compose.material3.FloatingActionButton(
            onClick = {
                errorShown = false
                when {
                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED -> onRequestMicrophone()
                    android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED -> onRequestNotifications()
                    android.os.Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(context) -> explainOverlay = true
                    // While the answer is spoken, the button barges in and
                    // starts a new listening turn (never a silent no-op).
                    state.enabled && state.phase == VoiceCompanionPhase.SPEAKING -> controller.startExplicitTurn()
                    // Another surface is mid-operation: show the authoritative
                    // in-app screen instead of a dead button.
                    sessionActive -> onOpenVoiceScreen()
                    else -> controller.activateManually()
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 22.dp).size(58.dp),
            containerColor = androidx.compose.ui.graphics.Color(0xFFFF725E),
            contentColor = androidx.compose.ui.graphics.Color.White,
        ) {
            Icon(Icons.Default.Mic, contentDescription = "شروع گفت‌وگوی صوتی")
        }
        if (state.phase in startingPhases) {
            Text(
                text = "در حال فعال‌سازی…",
                fontSize = 11.sp,
                color = androidx.compose.ui.graphics.Color(0xFFFFB4AB),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = 88.dp),
            )
        }
        val error = state.error
        if (!explainOverlay && !errorShown && state.phase == VoiceCompanionPhase.ERROR && error != null) {
            AlertDialog(
                onDismissRequest = {
                    errorShown = true
                    controller.acknowledgeError()
                },
                title = { Text("دستیار صوتی") },
                text = { Text(error) },
                confirmButton = {
                    TextButton(onClick = {
                        errorShown = true
                        controller.retryAfterError()
                    }) { Text("تلاش دوباره") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        errorShown = true
                        controller.acknowledgeError()
                    }) { Text("بستن") }
                },
            )
        }
        if (explainOverlay) {
            AlertDialog(
                onDismissRequest = { explainOverlay = false },
                title = { Text("نمای شناور Voice Companion") },
                text = { Text("برای نمایش فریم روی برنامه‌های دیگر، Android اجازهٔ نمایش روی برنامه‌ها را می‌خواهد. این دسترسی فقط برای فریم گفت‌وگوی صوتی استفاده می‌شود.") },
                confirmButton = {
                    TextButton(onClick = { explainOverlay = false; onOpenOverlaySettings() }) { Text("رفتن به تنظیمات") }
                },
                dismissButton = { TextButton(onClick = { explainOverlay = false }) { Text("فعلاً نه") } },
            )
        }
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
