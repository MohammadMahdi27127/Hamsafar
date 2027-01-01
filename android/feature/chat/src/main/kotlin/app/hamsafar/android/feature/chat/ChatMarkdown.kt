package app.hamsafar.android.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.LocalAppColors
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState
import kotlinx.coroutines.delay

/**
 * Native Markdown rendering for chat bubbles (GFM flavor incl. tables,
 * code blocks, lists, headings, links). No HTML/WebView. Wide tables and
 * code blocks scroll horizontally inside the library components.
 * Safe for partial streaming text: the parser renders what is parseable
 * so far (incomplete fences/tables appear once closed, never crash).
 */
@Composable
internal fun ChatMarkdown(
    text: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    isUser: Boolean = false,
) {
    val colors = LocalAppColors.current
    val body = TextStyle(
        fontSize = 15.sp,
        lineHeight = 26.sp,
        color = textColor,
    )
    // Parse synchronously. The library's default async path renders an empty
    // Box while a fresh parse is in flight, so every streamed word collapsed
    // the bubble for a frame or more and made the list jump/flicker.
    val markdownState = rememberMarkdownState(
        content = text,
        immediate = true,
    )
    val components = markdownComponents(
        codeFence = { model -> CopyableCodeBlock(code = model.content) },
    )
    Markdown(
        markdownState = markdownState,
        colors = markdownColor(
            text = textColor,
            codeBackground = CodeBlockBackground,
            inlineCodeBackground = if (isUser) Color.White.copy(alpha = 0.18f) else colors.accent1.copy(alpha = 0.16f),
            dividerColor = if (isUser) Color.White.copy(alpha = 0.4f) else colors.line,
            tableBackground = if (isUser) Color.White.copy(alpha = 0.10f) else colors.card.copy(alpha = 0.6f),
        ),
        typography = markdownTypography(
            h1 = body.copy(fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
            h2 = body.copy(fontSize = 19.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
            h3 = body.copy(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
            h4 = body.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            h5 = body.copy(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            h6 = body.copy(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            text = body,
            paragraph = body,
            ordered = body,
            bullet = body,
            list = body,
            quote = body,
            code = body.copy(fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
            inlineCode = body.copy(fontSize = 13.sp, fontFamily = FontFamily.Monospace),
            link = body.copy(
                fontWeight = FontWeight.SemiBold,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
            ),
            table = body.copy(fontSize = 13.sp, lineHeight = 20.sp),
        ),
        components = components,
        modifier = modifier.fillMaxWidth(),
    )
}

/** Deep navy used by fenced code blocks (matches the chat design). */
private val CodeBlockBackground = Color(0xFF1D1F3A)
private val CodeBlockText = Color(0xFFE6E9FF)
private val CodeBlockAction = Color(0xFFB9C3FF)

/**
 * Fenced code block with a real Copy action. Uses only the device clipboard
 * (no backend call) and flips its label briefly so the user gets feedback
 * without a global snackbar dependency.
 */
@Composable
private fun CopyableCodeBlock(code: String) {
    val context = LocalContext.current
    val clean = remember(code) { code.trim('\n', '\r') }
    var copied by remember(clean) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CodeBlockBackground)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = clean,
            color = CodeBlockText,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = if (copied) "کپی شد" else "Copy",
            color = CodeBlockAction,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    manager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", clean))
                    copied = true
                }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}
