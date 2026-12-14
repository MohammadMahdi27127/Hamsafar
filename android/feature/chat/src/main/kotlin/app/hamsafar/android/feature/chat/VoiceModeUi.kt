package app.hamsafar.android.feature.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlin.math.PI
import kotlin.math.sin

/**
 * Dedicated turn-based voice session UI. A restrained indicator (not a
 * claim of measured audio amplitude) shows listening/speaking, the live
 * transcript is visible, and every control to stop/end is explicit.
 */
@Composable
internal fun VoiceModeOverlay(
    state: VoiceModeState,
    transcript: String,
    reply: String,
    errorMessage: String?,
    ttsAvailable: Boolean?,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onReplay: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onEnd: () -> Unit,
) {
    val colors = LocalAppColors.current
    val scroll = rememberScrollState()

    Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = 0.98f))) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "گفتگوی صوتی",
                    color = colors.gold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
                        .background(colors.card.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.IconButton(onClick = onEnd) {
                        Icon(Icons.Default.Close, "پایان گفتگوی صوتی", tint = colors.ink)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(12.dp))
                VoiceWave(
                    active = VoiceTurnLogic.micActive(state),
                    speaking = VoiceTurnLogic.speaking(state),
                    modifier = Modifier.fillMaxWidth().height(76.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    state.label,
                    color = if (state == VoiceModeState.ERROR) Color(0xFFFF7A7A) else colors.ink,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
                if (ttsAvailable == false) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "پخش صوتی فارسی روی این دستگاه نصب نیست. یک موتور گفتار فارسی (مثل eSpeak) نصب کنید؛ پاسخ فعلاً متنی نمایش داده می‌شود.",
                        color = colors.muted,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onOpenTtsSettings) {
                        Text("نصب/تنظیم موتور صوتی", color = colors.accent1, fontSize = 13.sp)
                    }
                }
                if (errorMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        errorMessage,
                        color = Color(0xFFFF9A9A),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                if (transcript.isNotBlank() || VoiceTurnLogic.micActive(state)) {
                    Spacer(Modifier.height(16.dp))
                    GlassCard(modifier = Modifier.fillMaxWidth(), glowColor = colors.accent1) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("شما گفتید", color = colors.muted, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                transcript.ifBlank { "…" },
                                color = colors.ink,
                                fontSize = 16.sp,
                                lineHeight = 28.sp,
                            )
                        }
                    }
                }

                if (reply.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    GlassCard(modifier = Modifier.fillMaxWidth(), glowColor = colors.accent2) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("پاسخ هم‌سفر", color = colors.gold, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            val parsed = androidx.compose.runtime.remember(reply) {
                                StructuredQuestionParser.parse(reply, "voice-mode")
                            }
                            ChatMarkdown(
                                text = parsed.displayText.ifBlank { reply },
                                textColor = colors.ink,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            VoiceControls(
                state = state,
                onStartListening = onStartListening,
                onStopListening = onStopListening,
                onStopSpeaking = onStopSpeaking,
                onReplay = onReplay,
            )
            TextButton(
                onClick = onEnd,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            ) {
                Text("پایان و بازگشت به چت متنی", color = colors.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun VoiceControls(
    state: VoiceModeState,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onReplay: () -> Unit,
) {
    val colors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        when {
            VoiceTurnLogic.micActive(state) -> {
                GradientButton(onClick = onStopListening, modifier = Modifier.fillMaxWidth(), height = 54.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Stop, "توقف شنیدن", tint = colors.buttonText, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("توقف شنیدن", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            VoiceTurnLogic.aiPending(state) -> {
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                        .clip(HamsafarShape.full).background(colors.card),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = colors.accent1, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("هم‌سفر در حال پاسخ است…", color = colors.ink, fontSize = 14.sp)
                }
            }
            VoiceTurnLogic.speaking(state) -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GradientButton(onClick = onStopSpeaking, modifier = Modifier.weight(1f), height = 54.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Stop, "توقف پخش", tint = colors.buttonText, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("توقف پخش", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    GradientButton(onClick = onReplay, modifier = Modifier.weight(1f), height = 54.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PlayArrow, "پخش دوباره", tint = colors.buttonText, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("پخش دوباره", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            state == VoiceModeState.RECOGNIZER_UNAVAILABLE || state == VoiceModeState.PERMISSION_REQUIRED -> {
                GradientButton(onClick = onStartListening, modifier = Modifier.fillMaxWidth(), height = 54.dp) {
                    Text(
                        if (state == VoiceModeState.PERMISSION_REQUIRED) "دادن اجازه میکروفون" else "تلاش دوباره",
                        color = colors.buttonText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            else -> {
                GradientButton(onClick = onStartListening, modifier = Modifier.fillMaxWidth(), height = 54.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Mic, "شروع صحبت", tint = colors.buttonText, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("برای صحبت بزنید", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceWave(active: Boolean, speaking: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    val transition = rememberInfiniteTransition(label = "voiceWave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "voicePhase",
    )
    val intensity by animateFloatAsState(
        targetValue = if (active) 1f else if (speaking) 0.75f else 0.35f,
        animationSpec = tween(400),
        label = "voiceIntensity",
    )
    val barColor = if (active || speaking) {
        Brush.verticalGradient(listOf(colors.accent1, colors.accent2))
    } else {
        Brush.verticalGradient(listOf(colors.muted.copy(0.5f), colors.muted.copy(0.3f)))
    }

    Canvas(modifier) {
        val barCount = 9
        val slot = size.width / barCount
        val barWidth = slot * 0.38f
        val maxHeight = size.height
        for (i in 0 until barCount) {
            val wave = if (active || speaking) {
                (sin(phase + i * 0.85f) + 1f) / 2f
            } else {
                val pattern = floatArrayOf(0.2f, 0.35f, 0.5f, 0.7f, 0.9f, 0.7f, 0.5f, 0.35f, 0.2f)
                pattern[i % pattern.size]
            }
            val target = 0.18f + 0.82f * wave
            val height = maxHeight * (0.35f + 0.65f * target) * intensity
            val left = i * slot + (slot - barWidth) / 2f
            val top = (maxHeight - height) / 2f
            drawRoundRect(
                brush = barColor,
                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}
