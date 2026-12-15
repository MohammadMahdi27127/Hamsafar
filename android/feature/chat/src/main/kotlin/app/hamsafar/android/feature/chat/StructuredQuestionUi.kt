package app.hamsafar.android.feature.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AppColors
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun StructuredQuestionCard(
    question: StructuredQuestion,
    assistantMessageId: String,
    enabled: Boolean,
    existingAnswer: StoredQuestionAnswer? = null,
    onSubmit: (QuestionAnswerSubmission) -> Unit,
) {
    val colors = LocalAppColors.current
    var selectedIds by remember(assistantMessageId, question.id) { mutableStateOf(setOf<String>()) }
    var freeText by remember(assistantMessageId, question.id) { mutableStateOf("") }
    var freeTextFocused by remember(assistantMessageId, question.id) { mutableStateOf(false) }
    var localSubmitted by remember(assistantMessageId, question.id) {
        mutableStateOf<StoredQuestionAnswer?>(null)
    }

    val submitted = existingAnswer ?: localSubmitted
    val interactive = enabled && submitted == null
    val canSubmit = question.canSubmit(selectedIds.size, freeText)

    val cardShape = RoundedCornerShape(24.dp)
    val cardBorder = if (colors.isDark) {
        colors.accent2.copy(alpha = 0.40f)
    } else {
        colors.accent1.copy(alpha = 0.40f)
    }

    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = cardShape,
                ambientColor = colors.accent1.copy(alpha = 0.12f),
                spotColor = colors.accent1.copy(alpha = 0.18f),
            )
            .clip(cardShape)
            .then(
                if (colors.isDark) {
                    Modifier.background(colors.chip, cardShape)
                } else {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                colors.card,
                                lerp(colors.card, colors.highlight1, 0.16f),
                            )
                        ),
                        cardShape,
                    )
                }
            )
            .border(1.5.dp, cardBorder, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuestionCardHeader(question = question, colors = colors)

        if (submitted != null) {
            AnsweredBar(answeredAtEpochMs = submitted.answeredAtEpochMs, colors = colors)
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().then(
                    if (question.selectionMode == QuestionSelectionMode.SINGLE) {
                        Modifier.selectableGroup()
                    } else {
                        Modifier
                    }
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                question.options.forEach { option ->
                    val isSelected = option.id in selectedIds
                    QuestionOptionRow(
                        option = option,
                        selected = isSelected,
                        interactive = interactive,
                        selectionMode = question.selectionMode,
                        colors = colors,
                        onClick = {
                            selectedIds = if (question.selectionMode == QuestionSelectionMode.SINGLE) {
                                setOf(option.id)
                            } else if (isSelected) {
                                selectedIds - option.id
                            } else {
                                selectedIds + option.id
                            }
                        },
                    )
                }
            }

            if (question.allowFreeText) {
                QuestionFreeTextField(
                    value = freeText,
                    enabled = interactive,
                    focused = freeTextFocused,
                    colors = colors,
                    onValueChange = { if (interactive) freeText = it },
                    onFocusChange = { freeTextFocused = it },
                )
            }

            GradientButton(
                onClick = {
                    if (!interactive || !canSubmit) return@GradientButton
                    val selected = question.options.filter { it.id in selectedIds }
                    val submission = StructuredQuestionParser.submission(question, selected, freeText)
                    localSubmitted = StoredQuestionAnswer(
                        messageId = assistantMessageId,
                        questionId = question.id,
                        conversationId = "",
                        selectedOptionIds = submission.selectedOptionIds,
                        freeText = freeText.trim().ifBlank { null },
                        answerText = submission.answerText,
                        answeredAtEpochMs = System.currentTimeMillis(),
                    )
                    onSubmit(submission)
                },
                enabled = interactive && canSubmit,
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "ثبت پاسخ",
                    color = colors.buttonText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "پاسخ تو به‌عنوان پیام بعدی برای هم‌سفر ارسال می‌شود.",
                    color = colors.muted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuestionCardHeader(question: StructuredQuestion, colors: AppColors) {
    val tileColor = if (colors.isDark) colors.accent2 else colors.accent1
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconTile(color = tileColor, size = 38.dp, cornerRadius = 12.dp) {
            Icon(
                Icons.Default.HelpOutline,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            question.question,
            color = colors.ink,
            fontSize = 15.5.sp,
            lineHeight = 27.9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AnsweredBar(answeredAtEpochMs: Long, colors: AppColors) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.accent1)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Default.Check,
            contentDescription = null,
            tint = colors.buttonText,
            modifier = Modifier.size(18.dp),
        )
        Text(
            "پاسخ داده شد: ${formatQuestionAnsweredTime(answeredAtEpochMs)}",
            color = colors.buttonText,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun QuestionOptionRow(
    option: QuestionOption,
    selected: Boolean,
    interactive: Boolean,
    selectionMode: QuestionSelectionMode,
    colors: AppColors,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 50.dp)
            .shadow(
                elevation = if (selected) 4.dp else 0.dp,
                shape = shape,
                ambientColor = colors.accent1.copy(alpha = 0.16f),
                spotColor = colors.accent1.copy(alpha = 0.22f),
            )
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                colors.accent1.copy(alpha = 0.16f),
                                colors.accent2.copy(alpha = 0.14f),
                            )
                        ),
                        shape,
                    )
                } else {
                    Modifier.background(colors.accent1.copy(alpha = 0.05f), shape)
                }
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) {
                    colors.accent1.copy(alpha = 0.60f)
                } else {
                    colors.accent1.copy(alpha = 0.18f)
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                enabled = interactive,
                role = if (selectionMode == QuestionSelectionMode.SINGLE) {
                    Role.RadioButton
                } else {
                    Role.Checkbox
                },
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selectionMode == QuestionSelectionMode.SINGLE) {
            QuestionRadioIndicator(selected = selected, colors = colors)
        } else {
            QuestionCheckboxIndicator(selected = selected, colors = colors)
        }
        Text(
            option.label,
            color = colors.ink,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun QuestionRadioIndicator(selected: Boolean, colors: AppColors) {
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "questionRadioDot",
    )
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(32.dp)
                .clip(CircleShape)
                .background(colors.accent1.copy(alpha = 0.14f * dotScale)),
        )
        Box(
            Modifier.size(24.dp)
                .clip(CircleShape)
                .border(
                    2.dp,
                    if (selected) colors.accent1 else colors.ink.copy(alpha = 0.45f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(12.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                    }
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(colors.accent1, colors.accent2))),
            )
        }
    }
}

@Composable
private fun QuestionCheckboxIndicator(selected: Boolean, colors: AppColors) {
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "questionCheckboxCheck",
    )
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (selected) {
                        Modifier.background(
                            Brush.linearGradient(listOf(colors.accent1, colors.accent2)),
                            RoundedCornerShape(8.dp),
                        )
                    } else {
                        Modifier.background(Color.Transparent, RoundedCornerShape(8.dp))
                    }
                )
                .border(
                    2.dp,
                    if (selected) colors.accent1 else colors.ink.copy(alpha = 0.45f),
                    RoundedCornerShape(8.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp).graphicsLayer {
                    scaleX = checkScale
                    scaleY = checkScale
                },
            )
        }
    }
}

@Composable
private fun QuestionFreeTextField(
    value: String,
    enabled: Boolean,
    focused: Boolean,
    colors: AppColors,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val backgroundColor = if (colors.isDark) {
        colors.card
    } else {
        lerp(colors.card, colors.highlight1, 0.07f)
    }
    val borderColor = when {
        focused -> colors.accent1
        colors.isDark -> colors.line.copy(alpha = 0.14f)
        else -> colors.accent1.copy(alpha = 0.25f)
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = colors.ink,
            fontSize = 14.5.sp,
            lineHeight = 22.sp,
        ),
        cursorBrush = SolidColor(colors.accent1),
        modifier = Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .shadow(
                elevation = if (focused) 6.dp else 0.dp,
                shape = shape,
                ambientColor = colors.accent1.copy(alpha = 0.16f),
                spotColor = colors.accent1.copy(alpha = 0.20f),
            )
            .clip(shape)
            .background(backgroundColor, shape)
            .border(if (focused) 1.5.dp else 1.dp, borderColor, shape)
            .onFocusChanged { onFocusChange(it.isFocused) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text("متن آزاد (اختیاری)…", color = colors.muted, fontSize = 14.5.sp, lineHeight = 22.sp)
            }
            inner()
        },
    )
}

internal fun formatQuestionAnsweredTime(epochMs: Long): String {
    val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    val dateTime = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    return ConversationDates.toPersianDigits(formatter.format(dateTime))
}
