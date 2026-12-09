package com.hamsafar.app.core.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.hamsafar.app.theme.HamsafarFontFamily
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    placeholder: String = "برای هم‌سفر بنویس…",
    modifier: Modifier = Modifier,
    isProcessing: Boolean = false,
    onStop: () -> Unit = {}
) {
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    val pulse = if (motionEnabled && isProcessing) {
        val pulseTransition = rememberInfiniteTransition(label = "chat-stop-pulse")
        val animatedPulse by pulseTransition.animateFloat(
            initialValue = .92f,
            targetValue = 1.13f,
            animationSpec = infiniteRepeatable(tween(780), RepeatMode.Reverse),
            label = "chat-stop-pulse-scale"
        )
        animatedPulse
    } else 1f

    Box(
        modifier.fillMaxWidth().heightIn(min = 68.dp, max = 148.dp)
            .drawBehind {
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color(0x336D28D9), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * .42f, size.height * 1.35f),
                        radius = size.width * .72f
                    ),
                    cornerRadius = CornerRadius(size.height / 2f)
                )
            }
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 65.dp, max = 145.dp)
                .padding(1.5.dp)
                .shadow(
                    elevation = 13.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color(0x336D28D9),
                    spotColor = Color(0x226D28D9)
                )
                .clip(CircleShape)
                .background(Color(0xF7FFFFFF))
                .padding(horizontal = 5.dp, vertical = 5.dp)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 55.dp, max = 135.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(Color(0x146D28D9)),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(onClick = onAddAttachment, modifier = Modifier.fillMaxSize()) {
                            Icon(Icons.Outlined.Add, contentDescription = "افزودن تصویر یا فایل", tint = Color(0xFF6D28D9))
                        }
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        enabled = !isProcessing,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 10.dp),
                        textStyle = TextStyle(color = Color(0xFF2A1650), fontSize = 14.sp, lineHeight = 21.sp, fontFamily = HamsafarFontFamily),
                        maxLines = 5,
                        decorationBox = { inner ->
                            Box {
                                if (value.isEmpty()) Text(
                                    if (isProcessing) "هم‌سفر در حال پاسخ است…" else placeholder,
                                    color = Color(0xFF8A7B9D),
                                    fontSize = 12.sp
                                )
                                inner()
                            }
                        }
                    )
                    if (!isProcessing) {
                        IconButton(onClick = onVoiceInput, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Mic, contentDescription = "ضبط گفتار", tint = Color(0xFFBE185D))
                        }
                    }
                    Box(
                        Modifier.size(52.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isProcessing) {
                            Canvas(Modifier.fillMaxSize()) {
                                val radius = size.minDimension * .46f * if (motionEnabled) pulse else 1f
                                drawCircle(
                                    color = Color(0xFF8B5CF6).copy(alpha = if (motionEnabled) .20f else .10f),
                                    radius = radius,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(Color(0xFF6D28D9), Color(0xFFBE185D)))),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = if (isProcessing) onStop else onSend,
                                enabled = isProcessing || value.isNotBlank(),
                                modifier = Modifier.fillMaxSize().semantics {
                                    contentDescription = if (isProcessing) "توقف تولید پاسخ" else "ارسال پیام"
                                }
                            ) {
                                if (isProcessing) {
                                    Canvas(Modifier.size(13.dp)) {
                                        drawRoundRect(Color.White, cornerRadius = CornerRadius(2.dp.toPx()))
                                    }
                                } else {
                                    Icon(Icons.Outlined.Send, contentDescription = "ارسال پیام", tint = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isProcessing: Boolean = false,
    onStop: () -> Unit = {}
) = InputBar(value, onValueChange, onSend, onAddAttachment, onVoiceInput, placeholder, modifier, isProcessing, onStop)
