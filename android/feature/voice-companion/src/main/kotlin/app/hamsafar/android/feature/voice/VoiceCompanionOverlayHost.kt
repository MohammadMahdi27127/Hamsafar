package app.hamsafar.android.feature.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/** Small, service-owned cross-application frame. Only its visible card is touchable. */
class VoiceCompanionOverlayHost(
    private val context: Context,
    private val onCancel: () -> Unit,
    private val onDismiss: () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var frame: FrameView? = null

    fun show(state: VoiceCompanionState): Result<Unit> = runCatching {
        if (frame != null) return@runCatching
        val view = FrameView(context, onCancel, onDismiss)
        frame = view
        view.render(state)
        val params = WindowManager.LayoutParams(
            context.resources.displayMetrics.widthPixels.coerceAtMost(dp(380)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(18)
            windowAnimations = android.R.style.Animation_Dialog
        }
        windowManager.addView(view, params)
    }.onFailure { frame = null }

    fun update(state: VoiceCompanionState) {
        frame?.render(state)
    }

    fun dismiss() {
        val current = frame ?: return
        frame = null
        runCatching { windowManager.removeView(current) }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class FrameView(
        context: Context,
        onCancel: () -> Unit,
        onDismiss: () -> Unit,
    ) : LinearLayout(context) {
        private val status = TextView(context)
        private val transcript = TextView(context)
        private val response = TextView(context)
        private val message = TextView(context)
        private val meter = AudioLevelView(context)

        init {
            orientation = VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF21B2028.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0x55FF725E)
            }
            elevation = dp(12).toFloat()
            status.textSize = 14f
            status.setTypeface(null, Typeface.BOLD)
            status.setTextColor(0xFFFF806E.toInt())
            transcript.textSize = 13f
            transcript.setTextColor(0xFFE7E9ED.toInt())
            response.textSize = 14f
            response.setTextColor(0xFFFFFFFF.toInt())
            message.textSize = 12f
            message.setTextColor(0xFFFFB4AB.toInt())
            addView(status, rowParams())
            addView(transcript, rowParams(top = 8))
            addView(response, rowParams(top = 5))
            addView(message, rowParams(top = 5))
            addView(meter, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(7) })
            val actions = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            actions.addView(Button(context).apply {
                text = "لغو گفتگو"
                setOnClickListener { onCancel() }
            }, LayoutParams(0, dp(44), 1f))
            actions.addView(Button(context).apply {
                text = "بستن"
                setOnClickListener { onDismiss() }
            }, LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) })
            addView(actions, rowParams(top = 4))
        }

        fun render(state: VoiceCompanionState) {
            val presentation = VoiceFramePresentation.from(state)
            status.text = when (presentation.status) {
                VoiceFrameStatus.IDLE -> "آمادهٔ گفت‌وگو"
                VoiceFrameStatus.ACTIVATING -> "در حال آماده‌سازی"
                VoiceFrameStatus.LISTENING -> "در حال شنیدن"
                VoiceFrameStatus.TRANSCRIBING -> "در حال تشخیص گفتار"
                VoiceFrameStatus.PROCESSING -> "در حال پردازش"
                VoiceFrameStatus.SPEAKING -> "در حال پاسخ صوتی"
                VoiceFrameStatus.WAITING_CONFIRMATION -> "در انتظار تأیید شما"
                VoiceFrameStatus.EXECUTING -> "در حال اجرای درخواست"
                VoiceFrameStatus.RECOVERING -> "در حال بازیابی"
                VoiceFrameStatus.ERROR -> "نیاز به توجه"
            }
            transcript.text = presentation.transcript.takeIf(String::isNotBlank)?.let { "شما: $it" }.orEmpty()
            response.text = presentation.response.takeIf(String::isNotBlank)?.let { "هم‌سفر: $it" }.orEmpty()
            message.text = presentation.detail
            meter.level = presentation.audioLevel
            meter.invalidate()
        }
        private fun rowParams(top: Int = 0) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
        private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    }

    private class AudioLevelView(context: Context) : View(context) {
        var level: Float = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF725E.toInt() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF414852.toInt() }
        private val bar = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val count = 21
            val gap = width / (count * 3f)
            val barWidth = gap * 1.25f
            val centerY = height / 2f
            val normalized = level.coerceIn(0f, 1f)
            repeat(count) { index ->
                val distance = kotlin.math.abs(index - count / 2) / (count / 2f)
                val heightFraction = if (normalized < 0.015f) 0.12f else max(0.12f, normalized * (1f - distance * 0.48f))
                val half = height * heightFraction * 0.48f
                val x = gap + index * (barWidth + gap)
                bar.set(x, centerY - half, x + barWidth, centerY + half)
                canvas.drawRoundRect(bar, barWidth, barWidth, if (normalized > 0.015f && distance < normalized) paint else track)
            }
        }
    }
}
