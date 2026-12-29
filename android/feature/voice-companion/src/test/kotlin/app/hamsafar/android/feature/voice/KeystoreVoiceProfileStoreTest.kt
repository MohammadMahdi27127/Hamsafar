package app.hamsafar.android.feature.voice

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeystoreVoiceProfileStoreTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var store: VoiceProfileStore

    @Before
    fun setUp() {
        store = KeystoreVoiceProfileStore(context)
    }

    @After
    fun tearDown() = runTest {
        // Clean up after each test
        store.clear()
    }

    @Test
    fun loadEncryptedProfile_returnsNullInitially() = runTest {
        val profile = store.loadEncryptedProfile()
        
        assertThat(profile).isNull()
    }

    @Test
    fun saveAndLoadEncryptedProfile_works() = runTest {
        val testData = byteArrayOf(1, 2, 3, 4, 5)
        
        store.saveEncryptedProfile(testData)
        val loaded = store.loadEncryptedProfile()
        
        assertThat(loaded).isNotNull()
        assertThat(loaded).isEqualTo(testData)
    }

    @Test
    fun clear_removesProfile() = runTest {
        val testData = byteArrayOf(1, 2, 3)
        
        store.saveEncryptedProfile(testData)
        assertThat(store.loadEncryptedProfile()).isEqualTo(testData)
        
        store.clear()
        assertThat(store.loadEncryptedProfile()).isNull()
    }

    @Test
    fun multipleSaves_overwritesPrevious() = runTest {
        val data1 = byteArrayOf(1, 2, 3)
        val data2 = byteArrayOf(4, 5, 6)
        
        store.saveEncryptedProfile(data1)
        assertThat(store.loadEncryptedProfile()).isEqualTo(data1)
        
        store.saveEncryptedProfile(data2)
        assertThat(store.loadEncryptedProfile()).isEqualTo(data2)
    }

    @Test
    fun saveEmptyProfile_works() = runTest {
        val emptyData = byteArrayOf()
        
        store.saveEncryptedProfile(emptyData)
        val loaded = store.loadEncryptedProfile()
        
        assertThat(loaded).isNotNull()
        assertThat(loaded).isEmpty()
    }

    @Test
    fun saveLargeProfile_works() = runTest {
        val largeData = ByteArray(1024) { it.toByte() }
        
        store.saveEncryptedProfile(largeData)
        val loaded = store.loadEncryptedProfile()
        
        assertThat(loaded).isNotNull()
        assertThat(loaded).isEqualTo(largeData)
    }

    @Test
    fun implementsVoiceProfileStoreInterface() {
        assertThat(store).isInstanceOf(VoiceProfileStore::class.java)
    }
}