package com.hamsafar.app.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.hamsafar.app.feature.chat.ChatScreen
import com.hamsafar.app.feature.planner.PlannerViewModel

@Composable
fun HomeScreen(
    homeViewModel: HomeViewModel,
    plannerViewModel: PlannerViewModel,
    onMenu: () -> Unit,
    onTasks: () -> Unit,
    upcomingTaskCount: Int,
    onMessages: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    voiceInputText: String?,
    onVoiceInputConsumed: () -> Unit
) {
    val overview by homeViewModel.overview.collectAsState()
    ChatScreen(
        viewModel = plannerViewModel,
        onMenu = onMenu,
        onTasks = onTasks,
        onMessages = onMessages,
        onAddAttachment = onAddAttachment,
        onVoiceInput = onVoiceInput,
        voiceInputText = voiceInputText,
        onVoiceInputConsumed = onVoiceInputConsumed,
        quickSuggestions = overview.quickSuggestions,
        importantMessagesCount = overview.importantMessagesCount,
        upcomingTaskCount = upcomingTaskCount
    )
}
