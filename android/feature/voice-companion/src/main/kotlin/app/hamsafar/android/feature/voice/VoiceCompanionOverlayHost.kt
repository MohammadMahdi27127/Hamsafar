package app.hamsafar.android.feature.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/**
 * Small, service-owned cross-application frame (TYPE_APPLICATION_OVERLAY).
 * Only the visible card is touchable; the rest of the screen stays fully
 * interactive with the app underneath. The frame content is rendered from the
 * authoritative session state only — no presentation invents progress.
 */
class VoiceCompanionOverlayHost(
    private val context: Context,
    private val onCancel: () -> Unit,
    private val onDismiss: () -> Unit,
    private val onConfirm: () -> Unit = {},
    private val onReject: () -> Unit = {},
    private val onSpeak: () -> Unit = {},
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var frame: FrameView? = null
    private var edgeHalo: EdgeHaloView? = null

    fun show(state: VoiceCompanionState): Result<Unit> = runCatching {
        if (frame != null) return@runCatching

        // Separate non-touchable halo window keeps the underlying app usable;
        // only the compact bottom card receives touches.
        val halo = EdgeHaloView(context)
        val haloParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        )
        windowManager.addView(halo, haloParams)
        edgeHalo = halo

        val view = FrameView(context, onCancel, onDismiss, onConfirm, onReject, onSpeak)
        val params = WindowManager.LayoutParams(
            context.resources.displayMetrics.widthPixels.coerceAtMost(dp(400)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(18)
            windowAnimations = android.R.style.Animation_Dialog
        }
        view.render(state)
        halo.render(state)
        windowManager.addView(view, params)
        frame = view
    }.onFailure {
        frame = null
        edgeHalo?.let { runCatching { windowManager.removeView(it) } }
        edgeHalo = null
    }

    fun update(state: VoiceCompanionState) {
        frame?.render(state)
        edgeHalo?.render(state)
    }

    fun dismiss() {
        val current = frame
        val halo = edgeHalo
        frame = null
        edgeHalo = null
        current?.let { runCatching { windowManager.removeView(it) } }
        halo?.let { runCatching { windowManager.removeView(it) } }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class FrameView(
        context: Context,
        onCancel: () -> Unit,
        onDismiss: () -> Unit,
        onConfirm: () -> Unit,
        onReject: () -> Unit,
        onSpeak: () -> Unit,
    ) : LinearLayout(context) {
        private val statusDot = TextView(context)
        private val status = TextView(context)
        private val closeButton = TextView(context)
        private val transcript = TextView(context)
        private val response = TextView(context)
        private val message = TextView(context)
        private val meter = AudioLevelView(context)
        private val speakButton = ImageButton(context)
        private val cancelButton = Button(context)
        private val confirmButton = Button(context)
        private val rejectButton = Button(context)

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

            statusDot.text = "\u25CF"
            statusDot.textSize = 13f
            status.textSize = 14f
            status.setTypeface(null, Typeface.BOLD)
            status.setTextColor(0xFFFF806E.toInt())
            closeButton.text = "\u2715"
            closeButton.textSize = 16f
            closeButton.gravity = Gravity.CENTER
            closeButton.setTextColor(0xFFB8BEC7.toInt())
            closeButton.contentDescription = "بستن فریم دستیار صوتی"
            closeButton.setOnClickListener { onDismiss() }
            closeButton.setPadding(dp(8), dp(4), dp(8), dp(4))

            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            header.addView(statusDot, LayoutParams(dp(18), LayoutParams.WRAP_CONTENT))
            header.addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            header.addView(closeButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(header, rowParams())

            transcript.textSize = 13f
            transcript.setTextColor(0xFFE7E9ED.toInt())
            response.textSize = 14f
            response.setTextColor(0xFFFFFFFF.toInt())
            message.textSize = 12f
            message.setTextColor(0xFFFFB4AB.toInt())
            addView(transcript, rowParams(top = 8))
            addView(response, rowParams(top = 5))
            addView(message, rowParams(top = 5))
            addView(meter, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(7) })

            fun actionButton(label: String, description: String, onClick: () -> Unit): Button =
                Button(context).apply {
                    text = label
                    contentDescription = description
                    setOnClickListener { onClick() }
                }

            speakButton.apply {
                contentDescription = "Voice assistant"
                setImageResource(android.R.drawable.ic_btn_speak_now)
                setColorFilter(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFFFF725E.toInt())
                }
                setPadding(dp(13), dp(13), dp(13), dp(13))
                elevation = dp(5).toFloat()
                setOnClickListener { onSpeak() }
            }
            cancelButton.apply {
                text = "لغو گفتگو"
                contentDescription = "لغو گفت‌وگوی جاری"
                setOnClickListener { onCancel() }
            }
            confirmButton.apply {
                text = "تأیید"
                contentDescription = "تأیید عملیات در انتظار تأیید"
                setOnClickListener { onConfirm() }
            }
            rejectButton.apply {
                text = "رد"
                contentDescription = "رد عملیات در انتظار تأیید"
                setOnClickListener { onReject() }
            }

            val actions = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            actions.addView(speakButton, LayoutParams(dp(50), dp(50)).apply { marginEnd = dp(8) })
            actions.addView(cancelButton, LayoutParams(0, dp(42), 1f))
            actions.addView(confirmButton, LayoutParams(0, dp(42), 1f))
            actions.addView(rejectButton, LayoutParams(0, dp(42), 1f).apply { marginStart = dp(8) })
            addView(actions, rowParams(top = 6))
        }

        fun render(state: VoiceCompanionState) {
            val presentation = VoiceFramePresentation.from(state)
            status.text = labelFor(presentation.status)
            statusDot.setTextColor(colorFor(presentation.status))
            transcript.text = presentation.transcript.takeIf(String::isNotBlank)?.let { "شما: $it" }.orEmpty()
            transcript.visibility = if (presentation.transcript.isNotBlank()) VISIBLE else GONE
            response.text = presentation.response.takeIf(String::isNotBlank)?.let { "هم‌سفر: $it" }.orEmpty()
            response.visibility = if (presentation.response.isNotBlank()) VISIBLE else GONE
            message.text = presentation.detail
            message.visibility = if (presentation.detail.isNotBlank()) VISIBLE else GONE
            meter.level = presentation.audioLevel
            meter.mode = presentation.status
            meter.invalidate()

            speakButton.visibility = if (presentation.canSpeak) VISIBLE else GONE
            cancelButton.visibility = if (presentation.canCancel) VISIBLE else GONE
            confirmButton.visibility = if (presentation.canConfirm || presentation.canRequestPermission) VISIBLE else GONE
            rejectButton.visibility = if (presentation.canConfirm || presentation.canRequestPermission) VISIBLE else GONE
            if (presentation.canRequestPermission) {
                confirmButton.text = "\u0627\u0639\u0637\u0627\u06cc \u0645\u062c\u0648\u0632"
                rejectButton.text = "\u0631\u062f"
            } else {
                confirmButton.text = "\u062a\u0623\u06cc\u06cc\u062f"
                rejectButton.text = "\u0631\u062f"
            }
        }

        private fun labelFor(status: VoiceFrameStatus): String = when (status) {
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

        private fun colorFor(status: VoiceFrameStatus): Int = when (status) {
            VoiceFrameStatus.LISTENING -> 0xFFFF725E.toInt()
            VoiceFrameStatus.PROCESSING, VoiceFrameStatus.EXECUTING, VoiceFrameStatus.TRANSCRIBING ->
                0xFFF2C94C.toInt()
            VoiceFrameStatus.SPEAKING -> 0xFF2DD4BF.toInt()
            VoiceFrameStatus.WAITING_CONFIRMATION -> 0xFFFFB020.toInt()
            VoiceFrameStatus.ERROR -> 0xFFFF5252.toInt()
            else -> 0xFF8A94A3.toInt()
        }

        private fun rowParams(top: Int = 0) =
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

        private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    }

    /**
     * Full-screen, non-touchable edge glow. Its intensity is derived only
     * from the recognizer audio-level callback while listening.
     */
    private class EdgeHaloView(context: Context) : View(context) {
        private var status: VoiceFrameStatus = VoiceFrameStatus.IDLE
        private var level: Float = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        fun render(state: VoiceCompanionState) {
            val presentation = VoiceFramePresentation.from(state)
            status = presentation.status
            level = presentation.audioLevel.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val listening = status == VoiceFrameStatus.LISTENING
            val input = if (listening) level else 0f
            val alpha = when {
                listening && input > 0.01f -> (38 + (input * 160f).toInt()).coerceAtMost(210)
                status == VoiceFrameStatus.PROCESSING || status == VoiceFrameStatus.TRANSCRIBING -> 42
                status == VoiceFrameStatus.SPEAKING -> 54
                else -> 24
            }
            val accent = when (status) {
                VoiceFrameStatus.SPEAKING -> 0xFF2DD4BF.toInt()
                VoiceFrameStatus.PROCESSING, VoiceFrameStatus.TRANSCRIBING -> 0xFFF2C94C.toInt()
                VoiceFrameStatus.ERROR -> 0xFFFF5252.toInt()
                else -> 0xFFFF725E.toInt()
            }
            val density = resources.displayMetrics.density
            val inset = 3f * density
            paint.color = (accent and 0x00FFFFFF) or (alpha shl 24)
            paint.strokeWidth = (2f + input * 7f) * density
            paint.setShadowLayer((7f + input * 18f) * density, 0f, 0f, paint.color)
            setLayerType(View.LAYER_TYPE_SOFTWARE, paint)
            canvas.drawRect(inset, inset, width - inset, height - inset, paint)
            paint.clearShadowLayer()
        }
    }

    /**
     * Real microphone level meter. During LISTENING it reflects the actual
     * recognizer RMS callbacks (silence is a flat line); in every other state
     * it shows an idle track — never a continuously animated fake waveform.
     */
    private class AudioLevelView(context: Context) : View(context) {
        var level: Float = 0f
        var mode: VoiceFrameStatus = VoiceFrameStatus.IDLE
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF725E.toInt() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF414852.toInt() }
        private val bar = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val count = 21
            val gap = width / (count * 3f)
            val barWidth = gap * 1.25f
            val centerY = height / 2f
            val listening = mode == VoiceFrameStatus.LISTENING
            val normalized = if (listening) level.coerceIn(0f, 1f) else 0f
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
