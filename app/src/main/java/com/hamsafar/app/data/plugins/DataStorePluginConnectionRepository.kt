package com.hamsafar.app.data.plugins

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.plugins.PluginConnectionRecord
import com.hamsafar.app.domain.plugins.PluginConnectionRepository
import com.hamsafar.app.domain.plugins.PluginConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Stores only connector state and last-use metadata. No password, OTP, cookie, token or message
 * content is read from or copied out of WebView storage.
 */
class DataStorePluginConnectionRepository(
    private val dataStore: DataStore<Preferences>,
    private val cipher: LocalDataCipher
) : PluginConnectionRepository {

    override suspend fun get(pluginId: String): PluginConnectionRecord? {
        requireValidPluginId(pluginId)
        return withContext(Dispatchers.IO) {
            try {
                val preferences = dataStore.data.first()
                val ciphertext = preferences[ciphertextKey(pluginId)] ?: return@withContext null
                val iv = preferences[ivKey(pluginId)] ?: return@withContext invalidate(pluginId)
                val plainText = cipher.decrypt(
                    CipherPayload(ciphertext, iv),
                    associatedData(pluginId)
                )
                val json = JSONObject(plainText)
                require(json.optInt("version", -1) == METADATA_VERSION)
                require(json.optString("pluginId") == pluginId)
                // Backward compatibility: 0.9.0 used LOGIN_CONFIRMED for a manual user acknowledgement.
                val status = when (json.getString("status")) {
                    "LOGIN_CONFIRMED" -> PluginConnectionStatus.USER_ACKNOWLEDGED
                    else -> PluginConnectionStatus.valueOf(json.getString("status"))
                }
                val lastActivity = json.getLong("lastActivityAtMillis")
                require(lastActivity > 0L)
                PluginConnectionRecord(pluginId, status, lastActivity)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Fail closed. Corrupt metadata is not interpreted as an authenticated connection.
                clear(pluginId)
                null
            }
        }
    }

    override suspend fun save(record: PluginConnectionRecord) {
        withContext(Dispatchers.IO) {
            requireValidPluginId(record.pluginId)
            require(record.lastActivityAtMillis > 0L)
            val json = JSONObject()
                .put("version", METADATA_VERSION)
                .put("pluginId", record.pluginId)
                .put("status", record.status.name)
                .put("lastActivityAtMillis", record.lastActivityAtMillis)
                .toString()
            val encrypted = cipher.encrypt(json, associatedData(record.pluginId))
            dataStore.edit { preferences ->
                preferences[ciphertextKey(record.pluginId)] = encrypted.ciphertext
                preferences[ivKey(record.pluginId)] = encrypted.iv
            }
        }
    }

    override suspend fun clear(pluginId: String) {
        withContext(Dispatchers.IO) {
            requireValidPluginId(pluginId)
            dataStore.edit { preferences ->
                preferences.remove(ciphertextKey(pluginId))
                preferences.remove(ivKey(pluginId))
            }
        }
    }

    private suspend fun invalidate(pluginId: String): PluginConnectionRecord? {
        clear(pluginId)
        return null
    }

    private fun requireValidPluginId(pluginId: String) {
        require(pluginId.matches(Regex("^[a-z0-9_]{2,40}$")))
    }

    private fun associatedData(pluginId: String) =
        "hamsafar:plugin:$pluginId:metadata:v$METADATA_VERSION"

    private fun ciphertextKey(pluginId: String) =
        stringPreferencesKey("plugin_${pluginId}_metadata_ciphertext")

    private fun ivKey(pluginId: String) =
        stringPreferencesKey("plugin_${pluginId}_metadata_iv")

    private companion object {
        const val METADATA_VERSION = 1
    }
}
