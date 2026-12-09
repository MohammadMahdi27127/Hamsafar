package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.UserPreference
import com.hamsafar.app.domain.repository.UserMemoryRepository

class ObserveUserPreferences(private val repository: UserMemoryRepository) {
    operator fun invoke() = repository.observePreferences()
}

class ObserveMemoryFacts(private val repository: UserMemoryRepository) {
    operator fun invoke() = repository.observeFacts()
}

class SaveUserPreference(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(key: String, value: String) {
        require(key.isNotBlank()) { "کلید ترجیح نمی‌تواند خالی باشد." }
        require(value.isNotBlank()) { "مقدار ترجیح نمی‌تواند خالی باشد." }
        require(key.length <= 80) { "عنوان ترجیح بیش از حد طولانی است." }
        require(value.length <= 300) { "مقدار ترجیح بیش از حد طولانی است." }
        repository.savePreference(
            UserPreference(
                key = key.trim(),
                value = value.trim(),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }
}

class SaveMemoryFact(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(value: String, source: String = "user") {
        require(value.isNotBlank()) { "محتوای حافظه نمی‌تواند خالی باشد." }
        require(value.length <= 2_000) { "محتوای حافظه بیش از حد طولانی است." }
        repository.saveFact(
            MemoryFact(
                id = java.util.UUID.randomUUID().toString(),
                value = value.trim(),
                source = source,
                createdAtMillis = System.currentTimeMillis(),
                lastConfirmedAtMillis = System.currentTimeMillis()
            )
        )
    }
}

class SetMemoryFactEnabled(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(id: String, enabled: Boolean) =
        repository.setFactEnabled(id, enabled)
}

class SetPreferenceEnabled(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(key: String, enabled: Boolean) =
        repository.setPreferenceEnabled(key, enabled)
}

class DeleteMemoryFact(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(id: String) = repository.deleteFact(id)
}

class DeleteUserPreference(private val repository: UserMemoryRepository) {
    suspend operator fun invoke(key: String) = repository.deletePreference(key)
}

class ClearUserMemory(private val repository: UserMemoryRepository) {
    suspend operator fun invoke() = repository.clearAll()
}
