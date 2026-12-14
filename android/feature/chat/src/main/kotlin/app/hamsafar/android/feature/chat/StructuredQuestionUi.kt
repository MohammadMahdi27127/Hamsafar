package app.hamsafar.android.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors

/**
 * Interactive card for one [StructuredQuestion]. Single-choice uses radio
 * buttons, multiple uses checkboxes; optional free text is supported.
 * Submission is explicit, disabled while a request is in flight or after
 * it was already submitted (duplicate prevention), and never fires twice.
 */
@Composable
internal fun StructuredQuestionCard(
    question: StructuredQuestion,
    enabled: Boolean,
    onSubmit: (String) -> Unit,
) {
    val colors = LocalAppColors.current
    var selectedIds by remember(question.id) { mutableStateOf(setOf<String>()) }
    var freeText by remember(question.id) { mutableStateOf("") }
    var submittedAnswer by remember(question.id) { mutableStateOf<String?>(null) }

    val interactive = enabled && submittedAnswer == null
    val canSubmit = question.canSubmit(selectedIds.size, freeText)

    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(HamsafarShape.md)
            .background(colors.chip.copy(alpha = 0.55f))
            .border(1.dp, colors.line, HamsafarShape.md)
            .padding(12.dp),
    ) {
        Text(question.question, color = colors.ink, fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        question.options.forEach { option ->
            val isSelected = option.id in selectedIds
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(HamsafarShape.sm)
                    .clickable(enabled = interactive) {
                        selectedIds = if (question.selectionMode == QuestionSelectionMode.SINGLE) {
                            setOf(option.id)
                        } else {
                            if (isSelected) selectedIds - option.id else selectedIds + option.id
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (question.selectionMode == QuestionSelectionMode.SINGLE) {
                    RadioButton(
                        selected = isSelected,
                        onClick = {
                            if (interactive) selectedIds = setOf(option.id)
                        },
                        enabled = interactive,
                    )
                } else {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { checked ->
                            if (interactive) {
                                selectedIds = if (checked) selectedIds + option.id else selectedIds - option.id
                            }
                        },
                        enabled = interactive,
                    )
                }
                Text(
                    option.label,
                    color = if (interactive || isSelected) colors.ink else colors.muted,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
            }
        }

        if (question.allowFreeText) {
            Spacer(Modifier.height(6.dp))
            BasicTextField(
                value = freeText,
                onValueChange = { if (interactive) freeText = it },
                enabled = interactive,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                modifier = Modifier.fillMaxWidth()
                    .clip(HamsafarShape.sm)
                    .background(colors.card.copy(alpha = 0.7f))
                    .padding(10.dp),
                decorationBox = { inner ->
                    if (freeText.isEmpty()) {
                        Text("متن آزاد (اختیاری)…", color = colors.muted, fontSize = 13.sp)
                    }
                    inner()
                },
            )
        }

        Spacer(Modifier.height(10.dp))

        if (submittedAnswer != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Check, "ثبت شد", tint = colors.accent1, modifier = Modifier.size(16.dp))
                Text("پاسخ شما ثبت شد", color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(submittedAnswer.orEmpty(), color = colors.muted, fontSize = 12.sp, lineHeight = 19.sp)
        } else {
            GradientButton(
                onClick = {
                    if (!interactive || !canSubmit) return@GradientButton
                    val selected = question.options.filter { it.id in selectedIds }
                    val answer = StructuredQuestionParser.formatAnswer(question, selected, freeText)
                    submittedAnswer = answer
                    onSubmit(answer)
                },
                enabled = interactive && canSubmit,
                height = 44.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("ثبت پاسخ", color = colors.buttonText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!enabled) {
                Text(
                    "برای پاسخ به این سؤال، ابتدا پیام بعدی را ارسال کنید.",
                    color = colors.muted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
