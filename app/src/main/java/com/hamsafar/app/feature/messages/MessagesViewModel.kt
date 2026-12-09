package com.hamsafar.app.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MessagesViewModel(private val repository: ImportantMessagesRepository) : ViewModel() {
    companion object { const val PAGE_SIZE = 30 }

    private val _messages = MutableStateFlow<List<ImportantMessage>>(emptyList())
    val messages: StateFlow<List<ImportantMessage>> = _messages.asStateFlow()

    private val _hasMore = MutableStateFlow(false)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _loadError = MutableStateFlow(false)
    val loadError: StateFlow<Boolean> = _loadError.asStateFlow()

    private var nextRawOffset = 0

    init {
        viewModelScope.launch {
            repository.observeFirstPage(PAGE_SIZE).collect { page ->
                val firstPageIds = page.messages.mapTo(hashSetOf()) { it.id }
                val retainedTail = _messages.value.filterNot { it.id in firstPageIds }
                _messages.value = (page.messages + retainedTail).distinctBy { it.id }
                nextRawOffset = page.rawCount
                _hasMore.value = page.rawCount == PAGE_SIZE
            }
        }
    }

    fun loadNextPage() {
        if (_isLoadingMore.value || !_hasMore.value) return
        _loadError.value = false
        viewModelScope.launch {
            _isLoadingMore.value = true
            try {
                val page = repository.loadPage(nextRawOffset, PAGE_SIZE)
                if (page.rawCount > 0) {
                    val existingIds = _messages.value.mapTo(hashSetOf()) { it.id }
                    _messages.update { current -> current + page.messages.filterNot { it.id in existingIds } }
                    nextRawOffset += page.rawCount
                }
                _hasMore.value = page.rawCount == PAGE_SIZE
            } catch (_: Exception) {
                // Keep the already loaded messages visible; offer an explicit retry.
                _hasMore.value = false
                _loadError.value = true
            } finally {
                _isLoadingMore.value = false
            }
        }
    }

    fun retryLoadNextPage() {
        if (_isLoadingMore.value || !_loadError.value) return
        _loadError.value = false
        _hasMore.value = true
        loadNextPage()
    }
}
