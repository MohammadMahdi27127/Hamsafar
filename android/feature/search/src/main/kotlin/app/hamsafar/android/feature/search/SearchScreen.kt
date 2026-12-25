package app.hamsafar.android.feature.search

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarChip
import app.hamsafar.android.core.designsystem.HamsafarDivider
import app.hamsafar.android.core.designsystem.HamsafarEmptyState
import app.hamsafar.android.core.designsystem.HamsafarErrorState
import app.hamsafar.android.core.designsystem.HamsafarLoading
import app.hamsafar.android.core.designsystem.HamsafarOutlinedButton
import app.hamsafar.android.core.designsystem.HamsafarPageHeader
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarScreenBackground
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSearchField
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    controller: SearchController,
    onBack: () -> Unit,
    deepEnabled: Boolean = false,
    onOpenUrl: (String) -> Unit = {},
) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var domainInput by remember { mutableStateOf("") }
    var exactMatch by remember { mutableStateOf(false) }

    fun openSafely(url: String) {
        if (!SafeLinks.isAllowedExternalUrl(url)) return
        onOpenUrl(url)
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    HamsafarScreenBackground {
        HamsafarScrollableContent {
            HamsafarPageHeader(
                title = "جستجو و تحقیق",
                subtitle = "پاسخ مستند با منبع و ارجاع قابل بررسی",
            )
            HamsafarSearchField(
                value = controller.query,
                onValueChange = { controller.updateQuery(it) },
                placeholder = "پرسش خود را بنویسید…",
                onClear = { controller.updateQuery("") },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchMode.entries.forEach { entry ->
                    HamsafarChip(
                        text = entry.label,
                        selected = controller.mode == entry,
                        enabled = entry != SearchMode.DEEP || deepEnabled,
                        onClick = { controller.updateMode(entry) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (controller.mode == SearchMode.TARGETED) {
                HamsafarCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("محدودیت منبع", fontWeight = FontWeight.SemiBold)
                        HamsafarSearchField(
                            value = domainInput,
                            onValueChange = { domainInput = it },
                            placeholder = "مثلاً digikala.com (با کاما جدا کنید)",
                            onClear = { domainInput = "" },
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("تطابق دقیق مدل/نسخه", modifier = Modifier.weight(1f))
                            Switch(checked = exactMatch, onCheckedChange = { exactMatch = it })
                        }
                        Text(
                            "جستجو فقط در دامنه‌های تعیین‌شده انجام می‌شود و به سایت‌های دیگر گسترش نمی‌یابد.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            HamsafarPrimaryButton(
                onClick = {
                    val domains = domainInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    controller.updateConstraints(
                        SearchConstraintsUi(allowedDomains = domains, exactMatch = exactMatch),
                    )
                    scope.launch { controller.submit() }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("جستجو") }
            Spacer(Modifier.height(4.dp))

            when (val s = state) {
                is SearchUiState.Idle -> HamsafarEmptyState(
                    icon = Icons.Default.Search,
                    title = "آماده جستجو",
                    message = "پرسش خود را بنویسید تا پاسخ همراه با منابع و ارجاعات نمایش داده شود.",
                )
                is SearchUiState.ValidationError -> HamsafarErrorState(message = s.message, onRetry = null)
                is SearchUiState.Submitting -> HamsafarLoading("در حال ارسال درخواست…")
                is SearchUiState.Queued -> HamsafarLoading("درخواست در صف پردازش است…")
                is SearchUiState.Reconnecting -> HamsafarLoading("در حال اتصال مجدد به جریان پیشرفت…")
                is SearchUiState.Running -> {
                    HamsafarLoading("در حال پردازش و بررسی منابع…")
                    HamsafarCard {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            s.progress.takeLast(6).forEach { item ->
                                Text("• ${SearchStateMachine.stageLabel(item.stage)}")
                            }
                        }
                    }
                    HamsafarOutlinedButton(onClick = { scope.launch { controller.cancel() } }) { Text("لغو") }
                }
                is SearchUiState.Completed -> ResultView(s.result, ::openSafely)
                is SearchUiState.PartialResult -> {
                    HamsafarCard {
                        Text(
                            "نتیجه جزئی: برخی مراحل به محدودیت منبع یا زمان رسید.",
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    ResultView(s.result, ::openSafely)
                    HamsafarOutlinedButton(onClick = { scope.launch { controller.reconnect() } }) { Text("اتصال مجدد") }
                }
                is SearchUiState.Failed -> HamsafarErrorState(
                    message = s.message,
                    onRetry = if (s.retryable) ({ scope.launch { controller.submit() } }) else null,
                )
                is SearchUiState.Cancelled -> HamsafarEmptyState(
                    icon = Icons.Default.Search,
                    title = "جستجو لغو شد", message = "هیچ کاری ادامه پیدا نخواهد کرد.",
                )
                is SearchUiState.Offline -> HamsafarErrorState(
                    message = s.message, onRetry = { scope.launch { controller.reconnect() } },
                )
            }

            Spacer(Modifier.height(12.dp))
            HamsafarOutlinedButton(onClick = onBack) { Text("بازگشت") }
        }
    }
}

@Composable
private fun ResultView(result: SearchResultUi, onOpenUrl: (String) -> Unit) {
    HamsafarCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("پاسخ", fontWeight = FontWeight.Bold)
            Text(result.answer.ifEmpty { "پاسخ مستندی یافت نشد." })
            if (result.observedAt.isNotEmpty()) {
                Text("زمان مشاهده: ${result.observedAt}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (result.warnings.isNotEmpty()) {
        HamsafarCard {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("هشدارها", fontWeight = FontWeight.SemiBold)
                result.warnings.forEach { w -> Text("• ${w.message}") }
            }
        }
    }
    if (result.citations.isNotEmpty()) {
        HamsafarCard {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ارجاعات", fontWeight = FontWeight.SemiBold)
                result.citations.forEach { c ->
                    HamsafarDivider()
                    Text("[${c.citationId}] ${c.title} (${c.domain})")
                    Text(c.sourceUrl, style = MaterialTheme.typography.bodySmall)
                    HamsafarOutlinedButton(onClick = { onOpenUrl(c.sourceUrl) }) { Text("باز کردن منبع") }
                }
            }
        }
    }
    if (result.sources.isNotEmpty()) {
        HamsafarCard {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("منابع", fontWeight = FontWeight.SemiBold)
                result.sources.forEach { s -> Text("• ${s.title} — ${s.domain}") }
            }
        }
    }
}
