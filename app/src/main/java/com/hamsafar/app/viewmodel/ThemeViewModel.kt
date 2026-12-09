package com.hamsafar.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.theme.ThemeMode
import com.hamsafar.app.domain.usecase.ObserveSelectedTheme
import com.hamsafar.app.domain.usecase.SaveSelectedTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ThemeViewModel(
    observeSelectedTheme: ObserveSelectedTheme,
    private val saveSelectedTheme: SaveSelectedTheme
) : ViewModel() {
    val mode: StateFlow<ThemeMode> = MutableStateFlow(ThemeMode.NIGHT).also { state ->
        viewModelScope.launch {
            observeSelectedTheme().map { ThemeMode.fromId(it) }.collect { state.value = it }
        }
    }.asStateFlow()

    fun select(mode: ThemeMode) {
        viewModelScope.launch { saveSelectedTheme(mode.id) }
    }
}
