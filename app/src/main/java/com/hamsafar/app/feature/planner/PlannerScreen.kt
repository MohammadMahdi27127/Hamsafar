package com.hamsafar.app.feature.planner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.hamsafar.app.feature.chat.ChatScreen
import com.hamsafar.app.viewmodel.TaskViewModel

/**
 * Planner is a dedicated AI conversation surface. Confirmed suggestions are written to the
 * independent Tasks feature; merely discussing or proposing a task never persists it.
 */
@Composable
fun PlannerScreen(
    chatViewModel: PlannerViewModel,
    taskViewModel: TaskViewModel,
    onMenu: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenMessages: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    voiceInputText: String?,
    onVoiceInputConsumed: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    LaunchedEffect(chatViewModel) {
        chatViewModel.openLatestConversationIfNeeded()
    }

    ChatScreen(
        viewModel = chatViewModel,
        onMenu = onMenu,
        onTasks = onOpenTasks,
        onMessages = onOpenMessages,
        onAddAttachment = onAddAttachment,
        onVoiceInput = onVoiceInput,
        voiceInputText = voiceInputText,
        onVoiceInputConsumed = onVoiceInputConsumed,
        quickSuggestions = listOf(
            "برای امروز یک برنامه واقع‌بینانه بچین",
            "این هفته چند کار دارم؛ کمکم کن اولویت‌بندی کنم",
            "کارهایم را با زمان‌های آزاد روزم هماهنگ کن"
        ),
        importantMessagesCount = 0,
        upcomingTaskCount = 0,
        taskViewModel = taskViewModel,
        onRequestNotificationPermission = onRequestNotificationPermission,
        headerTitle = "برنامه‌ریز",
        headerSubtitle = "برنامه‌ریزی هوشمند با هم‌سفر",
        welcomeGreeting = "برنامه‌ریز هوشمند هم‌سفر",
        welcomeTitle = "برنامه‌ات را با هم بچینیم",
        welcomeSubtitle = "کارها، مهلت‌ها و محدودیت زمانی‌ات را بنویس؛ پیشنهادها پیش از ثبت به تأیید تو می‌رسند."
    )
}
