package app.hamsafar.android.feature.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.LocalAppColors

/**
 * Phone number entry screen (Screen A of authentication flow).
 *
 * Minimal, premium dark design consistent with the existing Hamsafar aesthetic.
 * RTL layout with Persian typography.
 */
@Composable
fun PhoneAuthScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onRequestOtp: (phoneNumber: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    var phoneInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    // Sync external error into local display state.
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) localError = errorMessage
    }

    // Normalize digits as the user types.
    val normalizedPhone = PhoneNormalizer.normalizeDigits(phoneInput)
    val isValid = PhoneNormalizer.isValidIranianMobile(normalizedPhone)

    fun submit() {
        val national = PhoneNormalizer.normalizeToNational(normalizedPhone)
        if (!isValid) {
            localError = "شماره موبایل معتبر نیست."
            return
        }
        localError = null
        onRequestOtp(national)
    }

    AnimatedBackground(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {

            HamsafarLogo(size = 80.dp)
            Spacer(Modifier.height(24.dp))

            Text(
                text = "سلام، به هم‌سفر خوش آمدی",
                color = colors.ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "برای شروع، شماره موبایلت رو وارد کن.",
                color = colors.muted,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(32.dp))

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                glowColor = colors.accent1,
            ) {
                Column(modifier = Modifier.padding(20.dp)) {

                    // Country code + phone input
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Country code badge
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent1.copy(alpha = 0.15f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "🇮🇷 +98",
                                color = colors.accent1,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = {
                                phoneInput = PhoneNormalizer.normalizeDigits(it)
                                if (localError != null) localError = null
                            },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text("۰۹۱۲ ۰۰۰ ۰۰۰۰", color = colors.muted, fontSize = 15.sp)
                            },
                            singleLine = true,
                            enabled = !isLoading,
                            isError = localError != null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            leadingIcon = {
                                Icon(Icons.Default.Phone, null, tint = colors.accent1, modifier = Modifier.size(20.dp))
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.ink,
                                unfocusedTextColor = colors.ink,
                                focusedBorderColor = colors.accent1,
                                unfocusedBorderColor = colors.line,
                                errorBorderColor = Color(0xFFE94560),
                                cursorColor = colors.accent1,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                        )
                    }

                    // Error message
                    AnimatedVisibility(
                        visible = localError != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = localError ?: "",
                            color = Color(0xFFE94560),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            GradientButton(
                onClick = { submit() },
                height = 54.dp,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading && normalizedPhone.isNotBlank(),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = colors.buttonText,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        "دریافت کد تأیید",
                        color = colors.buttonText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "کد تأیید فقط برای ورود امن به حساب شما استفاده می‌شود.",
                color = colors.muted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(32.dp))
        }
    }
}
