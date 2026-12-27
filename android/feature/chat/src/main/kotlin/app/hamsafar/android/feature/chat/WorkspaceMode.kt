package app.hamsafar.android.feature.chat

/**
 * Top-level AI workspace modes. All three are rendered by the single
 * [ChatScreen]. SEARCH is no longer a navigation target: tapping the Search
 * icon in the top bar activates an in-conversation search mode and stays on
 * the same Chat screen. The Central Agent then decides how to search and
 * answers inside the existing conversation.
 */
enum class ChatWorkspaceMode(
    val label: String,
    val contentDescription: String,
) {
    PLANNER(label = "برنامه‌ریز", contentDescription = "حالت برنامه‌ریزی"),
    SEARCH(label = "جستجو", contentDescription = "جستجو"),
    CHAT(label = "گفتگو", contentDescription = "گفتگوی عمومی"),
}
