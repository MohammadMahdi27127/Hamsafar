package com.hamsafar.app.domain.model

data class ConversationContextMessage(
    val role: MessageRole,
    val text: String
)

data class AssistantBaleInsight(
    val chatTitle: String,
    val type: String,
    val payloadJson: String,
    val createdAtMillis: Long
)

data class AssistantTaskSnapshot(
    val title: String,
    val dueAtMillis: Long?,
    val reminderAtMillis: Long?,
    val isDone: Boolean
)

data class AssistantAppSnapshot(
    val aiMode: String = "نامشخص",
    val baleConnectionState: String = "نامشخص",
    val selectedBaleChatCount: Int = 0,
    val analyzedBaleInsightCount: Int = 0,
    val baleCloudAnalysisEnabled: Boolean = false,
    val pendingTaskCount: Int = 0,
    val taskItems: List<AssistantTaskSnapshot> = emptyList(),
    val googleCalendarConnected: Boolean = false
)

enum class AssistantMode { GENERAL, PLANNER }

data class AssistantInput(
    val assistantMode: AssistantMode = AssistantMode.GENERAL,
    val text: String,
    val currentTimeMillis: Long = System.currentTimeMillis(),
    val localeTag: String = "fa-IR",
    val conversationId: String? = null,
    val context: List<ConversationContextMessage> = emptyList(),
    /** Only preferences explicitly saved and enabled by the user are included. */
    val userPreferences: List<UserPreference> = emptyList(),
    /** Only memory facts explicitly saved and enabled by the user are included. */
    val userMemoryFacts: List<MemoryFact> = emptyList(),
    /** Summaries explicitly attached by the user from other conversations. */
    val attachedConversationSummaries: List<ConversationSummary> = emptyList(),
    /** True only when the current request asks to inspect messenger/Bale information. */
    val baleContextRequested: Boolean = false,
    /** Number of explicitly selected Bale chats visible to this request. */
    val selectedBaleChatCount: Int = 0,
    /** Compact analyzed insights only; raw imported message bodies are never copied here. */
    val baleInsights: List<AssistantBaleInsight> = emptyList(),
    /** A bounded operational report from an explicit foreground Bale refresh. */
    val baleSyncReport: String? = null,
    /** Restrict message context to one explicitly selected Bale conversation when requested. */
    val baleTargetChatId: String? = null,
    /** Live, bounded app state so the assistant understands the modules it actually runs inside. */
    val appSnapshot: AssistantAppSnapshot = AssistantAppSnapshot()
)

data class AssistantResult(
    val responseText: String,
    val proposals: List<PlannerProposal> = emptyList(),
    val needsClarification: Boolean = false,
    /** Deterministic action request; the UI opens the official Bale WebView to perform it. */
    val requestedBaleSync: Boolean = false,
    /** Optional exact local ID of a selected chat; titles are never used as persistent identifiers. */
    val requestedBaleChatId: String? = null,
    val requestedBaleChatTitle: String? = null
)
