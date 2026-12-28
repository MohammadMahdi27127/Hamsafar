package app.hamsafar.android.feature.sms

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SmsFailed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarDivider
import app.hamsafar.android.core.designsystem.HamsafarEmptyState
import app.hamsafar.android.core.designsystem.HamsafarLoading
import app.hamsafar.android.core.designsystem.HamsafarOutlinedButton
import app.hamsafar.android.core.designsystem.HamsafarPageHeader
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarScreenBackground
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import kotlinx.serialization.json.jsonObject

/**
 * SMS monitoring dashboard (Section 16.1). Reads sanitized records only and
 * renders the complete state set: no/denied permission, loading, empty, data.
 * It never displays a raw SMS body — matches carry a masked sender only.
 */
@Composable
fun SmsDashboardScreen(
    controller: SmsMonitoringController,
    onRequestPermission: () -> Unit,
    onOpenRule: (String) -> Unit,
    onOpenChat: () -> Unit,
    onBack: () -> Unit,
    calendarConnected: Boolean? = null,
) {
    val context = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    var smsGranted by remember { mutableStateOf(SmsPermissions.hasMonitoringPermission(context)) }
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 || SmsPermissions.hasNotificationsPermission(context),
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val hadSms = smsGranted
        val hadNotifications = notificationsGranted
        smsGranted = SmsPermissions.hasMonitoringPermission(context)
        notificationsGranted = Build.VERSION.SDK_INT < 33 || SmsPermissions.hasNotificationsPermission(context)
        if (!hadNotifications && notificationsGranted) controller.scheduleRecovery()
        if (smsGranted != hadSms) refreshKey++
    }

    // If the user grants notification permission from system settings, resume
    // should recover RETRY_PENDING/SUPPRESSED deliveries immediately.
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner, controller) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowSms = SmsPermissions.hasMonitoringPermission(context)
                val nowNotifications = Build.VERSION.SDK_INT < 33 ||
                    SmsPermissions.hasNotificationsPermission(context)
                val smsChanged = nowSms != smsGranted
                val notificationBecameGranted = !notificationsGranted && nowNotifications
                smsGranted = nowSms
                notificationsGranted = nowNotifications
                if (notificationBecameGranted) controller.scheduleRecovery()
                if (smsChanged) refreshKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var monitoringEnabled by remember { mutableStateOf(controller.isMonitoringEnabled()) }

    val state by produceState<SmsDashboardState>(SmsDashboardState.Loading, refreshKey, smsGranted) {
        value = if (!smsGranted) {
            SmsDashboardState.PermissionRequired
        } else {
            runCatching {
                SmsDashboardState.Content(
                    rules = controller.rules(),
                    matches = controller.recentMatches(20),
                    proposals = controller.pendingProposals(),
                )
            }.getOrElse { SmsDashboardState.Error }
        }
    }

    HamsafarScreenBackground {
        HamsafarScrollableContent {
            HamsafarPageHeader(
                title = "رصد پیامک",
                subtitle = "پردازش کاملاً روی همین دستگاه انجام می‌شود",
            )
            Spacer(Modifier.height(8.dp))

            when (val s = state) {
                SmsDashboardState.Loading -> HamsafarLoading("در حال بارگذاری وضعیت رصد...")

                SmsDashboardState.PermissionRequired -> PermissionCard(
                    smsGranted = false,
                    notificationsGranted = notificationsGranted,
                    onGrantSms = {
                        permissionLauncher.launch(SmsPermissions.requiredPermissions())
                    },
                    onGrantNotifications = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    },
                    onOpenAppSettings = onRequestPermission,
                )

                SmsDashboardState.Error -> HamsafarEmptyState(
                    icon = Icons.Filled.SmsFailed,
                    title = "خطا در بارگذاری",
                    message = "اطلاعات محلی خوانده نشد. دوباره تلاش کنید.",
                    actionText = "تلاش مجدد",
                    onAction = { refreshKey++ },
                )

                is SmsDashboardState.Content -> Content(
                    rules = s.rules,
                    matches = s.matches,
                    proposals = s.proposals,
                    notificationsGranted = notificationsGranted,
                    calendarConnected = calendarConnected,
                    monitoringEnabled = monitoringEnabled,
                    onMonitoringChanged = { monitoringEnabled = it; controller.setMonitoringEnabled(it) },
                    onOpenRule = onOpenRule,
                    onOpenChat = onOpenChat,
                    onRefresh = { refreshKey++ },
                )
            }

            Spacer(Modifier.height(12.dp))
            HamsafarOutlinedButton(onClick = onBack) { Text("بازگشت") }
        }
    }
}

@Composable
private fun PermissionCard(
    smsGranted: Boolean,
    notificationsGranted: Boolean,
    onGrantSms: () -> Unit,
    onGrantNotifications: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    HamsafarCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sms, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(8.dp))
                Text("اجازهٔ دسترسی به پیامک لازم است", fontWeight = FontWeight.SemiBold)
            }
            Text(
                "برای رصد پیامک، همسفر به مجوز دریافت پیامک نیاز دارد. هیچ محتوای پیامکی از دستگاه خارج نمی‌شود.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!smsGranted) {
                HamsafarPrimaryButton(onClick = onGrantSms) { Text("اعطای مجوز پیامک") }
                HamsafarOutlinedButton(onClick = onOpenAppSettings) { Text("تنظیمات اپ") }
            }
            HamsafarDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    if (notificationsGranted) "مجوز اعلان: فعال" else "مجوز اعلان: غیرفعال",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!notificationsGranted) {
                HamsafarOutlinedButton(onClick = onGrantNotifications) { Text("اعطای مجوز اعلان") }
            }
        }
    }
}

@Composable
private fun Content(
    rules: List<SmsRuleRecord>,
    matches: List<SmsMatchRecord>,
    proposals: List<SmsPendingProposalRecord>,
    notificationsGranted: Boolean,
    calendarConnected: Boolean?,
    monitoringEnabled: Boolean,
    onMonitoringChanged: (Boolean) -> Unit,
    onOpenRule: (String) -> Unit,
    onOpenChat: () -> Unit,
    onRefresh: () -> Unit,
) {
    val active = rules.count { it.status == SmsRuleStatus.active.name }
    val paused = rules.count { it.status == SmsRuleStatus.paused.name }
    val proposed = rules.count { it.status == SmsRuleStatus.proposed.name }

    // -- monitoring / privacy status -------------------------------------------
    HamsafarCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusLine("وضعیت رصد", if (active > 0) "فعال ($active قاعده)" else "بدون قاعدهٔ فعال")
            StatusLine("قواعد پیشنهادی در انتظار تأیید", proposed.toString())
            StatusLine("قواعد متوقف‌شده", paused.toString())
            StatusLine("مجوز اعلان", if (notificationsGranted) "فعال" else "غیرفعال")
            StatusLine(
                "حریم خصوصی",
                "متن پیامک فقط روی دستگاه؛ بدون ارسال به سرور",
            )
            StatusLine(
                "اتصال تقویم",
                when (calendarConnected) {
                    true -> "متصل"
                    false -> "متصل نیست"
                    null -> "نامشخص (بدون بک‌اند) — از صفحهٔ تقویم تنظیم کنید"
                },
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    HamsafarSectionHeader(title = "قواعد", count = rules.size, action = onRefresh, actionText = "به‌روزرسانی")
    if (rules.isEmpty()) {
        HamsafarCard {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("هنوز قاعده‌ای ساخته نشده است.", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "از چت با دستیار بخواهید مثلاً «پیامک‌های تخفیف اسنپ را گزارش کن» تا قاعده ساخته و پس از تأیید شما فعال شود.",
                    style = MaterialTheme.typography.bodySmall,
                )
                HamsafarPrimaryButton(onClick = onOpenChat) { Text("ساخت قاعده در چت") }
            }
        }
    } else {
        rules.forEach { rule ->
            RuleSummaryCard(rule = rule, onClick = { onOpenRule(rule.ruleId) })
            Spacer(Modifier.height(8.dp))
        }
    }

    Spacer(Modifier.height(8.dp))
    HamsafarSectionHeader(title = "تطبیق‌های اخیر", count = matches.size)
    if (matches.isEmpty()) {
        Text("تطبیقی ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
    } else {
        matches.forEach { match ->
            MatchSummaryCard(match = match)
            Spacer(Modifier.height(8.dp))
        }
    }

    Spacer(Modifier.height(8.dp))
    HamsafarSectionHeader(title = "پیشنهادهای پلنر در انتظار تأیید", count = proposals.size)
    if (proposals.isEmpty()) {
        Text("پیشنهاد در انتظاری وجود ندارد.", style = MaterialTheme.typography.bodySmall)
    } else {
        proposals.forEach { proposal ->
            HamsafarCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(proposal.summary, fontWeight = FontWeight.SemiBold)
                    Text("وضعیت: ${proposal.status}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "تأیید و ساخت یادآور در پلنر انجام می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RuleSummaryCard(rule: SmsRuleRecord, onClick: () -> Unit) {
    val spec = remember(rule.specJson) { SmsRuleCodec.decodeOrNull(rule.specJson) }
    HamsafarCard(onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(rule.name, fontWeight = FontWeight.SemiBold)
                Text(rule.status, style = MaterialTheme.typography.bodySmall)
            }
            spec?.let {
                Text(
                    "فرستنده: ${it.senderCondition.alias ?: it.senderCondition.value} · شرط‌ها: ${it.contentConditions.size}",
                    style = MaterialTheme.typography.bodySmall,
                )
            } ?: Text("مشخصات قاعده نامعتبر است.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MatchSummaryCard(match: SmsMatchRecord) {
    HamsafarCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("فرستنده: ${match.senderLabel}", fontWeight = FontWeight.SemiBold)
            }
            Text(
                "اطمینان: ${(match.confidenceScore * 100).toInt()}٪ (${match.confidenceBucket})",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(extractionSummary(match.extractionJson), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

/** Sanitized, human-readable digest of a match's extraction JSON (no raw body). */
private fun extractionSummary(extractionJson: String): String = runCatching {
    val obj = kotlinx.serialization.json.Json.parseToJsonElement(extractionJson).jsonObject
    val parts = buildList {
        obj["intent"]?.let { if (it !is kotlinx.serialization.json.JsonNull) add("نوع: ${it.toString().trim('"')}") }
        obj["discountPercent"]?.let { if (it !is kotlinx.serialization.json.JsonNull) add("تخفیف: ${it}٪") }
        obj["amount"]?.let { if (it !is kotlinx.serialization.json.JsonNull) add("مبلغ: ${it}") }
        obj["promoCode"]?.let { if (it !is kotlinx.serialization.json.JsonNull) add("کد: ${it.toString().trim('"')}") }
    }
    if (parts.isEmpty()) "اطلاعات استخراج‌شده‌ای ثبت نشد." else parts.joinToString(" · ")
}.getOrElse { "اطلاعات استخراج‌شده در دسترس نیست." }

private sealed interface SmsDashboardState {
    data object Loading : SmsDashboardState
    data object PermissionRequired : SmsDashboardState
    data object Error : SmsDashboardState
    data class Content(
        val rules: List<SmsRuleRecord>,
        val matches: List<SmsMatchRecord>,
        val proposals: List<SmsPendingProposalRecord>,
    ) : SmsDashboardState
}
