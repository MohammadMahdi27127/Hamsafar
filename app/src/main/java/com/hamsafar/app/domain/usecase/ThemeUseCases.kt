package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.repository.ThemeRepository
import kotlinx.coroutines.flow.Flow

class ObserveSelectedTheme(private val repository: ThemeRepository) {
    operator fun invoke(): Flow<String> = repository.observeSelectedTheme()
}

class SaveSelectedTheme(private val repository: ThemeRepository) {
    suspend operator fun invoke(id: String) = repository.setTheme(id)
}
