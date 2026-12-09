package com.hamsafar.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.repository.AuthSessionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.UUID

/**
 * Encrypted local metadata for the future OTP flow.
 *
 * The installation ID is a random per-install identifier, not a hardware identifier and
 * not an authentication factor. The OTP verifier/server remains authoritative.
 */
class DataStoreAuthSessionRepository(
    private val dataStore: DataStore<Preferences>,
    private val cipher: LocalDataCipher
) : AuthSessionRepository {

    override suspend fun hasCompletedOtpOnThisDevice(): Boolean =
        readSession() != null

    override suspend fun lastActiveAtMillis(): Long? =
        readSession()?.lastActiveAtMillis

    override suspend fun updateLastActiveAt(millis: Long) {
        require(millis > 0L)
        val session = readSession() ?: return
        // Never move the local activity marker backwards.
        if (millis < session.lastActiveAtMillis) return
        writeSession(session.copy(lastActiveAtMillis = millis))
    }

    override suspend fun recordOtpVerifiedAt(
        serverVerifiedAtMillis: Long,
        localRecordedAtMillis: Long
    ) {
        require(serverVerifiedAtMillis > 0L)
        require(localRecordedAtMillis > 0L)
        val installId = getOrCreateInstallationId()
        writeSession(
            SessionMetadata(
                installationId = installId,
                serverVerifiedAtMillis = serverVerifiedAtMillis,
                lastActiveAtMillis = localRecordedAtMillis
            )
        )
    }

    override suspend fun getOrCreateInstallationId(): String {
        var result = ""
        dataStore.edit { preferences ->
            result = preferences[INSTALLATION_ID_KEY]
                ?: UUID.randomUUID().toString().also { preferences[INSTALLATION_ID_KEY] = it }
        }
        return result
    }

    override suspend fun clearSession() {
        dataStore.edit { preferences ->
            preferences.remove(SESSION_CIPHERTEXT_KEY)
            preferences.remove(SESSION_IV_KEY)
        }
    }

    private suspend fun readSession(): SessionMetadata? {
        return try {
            val preferences = dataStore.data.first()
            val ciphertext = preferences[SESSION_CIPHERTEXT_KEY] ?: return null
            val iv = preferences[SESSION_IV_KEY] ?: return invalidateAndReturnNull()
            val installId = preferences[INSTALLATION_ID_KEY] ?: return invalidateAndReturnNull()

            val plainText = cipher.decrypt(
                CipherPayload(ciphertext = ciphertext, iv = iv),
                associatedData(installId)
            )
            val json = JSONObject(plainText)
            val version = json.optInt("version", -1)
            val payloadInstallId = json.optString("installationId")
            val verifiedAt = json.optLong("serverVerifiedAtMillis", -1L)
            val lastActiveAt = json.optLong("lastActiveAtMillis", -1L)

            require(version == SESSION_VERSION)
            require(payloadInstallId == installId)
            require(verifiedAt > 0L && lastActiveAt > 0L)

            SessionMetadata(
                installationId = installId,
                serverVerifiedAtMillis = verifiedAt,
                lastActiveAtMillis = lastActiveAt
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Fail closed: corrupt or unauthentic metadata never becomes an authenticated session.
            runCatching { clearSession() }
            null
        }
    }

    private suspend fun invalidateAndReturnNull(): SessionMetadata? {
        clearSession()
        return null
    }

    private suspend fun writeSession(session: SessionMetadata) {
        val json = JSONObject()
            .put("version", SESSION_VERSION)
            .put("installationId", session.installationId)
            .put("serverVerifiedAtMillis", session.serverVerifiedAtMillis)
            .put("lastActiveAtMillis", session.lastActiveAtMillis)
            .toString()

        val encrypted = cipher.encrypt(json, associatedData(session.installationId))
        dataStore.edit { preferences ->
            preferences[SESSION_CIPHERTEXT_KEY] = encrypted.ciphertext
            preferences[SESSION_IV_KEY] = encrypted.iv
            preferences[INSTALLATION_ID_KEY] = session.installationId
        }
    }

    private fun associatedData(installId: String) =
        "hamsafar:auth:session:v$SESSION_VERSION:$installId"

    private data class SessionMetadata(
        val installationId: String,
        val serverVerifiedAtMillis: Long,
        val lastActiveAtMillis: Long
    )

    private companion object {
        const val SESSION_VERSION = 1
        val SESSION_CIPHERTEXT_KEY = stringPreferencesKey("auth_session_ciphertext")
        val SESSION_IV_KEY = stringPreferencesKey("auth_session_iv")
        val INSTALLATION_ID_KEY = stringPreferencesKey("installation_id")
    }
}
