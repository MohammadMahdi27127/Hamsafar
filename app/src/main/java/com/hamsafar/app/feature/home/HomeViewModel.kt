package com.hamsafar.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(repository: HomeRepository) : ViewModel() {
    val overview = repository.observeOverview().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        HomeOverview()
    )
}
