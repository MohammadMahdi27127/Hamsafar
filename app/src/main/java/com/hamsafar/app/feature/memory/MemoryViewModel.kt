package com.hamsafar.app.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.UserPreference
import com.hamsafar.app.domain.usecase.ClearUserMemory
import com.hamsafar.app.domain.usecase.DeleteMemoryFact
import com.hamsafar.app.domain.usecase.DeleteConversationHistory
import com.hamsafar.app.domain.usecase.DeleteUserPreference
import com.hamsafar.app.domain.usecase.ObserveMemoryFacts
import com.hamsafar.app.domain.usecase.ObserveUserPreferences
import com.hamsafar.app.domain.usecase.SaveMemoryFact
import com.hamsafar.app.domain.usecase.SaveUserPreference
import com.hamsafar.app.domain.usecase.SetMemoryFactEnabled
import com.hamsafar.app.domain.usecase.SetPreferenceEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MemoryUiState(
    val preferences: List<UserPreference> = emptyList(),
    val facts: List<MemoryFact> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val notice: String? = null
)

class MemoryViewModel(
    observePreferences: ObserveUserPreferences,
    observeFacts: ObserveMemoryFacts,
    private val savePreference: SaveUserPreference,
    private val saveFact: SaveMemoryFact,
    private val setFactEnabled: SetMemoryFactEnabled,
    private val setPreferenceEnabled: SetPreferenceEnabled,
    private val deleteFact: DeleteMemoryFact,
    private val deletePreference: DeleteUserPreference,
    private val clearAll: ClearUserMemory,
    private val deleteConversationHistory: DeleteConversationHistory
) : ViewModel() {
    private val _uiState = MutableStateFlow(MemoryUiState())
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                combine(observePreferences(), observeFacts()) { preferences, facts ->
                    MemoryUiState(
                        preferences = preferences,
                        facts = facts,
                        isLoading = false
                    )
                }.collect { incoming ->
                    _uiState.update { current ->
                        incoming.copy(error = current.error, notice = current.notice)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = "خواندن حافظه رمزنگاری‌شده ممکن نشد.")
                }
            }
        }
    }

    fun addFact(value: String) = runOperation("حافظه جدید ذخیره شد.") {
        saveFact(value, "user")
    }

    fun addPreference(key: String, value: String) = runOperation("ترجیح ذخیره شد.") {
        savePreference(key, value)
    }

    fun setFactActive(fact: MemoryFact, enabled: Boolean) =
        runOperation(if (enabled) "حافظه فعال شد." else "حافظه غیرفعال شد.") {
            setFactEnabled(fact.id, enabled)
        }

    fun setPreferenceActive(preference: UserPreference, enabled: Boolean) =
        runOperation(if (enabled) "ترجیح فعال شد." else "ترجیح غیرفعال شد.") {
            setPreferenceEnabled(preference.key, enabled)
        }

    fun removeFact(fact: MemoryFact) =
        runOperation("حافظه حذف شد.") { deleteFact(fact.id) }

    fun removePreference(preference: UserPreference) =
        runOperation("ترجیح حذف شد.") { deletePreference(preference.key) }

    fun clearAllMemory() =
        runOperation("تمام حافظه‌های ذخیره‌شده حذف شدند.") { clearAll() }

    fun clearConversationHistory() =
        runOperation("تاریخچه گفتگوها حذف شد.") { deleteConversationHistory() }

    fun clearMessages() {
        _uiState.update { it.copy(error = null, notice = null) }
    }

    private fun runOperation(successMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                _uiState.update { it.copy(error = null, notice = successMessage) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "عملیات انجام نشد. اطلاعات محلی را بررسی کن.") }
            }
        }
    }
}
