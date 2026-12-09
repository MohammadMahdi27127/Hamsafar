package com.hamsafar.app.domain.repository

import kotlinx.coroutines.flow.Flow

interface ThemeRepository {
    fun observeSelectedTheme(): Flow<String>
    suspend fun setTheme(id: String)
}
