package app.hamsafar.android

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Static PCM-ownership contract:
 * - the only AudioRecord instantiations live in TyniAsrEngine's shared owner;
 * - the KWS wake engine never acquires a microphone itself and consumes PCM
 *   through the shared PcmCaptureOwner session API.
 */
class PcmPipelineArchitectureTest {

    private fun repoRoot(): File {
        var current: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (current != null) {
            if (File(current, "android/app/src/main/kotlin").isDirectory) return current
            current = current.parentFile
        }
        error("Could not locate repository root from ${System.getProperty("user.dir")}")
    }

    private fun androidMainKotlinFiles(): List<File> {
        val androidRoot = File(repoRoot(), "android")
        return androidRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.invariantSeparatorsPath.contains("/src/main/kotlin/") }
            .filterNot { it.invariantSeparatorsPath.contains("/build/") }
            .toList()
    }

    @Test
    fun onlyTheSharedTyniOwnerConstructsAudioRecord() {
        val files = androidMainKotlinFiles()
        assertTrue("no Android Kotlin sources found", files.isNotEmpty())
        val audioRecordCall = Regex("\\bAudioRecord\\s*\\(")
        val owners = files.filter { file -> audioRecordCall.containsMatchIn(file.readText()) }
        assertEquals(
            "AudioRecord must only be constructed by the shared Tyni owner",
            listOf("SpeechEngines.kt"),
            owners.map { it.name },
        )
        val totalCalls = owners.sumOf { audioRecordCall.findAll(it.readText()).count() }
        assertEquals(2, totalCalls) // ASR session + PCM-only session, same guarded owner
    }

    @Test
    fun kwsEngineDoesNotCreateAMicrophoneAndUsesSharedCapture() {
        val kws = androidMainKotlinFiles().single { it.name == "SherpaOnnxWakeWordEngine.kt" }
        val source = kws.readText()
        assertFalse(
            "KWS must not construct AudioRecord",
            Regex("\\bAudioRecord\\s*\\(").containsMatchIn(source) ||
                source.contains("android.media.AudioRecord"),
        )
        assertFalse("KWS must not construct MediaRecorder", Regex("\\bMediaRecorder\\s*\\(").containsMatchIn(source))
        assertFalse("KWS must not start a recording", source.contains("startRecording"))
        assertTrue(source.contains("PcmCaptureOwner"))
        assertTrue(source.contains("PcmCaptureCallbacks"))
        assertTrue(source.contains("startCaptureSession"))
        assertTrue(source.contains("SharedTyniAsrEngine.pcmCapture"))
    }

    @Test
    fun sharedCaptureContractStillExposesSessionScopedOwnership() {
        val speech = androidMainKotlinFiles().single { it.name == "SpeechEngines.kt" }.readText()
        assertTrue(speech.contains("interface PcmCaptureOwner"))
        assertTrue(speech.contains("fun startCaptureSession(callbacks: PcmCaptureCallbacks): PcmCaptureSession?"))
        assertTrue(speech.contains("class TyniAsrEngine"))
        assertTrue(speech.contains("PcmCaptureOwner"))
        assertTrue(speech.contains("fun pcmCapture(context: Context): PcmCaptureOwner?"))
    }

    @Test
    fun activeAndroidSourcesContainNoPorcupineOrPicovoiceDependency() {
        val androidRoot = File(repoRoot(), "android")
        val active = androidRoot.walkTopDown()
            .filter { it.isFile }
            .filterNot { it.invariantSeparatorsPath.contains("/build/") }
            .filterNot { it.invariantSeparatorsPath.contains("/.gradle/") }
            .filterNot { it.invariantSeparatorsPath.contains("/src/test/") }
            .filterNot { it.invariantSeparatorsPath.contains("/src/androidTest/") }
            .filterNot { it.name == "local.properties" }
            .filter { it.extension in setOf("kt", "kts", "toml", "properties", "example") }
            .toList()
        val forbidden = Regex("Porcupine|Picovoice|PICOVOICE|picovoice", RegexOption.IGNORE_CASE)
        val hits = active.filter { forbidden.containsMatchIn(it.readText()) }
            .map { it.relativeTo(androidRoot).invariantSeparatorsPath }
        assertEquals("Porcupine/Picovoice must be fully removed from active Android sources", emptyList<String>(), hits)
    }
}
