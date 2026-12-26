package app.hamsafar.android.feature.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val OTP_LENGTH = 6

/**
 * OTP verification screen (Screen B of authentication flow).
 *
 * Displays 6 individual digit boxes, supports paste from clipboard,
 * handles resend cooldown, and maps error states to user-friendly
 * Persian messages.
 */
@Composable
fun OtpVerifyScreen(
    maskedPhone: String,
    isLoading: Boolean,
    errorMessage: String?,
    resendAfterIso: String,
    onVerify: (otp: String) -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    deliveryUnknown: Boolean = false,
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var otpDigits by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var secondsRemaining by remember { mutableIntStateOf(60) }
    var canResend by remember { mutableStateOf(false) }

    // Sync external error.
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) localError = errorMessage
    }

    // Resend countdown.
    LaunchedEffect(resendAfterIso) {
        secondsRemaining = 60
        canResend = false
        while (secondsRemaining > 0) {
            delay(1_000L)
            secondsRemaining--
        }
        canResend = true
    }

    fun normalizeOtp(raw: String): String =
        PhoneNormalizer.normalizeDigits(raw).filter { it.isDigit() }.take(OTP_LENGTH)

    fun handleOtpChange(raw: String) {
        val normalized = normalizeOtp(raw)
        otpDigits = normalized
        if (localError != null) localError = null
        if (normalized.length == OTP_LENGTH && !isLoading) {
            onVerify(normalized)
        }
    }

    fun tryPasteFromClipboard() {
        val text = clipboard.getText()?.text ?: return
        val digits = normalizeOtp(text)
        if (digits.length == OTP_LENGTH) {
            otpDigits = digits
            if (!isLoading) onVerify(digits)
        }
    }

    AnimatedBackground(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, "بازگشت", tint = colors.muted)
                }
                Spacer(Modifier.weight(1f))
                HamsafarLogo(size = 40.dp)
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = "تأیید شماره موبایل",
                color = colors.ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "کد ارسال‌شده به $maskedPhone را وارد کن.",
                color = colors.muted,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
            )

            // Neutral, retry-safe hint for an ambiguous delivery: the code may
            // still arrive, so this is never presented as a failure.
            AnimatedVisibility(visible = deliveryUnknown, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = "ارسال کد تأیید شد؛ اگر پیامک را دریافت نکردید، پس از پایان شمارش معکوس دوباره درخواست کنید.",
                    color = colors.gold,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Spacer(Modifier.height(32.dp))

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                glowColor = colors.accent1,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Hidden text field drives the input; digit boxes display state.
                    BasicTextField(
                        value = otpDigits,
                        onValueChange = { handleOtpChange(it) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        enabled = !isLoading,
                        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                        modifier = Modifier.size(1.dp),
                        maxLines = 1,
                    )

                    // 6 digit boxes.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        repeat(OTP_LENGTH) { index ->
                            val digit = otpDigits.getOrNull(index)?.toString() ?: ""
                            val isFocused = index == otpDigits.length && !isLoading
                            val hasError = localError != null
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            hasError -> Color(0x1AE94560)
                                            isFocused -> colors.accent1.copy(alpha = 0.1f)
                                            digit.isNotEmpty() -> colors.accent1.copy(alpha = 0.08f)
                                            else -> colors.card
                                        }
                                    )
                                    .border(
                                        width = if (isFocused || hasError) 1.5.dp else 1.dp,
                                        color = when {
                                            hasError -> Color(0xFFE94560)
                                            isFocused -> colors.accent1
                                            digit.isNotEmpty() -> colors.accent1.copy(alpha = 0.5f)
                                            else -> colors.line
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = digit,
                                    color = if (hasError) Color(0xFFE94560) else colors.ink,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    // Error
                    AnimatedVisibility(visible = localError != null, enter = fadeIn(), exit = fadeOut()) {
                        Text(
                            text = localError ?: "",
                            color = Color(0xFFE94560),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 10.dp),
                            textAlign = TextAlign.Center,
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // Paste / resend row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { tryPasteFromClipboard() }, enabled = !isLoading) {
                            Text("جای‌گذاری کد", color = colors.accent1, fontSize = 13.sp)
                        }
                        if (canResend) {
                            TextButton(
                                onClick = {
                                    otpDigits = ""
                                    localError = null
                                    canResend = false
                                    secondsRemaining = 60
                                    onResend()
                                },
                                enabled = !isLoading,
                            ) {
                                Text("ارسال مجدد", color = colors.accent1, fontSize = 13.sp)
                            }
                        } else {
                            Text(
                                text = "ارسال مجدد تا ${secondsRemaining} ثانیه",
                                color = colors.muted,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            GradientButton(
                onClick = {
                    if (otpDigits.length == OTP_LENGTH) onVerify(otpDigits)
                },
                height = 54.dp,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading && otpDigits.length == OTP_LENGTH,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = colors.buttonText,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        "تأیید و ورود",
                        color = colors.buttonText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}
