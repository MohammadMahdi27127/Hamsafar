package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.UserPreference
import kotlinx.coroutines.flow.Flow

/** Local, encrypted and user-controllable personalization storage contract. */
interface UserMemoryRepository {
    fun observePreferences(): Flow<List<UserPreference>>
    fun observeFacts(): Flow<List<MemoryFact>>
    suspend fun savePreference(preference: UserPreference)
    suspend fun saveFact(fact: MemoryFact)
    suspend fun setFactEnabled(id: String, enabled: Boolean)
    suspend fun setPreferenceEnabled(key: String, enabled: Boolean)
    suspend fun deleteFact(id: String)
    suspend fun deletePreference(key: String)
    suspend fun clearAll()
}
