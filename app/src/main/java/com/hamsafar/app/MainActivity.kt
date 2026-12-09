package com.hamsafar.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.hamsafar.app.HamsafarApplication
import com.hamsafar.app.ui.HamsafarApp

class MainActivity : ComponentActivity() {
    private var activityCreatedAt = 0L
    private var firstFocusReported = false
    private var voiceInputText by mutableStateOf<String?>(null)

    private val speechInputLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognizedText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!recognizedText.isNullOrBlank()) {
                voiceInputText = recognizedText
            } else {
                Toast.makeText(this, "گفتاری تشخیص داده نشد؛ دوباره تلاش کن.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val calendarScope = "https://www.googleapis.com/auth/calendar.events.owned"

    private val calendarAuthorizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            runCatching {
                Identity.getAuthorizationClient(this)
                    .getAuthorizationResultFromIntent(result.data!!)
                    .accessToken
            }.onSuccess { (application as HamsafarApplication).container.calendarSession.setAccessToken(it) }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* The app continues to work locally if notifications are declined. */ }

    private val attachmentPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: "فایل انتخاب‌شده"
            Toast.makeText(this, "انتخاب شد: $fileName", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(Dispatchers.IO) {
            (application as HamsafarApplication).diagnostics.record("main_activity_started", "lifecycle")
        }
        (application as HamsafarApplication).container.telemetryTracker.beginSession()
        // Refresh local inactivity metadata only when a previously OTP-verified session is valid.
        // The actual login gate is added with the final OTP milestone.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                (application as HamsafarApplication).container.recordValidSessionActivity()
            }
        }
        // Refresh the connector's local inactivity window whenever Hamsafar is foregrounded.
        lifecycleScope.launch {
            runCatching {
                (application as HamsafarApplication).container.recordBaleAppActivity()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activityCreatedAt = SystemClock.elapsedRealtime()
        lifecycleScope.launch(Dispatchers.IO) {
            (application as HamsafarApplication).diagnostics.record("main_activity_created", "lifecycle")
        }
        setContent {
            HamsafarApp(
                onConnectGoogleCalendar = ::connectGoogleCalendar,
                onDisconnectGoogleCalendar = ::disconnectGoogleCalendar,
                onRequestNotificationPermission = ::requestNotificationPermission,
                onAddAttachment = ::openAttachmentPicker,
                onVoiceInput = ::startVoiceInput,
                voiceInputText = voiceInputText,
                onVoiceInputConsumed = { voiceInputText = null }
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !firstFocusReported && activityCreatedAt > 0L) {
            firstFocusReported = true
            (application as HamsafarApplication).container.telemetryTracker.diagnostic(
                hub = "app",
                source = "performance",
                code = "MAIN_ACTIVITY_FIRST_FOCUS_MS",
                severity = "info",
                metricValue = (SystemClock.elapsedRealtime() - activityCreatedAt).coerceAtLeast(0L)
            )
        }
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                "صحبت کن؛ متن تشخیص‌داده‌شده به کادر پیام اضافه می‌شود."
            )
        }

        Toast.makeText(
            this,
            "گفتار با سرویس تشخیص گفتار دستگاه پردازش می‌شود و ممکن است آنلاین باشد؛ متن قبل از ارسال قابل ویرایش است.",
            Toast.LENGTH_LONG
        ).show()

        try {
            speechInputLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "سرویس تشخیص گفتار روی این دستگاه در دسترس نیست.",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: SecurityException) {
            Toast.makeText(
                this,
                "دسترسی لازم برای تشخیص گفتار فراهم نیست.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun connectGoogleCalendar() {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(calendarScope)))
            .build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    result.pendingIntent?.let { pending ->
                        calendarAuthorizationLauncher.launch(
                            IntentSenderRequest.Builder(pending.intentSender).build()
                        )
                    }
                } else {
                    (application as HamsafarApplication).container.calendarSession.setAccessToken(result.accessToken)
                }
            }
            .addOnFailureListener {
                (application as HamsafarApplication).container.calendarSession.setAccessToken(null)
            }
    }

    private fun disconnectGoogleCalendar() {
        val request = RevokeAccessRequest.builder()
            .setScopes(listOf(Scope(calendarScope)))
            .build()
        Identity.getAuthorizationClient(this).revokeAccess(request)
            .addOnCompleteListener { (application as HamsafarApplication).container.calendarSession.setAccessToken(null) }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openAttachmentPicker() {
        attachmentPicker.launch(arrayOf("image/*", "application/pdf", "text/plain"))
    }
}
