package com.betternotes.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
enum class WebImagePastePreference {
    ASK,
    ALWAYS_LOAD,
    ALWAYS_HIDE
}

@Serializable
enum class NoteWebImageMode {
    PENDING,
    SHOW,
    HIDE
}

@Serializable
enum class SyncBackendType {
    SELF_HOSTED,
    SUPABASE
}

@Serializable
enum class NoteSourceType {
    MANUAL,
    AI_PASTE,
    MARKDOWN,
    DOCX,
    PDF
}

@Serializable
enum class NoteColorLabel(val displayName: String) {
    NONE("Paper"),
    SAND("Sand"),
    SAGE("Sage"),
    SKY("Sky"),
    ROSE("Rose"),
    OCHRE("Ochre")
}

@Serializable
enum class AnnotationKind(val displayName: String, val cueHint: String) {
    NOTE("Note", "Note:"),
    IMPORTANT("Important", "! or Important:"),
    QUESTION("Question", "? or Q:"),
    TIP("Tip", "Tip:"),
    QUOTE("Quote", ">")
}

@Serializable
sealed class NoteBlock {
    abstract val id: String

    @Serializable
    @SerialName("heading")
    data class Heading(
        override val id: String = newBlockId(),
        val level: Int = 1,
        val text: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("paragraph")
    data class Paragraph(
        override val id: String = newBlockId(),
        val text: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("bullet")
    data class BulletItem(
        override val id: String = newBlockId(),
        val text: String = "",
        val indent: Int = 0
    ) : NoteBlock()

    @Serializable
    @SerialName("numbered")
    data class NumberedItem(
        override val id: String = newBlockId(),
        val number: Int = 1,
        val text: String = "",
        val indent: Int = 0
    ) : NoteBlock()

    @Serializable
    @SerialName("checklist")
    data class ChecklistItem(
        override val id: String = newBlockId(),
        val text: String = "",
        val checked: Boolean = false
    ) : NoteBlock()

    @Serializable
    @SerialName("annotation")
    data class Annotation(
        override val id: String = newBlockId(),
        val kind: AnnotationKind = AnnotationKind.NOTE,
        val text: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("table")
    data class Table(
        override val id: String = newBlockId(),
        val headers: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList()
    ) : NoteBlock()

    @Serializable
    @SerialName("code")
    data class Code(
        override val id: String = newBlockId(),
        val language: String = "",
        val code: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("math")
    data class MathFormula(
        override val id: String = newBlockId(),
        val latex: String = ""
    ) : NoteBlock()

    @Serializable
    @SerialName("divider")
    data class Divider(
        override val id: String = newBlockId()
    ) : NoteBlock()

    @Serializable
    @SerialName("image")
    data class Image(
        override val id: String = newBlockId(),
        val localPath: String = "",
        val caption: String = "",
        val remoteUrl: String = ""
    ) : NoteBlock() {
        val isWebImage: Boolean
            get() = remoteUrl.isNotBlank()
    }
}

@Serializable
data class PdfAnnotation(
    val id: String = newBlockId(),
    val pageIndex: Int,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.25f,
    val kind: AnnotationKind = AnnotationKind.NOTE,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class NoteContentPayload(
    val title: String = "",
    val blocks: List<NoteBlock> = listOf(NoteBlock.Paragraph()),
    val folderId: String? = null,
    val colorLabel: NoteColorLabel = NoteColorLabel.NONE,
    val isPinned: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val sourceType: NoteSourceType = NoteSourceType.MANUAL,
    val sourceFileName: String? = null,
    val pdfLocalPath: String? = null,
    val pdfPageCount: Int = 0,
    val pdfAnnotations: List<PdfAnnotation> = emptyList(),
    val webImageMode: NoteWebImageMode = NoteWebImageMode.SHOW,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val blocks: List<NoteBlock> = listOf(NoteBlock.Paragraph()),
    val folderId: String? = null,
    val colorLabel: NoteColorLabel = NoteColorLabel.NONE,
    val isPinned: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val sourceType: NoteSourceType = NoteSourceType.MANUAL,
    val sourceFileName: String? = null,
    val pdfLocalPath: String? = null,
    val pdfPageCount: Int = 0,
    val pdfAnnotations: List<PdfAnnotation> = emptyList(),
    val webImageMode: NoteWebImageMode = NoteWebImageMode.SHOW,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncVersion: Long = 1L,
    val isDirty: Boolean = true
) {
    val webImageCount: Int
        get() = blocks.count { it is NoteBlock.Image && it.isWebImage }

    val hasWebImages: Boolean
        get() = webImageCount > 0

    fun toPayload(): NoteContentPayload = NoteContentPayload(
        title = title,
        blocks = blocks,
        folderId = folderId,
        colorLabel = colorLabel,
        isPinned = isPinned,
        isTrashed = isTrashed,
        trashedAt = trashedAt,
        sourceType = sourceType,
        sourceFileName = sourceFileName,
        pdfLocalPath = pdfLocalPath,
        pdfPageCount = pdfPageCount,
        pdfAnnotations = pdfAnnotations,
        webImageMode = webImageMode,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    fun previewSnippet(maxChars: Int = 150): String {
        if (sourceType == NoteSourceType.PDF) {
            val annCount = pdfAnnotations.size
            val pageText = when {
                pdfPageCount == 1 -> "1 page"
                pdfPageCount > 1 -> "$pdfPageCount pages"
                else -> "PDF document"
            }
            return if (annCount > 0) {
                "$pageText · $annCount annotation${if (annCount == 1) "" else "s"}"
            } else {
                "$pageText · Tap to read and annotate"
            }
        }
        val sb = StringBuilder()
        for (block in blocks) {
            val chunk = when (block) {
                is NoteBlock.Heading -> block.text
                is NoteBlock.Paragraph -> block.text
                is NoteBlock.BulletItem -> "• ${block.text}"
                is NoteBlock.NumberedItem -> "${block.number}. ${block.text}"
                is NoteBlock.ChecklistItem -> "${if (block.checked) "✓" else "○"} ${block.text}"
                is NoteBlock.Annotation -> "${block.kind.displayName}: ${block.text}"
                is NoteBlock.Table -> "Table (${block.headers.size} columns, ${block.rows.size} rows)"
                is NoteBlock.Code -> if (block.language.isNotBlank()) "${block.language} snippet" else "Code snippet"
                is NoteBlock.MathFormula -> block.latex
                is NoteBlock.Image -> {
                    if (block.isWebImage && webImageMode != NoteWebImageMode.SHOW) ""
                    else block.caption.ifBlank { "Photo attachment" }
                }
                is NoteBlock.Divider -> ""
            }.trim()
            if (chunk.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append("  ")
                sb.append(chunk)
                if (sb.length >= maxChars) break
            }
        }
        val clean = sb.toString()
            .replace(RX_BOLD_ITALIC, "$1")
            .replace(RX_BOLD, "$1")
            .replace(RX_BOLD_UNDER, "$1")
            .replace(RX_STRIKE, "$1")
            .replace(RX_HIGHLIGHT, "$1")
            .replace(RX_INLINE_CODE, "$1")
            .replace(RX_ITALIC, "$1")
            .replace(RX_IMAGE, "")
            .replace(RX_LINK, "$1")
            .replace(RX_ESCAPED_PUNCT, "$1")
            .replace(RX_PAREN_MATH, "$1")
            .trim()
        return if (clean.length > maxChars) clean.take(maxChars).trimEnd() + "…" else clean
    }

    fun searchableText(): String = buildString {
        append(title).append('\n')
        sourceFileName?.let { append(it).append('\n') }
        for (block in blocks) {
            when (block) {
                is NoteBlock.Heading -> append(block.text)
                is NoteBlock.Paragraph -> append(block.text)
                is NoteBlock.BulletItem -> append(block.text)
                is NoteBlock.NumberedItem -> append(block.text)
                is NoteBlock.ChecklistItem -> append(block.text)
                is NoteBlock.Annotation -> append(block.kind.displayName).append(' ').append(block.text)
                is NoteBlock.Table -> {
                    append(block.headers.joinToString(" "))
                    block.rows.forEach { append(' ').append(it.joinToString(" ")) }
                }
                is NoteBlock.Code -> append(block.language).append(' ').append(block.code)
                is NoteBlock.MathFormula -> append(block.latex)
                is NoteBlock.Image -> {
                    if (!block.isWebImage || webImageMode == NoteWebImageMode.SHOW) {
                        append(block.caption)
                    }
                }
                is NoteBlock.Divider -> {}
            }
            append('\n')
        }
        pdfAnnotations.forEach { append(it.text).append('\n') }
    }

    companion object {
        private val RX_BOLD_ITALIC = Regex("\\*\\*\\*(.*?)\\*\\*\\*")
        private val RX_BOLD = Regex("\\*\\*(.*?)\\*\\*")
        private val RX_BOLD_UNDER = Regex("__(.*?)__")
        private val RX_STRIKE = Regex("~~(.*?)~~")
        private val RX_HIGHLIGHT = Regex("==(.*?)==")
        private val RX_INLINE_CODE = Regex("`([^`]+)`")
        private val RX_ITALIC = Regex("\\*([^\\s*](?:[^*\n]*?[^\\s*])?)\\*")
        private val RX_IMAGE = Regex("!\\[([^]]*)]\\([^)]+\\)")
        private val RX_LINK = Regex("\\[([^]]+)]\\([^)]+\\)")
        private val RX_ESCAPED_PUNCT = Regex("\\\\([.\\-+!#])")
        private val RX_PAREN_MATH = Regex("\\\\\\((.+?)\\\\\\)")

        fun fromPayload(
            id: String,
            payload: NoteContentPayload,
            syncVersion: Long,
            isDirty: Boolean
        ): Note = Note(
            id = id,
            title = payload.title,
            blocks = payload.blocks.ifEmpty { listOf(NoteBlock.Paragraph()) },
            folderId = payload.folderId,
            colorLabel = payload.colorLabel,
            isPinned = payload.isPinned,
            isTrashed = payload.isTrashed,
            trashedAt = payload.trashedAt,
            sourceType = payload.sourceType,
            sourceFileName = payload.sourceFileName,
            pdfLocalPath = payload.pdfLocalPath,
            pdfPageCount = payload.pdfPageCount,
            pdfAnnotations = payload.pdfAnnotations,
            webImageMode = payload.webImageMode,
            createdAt = payload.createdAt,
            updatedAt = payload.updatedAt,
            syncVersion = syncVersion,
            isDirty = isDirty
        )
    }
}

@Serializable
data class FolderPayload(
    val name: String,
    val colorLabel: NoteColorLabel = NoteColorLabel.OCHRE,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class Folder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorLabel: NoteColorLabel = NoteColorLabel.OCHRE,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncVersion: Long = 1L,
    val isDirty: Boolean = true
)

fun newBlockId(): String = UUID.randomUUID().toString().substring(0, 12)
