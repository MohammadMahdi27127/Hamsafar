package com.hamsafar.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hamsafar.app.data.security.AndroidKeystoreDataCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DataStoreAuthSessionRepositoryTest {

    @Test
    fun sessionMetadataIsEncryptedAndSevenDayActivityCanBeUpdated() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.preferencesDataStoreFile("auth_session_test_${System.nanoTime()}")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        val repository = DataStoreAuthSessionRepository(
            dataStore = store,
            cipher = AndroidKeystoreDataCipher("hamsafar.test.auth.${System.nanoTime()}")
        )

        try {
            assertFalse(repository.hasCompletedOtpOnThisDevice())
            assertNull(repository.lastActiveAtMillis())

            val verifiedAt = 1_000_000L
            val localTime = verifiedAt + 2_000L
            repository.recordOtpVerifiedAt(verifiedAt, localTime)
            assertTrue(repository.hasCompletedOtpOnThisDevice())
            assertEquals(localTime, repository.lastActiveAtMillis())

            repository.updateLastActiveAt(localTime + 5_000L)
            assertEquals(localTime + 5_000L, repository.lastActiveAtMillis())

            // The local installation identifier is random and stable for this install.
            val firstId = repository.getOrCreateInstallationId()
            assertEquals(firstId, repository.getOrCreateInstallationId())
        } finally {
            store.updateData { emptyPreferences() }
            scope.cancel()
            file.delete()
        }
    }

    @Test
    fun corruptedCiphertextFailsClosedAndRequiresOtpAgain() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.preferencesDataStoreFile("auth_session_corrupt_test_${System.nanoTime()}")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        val repository = DataStoreAuthSessionRepository(
            dataStore = store,
            cipher = AndroidKeystoreDataCipher("hamsafar.test.auth.corrupt.${System.nanoTime()}")
        )

        try {
            repository.recordOtpVerifiedAt(2_000_000L, 2_000_500L)
            store.edit { preferences ->
                preferences[stringPreferencesKey("auth_session_ciphertext")] = "tampered"
            }

            assertFalse(repository.hasCompletedOtpOnThisDevice())
            assertNull(repository.lastActiveAtMillis())
        } finally {
            store.updateData { emptyPreferences() }
            scope.cancel()
            file.delete()
        }
    }
}
