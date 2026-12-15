package app.hamsafar.android.feature.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Renders the visible chat transcript to a clean A4 PDF (white page, Persian
 * text shaped by [StaticLayout]) and returns a shareable content URI.
 * Blocking IO — callers must invoke off the main thread.
 */
internal object ChatPdfExporter {

    private const val PAGE_WIDTH = 595 // A4 portrait, points
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 48f

    private val Ink = Color.rgb(0x1F, 0x29, 0x37)
    private val Muted = Color.rgb(0x6B, 0x72, 0x80)
    private val UserColor = Color.rgb(0x0B, 0x7A, 0x6F)
    private val AssistantColor = Color.rgb(0x6D, 0x28, 0xD9)
    private val DividerColor = Color.rgb(0xE5, 0xE7, 0xEB)

    private val timeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd  HH:mm", Locale.US)

    fun export(context: Context, messages: List<ChatMessage>): Uri {
        val conversationMessages = messages.filter {
            it is ChatMessage.User || it is ChatMessage.Assistant
        }
        val title = conversationMessages
            .firstOrNull { it is ChatMessage.User }
            ?.let { (it as ChatMessage.User).text }
            ?.let { ConversationText.sanitize(it).take(48) }
            ?.ifBlank { null }
            ?: "گفتگوی هم‌سفر"

        val writer = PageWriter()
        writer.drawTitle(title)
        for (message in conversationMessages) {
            when (message) {
                is ChatMessage.User -> {
                    val body = buildString {
                        append(message.text.trim())
                        message.attachments.forEach { append("\n[پیوست: ${it.displayName}]") }
                    }
                    if (body.isNotBlank()) {
                        writer.drawMessage("تو", message.timestamp, UserColor, body)
                    }
                }
                is ChatMessage.Assistant -> {
                    val parsed = StructuredQuestionParser.parse(message.text, message.id)
                    val body = buildString {
                        append(parsed.displayText.trim())
                        parsed.questions.forEach { question ->
                            if (isNotEmpty()) append("\n\n")
                            append(question.question)
                            question.options.forEach { option ->
                                append("\n• ${option.label}")
                            }
                        }
                    }.trim()
                    if (body.isNotBlank()) {
                        writer.drawMessage("هم‌سفر", message.timestamp, AssistantColor, body)
                    }
                }
                is ChatMessage.System -> Unit
            }
        }

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportsDir, "hamsafar-chat-${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { out ->
            writer.finish().writeTo(out)
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }

    private class PageWriter {
        private val document = PdfDocument()
        private var pageNumber = 0
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN

        private val contentWidth = PAGE_WIDTH - MARGIN * 2f
        private val bottomLimit = PAGE_HEIGHT - MARGIN

        private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ink
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Muted
            textSize = 10.5f
        }
        private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ink
            textSize = 13f
        }
        private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = DividerColor
            strokeWidth = 1f
        }

        init {
            startPage()
        }

        fun drawTitle(title: String) {
            block(title, titlePaint, bottomPadding = 6f)
            val now = timeFormatter.format(Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault()))
            block("خروجی گفتگو از هم‌سفر • ${ConversationDates.toPersianDigits(now)}", metaPaint, bottomPadding = 12f)
            ensureSpace(14f)
            canvas?.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, dividerPaint)
            y += 18f
        }

        fun drawMessage(sender: String, timestamp: Long, senderColor: Int, body: String) {
            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = senderColor
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val time = timeFormatter.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
            block("$sender  •  ${ConversationDates.toPersianDigits(time)}", headerPaint, bottomPadding = 4f)
            // Paragraph-by-paragraph so long transcripts paginate between blocks.
            val paragraphs = body.split("\n\n")
            paragraphs.forEachIndexed { index, paragraph ->
                block(
                    paragraph,
                    bodyPaint,
                    bottomPadding = if (index == paragraphs.lastIndex) 20f else 8f,
                )
            }
        }

        fun finish(): PdfDocument {
            finishPage()
            return document
        }

        private fun block(text: String, paint: TextPaint, bottomPadding: Float) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.35f)
                .build()
            ensureSpace(layout.height.toFloat() + bottomPadding)
            val target = canvas ?: return
            target.save()
            target.translate(MARGIN, y)
            layout.draw(target)
            target.restore()
            y += layout.height + bottomPadding
        }

        private fun ensureSpace(height: Float) {
            if (y + height > bottomLimit) {
                finishPage()
                startPage()
            }
        }

        private fun startPage() {
            pageNumber++
            page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            canvas = page?.canvas
            y = MARGIN
        }

        private fun finishPage() {
            page?.let { document.finishPage(it) }
            page = null
            canvas = null
        }
    }
}
