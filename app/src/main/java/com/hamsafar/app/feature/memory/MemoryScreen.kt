package com.hamsafar.app.feature.memory

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AuraLoadingIndicator
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.theme.LocalAppColors

@Composable
fun MemoryScreen(
    onBack: () -> Unit,
    memoryViewModel: MemoryViewModel
) {
    val c = LocalAppColors.current
    val state by memoryViewModel.uiState.collectAsState()
    var factDraft by remember { mutableStateOf("") }
    var preferenceKey by remember { mutableStateOf("") }
    var preferenceValue by remember { mutableStateOf("") }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var showHistoryConfirmation by remember { mutableStateOf(false) }

    if (showHistoryConfirmation) {
        AlertDialog(
            onDismissRequest = { showHistoryConfirmation = false },
            title = { Text("حذف تاریخچه گفتگوها؟") },
            text = { Text("تمام پیام‌ها و گفتگوهای ذخیره‌شده حذف می‌شوند. حافظه‌ها و ترجیحات شخصی باقی می‌مانند.") },
            confirmButton = {
                TextButton(onClick = {
                    showHistoryConfirmation = false
                    memoryViewModel.clearConversationHistory()
                }) { Text("حذف تاریخچه") }
            },
            dismissButton = {
                TextButton(onClick = { showHistoryConfirmation = false }) { Text("انصراف") }
            }
        )
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("حذف تمام حافظه‌ها؟") },
            text = { Text("تمام ترجیحات و یادداشت‌هایی که هم‌سفر از تو نگه داشته حذف می‌شوند. تاریخچه گفتگوها حذف نخواهد شد.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirmation = false
                    memoryViewModel.clearAllMemory()
                }) { Text("حذف همه") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmation = false }) { Text("انصراف") }
            }
        )
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.Outlined.ArrowBack, "بازگشت", onBack, tint = c.accent1)
                Column(Modifier.weight(1f)) {
                    Text("حافظه هم‌سفر", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("اطلاعاتی که با اجازه تو نگهداری می‌شود", color = c.muted, fontSize = 10.sp)
                }
                Icon(Icons.Outlined.Psychology, contentDescription = "حافظه شخصی", tint = c.accent1)
            }

            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                Text("حریم خصوصی", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "حافظه‌ها و متن گفتگوها روی همین گوشی ذخیره و با کلید Android Keystore رمزنگاری می‌شوند. هیچ حافظه‌ای برای شخصی‌سازی بدون اقدام یا تأیید تو فعال نمی‌شود. با حذف برنامه یا تعویض گوشی، ممکن است این اطلاعات قابل بازیابی نباشند.",
                    color = c.muted,
                    fontSize = 11.sp
                )
            }

            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                item {
                    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                        Text("افزودن چیزی برای به‌خاطر سپردن", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        OutlinedTextField(
                            value = factDraft,
                            onValueChange = { factDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("مثلاً: ترجیح می‌دهم کارهای مهم صبح انجام شوند") },
                            minLines = 2,
                            shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(Modifier.height(7.dp))
                        GradientButton(
                            "ذخیره در حافظه",
                            Modifier.fillMaxWidth(),
                            onClick = {
                                if (factDraft.isNotBlank()) {
                                    memoryViewModel.addFact(factDraft)
                                    factDraft = ""
                                }
                            }
                        )
                    }
                }

                item {
                    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                        Text("ترجیحات", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("برای نمونه، ساعت کاری یا شیوه یادآوری دلخواهت.", color = c.muted, fontSize = 10.sp)
                        OutlinedTextField(
                            value = preferenceKey,
                            onValueChange = { preferenceKey = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("عنوان ترجیح؛ مثلاً ساعت شروع روز") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = preferenceValue,
                            onValueChange = { preferenceValue = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("مقدار؛ مثلاً ۸ صبح") },
                            singleLine = true
                        )
                        Spacer(Modifier.height(6.dp))
                        GradientButton(
                            "ثبت ترجیح",
                            Modifier.fillMaxWidth(),
                            onClick = {
                                if (preferenceKey.isNotBlank() && preferenceValue.isNotBlank()) {
                                    memoryViewModel.addPreference(preferenceKey, preferenceValue)
                                    preferenceKey = ""
                                    preferenceValue = ""
                                }
                            }
                        )
                    }
                }

                if (state.preferences.isNotEmpty()) {
                    item { Text("ترجیحات ذخیره‌شده", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    items(state.preferences, key = { "pref-${it.key}" }) { preference ->
                        GlassCard(Modifier.fillMaxWidth(), padding = 11.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(preference.key, color = c.ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text(preference.value, color = c.muted, fontSize = 11.sp)
                                }
                                Switch(
                                    checked = preference.isEnabled,
                                    onCheckedChange = { memoryViewModel.setPreferenceActive(preference, it) }
                                )
                                IconButton(onClick = { memoryViewModel.removePreference(preference) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف ترجیح", tint = c.muted)
                                }
                            }
                        }
                    }
                }

                if (state.facts.isNotEmpty()) {
                    item { Text("حافظه‌های شخصی", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    items(state.facts, key = { "fact-${it.id}" }) { fact ->
                        GlassCard(Modifier.fillMaxWidth(), padding = 11.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(fact.value, color = c.ink, fontSize = 12.sp)
                                    Text(
                                        if (fact.source == "user") "ثبت‌شده توسط خودت" else "منبع: ${fact.source}",
                                        color = c.muted,
                                        fontSize = 9.sp
                                    )
                                }
                                Switch(
                                    checked = fact.isEnabled,
                                    onCheckedChange = { memoryViewModel.setFactActive(fact, it) }
                                )
                                IconButton(onClick = { memoryViewModel.removeFact(fact) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف حافظه", tint = c.muted)
                                }
                            }
                        }
                    }
                }

                if (state.isLoading) {
                    item { AuraLoadingIndicator("در حال خواندن حافظه رمزنگاری‌شده…", markSize = 30.dp) }
                }
                state.error?.let { error ->
                    item { Text(error, color = c.accent2, fontSize = 11.sp) }
                }
                state.notice?.let { notice ->
                    item { Text(notice, color = c.accent1, fontSize = 11.sp) }
                }
                if (!state.isLoading && state.preferences.isEmpty() && state.facts.isEmpty()) {
                    item {
                        GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                            Text("هنوز حافظه‌ای ثبت نشده است.", color = c.muted, fontSize = 11.sp)
                        }
                    }
                }
                item {
                    TextButton(
                        onClick = { showHistoryConfirmation = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("حذف تاریخچه گفتگوها", color = c.accent2)
                    }
                    TextButton(
                        onClick = { showClearConfirmation = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("حذف تمام حافظه‌های شخصی", color = c.accent2)
                    }
                }
            }
        }
    }
}
