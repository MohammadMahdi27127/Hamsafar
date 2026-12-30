package app.hamsafar.android.feature.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat

/** Foreground owner for an explicitly active Voice Companion audio session. */
class VoiceCompanionService : Service() {
    private val binder = LocalBinder()
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var audioCaptureActive = false
    private var callbacksRegistered = false
    var isForegroundStarted: Boolean = false
        private set
    var startupFailure: String? = null
        private set
    private var onStopRequested: () -> Unit = {}
    private var onAudioInterrupted: () -> Unit = {}
    private var onFrameCancel: () -> Unit = {}
    private var onFrameDismiss: () -> Unit = {}
    private var onFrameConfirm: () -> Unit = {}
    private var onFrameReject: () -> Unit = {}
    private var onFrameSpeak: () -> Unit = {}
    private var overlayHost: VoiceCompanionOverlayHost? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        try {
            val foregroundNotification = notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, foregroundNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, foregroundNotification)
            }
            isForegroundStarted = true
        } catch (failure: SecurityException) {
            startupFailure = "Android denied microphone foreground service startup."
            stopSelf()
        } catch (failure: RuntimeException) {
            startupFailure = "Voice Companion service could not start on Android."
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                if (callbacksRegistered) onStopRequested() else stopSelf(startId)
            }
            ACTION_ENABLE -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        endAudioCapture()
        overlayHost?.dismiss()
        overlayHost = null
        isForegroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun requestAudioFocus(): Boolean {
        val manager = getSystemService(AudioManager::class.java) ?: return false
        audioManager = manager
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
            ) {
                onAudioInterrupted()
            }
        }
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener(listener)
                .setWillPauseWhenDucked(true)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(listener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let(manager::abandonAudioFocusRequest)
            focusRequest = null
        }
        audioManager = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "دستیار صوتی هم‌سفر", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "وضعیت سرویس دستیار صوتی. هیچ متن خصوصی نمایش داده نمی‌شود." },
            )
        }
    }

    private fun notification(): Notification {
        val stopIntent = Intent(this, VoiceCompanionService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("دستیار صوتی هم‌سفر")
            .setContentText("دستیار صوتی فعال است؛ هیچ متن گفتگویی در اعلان نمایش داده نمی‌شود.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "خاموش کردن", stopPendingIntent)
            .build()
    }

    inner class LocalBinder : Binder() {
        val isForegroundStarted: Boolean get() = this@VoiceCompanionService.isForegroundStarted
        val startupFailure: String? get() = this@VoiceCompanionService.startupFailure
        val isAudioCaptureActive: Boolean get() = audioCaptureActive

        fun setCallbacks(
            onStop: () -> Unit,
            onInterruption: () -> Unit,
            onFrameCancel: () -> Unit,
            onFrameDismiss: () -> Unit,
            onFrameConfirm: () -> Unit,
            onFrameReject: () -> Unit,
            onFrameSpeak: () -> Unit,
        ) {
            callbacksRegistered = true
            onStopRequested = onStop
            onAudioInterrupted = onInterruption
            this@VoiceCompanionService.onFrameCancel = onFrameCancel
            this@VoiceCompanionService.onFrameDismiss = onFrameDismiss
            this@VoiceCompanionService.onFrameConfirm = onFrameConfirm
            this@VoiceCompanionService.onFrameReject = onFrameReject
            this@VoiceCompanionService.onFrameSpeak = onFrameSpeak
        }

        fun showFrame(state: VoiceCompanionState): Boolean {
            val host = overlayHost ?: VoiceCompanionOverlayHost(
                context = this@VoiceCompanionService,
                onCancel = onFrameCancel,
                onDismiss = onFrameDismiss,
                onConfirm = onFrameConfirm,
                onReject = onFrameReject,
                onSpeak = onFrameSpeak,
            ).also { overlayHost = it }
            return host.show(state).isSuccess
        }

        fun updateFrameState(state: VoiceCompanionState) = overlayHost?.update(state)
        fun dismissFrame() = overlayHost?.dismiss()

        fun beginAudioCapture(): Boolean {
            if (!isForegroundStarted) return false
            if (audioCaptureActive) return true
            if (!requestAudioFocus()) return false
            audioCaptureActive = true
            return true
        }

        fun endAudioCapture() = this@VoiceCompanionService.endAudioCapture()
    }

    private fun endAudioCapture() {
        if (!audioCaptureActive) return
        audioCaptureActive = false
        abandonAudioFocus()
    }

    companion object {
        const val ACTION_ENABLE = "app.hamsafar.android.feature.voice.ENABLE"
        const val ACTION_STOP = "app.hamsafar.android.feature.voice.STOP"
        private const val CHANNEL_ID = "voice_companion"
        private const val NOTIFICATION_ID = 4107
        private const val STOP_REQUEST_CODE = 4108
    }
}
