package com.hamsafar.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hamsafar.app.domain.repository.ThemeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DataStoreThemeRepository(private val context: Context) : ThemeRepository {
    private val themeKey = stringPreferencesKey("app_theme")

    override fun observeSelectedTheme(): Flow<String> = context.hamsafarDataStore.data.map { preferences ->
        preferences[themeKey] ?: "night"
    }

    override suspend fun setTheme(id: String) {
        context.hamsafarDataStore.edit { preferences ->
            preferences[themeKey] = id
        }
    }
}
