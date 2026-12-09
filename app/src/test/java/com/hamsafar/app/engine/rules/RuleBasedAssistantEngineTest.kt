package com.hamsafar.app.engine.rules

import com.hamsafar.app.domain.model.AssistantAppSnapshot
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleBasedAssistantEngineTest {
    @Test
    fun appQuestionExplainsHamsafarBeyondPlanning() = runBlocking {
        val result = RuleBasedAssistantEngine().process(
            AssistantInput(
                text = "درباره اپلیکیشن هم‌سفر چی می‌دونی؟",
                appSnapshot = AssistantAppSnapshot(
                    baleConnectionState = "کاربر ورود را تأیید کرده",
                    selectedBaleChatCount = 2,
                    analyzedBaleInsightCount = 3,
                    pendingTaskCount = 1
                )
            )
        )

        assertTrue(result.responseText.contains("افزونه‌ها"))
        assertTrue(result.responseText.contains("بله"))
        assertTrue(result.responseText.contains("اسکن"))
        assertTrue(result.responseText.contains("۱"))
    }

    @Test
    fun plannerChatReturnsConfirmableTaskProposals() = runBlocking {
        val result = RuleBasedAssistantEngine().process(
            AssistantInput(
                text = "فردا ساعت ۱۰ جلسه با تیم",
                assistantMode = AssistantMode.PLANNER
            )
        )
        assertTrue(result.responseText.contains("تأیید"))
        assertTrue(result.proposals.any { it.title == "جلسه با تیم" && it.dueAtMillis != null })
    }

    @Test
    fun plannerChatDoesNotInventTasksFromGenericPlanningRequest() = runBlocking {
        val result = RuleBasedAssistantEngine().process(
            AssistantInput(text = "برای فردا برنامه بچین", assistantMode = AssistantMode.PLANNER)
        )
        assertTrue(result.proposals.isEmpty())
        assertTrue(result.responseText.contains("کارهایی"))
    }

    @Test
    fun taskQuestionDoesNotInventTasksWhenDatabaseIsEmpty() = runBlocking {
        val result = RuleBasedAssistantEngine().process(
            AssistantInput(text = "چه کارهایی دارم؟", appSnapshot = AssistantAppSnapshot(pendingTaskCount = 0))
        )

        assertTrue(result.responseText.contains("کار انجام‌نشده‌ای"))
    }
}
