package app.hamsafar.android.feature.home

import app.hamsafar.android.core.designsystem.HamsafarScaffold
import app.hamsafar.android.core.designsystem.HamsafarScreenBackground
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarText
import app.hamsafar.android.core.designsystem.HamsafarSpacing
import app.hamsafar.android.core.designsystem.HamsafarShape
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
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
 * Home screen - main dashboard
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentTasks: List<String> = emptyList(),
    onNavigateToChat: () -> Unit,
    onNavigateToTasks: () -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToPlanner: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onAddTask: () -> Unit,
    onProfileClick: () -> Unit
) {
    HamsafarScaffold(
        title = "همسفر",
        leadingIcon = Icons.Default.Person,
        onLeadingClick = onProfileClick,
        trailingActions = listOf(
            app.hamsafar.android.core.designsystem.TopAppBarAction(
                icon = Icons.Default.Add,
                description = "افزودن کار",
                onClick = onAddTask
            )
        )
    ) { innerPadding ->
        HamsafarScreenBackground {
            HamsafarScrollableContent(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    end = 16.dp,
                    bottom = 16.dp
                )
            ) {
                // Welcome section
                WelcomeSection(onNavigateToChat = onNavigateToChat)

                // Quick actions
                QuickActionsSection(
                    onNavigateToTasks = onNavigateToTasks,
                    onNavigateToScanner = onNavigateToScanner,
                    onNavigateToPlanner = onNavigateToPlanner
                )

                // Recent tasks preview
                RecentTasksSection(
                    onViewAll = onNavigateToTasks,
                    recentTasks = recentTasks,
                    onAddTask = onAddTask
                )

                // Upcoming reminders
                UpcomingRemindersSection()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WelcomeSection(onNavigateToChat: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        onClick = onNavigateToChat
    ) {
        Row(
            modifier = Modifier.padding(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = "سلام! چطور می‌توانم کمکتان کنم؟",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = "پرسش بپرسید، کار جدید بسازید، یا اسکن کنید",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            Box(modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Default.Chat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
        }
    }
}

@Composable
fun QuickActionsSection(
    onNavigateToTasks: () -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToPlanner: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "دسترسی سریع"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuickActionCard(
            icon = Icons.Default.CheckCircle,
            title = "کارها",
            subtitle = "مدیریت تسک‌ها",
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
            onClick = onNavigateToTasks
        )
        QuickActionCard(
            icon = Icons.Default.Visibility,
            title = "اسکنر",
            subtitle = "بررسی دستگاه",
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
            onClick = onNavigateToScanner
        )
        QuickActionCard(
            icon = Icons.Default.Edit,
            title = "پلانر",
            subtitle = "برنامه‌ریزی",
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            onClick = onNavigateToPlanner
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(100.dp)
            .padding(4.dp),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large,
        color = MaterialTheme.colorScheme.surface,
        onClick = onClick
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Surface(
                        modifier = Modifier.size(40.dp),
                        shape = app.hamsafar.android.core.designsystem.HamsafarShape.full,
                        color = color.copy(alpha = 0.15f)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun RecentTasksSection(
    onViewAll: () -> Unit,
    recentTasks: List<String>,
    onAddTask: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "کارهای اخیر",
        action = onViewAll,
        actionText = "مشاهده همه"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        if (recentTasks.isEmpty()) {
            app.hamsafar.android.core.designsystem.HamsafarEmptyState(
                icon = Icons.Default.Assignment,
                title = "هنوز کارهایی ثبت نشده",
                message = "اولین کار خود را اضافه کنید",
                actionText = "افزودن کار",
                onAction = onAddTask
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                recentTasks.forEach { title ->
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun UpcomingRemindersSection() {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "یادآوری‌های پیش‌رو"
    )

    // Empty state for now
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp)
            )
            app.hamsafar.android.core.designsystem.HamsafarText(
                text = "یادآوری‌ای وجود ندارد",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}