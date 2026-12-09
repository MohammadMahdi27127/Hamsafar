package com.hamsafar.app.feature.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.domain.plugins.PluginConnectionStatus
import com.hamsafar.app.theme.LocalAppColors

@Composable
fun PluginsScreen(
    pluginsViewModel: PluginsViewModel,
    onMenu: () -> Unit,
    baleStatus: PluginConnectionStatus,
    baleProfilesSupported: Boolean,
    baleProfilesChecked: Boolean,
    onConnectBale: () -> Unit,
    onDisconnectBale: () -> Unit,
    onDeleteLocalData: () -> Unit
) {
    val c = LocalAppColors.current
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showDeleteDataDialog by remember { mutableStateOf(false) }
    var comingSoonService by remember { mutableStateOf<String?>(null) }
    val items = pluginsViewModel.items
    // Mock catalogue is supplied by PluginsViewModel; only Bale has a live connector.

    if (comingSoonService != null) {
        AlertDialog(
            onDismissRequest = { comingSoonService = null },
            title = { Text("اتصال ${comingSoonService}") },
            text = { Text("رابط و نشست این سرویس در نسخه‌های بعدی اضافه می‌شود. در حال حاضر فقط اتصال بله فعال است.") },
            confirmButton = {
                TextButton(onClick = { comingSoonService = null }) { Text("متوجه شدم") }
            }
        )
    }

    if (showDeleteDataDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDataDialog = false },
            title = { Text("حذف داده‌های افزونه‌ها؟") },
            text = { Text("نشست محلی بله، فهرست گفتگوهای مجاز و پیام‌های واردشده از بله از حافظه هم‌سفر حذف می‌شوند. این عملیات قابل بازگشت نیست.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDataDialog = false
                    onDeleteLocalData()
                }) { Text("حذف داده‌ها", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDataDialog = false }) { Text("انصراف") }
            }
        )
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text("قطع اتصال بله؟") },
            text = { Text("نشست محلی WebView و اطلاعات وضعیت اتصال هم‌سفر پاک می‌شوند. این کار لزوماً خروج از نشست‌های دیگر بله را انجام نمی‌دهد.") },
            confirmButton = {
                TextButton(onClick = {
                    showDisconnectDialog = false
                    onDisconnectBale()
                }) { Text("قطع اتصال", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) { Text("انصراف") }
            }
        )
    }

    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
            StaggeredEntrance(0, Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(Icons.Outlined.Menu, "باز کردن منو", onMenu, tint = c.accent1)
                    Column(Modifier.weight(1f)) {
                        Text("افزونه‌ها", color = c.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("اتصال محلی و مستقل سرویس‌ها", color = c.muted, fontSize = 11.sp)
                    }
                    SoftChip(if (baleStatus == PluginConnectionStatus.USER_ACKNOWLEDGED) "۱ متصل" else "۰ متصل")
                }
            }
            Spacer(Modifier.size(10.dp))
            StaggeredEntrance(1, Modifier.fillMaxWidth()) {
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Text("اتصال بله", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "برای آزمایش اتصال، وارد محیط تمام‌صفحه بله شو. هر گفتگویی را که باز کنی، هم‌سفر آن را خودکار شناسایی و به فهرست مجاز محلی اضافه می‌کند؛ برای لغو مجوز از پنل گفتگوها استفاده کن. نصب بودن اپ بله روی گوشی لازم نیست.",
                        color = c.muted,
                        fontSize = 11.sp
                    )
                }
            }
            Spacer(Modifier.size(9.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    StaggeredEntrance(index + 2, Modifier.fillMaxWidth()) {
                    GlassCard(
                        Modifier.fillMaxWidth(),
                        padding = 11.dp,
                        onClick = if (item.id == "bale") onConnectBale else null
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(
                                icon = item.icon,
                                first = item.first,
                                second = item.second,
                                size = 43.dp,
                                contentDescription = item.name
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.name, color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                val statusText = if (item.id == "bale") {
                                    when {
                                        !baleProfilesChecked -> "سازگاری WebView هنگام شروع اتصال بررسی می‌شود"
                                        !baleProfilesSupported -> "پروفایل ایزوله WebView پشتیبانی نمی‌شود"
                                        else -> when (baleStatus) {
                                            PluginConnectionStatus.DISCONNECTED -> "آماده اتصال"
                                            PluginConnectionStatus.LOGIN_PENDING -> "پس از ورود، گفتگوها به‌صورت خودکار شناسایی می‌شوند"
                                            PluginConnectionStatus.USER_ACKNOWLEDGED -> "نشست محلی آماده؛ گفتگوها به‌صورت خودکار شناسایی می‌شوند"
                                        }
                                    }
                                } else "${item.category} • در صف توسعه"
                                Text(statusText, color = c.muted, fontSize = 10.sp)
                            }
                            if (item.id == "bale") {
                                Column(horizontalAlignment = Alignment.End) {
                                    TextButton(onClick = onConnectBale) {
                                        Text(
                                            when {
                                                !baleProfilesChecked -> "اتصال"
                                                !baleProfilesSupported -> "بررسی مجدد"
                                                else -> when (baleStatus) {
                                                    PluginConnectionStatus.DISCONNECTED -> "اتصال"
                                                    PluginConnectionStatus.LOGIN_PENDING -> "ادامه"
                                                    PluginConnectionStatus.USER_ACKNOWLEDGED -> "باز کردن"
                                                }
                                            }
                                        )
                                    }
                                    if (baleStatus != PluginConnectionStatus.DISCONNECTED) {
                                        TextButton(onClick = { showDisconnectDialog = true }) {
                                            Text("قطع", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                                        }
                                    }
                                }
                            } else {
                                TextButton(onClick = { comingSoonService = item.name }) { Text("اتصال", fontSize = 11.sp) }
                            }
                        }
                    }
                    }
                }
                item {
                    StaggeredEntrance(items.size + 2, Modifier.fillMaxWidth()) {
                    GlassCard(Modifier.fillMaxWidth().padding(top = 5.dp), padding = 13.dp, glow = c.accent2) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(Icons.Outlined.Security, contentDescription = "حریم خصوصی", size = 42.dp)
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("حریم خصوصی", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("مدیریت و حذف داده‌های محلی پیام‌رسان‌ها", color = c.muted, fontSize = 10.sp)
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = { showDeleteDataDialog = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("حذف داده‌ها", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        }
                    }
                    }
                }
            }
        }
    }
}
