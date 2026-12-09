package com.hamsafar.app.data.repository

import com.hamsafar.app.data.local.MemoryDao
import com.hamsafar.app.data.local.MemoryRecordEntity
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.UserPreference
import com.hamsafar.app.domain.repository.UserMemoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

class RoomUserMemoryRepository(
    private val dao: MemoryDao,
    private val cipher: LocalDataCipher
) : UserMemoryRepository {

    override fun observePreferences(): Flow<List<UserPreference>> =
        dao.observeByType(TYPE_PREFERENCE).map { rows ->
            withContext(Dispatchers.IO) { rows.map(::decodePreference) }
        }

    override fun observeFacts(): Flow<List<MemoryFact>> =
        dao.observeByType(TYPE_FACT).map { rows ->
            withContext(Dispatchers.IO) { rows.map(::decodeFact) }
        }

    override suspend fun savePreference(preference: UserPreference) = withContext(Dispatchers.IO) {
        val existing = dao.getByType(TYPE_PREFERENCE).firstOrNull { row ->
            decodePreference(row).key == preference.key
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val payload = JSONObject()
            .put("key", preference.key)
            .put("value", preference.value)
            .toString()
        val encrypted = cipher.encrypt(payload, aad(id, TYPE_PREFERENCE))
        dao.upsert(
            MemoryRecordEntity(
                id = id,
                recordType = TYPE_PREFERENCE,
                payloadCiphertext = encrypted.ciphertext,
                payloadIv = encrypted.iv,
                updatedAtMillis = preference.updatedAtMillis,
                isEnabled = preference.isEnabled
            )
        )
    }

    override suspend fun saveFact(fact: MemoryFact) = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("value", fact.value)
            .put("source", fact.source)
            .put("createdAtMillis", fact.createdAtMillis)
            .put("lastConfirmedAtMillis", fact.lastConfirmedAtMillis ?: JSONObject.NULL)
            .toString()
        val encrypted = cipher.encrypt(payload, aad(fact.id, TYPE_FACT))
        dao.upsert(
            MemoryRecordEntity(
                id = fact.id,
                recordType = TYPE_FACT,
                payloadCiphertext = encrypted.ciphertext,
                payloadIv = encrypted.iv,
                updatedAtMillis = fact.lastConfirmedAtMillis ?: fact.createdAtMillis,
                isEnabled = fact.isEnabled
            )
        )
    }

    override suspend fun setFactEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            dao.getById(id)?.takeIf { it.recordType == TYPE_FACT }?.let {
                dao.upsert(it.copy(isEnabled = enabled))
            }
        }
    }

    override suspend fun setPreferenceEnabled(key: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            dao.getByType(TYPE_PREFERENCE).firstOrNull { decodePreference(it).key == key }?.let {
                dao.upsert(it.copy(isEnabled = enabled))
            }
        }
    }

    override suspend fun deleteFact(id: String) {
        withContext(Dispatchers.IO) { dao.getById(id)?.takeIf { it.recordType == TYPE_FACT }?.let { dao.deleteById(id) } }
    }

    override suspend fun deletePreference(key: String) {
        withContext(Dispatchers.IO) {
            dao.getByType(TYPE_PREFERENCE).firstOrNull { decodePreference(it).key == key }?.let {
                dao.deleteById(it.id)
            }
        }
    }

    override suspend fun clearAll() {
        withContext(Dispatchers.IO) { dao.clearAll() }
    }

    private fun decodePreference(row: MemoryRecordEntity): UserPreference {
        val json = JSONObject(decrypt(row, TYPE_PREFERENCE))
        return UserPreference(
            key = json.getString("key"),
            value = json.getString("value"),
            updatedAtMillis = row.updatedAtMillis,
            isEnabled = row.isEnabled
        )
    }

    private fun decodeFact(row: MemoryRecordEntity): MemoryFact {
        val json = JSONObject(decrypt(row, TYPE_FACT))
        val lastConfirmed = json.opt("lastConfirmedAtMillis")
            ?.takeUnless { it == JSONObject.NULL }
            ?.let { (it as Number).toLong() }
        return MemoryFact(
            id = row.id,
            value = json.getString("value"),
            source = json.getString("source"),
            createdAtMillis = json.getLong("createdAtMillis"),
            lastConfirmedAtMillis = lastConfirmed,
            isEnabled = row.isEnabled
        )
    }

    private fun decrypt(row: MemoryRecordEntity, type: String): String =
        cipher.decrypt(
            CipherPayload(row.payloadCiphertext, row.payloadIv),
            aad(row.id, type)
        )

    private fun aad(id: String, type: String) = "hamsafar:memory:$type:$id"

    private companion object {
        const val TYPE_PREFERENCE = "preference"
        const val TYPE_FACT = "fact"
    }
}
