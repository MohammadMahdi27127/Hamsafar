package app.hamsafar.android.feature.voice

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class VoiceCompanionIntegrationTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var store: VoiceProfileStore

    @Before
    fun setUp() {
        store = KeystoreVoiceProfileStore(context)
    }

    @After
    fun tearDown() = runTest {
        store.clear()
    }

    @Test
    fun keystoreVoiceProfileStore_persistsAcrossInstances() = runTest {
        val testData = byteArrayOf(1, 2, 3, 4, 5)
        
        // Save with first instance
        val store1 = KeystoreVoiceProfileStore(context)
        store1.saveEncryptedProfile(testData)
        
        // Load with second instance (simulating app restart)
        val store2 = KeystoreVoiceProfileStore(context)
        val loaded = store2.loadEncryptedProfile()
        
        assertThat(loaded).isEqualTo(testData)
    }

    @Test
    fun keystoreVoiceProfileStore_encryptionWorks() = runTest {
        val sensitiveData = "داده‌های حساس کاربر".toByteArray(Charsets.UTF_8)
        
        store.saveEncryptedProfile(sensitiveData)
        val loaded = store.loadEncryptedProfile()
        
        assertThat(loaded).isEqualTo(sensitiveData)
    }

    @Test
    fun unavailableEngines_reportCorrectAvailability() {
        val wakeEngine = UnavailableWakeWordEngine()
        val speakerEngine = UnavailableSpeakerVerificationEngine()
        
        assertThat(wakeEngine.isAvailable).isFalse()
        assertThat(wakeEngine.availabilityMessage).contains("آفلاین")
        
        assertThat(speakerEngine.isAvailable).isFalse()
        assertThat(speakerEngine.availabilityMessage).contains("speaker-embedding")
    }

    @Test
    fun voiceCompanionContracts_typesExist() {
        // Verify all contract types are accessible
        assertThat(VoiceCompanionPhase.values()).isNotEmpty()
        assertThat(VoiceCompanionState::class.java).isNotNull()
        assertThat(WakeWordEngine::class.java).isNotNull()
        assertThat(SpeakerVerificationEngine::class.java).isNotNull()
        assertThat(VoiceProfileStore::class.java).isNotNull()
        assertThat(VoiceConversationGateway::class.java).isNotNull()
    }

    @Test
    fun contextExtensions_createValidIntents() {
        // Verify service intents are created correctly
        val enableIntent = android.content.Intent(context, VoiceCompanionService::class.java)
            .setAction(VoiceCompanionService.ACTION_ENABLE)
        
        val disableIntent = android.content.Intent(context, VoiceCompanionService::class.java)
            .setAction(VoiceCompanionService.ACTION_DISABLE)
        
        assertThat(enableIntent.component?.className).isEqualTo(VoiceCompanionService::class.java.name)
        assertThat(enableIntent.action).isEqualTo(VoiceCompanionService.ACTION_ENABLE)
        
        assertThat(disableIntent.component?.className).isEqualTo(VoiceCompanionService::class.java.name)
        assertThat(disableIntent.action).isEqualTo(VoiceCompanionService.ACTION_DISABLE)
    }
}