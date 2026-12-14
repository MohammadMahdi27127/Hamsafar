package app.hamsafar.android

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors

private data class PluginSpec(
    val id: String,
    val name: String,
    val description: String,
    val accentStart: Color,
    val accentEnd: Color,
)

private val pluginSpecs = listOf(
    PluginSpec(
        id = "telegram",
        name = "تلگرام",
        description = "استخراج امن پیام‌های مهم از گفتگوها",
        accentStart = Color(0xFF37AEE2),
        accentEnd = Color(0xFF1E96C8),
    ),
    PluginSpec(
        id = "whatsapp",
        name = "واتس‌اپ",
        description = "شناسایی تعهدات و یادآوری‌ها",
        accentStart = Color(0xFF25D366),
        accentEnd = Color(0xFF128C7E),
    ),
    PluginSpec(
        id = "instagram",
        name = "اینستاگرام",
        description = "یافتن درخواست‌ها و تصمیم‌های مهم",
        accentStart = Color(0xFFF58529),
        accentEnd = Color(0xFFDD2A7B),
    ),
)

@Composable
fun PluginsScreen(
    onBack: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val enabled = remember { mutableStateOf(setOf<String>()) }

    AnimatedBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
                        .background(colors.card).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("افزونه‌ها", color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("اتصال به اپ‌های پیام‌رسان", color = colors.muted, fontSize = 12.sp)
                }
                IconTile(colors.accent1, size = 44.dp, cornerRadius = 14.dp) {
                    Icon(Icons.Default.Extension, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }

            // Privacy banner
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                cornerRadius = 18.dp,
                glowColor = colors.gold,
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = colors.gold, modifier = Modifier.size(18.dp))
                    Text(
                        "اتصال شما رمزنگاری‌شده است و پیام‌ها فقط روی همین دستگاه تحلیل می‌شوند.",
                        color = colors.chipText,
                        fontSize = 12.sp,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pluginSpecs.forEach { spec ->
                    val isOn = spec.id in enabled.value
                    PluginCard(
                        spec = spec,
                        enabled = isOn,
                        onToggle = {
                            enabled.value = if (isOn) enabled.value - spec.id else enabled.value + spec.id
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "برای فعال‌سازی هر افزونه، دسترسی لازم را در مرحله بعد تأیید می‌کنید.",
                    color = colors.muted,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun PluginCard(
    spec: PluginSpec,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalAppColors.current

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        glowColor = spec.accentEnd,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(spec.accentStart, spec.accentEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    spec.name.take(1),
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(spec.name, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    AppChip(
                        text = if (enabled) "فعال" else "غیرفعال",
                        color = if (enabled) spec.accentEnd else colors.muted,
                        selected = enabled,
                    )
                }
                Text(spec.description, color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = spec.accentEnd,
                ),
            )
        }
    }
}
