package app.hamsafar.android.feature.chat

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import app.hamsafar.android.core.database.AttachmentDao
import app.hamsafar.android.core.database.ChatAttachmentEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Attachment shown in the composer / message bubble. [localUri] is a
 * content URI; file bytes are never held here.
 */
data class ChatAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val byteSize: Long,
    val localUri: String,
)

val ChatAttachment.isImage: Boolean get() = mimeType.startsWith("image/")
val ChatAttachment.isPdf: Boolean get() = mimeType == AttachmentRules.MIME_PDF

enum class AttachmentRejection(val message: String) {
    UNSUPPORTED_TYPE("این نوع فایل پشتیبانی نمی‌شود. فقط تصویر یا PDF."),
    TOO_LARGE("حجم فایل بیشتر از حد مجاز است."),
    UNKNOWN_SIZE("حجم فایل مشخص نشد."),
    TOO_MANY("حداکثر ${AttachmentRules.MAX_ATTACHMENTS} فایل می‌توانید ضمیمه کنید."),
}

/** Pure, testable picker rules (no Android types). */
object AttachmentRules {
    const val MAX_ATTACHMENTS = 5
    const val MAX_BYTES = 10L * 1024 * 1024
    const val MIME_IMAGE = "image/*"
    const val MIME_PDF = "application/pdf"

    val pickerMimeTypes = arrayOf(MIME_IMAGE, MIME_PDF)

    fun isSupported(mimeType: String?): Boolean =
        mimeType != null && (mimeType.startsWith("image/") || mimeType == MIME_PDF)

    fun validate(mimeType: String?, byteSize: Long?): AttachmentRejection? = when {
        !isSupported(mimeType) -> AttachmentRejection.UNSUPPORTED_TYPE
        byteSize == null || byteSize <= 0L -> AttachmentRejection.UNKNOWN_SIZE
        byteSize > MAX_BYTES -> AttachmentRejection.TOO_LARGE
        else -> null
    }

    fun canAdd(currentCount: Int): AttachmentRejection? =
        if (currentCount >= MAX_ATTACHMENTS) AttachmentRejection.TOO_MANY else null

    /** Human-readable size with Persian digits; null size is "نامشخص". */
    fun formatSize(byteSize: Long?): String {
        if (byteSize == null || byteSize <= 0L) return "نامشخص"
        val text = when {
            byteSize < 1024L -> "${byteSize} بایت"
            byteSize < 1024L * 1024L -> {
                val kb = byteSize / 1024.0
                "${trimDecimal(kb)} کیلوبایت"
            }
            else -> {
                val mb = byteSize / (1024.0 * 1024.0)
                "${trimDecimal(mb)} مگابایت"
            }
        }
        return ConversationDates.toPersianDigits(text)
    }

    private fun trimDecimal(value: Double): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded % 1.0 == 0.0) {
            rounded.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", rounded).replace('.', '٫')
        }
    }
}

/**
 * Provider-neutral byte source. Today everything is local; a future
 * backend/object-storage implementation can resolve the same metadata
 * without touching chat UI.
 */
interface AttachmentStorage {
    fun takePersistableRead(uri: Uri): Boolean
}

/**
 * Local storage: keeps the system picker's content URI and persists the
 * read grant. No file is copied and no bytes are loaded into memory.
 */
class LocalUriAttachmentStorage(private val context: Context) : AttachmentStorage {
    override fun takePersistableRead(uri: Uri): Boolean = runCatching {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        true
    }.getOrDefault(false)
}

/** A picked file's metadata, resolved from the content resolver. */
data class PickedAttachment(
    val displayName: String,
    val mimeType: String,
    val byteSize: Long?,
    val localUri: String,
    val persistable: Boolean,
)

internal suspend fun resolvePickedAttachment(
    context: Context,
    uri: Uri,
    storage: AttachmentStorage,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): PickedAttachment? = withContext(ioDispatcher) {
    val resolver = context.contentResolver
    var name: String? = null
    var size: Long? = null
    runCatching {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    }
    val mime = resolver.getType(uri) ?: mimeFromName(name)
    val fallbackName = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "فایل"
    val persisted = storage.takePersistableRead(uri)
    PickedAttachment(
        displayName = fallbackName.take(120),
        mimeType = mime ?: "application/octet-stream",
        byteSize = size,
        localUri = uri.toString(),
        persistable = persisted,
    )
}

private fun mimeFromName(name: String?): String? = when (name?.substringAfterLast('.', "")?.lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "pdf" -> AttachmentRules.MIME_PDF
    else -> null
}

/**
 * Attachment metadata persistence. Rows are inserted when picked (with no
 * conversation/message binding yet) and bound when the user message is
 * actually sent, so history restoration can show them again.
 */
class AttachmentRepository(
    private val dao: AttachmentDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun addPending(picked: PickedAttachment, id: String = UUID.randomUUID().toString()): ChatAttachment {
        val now = System.currentTimeMillis()
        val entity = ChatAttachmentEntity(
            id = id,
            conversationId = null,
            messageId = null,
            displayName = picked.displayName,
            mimeType = picked.mimeType,
            byteSize = picked.byteSize ?: 0L,
            localUri = picked.localUri,
            createdAtEpochMs = now,
            uploadStatus = STATUS_LOCAL,
            checksum = null,
        )
        withContext(ioDispatcher) { dao.insert(entity) }
        return entity.toAttachment()
    }

    suspend fun bindToMessage(attachmentIds: List<String>, conversationId: String, messageId: String) {
        if (attachmentIds.isEmpty()) return
        withContext(ioDispatcher) { dao.bindToMessage(attachmentIds, conversationId, messageId) }
    }

    /** Attachments grouped by their sent message id. */
    suspend fun byConversation(conversationId: String): Map<String, List<ChatAttachment>> =
        withContext(ioDispatcher) {
            dao.forConversation(conversationId)
                .mapNotNull { entity -> entity.messageId?.let { it to entity.toAttachment() } }
                .groupBy({ it.first }, { it.second })
        }

    suspend fun delete(attachmentId: String) {
        withContext(ioDispatcher) { dao.deleteById(attachmentId) }
    }

    private companion object {
        const val STATUS_LOCAL = "local"
    }
}

private fun ChatAttachmentEntity.toAttachment(): ChatAttachment = ChatAttachment(
    id = id,
    displayName = displayName,
    mimeType = mimeType,
    byteSize = byteSize,
    localUri = localUri,
)
