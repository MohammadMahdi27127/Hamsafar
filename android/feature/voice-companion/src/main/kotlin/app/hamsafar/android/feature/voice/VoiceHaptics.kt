package app.hamsafar.android.feature.voice

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Subtle, capability-aware haptic feedback for the Voice Companion.
 *
 * One short tick when real microphone capture starts. Never vibrates on a
 * timer, never repeats while listening, and silently does nothing when the
 * device has no vibrator (or the platform refuses the request).
 */
internal class VoiceHaptics(context: Context) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun listeningStarted() {
        val device = vibrator ?: return
        if (!device.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                device.vibrate(VibrationEffect.createOneShot(20L, 120))
            } else {
                @Suppress("DEPRECATION")
                device.vibrate(20L)
            }
        }
    }
}
