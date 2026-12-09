package com.hamsafar.app.feature.messages

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
private class MessagesMainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    @get:Rule val mainDispatcherRule = MessagesMainDispatcherRule()

    @Test
    fun loadsFirstPageAndAppendsNextPageWithoutDuplicates() = runTest(mainDispatcherRule.dispatcher) {
        val first = (0 until MessagesViewModel.PAGE_SIZE).map(::message)
        var requestedOffset = -1
        val repository = object : ImportantMessagesRepository {
            override fun observeFirstPage(pageSize: Int): Flow<ImportantMessagesPage> =
                flowOf(ImportantMessagesPage(first, rawCount = pageSize))

            override suspend fun loadPage(offset: Int, pageSize: Int): ImportantMessagesPage {
                requestedOffset = offset
                return ImportantMessagesPage((30 until 35).map(::message), rawCount = 5)
            }
        }
        val viewModel = MessagesViewModel(repository)
        runCurrent()

        assertEquals(30, viewModel.messages.value.size)
        assertTrue(viewModel.hasMore.value)

        viewModel.loadNextPage()
        runCurrent()

        assertEquals(30, requestedOffset)
        assertEquals(35, viewModel.messages.value.size)
        assertEquals(35, viewModel.messages.value.map { it.id }.distinct().size)
        assertFalse(viewModel.hasMore.value)
        assertFalse(viewModel.isLoadingMore.value)
    }

    private fun message(id: Int) = ImportantMessage(
        id = id,
        platform = MessagePlatform.BALE,
        sender = "گفتگوی آزمایشی",
        time = "امروز",
        type = ImportantMessageType.REQUEST,
        text = "پیام آزمایشی $id",
        deadlineLabel = null,
        suggestedTaskTitle = "کار آزمایشی $id"
    )
}
