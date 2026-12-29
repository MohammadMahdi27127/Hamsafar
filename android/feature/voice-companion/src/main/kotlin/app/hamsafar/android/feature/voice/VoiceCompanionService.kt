package app.hamsafar.android.feature.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Lifecycle owner for the optional voice presence. It deliberately fails
 * closed when the local wake/speaker engines are unavailable; it never starts
 * a hidden microphone capture or a network fallback.
 */
class VoiceCompanionService : Service() {
    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfoType.microphone)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISABLE -> stopSelf()
            ACTION_ENABLE -> {
                // The service remains visible while the feature is enabled.
                // Actual capture is owned by the controller after explicit
                // permission, unlocked-state, wake-word and speaker checks.
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Voice Companion", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle("هم‌سفر")
        .setContentText("جلسه صوتی فعال است؛ برای توقف به Hamsafar برگردید.")
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private object ServiceInfoType {
        const val microphone = 128 // ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    }

    companion object {
        const val ACTION_ENABLE = "app.hamsafar.android.feature.voice.ENABLE"
        const val ACTION_DISABLE = "app.hamsafar.android.feature.voice.DISABLE"
        private const val CHANNEL_ID = "voice_companion"
        private const val NOTIFICATION_ID = 4107
    }
}

