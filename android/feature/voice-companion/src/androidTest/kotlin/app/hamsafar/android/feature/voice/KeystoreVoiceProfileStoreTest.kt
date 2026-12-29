package app.hamsafar.android.feature.voice

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class KeystoreVoiceProfileStoreTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var store: KeystoreVoiceProfileStore

    @Before fun setUp() = runBlocking {
        store = KeystoreVoiceProfileStore(context)
        store.clear()
    }
    @After fun tearDown() = runBlocking { store.clear() }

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
}
