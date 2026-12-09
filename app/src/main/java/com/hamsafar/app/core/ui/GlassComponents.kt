package com.hamsafar.app.core.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalAccessibilityManager
import com.hamsafar.app.theme.LocalAppColors
import kotlinx.coroutines.delay

@Composable
fun AppBackground(modifier: Modifier = Modifier) = AmbientBackground(modifier)

@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    // Keep the approved ambient glow, but make it static. A full-screen infinite Canvas
    // transition was invalidating the entire background continuously on lower-end devices.
    Canvas(modifier.fillMaxSize()) {
        drawRect(colors.bg)
        val radius = size.minDimension * .62f
        val points = listOf(
            Offset(size.width * .08f, size.height * .12f) to colors.glow1.copy(alpha = .22f),
            Offset(size.width * .94f, size.height * .86f) to colors.glow2.copy(alpha = .25f),
            Offset(size.width * .52f, size.height * .48f) to colors.glow3.copy(alpha = .10f)
        )
        points.forEach { (center, color) ->
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
        }
    }
}

@Composable
fun StaggeredEntrance(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    var visible by remember { mutableStateOf(!motion) }
    LaunchedEffect(index, motion) {
        if (motion) {
            delay(index.coerceAtLeast(0) * 70L)
            visible = true
        } else visible = true
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (motion) fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 7 } else fadeIn(tween(1))
    ) { content() }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    glow: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = LocalAppColors.current
    val shape = RoundedCornerShape(25.dp)
    Column(
        modifier = modifier
            .shadow(12.dp, shape, ambientColor = c.accent1.copy(alpha = .12f), spotColor = c.accent2.copy(alpha = .16f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .09f), c.card.copy(alpha = .72f), Color.White.copy(alpha = .03f))))
            .drawBehind {
                val glowColor = glow ?: c.accent1
                val radius = size.minDimension * .62f
                drawCircle(
                    Brush.radialGradient(
                        listOf(glowColor.copy(alpha = .18f), Color.Transparent),
                        Offset(size.width, 0f),
                        radius
                    ),
                    radius,
                    Offset(size.width, 0f)
                )
                drawLine(
                    Color.White.copy(alpha = .12f),
                    Offset(12.dp.toPx(), 1.dp.toPx()),
                    Offset(size.width - 12.dp.toPx(), 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .34f), c.line, c.accent1.copy(alpha = .12f))), shape)
            .then(
                if (onClick != null) Modifier.semantics { role = Role.Button }.clickable(onClick = onClick)
                else Modifier
            )
            .padding(padding),
        content = content
    )
}

@Composable
fun GradientButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = LocalAppColors.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val transition = rememberInfiniteTransition(label = "button-glint")
    val glint by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motion && enabled) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(if (motion && enabled) 3_500 else 1), RepeatMode.Restart),
        label = "button-glint-progress"
    )
    val shape = CircleShape
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .shadow(11.dp, shape, spotColor = c.accent1.copy(alpha = .34f))
            .clip(shape)
            .background(
                if (enabled) Brush.linearGradient(listOf(c.accent1, c.accent2))
                else Brush.linearGradient(listOf(c.muted.copy(alpha = .55f), c.muted.copy(alpha = .35f)))
            )
            .border(1.dp, Color.White.copy(alpha = .46f), shape)
            .semantics { role = Role.Button }
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        if (motion && enabled) {
            Canvas(Modifier.matchParentSize()) {
                val startX = size.width * (glint * 1.6f - .4f)
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = .35f), Color.Transparent),
                        Offset(startX, 0f),
                        Offset(startX + size.width * .22f, size.height)
                    )
                )
            }
        }
        Text(text, color = c.buttonText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
fun IconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    first: Color? = null,
    second: Color? = null,
    size: Dp = 42.dp,
    contentDescription: String
) {
    val c = LocalAppColors.current
    val tileSize = size
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier.size(tileSize)
            .shadow(6.dp, shape, spotColor = (first ?: c.accent1).copy(alpha = .28f))
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(first ?: c.accent1, second ?: c.accent2),
                        start = Offset(this.size.width, 0f),
                        end = Offset(0f, this.size.height)
                    ),
                    cornerRadius = CornerRadius(14.dp.toPx())
                )
                drawLine(
                    Color.White.copy(alpha = .24f),
                    Offset(5.dp.toPx(), 1.dp.toPx()),
                    Offset(this.size.width - 5.dp.toPx(), 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .border(1.dp, Color.White.copy(alpha = .45f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(size * .48f))
    }
}

@Composable
fun AppIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalAppColors.current.accent1
) {
    Box(
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .10f), Color.White.copy(alpha = .025f))))
            .border(1.dp, Color.White.copy(alpha = .14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(23.dp))
    }
}

@Composable
fun SoftChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    gold: Boolean = false
) {
    val c = LocalAppColors.current
    val foreground = when {
        gold -> c.gold
        selected -> c.accent1
        else -> c.chipText
    }
    val background = when {
        gold -> c.gold.copy(alpha = .13f)
        selected -> c.accent1.copy(alpha = .15f)
        else -> c.chip.copy(alpha = .76f)
    }
    val borderColor = when {
        gold -> c.gold.copy(alpha = .35f)
        selected -> c.accent1.copy(alpha = .36f)
        else -> c.line
    }
    Box(
        modifier = modifier.clip(CircleShape)
            .background(background)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) { Text(text, color = foreground, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
}


@Composable
fun MetaChip(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    gold: Boolean = false
) {
    val c = LocalAppColors.current
    val foreground = if (gold) c.gold else c.chipText
    val background = if (gold) c.gold.copy(alpha = .13f) else c.chip.copy(alpha = .76f)
    val borderColor = if (gold) c.gold.copy(alpha = .35f) else c.line
    Row(
        modifier = modifier.clip(CircleShape)
            .background(Brush.linearGradient(listOf(background, background.copy(alpha = .55f))))
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = text, tint = foreground, modifier = Modifier.size(13.dp))
        }
        Text(text, color = foreground, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SelectableChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    gold: Boolean = false
) {
    val c = LocalAppColors.current
    val color = if (gold) c.gold else c.accent1
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) Brush.linearGradient(listOf(color.copy(alpha = .24f), c.accent2.copy(alpha = .14f))) else Brush.linearGradient(listOf(Color.White.copy(alpha = .07f), Color.White.copy(alpha = .025f))))
            .border(1.dp, if (selected) color.copy(alpha = .48f) else c.line, CircleShape)
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (selected) color else c.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun GradientCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "علامت‌گذاری انجام‌شده"
) {
    val c = LocalAppColors.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val progress by animateFloatAsState(if (checked) 1f else 0f, tween(if (motion) 190 else 1), label = "checkbox-progress")
    Box(
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Checkbox)
            .semantics {
                contentDescription = description
                stateDescription = if (checked) "انتخاب‌شده" else "انتخاب‌نشده"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(28.dp)) {
            val radius = 8.dp.toPx()
            drawRoundRect(
                color = c.card.copy(alpha = .42f),
                cornerRadius = CornerRadius(radius),
                style = Stroke(width = 1.7.dp.toPx())
            )
            if (progress > 0f) {
                drawRoundRect(
                    brush = Brush.linearGradient(listOf(c.accent1, c.accent2)),
                    cornerRadius = CornerRadius(radius),
                    alpha = progress
                )
                val path = Path().apply {
                    moveTo(size.width * .24f, size.height * .53f)
                    lineTo(size.width * .43f, size.height * .70f)
                    lineTo(size.width * .78f, size.height * .31f)
                }
                drawPath(path, Color(0xFF06201C), style = Stroke(width = 2.5.dp.toPx()))
            }
        }
    }
}


@Composable
fun GradientRadioButton(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val c = LocalAppColors.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val progress by animateFloatAsState(if (selected) 1f else 0f, tween(if (motion) 180 else 1), label = "radio-progress")
    Box(
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawCircle(c.muted.copy(alpha = .55f), style = Stroke(width = 1.7.dp.toPx()))
            if (progress > 0f) {
                drawCircle(c.accent1.copy(alpha = .18f * progress), radius = size.minDimension * .62f)
                drawCircle(Brush.linearGradient(listOf(c.accent1, c.accent2)), radius = size.minDimension * .30f * progress)
            }
        }
    }
}

@Composable
fun ScreenHeading(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = c.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = c.muted, fontSize = 12.sp)
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    Column(modifier = modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("✦", color = c.accent1, fontSize = 34.sp)
        Text(title, color = c.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center)
        Text(subtitle, color = c.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}
