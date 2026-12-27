package app.hamsafar.android.feature.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier

/**
 * Root composable for the authentication flow.
 *
 * Observes [AuthViewModel.authState] and renders the appropriate screen:
 * - [PhoneAuthScreen] for phone entry and OTP request.
 * - [OtpVerifyScreen] for OTP code entry.
 *
 * [onAuthenticated] is called when [AuthState.Authenticated] is reached;
 * the caller (MainActivity) replaces this composable with the main app.
 */
@Composable
fun AuthFlow(
    viewModel: AuthViewModel,
    installationId: String,
    onAuthenticated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.authState.collectAsState()

    // Transition to main app on authentication success.
    if (state is AuthState.Authenticated) {
        onAuthenticated()
        return
    }

    AnimatedContent(
        targetState = state,
        transitionSpec = {
            (fadeIn(tween(360, easing = FastOutSlowInEasing)) +
                slideInHorizontally(tween(360, easing = FastOutSlowInEasing)) { it / 10 })
                .togetherWith(
                    fadeOut(tween(260, easing = FastOutSlowInEasing)) +
                        slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 10 }
                )
        },
        label = "authScreenTransition",
        modifier = modifier,
    ) { currentState ->
        when (currentState) {
            is AuthState.Idle,
            is AuthState.RequestingOtp,
            is AuthState.PhoneError -> PhoneAuthScreen(
                isLoading = currentState is AuthState.RequestingOtp,
                errorMessage = (currentState as? AuthState.PhoneError)?.message,
                onRequestOtp = { phone ->
                    viewModel.requestOtp(
                        rawPhone = phone,
                        installationId = installationId,
                    )
                },
            )

            is AuthState.OtpSent,
            is AuthState.VerifyingOtp,
            is AuthState.OtpError -> {
                val otpState = currentState as? AuthState.OtpSent
                    ?: (viewModel.authState.value.let { v ->
                        if (v is AuthState.OtpSent) v else null
                    })
                val maskedPhone = otpState?.maskedPhone ?: "***"
                val resendAfter = otpState?.resendAfter ?: ""
                OtpVerifyScreen(
                    maskedPhone = maskedPhone,
                    isLoading = currentState is AuthState.VerifyingOtp,
                    errorMessage = (currentState as? AuthState.OtpError)?.message,
                    resendAfterIso = resendAfter,
                    deliveryUnknown = otpState?.deliveryUnknown ?: false,
                    onVerify = { otp ->
                        viewModel.verifyOtp(
                            otpCode = otp,
                            installationId = installationId,
                        )
                    },
                    onResend = {
                        viewModel.resendOtp(
                            installationId = installationId,
                        )
                    },
                    onBack = { viewModel.resetToPhoneEntry() },
                )
            }

            is AuthState.Authenticated -> { /* handled above */ }
        }
    }
}
