package app.hamsafar.android.google

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.feature.calendar.CalendarConnection
import app.hamsafar.android.feature.calendar.CalendarConnectionStatus
import kotlinx.coroutines.launch

private val TealAccent = Color(0xFF2DD4BF)
private val BlueAccent = Color(0xFF60A5FA)
private val GoldAccent = Color(0xFFF2C94C)
private val RedAccent = Color(0xFFEF4444)
private val OrangeAccent = Color(0xFFFB923C)
private val PurpleAccent = Color(0xFF8B7CF6)

/**
 * Dedicated Connected Accounts / Google Integration screen.
 *
 * Strictly preserves backend OAuth custody:
 * - Never asks for the user's Google password.
 * - Treats the entered email ONLY as an account-selection hint (login_hint).
 * - Opens Google's official browser consent flow; tokens remain backend-only.
 * - Always refreshes status from the backend after returning from OAuth.
 * - Displays Gmail and Google Calendar statuses and capabilities separately.
 */
@Composable
fun ConnectedAccountsScreen(
    controller: GoogleAccountsController,
    onBack: () -> Unit,
    onOpenGmail: () -> Unit,
    onOpenGoogleCalendar: () -> Unit,
) {
    val ui by controller.state.collectAsState()
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingDisconnect by remember { mutableStateOf<Pair<GoogleIntegrationProvider, String>?>(null) }
    var sawResume by remember { mutableStateOf(false) }

    LaunchedEffect(controller) {
        controller.refreshAll(showInitialLoader = true)
    }

    // Refresh from backend when the user returns from the browser (skipping
    // the very first ON_RESUME that fires immediately after initial mount).
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (sawResume) {
                    scope.launch { controller.refreshAll() }
                } else {
                    sawResume = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openExternalAuthUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    pendingDisconnect?.let { (provider, connId) ->
        AlertDialog(
            onDismissRequest = { pendingDisconnect = null },
            title = { Text("قطع اتصال ${provider.labelFa}") },
            text = {
                Text(
                    "با قطع اتصال، سرور دسترسی این سرویس را لغو کرده و توکن‌های ذخیره‌شده آن را حذف می‌کند. " +
                        "داده‌های محلی هم‌سفر حذف نمی‌شوند."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDisconnect = null
                        scope.launch { controller.disconnect(provider, connId) }
                    },
                ) { Text("قطع اتصال", color = RedAccent) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDisconnect = null }) { Text("انصراف") }
            },
        )
    }

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Header ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(1.dp, TealAccent.copy(alpha = 0.25f), CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.ArrowForward,
                        contentDescription = "بازگشت",
                        tint = colors.accent1,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "حساب‌های متصل",
                        color = colors.ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "اتصال امن گوگل، جیمیل و تقویم",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .clickable(enabled = !ui.refreshing) {
                            scope.launch { controller.refreshAll() }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (ui.refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = TealAccent,
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "به‌روزرسانی وضعیت",
                            tint = colors.accent1,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // ── Security / separation card ──
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                glowColor = PurpleAccent,
                surfaceColorOverride = colors.card,
                borderAlpha = 0.14f,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconTile(PurpleAccent, size = 38.dp, cornerRadius = 12.dp) {
                        Icon(Icons.Default.Security, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "حساب هم‌سفر از حساب گوگل جداست",
                            color = colors.ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "ورود به هم‌سفر به معنی اتصال گوگل نیست. رمز عبور گوگل شما هیچ‌گاه در هم‌سفر وارد نمی‌شود و همه مجوزها روی صفحه رسمی گوگل و توکن‌ها فقط روی سرور نگهداری می‌شوند.",
                            color = colors.muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            // ── Status banner (callback / error / mismatch / cancelled) ──
            if (ui.bannerMessage != null || ui.phase == GoogleFlowPhase.VERIFYING_BACKEND) {
                val bannerColor = when (ui.phase) {
                    GoogleFlowPhase.CONNECTED -> TealAccent
                    GoogleFlowPhase.CANCELLED, GoogleFlowPhase.ACCOUNT_MISMATCH -> GoldAccent
                    GoogleFlowPhase.ERROR -> RedAccent
                    GoogleFlowPhase.AUTHORIZATION_IN_PROGRESS, GoogleFlowPhase.VERIFYING_BACKEND -> BlueAccent
                    GoogleFlowPhase.DISCONNECT_COMPLETED -> OrangeAccent
                    else -> TealAccent
                }
                val bannerIcon = when (ui.phase) {
                    GoogleFlowPhase.CONNECTED -> Icons.Default.CheckCircle
                    GoogleFlowPhase.CANCELLED, GoogleFlowPhase.ACCOUNT_MISMATCH -> Icons.Default.WarningAmber
                    GoogleFlowPhase.ERROR -> Icons.Default.ErrorOutline
                    else -> Icons.Default.Sync
                }
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    glowColor = bannerColor,
                    surfaceColorOverride = colors.card,
                    borderAlpha = 0.25f,
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(bannerIcon, null, tint = bannerColor, modifier = Modifier.size(20.dp))
                            Text(
                                ui.bannerMessage ?: "در حال بررسی وضعیت اتصال از سرور…",
                                color = colors.ink,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (ui.phase == GoogleFlowPhase.ACCOUNT_MISMATCH) {
                            Text(
                                "ایمیل واردشده: ${ui.mismatchExpectedEmail ?: "—"} | حساب تأییدشده گوگل: ${ui.mismatchVerifiedEmail ?: "نامشخص"}",
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { controller.acknowledgeMismatchAccount() }) {
                                    Text("پذیرش این حساب")
                                }
                                val mmProvider = ui.mismatchProvider
                                val mmConnId = when (mmProvider) {
                                    GoogleIntegrationProvider.CALENDAR -> ui.calendarConnection?.id
                                    GoogleIntegrationProvider.GMAIL -> ui.gmailConnection?.id
                                    null -> null
                                }
                                if (mmProvider != null && mmConnId != null) {
                                    OutlinedButton(onClick = {
                                        pendingDisconnect = mmProvider to mmConnId
                                    }) {
                                        Text("قطع اتصال")
                                    }
                                }
                            }
                        } else if (ui.pendingAuthUrl != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { openExternalAuthUrl(ui.pendingAuthUrl!!) }) {
                                    Text("باز کردن صفحه گوگل")
                                }
                                OutlinedButton(onClick = { scope.launch { controller.refreshAll() } }) {
                                    Text("بررسی وضعیت")
                                }
                            }
                        }
                    }
                }
            }

            // ── Google email hint input card ──
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                glowColor = BlueAccent,
                surfaceColorOverride = colors.card,
                borderAlpha = 0.14f,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "حساب گوگل مورد نظر",
                        color = colors.ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!ui.verifiedGoogleEmail.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(TealAccent.copy(alpha = 0.12f))
                                .border(1.dp, TealAccent.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = TealAccent, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text("حساب تأییدشده توسط گوگل", color = colors.muted, fontSize = 11.sp)
                                Text(
                                    ui.verifiedGoogleEmail!!,
                                    color = colors.ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Text(
                        "ایمیل زیر فقط برای پیشنهاد حساب در صفحه رسمی گوگل استفاده می‌شود و هیچ‌گاه به‌عنوان مدرک احراز هویت پذیرفته نمی‌شود.",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = ui.emailInput,
                        onValueChange = controller::onEmailChanged,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("ایمیل گوگل (مثال: name@gmail.com)") },
                        singleLine = true,
                        isError = ui.emailError != null,
                        supportingText = ui.emailError?.let { msg -> { Text(msg) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                }
            }

            if (ui.loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = TealAccent)
                }
            }

            // ── Google Calendar card ──
            CalendarStatusCard(
                connection = ui.calendarConnection,
                errorText = ui.calendarError,
                busy = ui.actionInFlight,
                onConnect = {
                    scope.launch {
                        val url = controller.startOAuth(GoogleIntegrationProvider.CALENDAR)
                        if (url != null) openExternalAuthUrl(url)
                    }
                },
                onEnableWrite = { connId ->
                    scope.launch {
                        val url = controller.startWriteUpgrade(GoogleIntegrationProvider.CALENDAR, connId)
                        if (url != null) openExternalAuthUrl(url)
                    }
                },
                onSync = { connId ->
                    scope.launch { controller.syncProvider(GoogleIntegrationProvider.CALENDAR, connId) }
                },
                onDisconnect = { connId ->
                    pendingDisconnect = GoogleIntegrationProvider.CALENDAR to connId
                },
                onOpenDetails = onOpenGoogleCalendar,
            )

            // ── Gmail card ──
            GmailStatusCard(
                connection = ui.gmailConnection,
                errorText = ui.gmailError,
                busy = ui.actionInFlight,
                onConnect = {
                    scope.launch {
                        val url = controller.startOAuth(GoogleIntegrationProvider.GMAIL)
                        if (url != null) openExternalAuthUrl(url)
                    }
                },
                onEnableWrite = { connId ->
                    scope.launch {
                        val url = controller.startWriteUpgrade(GoogleIntegrationProvider.GMAIL, connId)
                        if (url != null) openExternalAuthUrl(url)
                    }
                },
                onSync = { connId ->
                    scope.launch { controller.syncProvider(GoogleIntegrationProvider.GMAIL, connId) }
                },
                onDisconnect = { connId ->
                    pendingDisconnect = GoogleIntegrationProvider.GMAIL to connId
                },
                onOpenDetails = onOpenGmail,
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CalendarStatusCard(
    connection: CalendarConnection?,
    errorText: String?,
    busy: Boolean,
    onConnect: () -> Unit,
    onEnableWrite: (String) -> Unit,
    onSync: (String) -> Unit,
    onDisconnect: (String) -> Unit,
    onOpenDetails: () -> Unit,
) {
    val colors = LocalAppColors.current
    val statusMeta = when (connection?.status) {
        CalendarConnectionStatus.CONNECTED -> "متصل" to TealAccent
        CalendarConnectionStatus.EXPIRED -> "منقضی‌شده" to GoldAccent
        CalendarConnectionStatus.REVOKED -> "قطع‌شده" to RedAccent
        CalendarConnectionStatus.ERROR -> "خطا" to RedAccent
        CalendarConnectionStatus.UNKNOWN -> "نامشخص" to OrangeAccent
        null -> "متصل نیست" to colors.muted
    }

    IntegrationServiceCard(
        icon = Icons.Default.CalendarMonth,
        accent = GoldAccent,
        title = "تقویم گوگل",
        subtitle = connection?.accountEmail ?: "مشاهده رویدادها و ایجاد رویداد با تأیید صریح شما",
        statusLabel = statusMeta.first,
        statusColor = statusMeta.second,
        errorText = errorText,
        capabilities = listOf(
            "خواندن تقویم" to (connection?.canRead == true),
            "نوشتن رویداد (با تأیید)" to (connection?.canWrite == true),
        ),
        syncInfo = connection?.let {
            "وضعیت همگام‌سازی: ${syncStatusFa(it.syncStatus)}" +
                (it.calendarId?.let { cid -> " · تقویم: $cid" } ?: "")
        },
        busy = busy,
        isConnected = connection?.status == CalendarConnectionStatus.CONNECTED,
        canWrite = connection?.canWrite == true,
        writeUpgradeLabel = "فعال‌سازی دسترسی نوشتن",
        onConnect = onConnect,
        onEnableWrite = connection?.let { c -> { onEnableWrite(c.id) } },
        onSync = connection?.takeIf { it.status == CalendarConnectionStatus.CONNECTED }?.let { c -> { onSync(c.id) } },
        onDisconnect = connection?.takeIf { it.status != CalendarConnectionStatus.REVOKED }?.let { c -> { onDisconnect(c.id) } },
        onOpenDetails = onOpenDetails,
        detailsLabel = "تنظیمات تقویم",
    )
}

@Composable
private fun GmailStatusCard(
    connection: GmailConnection?,
    errorText: String?,
    busy: Boolean,
    onConnect: () -> Unit,
    onEnableWrite: (String) -> Unit,
    onSync: (String) -> Unit,
    onDisconnect: (String) -> Unit,
    onOpenDetails: () -> Unit,
) {
    val colors = LocalAppColors.current
    val statusMeta = when (connection?.status) {
        GmailConnectionStatus.CONNECTED -> "متصل" to TealAccent
        GmailConnectionStatus.EXPIRED -> "منقضی‌شده" to GoldAccent
        GmailConnectionStatus.REVOKED -> "قطع‌شده" to RedAccent
        GmailConnectionStatus.ERROR -> "خطا" to RedAccent
        GmailConnectionStatus.UNKNOWN -> "نامشخص" to OrangeAccent
        null -> "متصل نیست" to colors.muted
    }

    IntegrationServiceCard(
        icon = Icons.Default.Email,
        accent = BlueAccent,
        title = "جیمیل",
        subtitle = connection?.accountEmail ?: "جستجو، خلاصه‌سازی و استخراج مهلت‌ها از ایمیل‌ها",
        statusLabel = statusMeta.first,
        statusColor = statusMeta.second,
        errorText = errorText,
        capabilities = listOf(
            "خواندن ایمیل" to (connection?.canRead == true),
            "تغییر برچسب (با تأیید)" to (connection?.canWrite == true),
            "ارسال ایمیل" to false,
        ),
        syncInfo = connection?.let {
            "وضعیت همگام‌سازی: ${syncStatusFa(it.syncStatus)}" +
                (it.lastSyncedAtIso?.let { ts -> " · آخرین همگام‌سازی: ${ts.take(16).replace('T', ' ')}" } ?: "")
        },
        busy = busy,
        isConnected = connection?.status == GmailConnectionStatus.CONNECTED,
        canWrite = connection?.canWrite == true,
        writeUpgradeLabel = "مجوز تغییر برچسب (gmail.modify)",
        onConnect = onConnect,
        onEnableWrite = connection?.let { c -> { onEnableWrite(c.id) } },
        onSync = connection?.takeIf { it.status == GmailConnectionStatus.CONNECTED }?.let { c -> { onSync(c.id) } },
        onDisconnect = connection?.takeIf { it.status != GmailConnectionStatus.REVOKED }?.let { c -> { onDisconnect(c.id) } },
        onOpenDetails = onOpenDetails,
        detailsLabel = "باز کردن جیمیل",
    )
}

@Composable
private fun IntegrationServiceCard(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    statusLabel: String,
    statusColor: Color,
    errorText: String?,
    capabilities: List<Pair<String, Boolean>>,
    syncInfo: String?,
    busy: Boolean,
    isConnected: Boolean,
    canWrite: Boolean,
    writeUpgradeLabel: String,
    onConnect: () -> Unit,
    onEnableWrite: (() -> Unit)?,
    onSync: (() -> Unit)?,
    onDisconnect: (() -> Unit)?,
    onOpenDetails: () -> Unit,
    detailsLabel: String,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        glowColor = accent,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.16f,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(accent, size = 46.dp, cornerRadius = 14.dp) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = colors.muted, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .clip(HamsafarShape.full)
                        .background(statusColor.copy(alpha = 0.15f))
                        .border(1.dp, statusColor.copy(alpha = 0.35f), HamsafarShape.full)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(statusLabel, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (syncInfo != null) {
                Text(syncInfo, color = colors.muted, fontSize = 12.sp)
            }

            // Effective capabilities (derived from actual granted scopes + write_enabled)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                capabilities.forEach { (label, active) ->
                    val chipColor = if (active) TealAccent else colors.muted
                    Box(
                        modifier = Modifier
                            .clip(HamsafarShape.full)
                            .background(chipColor.copy(alpha = if (active) 0.14f else 0.08f))
                            .border(1.dp, chipColor.copy(alpha = 0.28f), HamsafarShape.full)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (active) "✓ $label" else "— $label",
                            color = if (active) TealAccent else colors.muted,
                            fontSize = 11.sp,
                        )
                    }
                }
            }

            if (errorText != null) {
                Text(errorText, color = RedAccent, fontSize = 12.sp)
            }

            if (!isConnected) {
                GradientButton(
                    onClick = onConnect,
                    enabled = !busy,
                    height = 46.dp,
                ) {
                    Icon(Icons.Default.Link, null, tint = colors.buttonText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "اتصال امن به $title",
                        color = colors.buttonText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !busy,
                        onClick = onOpenDetails,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(detailsLabel, textAlign = TextAlign.Center)
                    }
                    if (onSync != null) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = onSync,
                        ) {
                            Icon(Icons.Default.Sync, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("همگام‌سازی")
                        }
                    }
                }
                if (!canWrite && onEnableWrite != null) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = onEnableWrite,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(writeUpgradeLabel)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(enabled = !busy, onClick = onConnect) {
                        Text("اتصال مجدد")
                    }
                    if (onDisconnect != null) {
                        TextButton(enabled = !busy, onClick = onDisconnect) {
                            Icon(Icons.Default.LinkOff, null, tint = RedAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("قطع اتصال", color = RedAccent)
                        }
                    }
                }
            }
        }
    }
}

internal fun syncStatusFa(status: String): String = when (status.lowercase()) {
    "running" -> "در حال اجرا"
    "idle" -> "آماده"
    "pending" -> "در صف"
    "completed", "synced" -> "تکمیل‌شده"
    "error", "failed" -> "خطا"
    "needs_full_sync" -> "نیازمند همگام‌سازی کامل"
    else -> status
}
