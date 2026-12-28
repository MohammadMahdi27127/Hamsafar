package app.hamsafar.android.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarLoading
import app.hamsafar.android.core.designsystem.HamsafarOutlinedButton
import app.hamsafar.android.core.designsystem.HamsafarPageHeader
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarScreenBackground
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import kotlinx.coroutines.launch

/**
 * Rule details + lifecycle (Section 16.2/16.3) and sanitized match details with
 * feedback + proposal creation (Section 16.4). Raw SMS is never shown.
 */
@Composable
fun SmsRuleDetailsScreen(
    controller: SmsMonitoringController,
    ruleId: String,
    onBack: () -> Unit,
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val state by produceState<RuleDetailsState>(RuleDetailsState.Loading, ruleId, refreshKey) {
        val rule = controller.rules().firstOrNull { it.ruleId == ruleId }
        value = if (rule == null) {
            RuleDetailsState.Missing
        } else {
            RuleDetailsState.Content(
                rule = rule,
                spec = SmsRuleCodec.decodeOrNull(rule.specJson),
                matches = controller.matchesForRule(ruleId, 20),
                executions = controller.executionsForRule(ruleId, 20),
                lastExecution = controller.lastExecution(ruleId),
            )
        }
    }

    HamsafarScreenBackground {
        HamsafarScrollableContent {
            HamsafarPageHeader(title = "جزئیات قاعده", subtitle = ruleId)

            when (val s = state) {
                RuleDetailsState.Loading -> HamsafarLoading("در حال بارگذاری قاعده...")

                RuleDetailsState.Missing -> Text("این قاعده یافت نشد.")

                is RuleDetailsState.Content -> {
                    val rule = s.rule
                    // -- summary -------------------------------------------------
                    HamsafarCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(rule.name, fontWeight = FontWeight.SemiBold)
                            KeyValue("وضعیت", rule.status)
                            KeyValue("نسخه", rule.version.toString())
                            KeyValue("تعداد تطبیق", s.matches.size.toString())
                            KeyValue("ساخته‌شده", epochToText(rule.createdAtEpochMs))
                            rule.approvedAtEpochMs?.let { KeyValue("تأیید‌شده", epochToText(it)) }
                            KeyValue(
                                "آخرین اجرا",
                                s.lastExecution?.let { "${it.outcome} · ${epochToText(it.completedAtEpochMs ?: it.startedAtEpochMs)}" }
                                    ?: "بدون سابقه",
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // -- specification -------------------------------------------
                    HamsafarSectionHeader(title = "مشخصات قاعده")
                    val spec = s.spec
                    HamsafarCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (spec == null) {
                                Text("مشخصات این قاعده قابل خواندن نیست.")
                            } else {
                                KeyValue("فرستنده", spec.senderCondition.alias ?: spec.senderCondition.value)
                                KeyValue("تعداد شرط‌ها", spec.contentConditions.size.toString())
                                spec.contentConditions.forEach { KeyValue("شرط", describeCondition(it)) }
                                spec.schedule?.let {
                                    KeyValue("پنجره‌های فعال", it.activeWindows.size.toString())
                                    it.quietHours?.let { q ->
                                        KeyValue("ساعات سکوت", "${minutesToText(q.startMinutesOfDay)} - ${minutesToText(q.endMinutesOfDay)}")
                                    }
                                }
                                spec.actions.forEach { KeyValue("اقدام", describeAction(it)) }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // -- lifecycle actions ---------------------------------------
                    HamsafarSectionHeader(title = "مدیریت")
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (rule.status) {
                            SmsRuleStatus.proposed.name -> {
                                HamsafarPrimaryButton(onClick = {
                                    scope.launch { controller.approveRule(ruleId); refreshKey++ }
                                }) { Text("تأیید قاعده") }
                                DeleteRuleButton(scope, { controller.deleteRule(ruleId) }) { refreshKey++ }
                            }
                            SmsRuleStatus.approved.name -> {
                                HamsafarPrimaryButton(onClick = {
                                    scope.launch { controller.activateRule(ruleId); refreshKey++ }
                                }) { Text("فعال‌سازی رصد") }
                                HamsafarOutlinedButton(onClick = {
                                    scope.launch { controller.pauseRule(ruleId); refreshKey++ }
                                }) { Text("توقف") }
                                DeleteRuleButton(scope, { controller.deleteRule(ruleId) }) { refreshKey++ }
                            }
                            SmsRuleStatus.active.name -> {
                                HamsafarOutlinedButton(onClick = {
                                    scope.launch { controller.pauseRule(ruleId); refreshKey++ }
                                }) { Text("توقف") }
                                DeleteRuleButton(scope, { controller.deleteRule(ruleId) }) { refreshKey++ }
                            }
                            SmsRuleStatus.paused.name -> {
                                HamsafarPrimaryButton(onClick = {
                                    scope.launch { controller.resumeRule(ruleId); refreshKey++ }
                                }) { Text("ادامهٔ رصد") }
                                DeleteRuleButton(scope, { controller.deleteRule(ruleId) }) { refreshKey++ }
                            }
                            SmsRuleStatus.failed.name -> {
                                HamsafarPrimaryButton(onClick = {
                                    scope.launch { controller.resumeRule(ruleId); refreshKey++ }
                                }) { Text("تلاش مجدد") }
                                DeleteRuleButton(scope, { controller.deleteRule(ruleId) }) { refreshKey++ }
                            }
                            SmsRuleStatus.deleted.name -> Text("این قاعده حذف شده است.", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "تغییرات قاعده بلافاصله با سرور همگام‌سازی می‌شود؛ در صورت نبود اتصال، در اولین فرصت تکمیل می‌گردد.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    // -- matches + feedback --------------------------------------
                    HamsafarSectionHeader(title = "تطبیق‌ها", count = s.matches.size)
                    if (s.matches.isEmpty()) {
                        Text("تطبیقی برای این قاعده ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        s.matches.forEach { match ->
                            HamsafarCard {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    KeyValue("فرستنده", match.senderLabel)
                                    KeyValue("اطمینان", "${(match.confidenceScore * 100).toInt()}٪ (${match.confidenceBucket})")
                                    KeyValue("زمان", epochToText(match.matchedAtEpochMs))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        HamsafarOutlinedButton(
                                            onClick = { scope.launch { controller.submitFeedback(match.matchId, "useful", null); refreshKey++ } },
                                            modifier = Modifier.weight(1f),
                                        ) { Text("مفید بود") }
                                        HamsafarOutlinedButton(
                                            onClick = { scope.launch { controller.submitFeedback(match.matchId, "not_relevant", null); refreshKey++ } },
                                            modifier = Modifier.weight(1f),
                                        ) { Text("مرتبط نبود") }
                                    }
                                    KeyValue(
                                        "بازخورد",
                                        match.feedbackUseful?.let { if (it) "مفید" else "مرتبط نبود" } ?: "ثبت نشده",
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    // -- execution history ---------------------------------------
                    if (s.executions.isNotEmpty()) {
                        HamsafarSectionHeader(title = "سابقهٔ اجرا", count = s.executions.size)
                        s.executions.take(10).forEach { exec ->
                            Text(
                                "${exec.outcome} · ${epochToText(exec.completedAtEpochMs ?: exec.startedAtEpochMs)}" +
                                    (exec.errorCode?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    // -- privacy --------------------------------------------------
                    HamsafarSectionHeader(title = "حریم خصوصی")
                    HamsafarCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "متن پیامک‌ها فقط روی این دستگاه نگه‌داری می‌شود و پس از پایان دورهٔ نگه‌داری پاک می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            HamsafarOutlinedButton(onClick = {
                                scope.launch { controller.purgeRawBodies(); refreshKey++ }
                            }) { Text("پاک‌کردن متن پیامک‌های ذخیره‌شده") }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HamsafarOutlinedButton(onClick = onBack) { Text("بازگشت") }
        }
    }
}

@Composable
private fun DeleteRuleButton(
    scope: kotlinx.coroutines.CoroutineScope,
    onDelete: suspend () -> Unit,
    onDone: () -> Unit,
) {
    HamsafarOutlinedButton(onClick = { scope.launch { onDelete(); onDone() } }) { Text("حذف قاعده") }
}

@Composable
private fun KeyValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

private fun describeCondition(condition: SmsContentCondition): String = when (condition) {
    is SmsContentCondition.Keyword -> "کلیدواژه: ${condition.value}"
    is SmsContentCondition.SemanticIntent -> "نوع: ${condition.intentType.name} (≥${condition.confidenceThreshold})"
    is SmsContentCondition.MinimumDiscount -> "حداقل تخفیف: ${condition.percent}٪"
    is SmsContentCondition.MaximumDiscount -> "حداکثر تخفیف: ${condition.percent}٪"
    is SmsContentCondition.ExpirationWindow -> "انقضا: ${condition.days} روز"
    is SmsContentCondition.CurrencyThreshold -> "مبلغ: ${condition.comparator.name} ${condition.amount}"
    is SmsContentCondition.ContainsUrl -> if (condition.expected) "شامل لینک" else "بدون لینک"
    is SmsContentCondition.ContainsPromoCode -> if (condition.expected) "شامل کد تخفیف" else "بدون کد تخفیف"
}

private fun describeAction(action: SmsAction): String = when (action) {
    is SmsAction.NotifyUser -> "اعلان (${action.channelId})"
    is SmsAction.CreatePlannerProposal -> "پیشنهاد پلنر: ${action.proposalSummary}"
    is SmsAction.CreateReminder -> "یادآور: ${action.title}"
}

private fun epochToText(epochMs: Long): String =
    java.time.Instant.ofEpochMilli(epochMs)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

private fun minutesToText(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)

private sealed interface RuleDetailsState {
    data object Loading : RuleDetailsState
    data object Missing : RuleDetailsState
    data class Content(
        val rule: SmsRuleRecord,
        val spec: SmsRuleSpec?,
        val matches: List<SmsMatchRecord>,
        val executions: List<SmsRuleExecutionRecord>,
        val lastExecution: SmsRuleExecutionRecord?,
    ) : RuleDetailsState
}
