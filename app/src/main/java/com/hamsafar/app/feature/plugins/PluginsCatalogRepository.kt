package com.hamsafar.app.feature.plugins

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.material.icons.outlined.Work
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

data class PluginCatalogItem(
    val id: String,
    val name: String,
    val category: String,
    val icon: ImageVector,
    val first: Color,
    val second: Color
)

interface PluginsCatalogRepository {
    fun getCatalog(): List<PluginCatalogItem>
}

class MockPluginsCatalogRepository : PluginsCatalogRepository {
    override fun getCatalog(): List<PluginCatalogItem> = listOf(
        PluginCatalogItem("bale", "بله", "پیام‌رسان ایرانی", Icons.Outlined.Chat, Color(0xFFFF9A3D), Color(0xFFE95B36)),
        PluginCatalogItem("eitaa", "ایتا", "پیام‌رسان ایرانی", Icons.Outlined.Forum, Color(0xFF36B88A), Color(0xFF087A72)),
        PluginCatalogItem("rubika", "روبیکا", "پیام‌رسان ایرانی", Icons.Outlined.Apps, Color(0xFFFFD05A), Color(0xFFF08A28)),
        PluginCatalogItem("splus", "سروش پلاس", "پیام‌رسان ایرانی", Icons.Outlined.Forum, Color(0xFF42BFC8), Color(0xFF197B9B)),
        PluginCatalogItem("gap", "گپ", "پیام‌رسان ایرانی", Icons.Outlined.Chat, Color(0xFF6A9AE8), Color(0xFF385BB5)),
        PluginCatalogItem("igap", "آی‌گپ", "پیام‌رسان ایرانی", Icons.Outlined.Groups, Color(0xFF8875E8), Color(0xFF5542B8)),
        PluginCatalogItem("shad", "شاد", "آموزشی", Icons.Outlined.School, Color(0xFF25A9D6), Color(0xFF2167B8)),
        PluginCatalogItem("nazdika", "نزدیکا", "شبکه اجتماعی", Icons.Outlined.Groups, Color(0xFFE879A7), Color(0xFF9B4AA8)),
        PluginCatalogItem("baham", "باهم", "شبکه اجتماعی", Icons.Outlined.Forum, Color(0xFF48B8A0), Color(0xFF247B79)),
        PluginCatalogItem("telegram", "تلگرام", "پیام‌رسان بین‌المللی", Icons.Outlined.Send, Color(0xFF49B6E8), Color(0xFF2676C9)),
        PluginCatalogItem("whatsapp", "واتساپ", "پیام‌رسان بین‌المللی", Icons.Outlined.Chat, Color(0xFF54C98B), Color(0xFF16845D)),
        PluginCatalogItem("email", "ایمیل", "ایمیل", Icons.Outlined.Mail, Color(0xFF5C9ED6), Color(0xFF4566B5)),
        PluginCatalogItem("discord", "دیسکورد", "ارتباط و جامعه", Icons.Outlined.Groups, Color(0xFF8A8CEB), Color(0xFF4A55B8)),
        PluginCatalogItem("slack", "اسلک", "ارتباط کاری", Icons.Outlined.Work, Color(0xFFB36DC9), Color(0xFF6940A0)),
        PluginCatalogItem("teams", "مایکروسافت تیمز", "ارتباط کاری", Icons.Outlined.VideoCall, Color(0xFF6F82D8), Color(0xFF4A4AA4)),
        PluginCatalogItem("google_chat", "گوگل چت", "ارتباط کاری", Icons.Outlined.Chat, Color(0xFF65A7D8), Color(0xFF43826D)),
        PluginCatalogItem("zoom", "زوم", "جلسه و تماس", Icons.Outlined.VideoCall, Color(0xFF4B9AE8), Color(0xFF2855B9)),
        PluginCatalogItem("meet", "گوگل میت", "جلسه و تماس", Icons.Outlined.VideoCall, Color(0xFF51B9A1), Color(0xFF3977B5)),
        PluginCatalogItem("skype", "اسکایپ", "پیام‌رسان بین‌المللی", Icons.Outlined.Chat, Color(0xFF39AEE3), Color(0xFF2868BA)),
        PluginCatalogItem("viber", "وایبر", "پیام‌رسان بین‌المللی", Icons.Outlined.Chat, Color(0xFF9879E8), Color(0xFF6741B8)),
        PluginCatalogItem("line", "لاین", "پیام‌رسان بین‌المللی", Icons.Outlined.Chat, Color(0xFF64C66F), Color(0xFF238C50))
    )
}
