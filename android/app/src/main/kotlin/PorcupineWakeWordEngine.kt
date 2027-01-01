package app.hamsafar.android

import android.content.Context
import ai.picovoice.porcupine.Porcupine
import ai.picovoice.porcupine.PorcupineException
import app.hamsafar.android.feature.chat.PcmCaptureCallbacks
import app.hamsafar.android.feature.chat.PcmCaptureOwner
import app.hamsafar.android.feature.chat.PcmCaptureSession
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.voice.WakeWordEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The first release exposes one official built-in English Porcupine keyword. */
enum class PorcupineKeyword(val sdkKeyword: Porcupine.BuiltInKeyword) {
    COMPUTER(Porcupine.BuiltInKeyword.COMPUTER),
    ;

    companion object {
        fun fromUserPhrase(value: String): PorcupineKeyword? =
            entries.firstOrNull {
                it.name.equals(value.trim().replace(Regex("\\s+"), "_"), ignoreCase = true)
            }
    }
}

/** Small seam for deterministic tests without replacing the production SDK. */
interface PorcupineDetector {
    val frameLength: Int
    val sampleRate: Int
    fun process(frame: ShortArray): Int
    fun delete()
}

interface PorcupineDetectorFactory {
    fun create(context: Context, accessKey: String, keyword: PorcupineKeyword): PorcupineDetector
}

class AndroidPorcupineDetectorFactory : PorcupineDetectorFactory {
    override fun create(context: Context, accessKey: String, keyword: PorcupineKeyword): PorcupineDetector {
        val detector = Porcupine.Builder()
            .setAccessKey(accessKey)
            .setKeyword(keyword.sdkKeyword)
            .build(context)
        return object : PorcupineDetector {
            override val frameLength: Int get() = detector.frameLength
            override val sampleRate: Int get() = detector.sampleRate
            override fun process(frame: ShortArray): Int = detector.process(frame)
            override fun delete() = detector.delete()
        }
    }
}

/**
 * Real acoustic Porcupine integration. It consumes the existing exclusive PCM
 * owner and never uses PorcupineManager, whose convenience API captures audio
 * independently and would violate Hamsafar's one-microphone-owner rule.
 */
class PorcupineWakeWordEngine(
    context: Context,
    private val accessKey: String = BuildConfig.PICOVOICE_ACCESS_KEY,
    private val capture: PcmCaptureOwner? = SharedTyniAsrEngine.pcmCapture(context.applicationContext),
    private val detectorFactory: PorcupineDetectorFactory = AndroidPorcupineDetectorFactory(),
) : WakeWordEngine {
    private val appContext = context.applicationContext
    private val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var active = false
    private var acceptingAudio = false
    private var detectionSent = false
    private var detector: PorcupineDetector? = null
    private var captureSession: PcmCaptureSession? = null
    private var onDetected: (suspend (ByteArray) -> Unit)? = null
    private var frameRemainder = ShortArray(0)
    private var recentPcm = FloatArray(0)

    override var onRuntimeFailure: (String) -> Unit = {}

    override val isAvailable: Boolean
        get() = accessKey.isNotBlank() && capture != null

    override val availabilityMessage: String
        get() = when {
            accessKey.isBlank() -> "Picovoice AccessKey is missing. Set picovoiceAccessKey in local.properties."
            capture == null -> "The shared microphone capture owner is unavailable."
            else -> "Porcupine is ready for the built-in English keyword Computer."
        }

    override suspend fun start(
        wakeName: String,
        onDetected: suspend (ByteArray) -> Unit,
    ): Result<Unit> {
        if (!isAvailable) return Result.failure(IllegalStateException(availabilityMessage))
        val keyword = PorcupineKeyword.fromUserPhrase(wakeName)
            ?: return Result.failure(IllegalArgumentException("Unsupported wake phrase. This build supports only the built-in keyword Computer."))

        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("Porcupine is already active."))
            active = true
            acceptingAudio = false
            detectionSent = false
            this.onDetected = onDetected
            frameRemainder = ShortArray(0)
            recentPcm = FloatArray(0)
        }

        val created = try {
            withContext(Dispatchers.Default) {
                detectorFactory.create(appContext, accessKey, keyword)
            }
        } catch (failure: CancellationException) {
            failStart("Porcupine startup was cancelled.")
            throw failure
        } catch (failure: Throwable) {
            return failStart("Porcupine initialization failed: ${failure.message ?: failure.javaClass.simpleName}")
        }
        if (created.sampleRate != 16_000 || created.frameLength <= 0) {
            runCatching { created.delete() }
            return failStart("Porcupine requires a supported PCM format.")
        }
        val acceptedDetector = synchronized(lock) {
            if (active) {
                detector = created
                true
            } else {
                false
            }
        }
        if (!acceptedDetector) {
            runCatching { created.delete() }
            return failStart("Porcupine startup was cancelled.")
        }

        val owner = capture ?: return failStart("The shared microphone capture owner is unavailable.")
        val captureReady = CompletableDeferred<Unit>()
        val session = owner.startCaptureSession(
            PcmCaptureCallbacks(
                onListening = { captureReady.complete(Unit) },
                onPcm = ::processPcm,
                onError = { message ->
                    captureReady.completeExceptionally(IllegalStateException(message))
                    failRuntime(message)
                },
            ),
        ) ?: return failStart("The microphone is busy or unavailable.")

        val acceptedSession = synchronized(lock) {
            if (active) {
                captureSession = session
                true
            } else {
                false
            }
        }
        if (!acceptedSession) {
            session.cancel()
            return failStart("Porcupine startup was cancelled.")
        }

        return try {
            val listening = withTimeoutOrNull(CAPTURE_READY_TIMEOUT_MS) { captureReady.await() }
            if (listening == null) {
                failStart("The microphone did not become ready in time.")
            } else {
                val stillActive = synchronized(lock) {
                    if (active) {
                        acceptingAudio = true
                        true
                    } else {
                        false
                    }
                }
                if (!stillActive) failStart("Porcupine startup was cancelled.") else Result.success(Unit)
            }
        } catch (failure: CancellationException) {
            failStart("Porcupine startup was cancelled.")
            throw failure
        } catch (failure: Throwable) {
            failStart(failure.message ?: "Porcupine startup failed.")
        }
    }

    private fun processPcm(samples: FloatArray) {
        if (samples.isEmpty()) return
        val current: PorcupineDetector
        val combined: ShortArray
        synchronized(lock) {
            if (!active || !acceptingAudio || detectionSent) return
            current = detector ?: return
            appendRecentLocked(samples)
            val incoming = ShortArray(samples.size) {
                (samples[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
            }
            combined = if (frameRemainder.isEmpty()) incoming else frameRemainder + incoming
        }

        var offset = 0
        try {
            while (combined.size - offset >= current.frameLength) {
                val frame = combined.copyOfRange(offset, offset + current.frameLength)
                offset += current.frameLength
                val matched = synchronized(lock) {
                    if (!active || !acceptingAudio || detectionSent || detector !== current) return
                    current.process(frame) >= 0
                }
                if (matched) {
                    deliverDetection(current)
                    return
                }
            }
            synchronized(lock) {
                if (active && !detectionSent && detector === current) {
                    frameRemainder = combined.copyOfRange(offset, combined.size)
                }
            }
        } catch (failure: PorcupineException) {
            failRuntime("Porcupine processing failed: ${failure.message ?: "SDK error"}")
        } catch (failure: Throwable) {
            failRuntime("Porcupine processing failed: ${failure.message ?: failure.javaClass.simpleName}")
        }
    }

    private fun deliverDetection(current: PorcupineDetector) {
        val audio: ByteArray
        val callback: (suspend (ByteArray) -> Unit)?
        val session: PcmCaptureSession?
        synchronized(lock) {
            if (!active || detectionSent || detector !== current) return
            detectionSent = true
            active = false
            acceptingAudio = false
            audio = WakePcmCodec.floatToBytes(recentPcm)
            callback = onDetected
            session = captureSession
            captureSession = null
            clearLocked()
        }
        // Cleanup is unconditional, including the defensive case where a caller
        // forgot to install a detection callback.
        session?.cancel()
        runCatching { current.delete() }
        callback?.let { handler -> callbackScope.launch { handler(audio) } }
    }

    private fun appendRecentLocked(samples: FloatArray) {
        val keep = 16_000 * 3
        val next = FloatArray((recentPcm.size + samples.size).coerceAtMost(keep))
        val sourceStart = (recentPcm.size + samples.size - next.size).coerceAtLeast(0)
        if (sourceStart < recentPcm.size) recentPcm.copyInto(next, 0, sourceStart, recentPcm.size)
        val sampleStart = (sourceStart - recentPcm.size).coerceAtLeast(0)
        samples.copyInto(next, next.size - (samples.size - sampleStart), sampleStart)
        recentPcm = next
    }

    private fun failStart(message: String): Result<Unit> {
        val session = synchronized(lock) {
            active = false
            acceptingAudio = false
            captureSession.also { captureSession = null }
        }
        session?.cancel()
        val current = clearAndDelete()
        runCatching { current?.delete() }
        return Result.failure(IllegalStateException(message))
    }

    private fun failRuntime(message: String) {
        val shouldNotify = synchronized(lock) {
            if (!active) return
            active = false
            acceptingAudio = false
            true
        }
        val session = synchronized(lock) { captureSession.also { captureSession = null } }
        val current = clearAndDelete()
        session?.cancel()
        runCatching { current?.delete() }
        if (shouldNotify) onRuntimeFailure(message)
    }

    override fun stop() {
        val current = synchronized(lock) {
            if (!active && detector == null) return
            active = false
            acceptingAudio = false
            val value = detector
            clearLocked()
            value
        }
        val session = synchronized(lock) { captureSession.also { captureSession = null } }
        session?.cancel()
        runCatching { current?.delete() }
    }

    private fun clearAndDelete(): PorcupineDetector? {
        val current = synchronized(lock) {
            val value = detector
            clearLocked()
            value
        }
        return current
    }

    private fun clearLocked() {
        acceptingAudio = false
        detectionSent = false
        onDetected = null
        frameRemainder = ShortArray(0)
        recentPcm = FloatArray(0)
        detector = null
    }

    fun release() {
        stop()
        callbackScope.cancel()
    }

    private companion object {
        const val CAPTURE_READY_TIMEOUT_MS = 3_000L
    }
}

private object WakePcmCodec {
    fun floatToBytes(samples: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(buffer::putFloat)
        return buffer.array()
    }
}
