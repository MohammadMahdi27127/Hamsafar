package app.hamsafar.android.feature.settings

import app.hamsafar.android.core.designsystem.HamsafarScaffold
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarText
import app.hamsafar.android.core.designsystem.HamsafarTextField
import app.hamsafar.android.core.designsystem.HamsafarEmptyState
import app.hamsafar.android.core.designsystem.TopAppBarAction
import app.hamsafar.android.core.designsystem.HamsafarSpacing
import app.hamsafar.android.core.designsystem.HamsafarDivider
import app.hamsafar.android.core.designsystem.HamsafarPageHeader
import app.hamsafar.android.core.designsystem.HamsafarSwitch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Settings screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit
) {
    var darkTheme by remember { mutableStateOf(true) }
    var notificationsEnabled by remember { mutableStateOf(true) }
    var autoSync by remember { mutableStateOf(true) }
    var language by remember { mutableStateOf("فارسی") }
    var storageUsed by remember { mutableStateOf("۲.۳ گیگابایت از ۵ گیگابایت") }

    HamsafarScaffold(
        title = "تنظیمات",
        leadingIcon = Icons.Default.ArrowBack,
        onLeadingClick = onBack
    ) { innerPadding ->
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            HamsafarScrollableContent(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    end = 16.dp,
                    bottom = 16.dp
                )
            ) {
                // Profile section
                ProfileSection()

                app.hamsafar.android.core.designsystem.HamsafarDivider()

                // Appearance
                AppearanceSection(
                    darkTheme = darkTheme,
                    onDarkThemeChange = { darkTheme = it },
                    language = language,
                    onLanguageChange = { language = it }
                )

                app.hamsafar.android.core.designsystem.HamsafarDivider()

                // Notifications
                NotificationsSection(
                    notificationsEnabled = notificationsEnabled,
                    onNotificationsChange = { notificationsEnabled = it },
                    autoSync = autoSync,
                    onAutoSyncChange = { autoSync = it }
                )

                app.hamsafar.android.core.designsystem.HamsafarDivider()

                // Storage
                StorageSection(storageUsed = storageUsed)

                app.hamsafar.android.core.designsystem.HamsafarDivider()

                // Security
                SecuritySection()

                app.hamsafar.android.core.designsystem.HamsafarDivider()

                // Danger zone
                DangerZoneSection()
            }
        }
    }
}

@Composable
fun ProfileSection() {
    app.hamsafar.android.core.designsystem.HamsafarPageHeader(
        title = "پروفایل"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        app.hamsafar.android.core.designsystem.HamsafarDrawerHeader(
            userName = "کاربر هم‌سفر",
            userEmail = "user@hamsafar.app",
            avatarInitials = "کس"
        )
    }
}

@Composable
fun AppearanceSection(
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    language: String,
    onLanguageChange: (String) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "نمایش"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column {
            SettingRow(
                icon = Icons.Default.Palette,
                title = "تم تاریک",
                description = "استفاده از تم تاریک در کل برنامه",
                trailingContent = {
                    HamsafarSwitch(
                        checked = darkTheme,
                        onCheckedChange = onDarkThemeChange
                    )
                }
            )
            app.hamsafar.android.core.designsystem.HamsafarDivider()
            SettingRow(
                icon = Icons.Default.Language,
                title = "زبان",
                description = "زبان رابط کاربری",
                trailingContent = {
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = language,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            )
        }
    }
}

@Composable
fun NotificationsSection(
    notificationsEnabled: Boolean,
    onNotificationsChange: (Boolean) -> Unit,
    autoSync: Boolean,
    onAutoSyncChange: (Boolean) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "اعلان‌ها و همگام‌سازی"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column {
            SettingRow(
                icon = Icons.Default.Notifications,
                title = "اعلان‌ها",
                description = "دریافت اعلان‌های برنامه",
                trailingContent = {
                    HamsafarSwitch(
                        checked = notificationsEnabled,
                        onCheckedChange = onNotificationsChange
                    )
                }
            )
            app.hamsafar.android.core.designsystem.HamsafarDivider()
            SettingRow(
                icon = Icons.Default.Settings,
                title = "همگام‌سازی خودکار",
                description = "همگام‌سازی داده‌ها در پس‌زمینه",
                trailingContent = {
                    HamsafarSwitch(
                        checked = autoSync,
                        onCheckedChange = onAutoSyncChange
                    )
                }
            )
        }
    }
}

@Composable
fun StorageSection(storageUsed: String) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "فضای ذخیره‌سازی"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column {
            SettingRow(
                icon = Icons.Default.Storage,
                title = "مصرف حافظه",
                description = storageUsed,
                trailingContent = {
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = "۷۰٪",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                    )
                }
            )
            app.hamsafar.android.core.designsystem.HamsafarDivider()
            // Progress bar
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(8.dp)
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(8.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                )
            }
            app.hamsafar.android.core.designsystem.HamsafarDivider()
            SettingRow(
                icon = Icons.Default.DeleteForever,
                title = "پاک کردن کش",
                description = "حذف فایل‌های موقت برنامه",
                trailingContent = {
                    androidx.compose.material3.TextButton(
                        onClick = { /* clear cache */ },
                        enabled = false
                    ) {
                        Text("پاک کردن")
                    }
                }
            )
        }
    }
}

@Composable
fun SecuritySection() {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "امنیت و حریم خصوصی"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column {
            SettingRow(
                icon = Icons.Default.Lock,
                title = "قفل برنامه",
                description = "حفاظت از برنامه با اثر انگشت یا رمز",
                trailingContent = {
                    androidx.compose.material3.TextButton(onClick = { }, enabled = false) {
                        Text("تنظیم")
                    }
                }
            )
            app.hamsafar.android.core.designsystem.HamsafarDivider()
            SettingRow(
                icon = Icons.Default.Person,
                title = "مدیریت داده‌ها",
                description = "صادرات، حذف یا خروج از حساب",
                trailingContent = {
                    androidx.compose.material3.TextButton(onClick = { }, enabled = false) {
                        Text("مدیریت")
                    }
                }
            )
        }
    }
}

@Composable
fun DangerZoneSection() {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "منطقه خطرناک"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column {
            SettingRow(
                icon = Icons.Default.DeleteForever,
                title = "حذف حساب کاربری",
                description = "حذف دائمی تمام داده‌ها و حساب",
                isDestructive = true,
                trailingContent = {
                    app.hamsafar.android.core.designsystem.HamsafarTextButton(
                        onClick = { },
                        enabled = false
                    ) {
                        app.hamsafar.android.core.designsystem.HamsafarText(
                            text = "حذف حساب",
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = MaterialTheme.colorScheme.error
                            )
                        )
                    }
                }
            )
        }
    }
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    description: String,
    trailingContent: @Composable () -> Unit,
    isDestructive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val textColor = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent, RoundedCornerShape(12.dp))
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            trailingContent()
        }
    }
}