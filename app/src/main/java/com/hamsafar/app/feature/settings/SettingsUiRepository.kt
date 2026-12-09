package com.hamsafar.app.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class SettingsProfile(
    val userName: String = "کاربر هم‌سفر",
    val deviceModel: String = "Android",
    val accountType: String = "شخصی"
)

data class SettingsItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val status: String? = null,
    val enabled: Boolean = true
)

interface SettingsRepository {
    fun observeProfile(): Flow<SettingsProfile>
    fun observeItems(): Flow<List<SettingsItem>>
}

class MockSettingsRepository : SettingsRepository {
    override fun observeProfile(): Flow<SettingsProfile> = flowOf(SettingsProfile())

    override fun observeItems(): Flow<List<SettingsItem>> = flowOf(
        listOf(
            SettingsItem(
                id = "personalization",
                title = "هوش شخصی‌سازی‌شده",
                subtitle = "مدیریت حافظه و ترجیحات",
                icon = Icons.Outlined.AutoAwesome,
                status = "فعال"
            ),
            SettingsItem(
                id = "theme",
                title = "تم اپلیکیشن",
                subtitle = "انتخاب رنگ و ظاهر هم‌سفر",
                icon = Icons.Outlined.Palette,
                status = "آبی فیروزه‌ای"
            ),
            SettingsItem(
                id = "permissions",
                title = "دسترسی‌ها",
                subtitle = "مجوزهای اعلان و تقویم گوگل",
                icon = Icons.Outlined.Security
            ),
            SettingsItem(
                id = "usage",
                title = "میزان استفاده از موبایل",
                subtitle = "این قابلیت در نسخه بعد اضافه می‌شود",
                icon = Icons.Outlined.Speed,
                status = "به‌زودی",
                enabled = false
            )
        )
    )
}
