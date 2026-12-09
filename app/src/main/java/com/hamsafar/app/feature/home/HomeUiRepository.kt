package com.hamsafar.app.feature.home

import com.hamsafar.app.domain.plugins.BaleSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class HomeOverview(
    /** Count of actionable AI insights from explicitly selected Bale chats. */
    val importantMessagesCount: Int = 0,
    val quickSuggestions: List<String> = listOf(
        "بررسی تازه پیام‌های بله",
        "خلاصه پیام‌های امروز",
        "کارهای عقب‌افتاده",
        "وضعیت اتصال بله",
        "برنامه فردا"
    )
)

interface HomeRepository {
    fun observeOverview(): Flow<HomeOverview>
}

/** Dashboard counts are derived from encrypted Room insights, never sample values. */
class BaleHomeRepository(
    private val baleSyncRepository: BaleSyncRepository
) : HomeRepository {
    override fun observeOverview(): Flow<HomeOverview> =
        baleSyncRepository.observeSelectedActionableInsightCount().map { count ->
            HomeOverview(importantMessagesCount = count.coerceAtLeast(0))
        }
}
