package app.hamsafar.android.feature.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.LocalAppColors

private val ErrorColor = Color(0xFFE94560)

/**
 * Phone number entry screen (Screen A of the authentication flow).
 *
 * Layout follows the reference phone-auth screen:
 *   1. Hamsafar identity + welcome title + subtitle
 *   2. Separate country selector field (Iran)
 *   3. Separate phone field with a fixed ``+98`` prefix and fixed ``09`` prefix
 *   4. Flexible space
 *   5. Bottom primary action button
 *
 * The whole screen is forced RTL (independent of the device language) so the
 * country selector and phone field render correctly, while the numeric part of
 * the phone field stays LTR so digits are never reversed.
 */
@Composable
fun PhoneAuthScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onRequestOtp: (phoneNumber: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    var suffix by remember { mutableStateOf("") }
    var country by remember { mutableStateOf(SupportedCountries.default) }
    var localError by remember { mutableStateOf<String?>(null) }

    // Sync external error into local display state.
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) localError = errorMessage
    }

    val isComplete = PhoneNumberInput.isComplete(suffix)

    fun submit() {
        if (!isComplete) {
            localError = "شماره موبایل معتبر نیست."
            return
        }
        localError = null
        onRequestOtp(PhoneNumberInput.toNational(suffix))
    }

    AnimatedBackground(modifier = modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            ) {
                // ── Header ─────────────────────────────────────────────────
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HamsafarLogo(size = 76.dp)
                    Spacer(Modifier.height(20.dp))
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
                }

                // ── Fields (scrollable on short screens) ───────────────────
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Spacer(Modifier.height(32.dp))

                    FieldLabel("کشور")
                    Spacer(Modifier.height(8.dp))
                    CountrySelector(
                        selected = country,
                        onSelect = { country = it },
                        enabled = !isLoading,
                    )

                    Spacer(Modifier.height(20.dp))

                    FieldLabel("شماره موبایل")
                    Spacer(Modifier.height(8.dp))
                    PhoneField(
                        country = country,
                        suffix = suffix,
                        onSuffixChange = {
                            suffix = it
                            if (localError != null) localError = null
                        },
                        enabled = !isLoading,
                        isError = localError != null,
                    )

                    AnimatedVisibility(
                        visible = localError != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Text(
                            text = localError ?: "",
                            color = ErrorColor,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    Spacer(Modifier.height(24.dp))
                }

                // ── Bottom action area ─────────────────────────────────────
                GradientButton(
                    onClick = { submit() },
                    height = 54.dp,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoading && isComplete,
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

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "کد تأیید فقط برای ورود امن به حساب شما استفاده می‌شود.",
                    color = colors.muted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Small floating-style label rendered above each field. */
@Composable
private fun FieldLabel(text: String) {
    val colors = LocalAppColors.current
    Text(
        text = text,
        color = colors.muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth(),
    )
}
