package app.hamsafar.android.feature.voice

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class KeystoreVoiceProfileStoreTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val keyAlias = "hamsafar_voice_profile_instrumented_test"
    private lateinit var store: KeystoreVoiceProfileStore

    @Before fun setUp() = runBlocking {
        deleteTestKey()
        store = KeystoreVoiceProfileStore(context, keyAlias)
        store.clear()
    }
    @After fun tearDown() = runBlocking {
        store.clear()
        deleteTestKey()
    }

    @Test fun loadInitiallyReturnsNull() = runBlocking { assertNull(store.loadEncryptedProfile()) }
    @Test fun saveAndLoadRoundTrips() = runBlocking {
        val data = byteArrayOf(1, 2, 3, 4)
        store.saveEncryptedProfile(data)
        assertArrayEquals(data, store.loadEncryptedProfile())
    }
    @Test fun emptyProfileIsRejected() = runBlocking {
        try { store.saveEncryptedProfile(byteArrayOf()); fail("empty profile must be rejected") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun corruptStoredCiphertextIsRejected() = runBlocking {
        context.getSharedPreferences("hamsafar_voice_profile", android.content.Context.MODE_PRIVATE)
            .edit().putString("encrypted_profile", "not-valid-base64-or-ciphertext").commit()
        try {
            store.loadEncryptedProfile()
            fail("corrupt ciphertext must not be returned as a profile")
        } catch (_: IllegalArgumentException) {
            // Base64 or ciphertext validation rejected the persisted value.
        } catch (_: javax.crypto.AEADBadTagException) {
            // AES-GCM authentication rejected modified ciphertext.
        }
    }

    @Test fun concurrentStoreInstancesPreserveACompleteProfile() = runBlocking {
        val otherStore = KeystoreVoiceProfileStore(context, keyAlias)
        val candidates = (1..16).map { size -> ByteArray(size) { size.toByte() } }
        candidates.map { candidate -> async { otherStore.saveEncryptedProfile(candidate) } }.awaitAll()
        val loaded = requireNotNull(store.loadEncryptedProfile())
        assertTrue(candidates.any { it.contentEquals(loaded) })
    }

    @Test fun missingKeystoreKeyRejectsOldCiphertextAndAllowsFreshEnrollmentData() = runBlocking {
        store.saveEncryptedProfile(byteArrayOf(4, 5, 6))
        deleteTestKey()

        assertTrue(runCatching { store.loadEncryptedProfile() }.isFailure)

        val replacement = byteArrayOf(7, 8, 9)
        store.saveEncryptedProfile(replacement)
        assertArrayEquals(replacement, store.loadEncryptedProfile())
    }

    @Test fun clearRemovesProfile() = runBlocking {
        store.saveEncryptedProfile(byteArrayOf(9))
        store.clear()
        assertNull(store.loadEncryptedProfile())
    }
    @Test fun reenrollmentOverwritesPreviousProfile() = runBlocking {
        store.saveEncryptedProfile(byteArrayOf(1))
        store.saveEncryptedProfile(byteArrayOf(2, 3))
        assertArrayEquals(byteArrayOf(2, 3), store.loadEncryptedProfile())
    }

    private fun deleteTestKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        if (keyStore.containsAlias(keyAlias)) keyStore.deleteEntry(keyAlias)
    }
}
