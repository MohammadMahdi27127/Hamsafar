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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlinx.coroutines.launch

private val BlueAccent = Color(0xFF60A5FA)
private val TealAccent = Color(0xFF2DD4BF)
private val GoldAccent = Color(0xFFF2C94C)
private val RedAccent = Color(0xFFEF4444)

/**
 * Gmail entry point screen.
 *
 * Uses the shared [GoogleAccountsController] as its single source of truth and
 * routes natural-language Gmail actions to the existing Central Agent chat
 * workspace (never creates a separate Gmail agent).
 */
@Composable
fun GmailScreen(
    controller: GoogleAccountsController,
    onBack: () -> Unit,
    onOpenConnectedAccounts: () -> Unit,
    onOpenCentralAgent: () -> Unit,
) {
    val ui by controller.state.collectAsState()
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn = ui.gmailConnection

    LaunchedEffect(controller) {
        controller.refreshAll(showInitialLoader = true)
    }

    fun openExternalAuthUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.card)
                        .border(1.dp, BlueAccent.copy(alpha = 0.25f), CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowForward, "بازگشت", tint = colors.accent1, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("جیمیل", color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("مدیریت اتصال و همگام‌سازی هوشمند", color = colors.muted, fontSize = 12.sp)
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
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = BlueAccent)
                    } else {
                        Icon(Icons.Default.Refresh, "به‌روزرسانی", tint = colors.accent1, modifier = Modifier.size(20.dp))
                    }
                }
            }

            if (ui.bannerMessage != null) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    glowColor = BlueAccent,
                    surfaceColorOverride = colors.card,
                    borderAlpha = 0.2f,
                ) {
                    Text(
                        ui.bannerMessage!!,
                        color = colors.ink,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            // Connection card
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                glowColor = BlueAccent,
                surfaceColorOverride = colors.card,
                borderAlpha = 0.16f,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconTile(BlueAccent, size = 46.dp, cornerRadius = 14.dp) {
                            Icon(Icons.Default.Email, null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                when (conn?.status) {
                                    GmailConnectionStatus.CONNECTED -> "جیمیل متصل است"
                                    GmailConnectionStatus.EXPIRED -> "دسترسی جیمیل منقضی شده"
                                    GmailConnectionStatus.REVOKED -> "دسترسی جیمیل لغو شده"
                                    GmailConnectionStatus.ERROR -> "خطا در اتصال جیمیل"
                                    else -> "جیمیل هنوز متصل نشده"
                                },
                                color = colors.ink,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                conn?.accountEmail ?: "برای خواندن و تحلیل ایمیل‌ها حساب گوگل را متصل کنید.",
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    if (conn != null && conn.status == GmailConnectionStatus.CONNECTED) {
                        Text(
                            "وضعیت همگام‌سازی: ${syncStatusFa(conn.syncStatus)}",
                            color = if (conn.syncStatus == "error") RedAccent else TealAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        conn.lastSyncedAtIso?.let { ts ->
                            Text(
                                "آخرین همگام‌سازی: ${ts.take(16).replace('T', ' ')}",
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CapabilityPill("خواندن", conn.canRead)
                            CapabilityPill("تغییر برچسب", conn.canWrite)
                            CapabilityPill("ارسال", false)
                        }
                        if (!conn.canWrite) {
                            Text(
                                "در حال حاضر فقط مجوز خواندن ایمیل فعال است. برای تغییر برچسب‌ها با تأیید صریح، دسترسی تغییر را فعال کنید.",
                                color = GoldAccent,
                                fontSize = 12.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = !ui.actionInFlight,
                                onClick = {
                                    scope.launch { controller.syncProvider(GoogleIntegrationProvider.GMAIL, conn.id) }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Sync, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("همگام‌سازی اکنون")
                            }
                            OutlinedButton(onClick = onOpenConnectedAccounts) {
                                Icon(Icons.Default.Settings, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("مدیریت حساب")
                            }
                        }
                        if (!conn.canWrite) {
                            OutlinedButton(
                                enabled = !ui.actionInFlight,
                                onClick = {
                                    scope.launch {
                                        val url = controller.startWriteUpgrade(GoogleIntegrationProvider.GMAIL, conn.id)
                                        if (url != null) openExternalAuthUrl(url)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("فعال‌سازی مجوز تغییر برچسب")
                            }
                        }
                    } else {
                        GradientButton(onClick = onOpenConnectedAccounts, height = 48.dp) {
                            Icon(Icons.Default.Link, null, tint = colors.buttonText, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("رفتن به حساب‌های متصل", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Central Agent integration card (NO separate Gmail agent)
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                glowColor = TealAccent,
                surfaceColorOverride = colors.card,
                borderAlpha = 0.14f,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconTile(TealAccent, size = 40.dp, cornerRadius = 12.dp) {
                            Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                "کار با ایمیل‌ها از طریق دستیار مرکزی",
                                color = colors.ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "هم‌سفر می‌تواند ایمیل‌های مهم، جلسات و مهلت‌ها را خلاصه و با تقویم شما تطبیق دهد.",
                                color = colors.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Text(
                        "نمونه درخواست‌ها در گفتگو:\n• ایمیل‌های مهم خوانده‌نشده را خلاصه کن\n• آخرین ایمیل مربوط به جلسه فردا را پیدا کن\n• تاریخ و مهلت‌های داخل ایمیل‌های اخیر را استخراج کن",
                        color = colors.muted,
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                    )
                    Button(
                        onClick = onOpenCentralAgent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("باز کردن گفتگوی دستیار هم‌سفر")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CapabilityPill(label: String, active: Boolean) {
    val colors = LocalAppColors.current
    val tint = if (active) TealAccent else colors.muted
    Box(
        modifier = Modifier
            .clip(HamsafarShape.full)
            .background(tint.copy(alpha = if (active) 0.15f else 0.08f))
            .border(1.dp, tint.copy(alpha = 0.28f), HamsafarShape.full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            if (active) "✓ $label" else "— $label",
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
