package com.hamsafar.app.feature.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.domain.model.CalendarEvent
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.CalendarSession
import com.hamsafar.app.domain.usecase.LoadCalendarEvents
import com.hamsafar.app.domain.usecase.SyncTasksWithCalendar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

class CalendarViewModel(
    private val loadCalendarEvents: LoadCalendarEvents,
    private val syncTasksWithCalendar: SyncTasksWithCalendar,
    private val calendarSession: CalendarSession
) : ViewModel() {
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate = _selectedDate.asStateFlow()

    private val _monthAnchor = MutableStateFlow(LocalDate.now())
    val monthAnchor = _monthAnchor.asStateFlow()

    val accessToken = calendarSession.accessToken

    private val _remoteState = MutableStateFlow(CalendarRemoteState())
    val remoteState = _remoteState.asStateFlow()

    fun select(date: LocalDate) {
        _selectedDate.value = date
        _monthAnchor.value = date
    }

    fun previousMonth() {
        _monthAnchor.value = CalendarEngine.addPersianMonths(_monthAnchor.value, -1)
    }

    fun nextMonth() {
        _monthAnchor.value = CalendarEngine.addPersianMonths(_monthAnchor.value, 1)
    }

    fun today() {
        select(LocalDate.now())
    }

    fun clearRemoteEvents() {
        _remoteState.value = CalendarRemoteState()
    }

    fun loadEvents(fromMillis: Long, untilMillis: Long) {
        val token = accessToken.value ?: return clearRemoteEvents()
        viewModelScope.launch {
            _remoteState.value = _remoteState.value.copy(isLoading = true, message = null)
            try {
                val events = loadCalendarEvents(token, fromMillis, untilMillis)
                _remoteState.value = _remoteState.value.copy(events = events, isLoading = false, message = null)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _remoteState.value = _remoteState.value.copy(
                    isLoading = false,
                    message = error.message?.take(120) ?: "دریافت رویدادهای گوگل ناموفق بود."
                )
            }
        }
    }

    fun syncTasks(tasks: List<Task>, fromMillis: Long, untilMillis: Long) {
        val token = accessToken.value ?: return
        viewModelScope.launch {
            _remoteState.value = _remoteState.value.copy(isSyncing = true, message = "در حال همگام‌سازی...")
            try {
                val result = syncTasksWithCalendar(token, tasks, fromMillis, untilMillis)
                _remoteState.value = CalendarRemoteState(
                    events = result.events,
                    message = "همگام‌سازی انجام شد؛ ${result.createdCount} کار جدید و ${result.updatedCount} کار به‌روزرسانی شد."
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _remoteState.value = _remoteState.value.copy(
                    isSyncing = false,
                    message = error.message?.take(150) ?: "همگام‌سازی انجام نشد؛ اتصال را دوباره بررسی کنید."
                )
            }
        }
    }
}

data class CalendarRemoteState(
    val events: List<CalendarEvent> = emptyList(),
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val message: String? = null
)
