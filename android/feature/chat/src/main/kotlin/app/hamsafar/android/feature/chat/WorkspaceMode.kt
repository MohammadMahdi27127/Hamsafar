package app.hamsafar.android.feature.chat

/**
 * Top-level AI workspace modes. All of them are rendered by the same
 * [ChatScreen]; only the conversation type, system prompt and empty-state
 * copy change. SEARCH is reserved and intentionally inert.
 */
enum class ChatWorkspaceMode(
    val label: String,
    val contentDescription: String,
) {
    PLANNER(label = "برنامه‌ریز", contentDescription = "حالت برنامه‌ریزی"),
    SEARCH(label = "جستجو", contentDescription = "جستجو (به‌زودی)"),
    CHAT(label = "گفتگو", contentDescription = "گفتگوی عمومی"),
}
