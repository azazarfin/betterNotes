package com.betternotes.app.domain.io

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.core.graphics.toColorInt
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteBlock
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.domain.model.NoteWebImageMode
import com.betternotes.app.domain.parser.LatexMathFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Cleanly exports BetterNotes notes to a warm editorial typeset PDF or clean readable text.
 */
object NoteExporter {

    private val COLOR_BG = "#F6EFE2".toColorInt()
    private val COLOR_INK_DARK = "#1C1917".toColorInt()
    private val COLOR_INK_BODY = "#292524".toColorInt()
    private val COLOR_ACCENT = "#B45309".toColorInt()
    private val COLOR_RULE_TITLE = "#E4DCCE".toColorInt()
    private val COLOR_STROKE = "#D6CFC2".toColorInt()
    private val COLOR_CODE_BG = "#F2ECE1".toColorInt()
    private val COLOR_ANN_NOTE = "#EAF4EE".toColorInt()
    private val COLOR_ANN_IMPORTANT = "#FEF2E4".toColorInt()
    private val COLOR_ANN_QUESTION = "#ECF3FB".toColorInt()
    private val COLOR_ANN_TIP = "#F2F5E8".toColorInt()
    private val COLOR_ANN_QUOTE = "#F7EEF2".toColorInt()

    private val RX_BOLD_ITALIC = Regex("\\*\\*\\*(.*?)\\*\\*\\*")
    private val RX_BOLD = Regex("\\*\\*(.*?)\\*\\*")
    private val RX_BOLD_UNDER = Regex("__(.*?)__")
    private val RX_STRIKE = Regex("~~(.*?)~~")
    private val RX_HIGHLIGHT = Regex("==(.*?)==")
    private val RX_ITALIC = Regex("\\*([^\\s*](?:[^*\n]*?[^\\s*])?)\\*")
    private val RX_INLINE_CODE = Regex("`([^`]+)`")
    private val RX_LINK = Regex("\\[([^]]+)]\\([^)]+\\)")
    private val RX_PAREN_MATH = Regex("\\\\\\((.+?)\\\\\\)")
    private val RX_DOLLAR_MATH = Regex("\\$([^\\s$\\n](?:[^$\\n]*?[^\\s$\\n])?)\\$")
    private val RX_CURRENCY_GUARD = Regex("^\\d[\\d,.]*\\s+[a-zA-Z]")
    private val RX_SAFE_FILENAME = Regex("[^a-zA-Z0-9 _-]")

    private const val PDF_IMAGE_MAX_EDGE_PX = 1200

    fun toReadableText(note: Note): String = buildString {
        if (note.title.isNotBlank()) {
            append(note.title.trim()).append("\n")
            append("=".repeat(note.title.trim().length.coerceAtMost(48))).append("\n\n")
        }
        if (note.sourceType == NoteSourceType.PDF && note.pdfAnnotations.isNotEmpty()) {
            append("PDF Annotations (${note.sourceFileName ?: "Document"}):\n\n")
            note.pdfAnnotations.sortedBy { it.pageIndex }.forEach { ann ->
                append("• Page ${ann.pageIndex + 1} [${ann.kind.displayName}]: ${ann.text}\n")
            }
            return@buildString
        }
        for (block in note.blocks) {
            when (block) {
                is NoteBlock.Heading -> append("\n").append(block.text).append("\n\n")
                is NoteBlock.Paragraph -> if (block.text.isNotBlank()) append(cleanInline(block.text)).append("\n\n")
                is NoteBlock.BulletItem -> append("  ".repeat(block.indent)).append("• ").append(cleanInline(block.text)).append("\n")
                is NoteBlock.NumberedItem -> append("  ".repeat(block.indent)).append("${block.number}. ").append(cleanInline(block.text)).append("\n")
                is NoteBlock.ChecklistItem -> append(if (block.checked) "[✓] " else "[ ] ").append(cleanInline(block.text)).append("\n")
                is NoteBlock.Annotation -> append("[${block.kind.displayName}] ${cleanInline(block.text)}\n\n")
                is NoteBlock.Table -> {
                    append(block.headers.joinToString(" | ")).append("\n")
                    append("-".repeat(36)).append("\n")
                    block.rows.forEach { row -> append(row.joinToString(" | ")).append("\n") }
                    append("\n")
                }
                is NoteBlock.Code -> append("\n--- ${block.language.ifBlank { "Snippet" }} ---\n${block.code}\n---\n\n")
                is NoteBlock.MathFormula -> append("\n  ${LatexMathFormatter.toReadableInline(block.latex)}\n\n")
                is NoteBlock.Divider -> append("\n────────────────────────\n\n")
                is NoteBlock.Image -> {
                    if (!block.isWebImage || note.webImageMode == NoteWebImageMode.SHOW) {
                        append("[Photo: ${block.caption.ifBlank { "Attachment" }}]\n\n")
                    }
                }
            }
        }
    }.trim()

    suspend fun exportToPdfFile(context: Context, note: Note): File = withContext(Dispatchers.IO) {
        val pageWidth = 595 // A4 @ 72dpi
        val pageHeight = 842
        val marginX = 48f
        val contentWidth = pageWidth - marginX * 2f

        val pdf = PdfDocument()
        try {
            var pageNum = 1
            var currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            var canvas = currentPage.canvas
            var y = 60f

            val bgPaint = Paint().apply { color = COLOR_BG }
            fun fillWarmPageBg() {
                canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)
            }
            fillWarmPageBg()

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > pageHeight - 54f) {
                    pdf.finishPage(currentPage)
                    pageNum++
                    currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = currentPage.canvas
                    fillWarmPageBg()
                    y = 56f
                }
            }

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_DARK
                textSize = 22f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_DARK
                textSize = 15.5f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_BODY
                textSize = 11.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_DARK
                textSize = 9.8f
                typeface = Typeface.MONOSPACE
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_ACCENT
                textSize = 10f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val titleRulePaint = Paint().apply {
                color = COLOR_RULE_TITLE
                strokeWidth = 1f
            }
            val strokePaint = Paint().apply {
                color = COLOR_STROKE
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            val codeBgPaint = Paint().apply { color = COLOR_CODE_BG }
            val dividerPaint = Paint().apply {
                color = COLOR_STROKE
                strokeWidth = 1f
            }

            fun drawWrapped(text: String, paint: Paint, x: Float, maxW: Float, lineHeight: Float) {
                val lines = wrapLines(text, paint, maxW)
                for (line in lines) {
                    ensureSpace(lineHeight + 4f)
                    canvas.drawText(line, x, y, paint)
                    y += lineHeight
                }
            }

            if (note.title.isNotBlank()) {
                drawWrapped(note.title, titlePaint, marginX, contentWidth, 28f)
                y += 6f
                canvas.drawLine(marginX, y, pageWidth - marginX, y, titleRulePaint)
                y += 20f
            }

            if (note.sourceType == NoteSourceType.PDF) {
                drawWrapped("Annotations for ${note.sourceFileName ?: note.title}", headingPaint, marginX, contentWidth, 22f)
                y += 8f
                note.pdfAnnotations.sortedBy { it.pageIndex }.forEach { ann ->
                    drawWrapped("Page ${ann.pageIndex + 1} · ${ann.kind.displayName}", labelPaint, marginX, contentWidth, 16f)
                    drawWrapped(ann.text, bodyPaint, marginX, contentWidth, 17f)
                    y += 10f
                }
            } else {
                for (block in note.blocks) {
                    when (block) {
                        is NoteBlock.Heading -> {
                            y += 6f
                            headingPaint.textSize = when (block.level) {
                                1 -> 16.5f
                                2 -> 14.5f
                                else -> 13f
                            }
                            drawWrapped(block.text, headingPaint, marginX, contentWidth, 22f)
                            y += 4f
                        }
                        is NoteBlock.Paragraph -> {
                            if (block.text.isNotBlank()) {
                                drawWrapped(cleanInline(block.text), bodyPaint, marginX, contentWidth, 17f)
                                y += 8f
                            }
                        }
                        is NoteBlock.BulletItem -> {
                            val indentPx = block.indent * 14f
                            drawWrapped("•  ${cleanInline(block.text)}", bodyPaint, marginX + indentPx, contentWidth - indentPx, 17f)
                            y += 4f
                        }
                        is NoteBlock.NumberedItem -> {
                            val indentPx = block.indent * 14f
                            drawWrapped("${block.number}.  ${cleanInline(block.text)}", bodyPaint, marginX + indentPx, contentWidth - indentPx, 17f)
                            y += 4f
                        }
                        is NoteBlock.ChecklistItem -> {
                            val mark = if (block.checked) "☑" else "☐"
                            drawWrapped("$mark  ${cleanInline(block.text)}", bodyPaint, marginX, contentWidth, 17f)
                            y += 4f
                        }
                        is NoteBlock.Annotation -> {
                            val lines = wrapLines(cleanInline(block.text), bodyPaint, contentWidth - 28f)
                            val boxHeight = 30f + lines.size * 17f
                            ensureSpace(boxHeight + 12f)
                            val fillPaint = Paint().apply {
                                color = when (block.kind) {
                                    AnnotationKind.NOTE -> COLOR_ANN_NOTE
                                    AnnotationKind.IMPORTANT -> COLOR_ANN_IMPORTANT
                                    AnnotationKind.QUESTION -> COLOR_ANN_QUESTION
                                    AnnotationKind.TIP -> COLOR_ANN_TIP
                                    AnnotationKind.QUOTE -> COLOR_ANN_QUOTE
                                }
                            }
                            val rect = RectF(marginX, y - 10f, pageWidth - marginX, y - 10f + boxHeight)
                            canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
                            canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                            canvas.drawText(block.kind.displayName.uppercase(), marginX + 14f, y + 6f, labelPaint)
                            var innerY = y + 23f
                            for (l in lines) {
                                canvas.drawText(l, marginX + 14f, innerY, bodyPaint)
                                innerY += 17f
                            }
                            y += boxHeight + 6f
                        }
                        is NoteBlock.Code -> {
                            val codeLines = block.code.lines().flatMap { wrapLines(it, codePaint, contentWidth - 24f) }
                            val boxH = 26f + codeLines.size * 14f
                            ensureSpace(boxH.coerceAtMost(pageHeight - 120f))
                            val rect = RectF(marginX, y - 10f, pageWidth - marginX, (y - 10f + boxH).coerceAtMost(pageHeight - 40f))
                            canvas.drawRoundRect(rect, 8f, 8f, codeBgPaint)
                            canvas.drawText(block.language.ifBlank { "Snippet" }, marginX + 12f, y + 4f, labelPaint)
                            y += 18f
                            for (cl in codeLines) {
                                ensureSpace(15f)
                                canvas.drawText(cl, marginX + 12f, y, codePaint)
                                y += 14f
                            }
                            y += 12f
                        }
                        is NoteBlock.MathFormula -> {
                            val readable = LatexMathFormatter.toReadableInline(block.latex)
                            drawWrapped(readable, headingPaint, marginX + 16f, contentWidth - 32f, 22f)
                            y += 8f
                        }
                        is NoteBlock.Table -> {
                            val headerLine = block.headers.joinToString("   |   ") { cleanInline(it) }
                            drawWrapped(headerLine, labelPaint, marginX, contentWidth, 16f)
                            block.rows.forEach { row ->
                                drawWrapped(row.joinToString("   |   ") { cleanInline(it) }, bodyPaint, marginX, contentWidth, 16f)
                            }
                            y += 10f
                        }
                        is NoteBlock.Divider -> {
                            ensureSpace(16f)
                            canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
                            y += 16f
                        }
                        is NoteBlock.Image -> {
                            if (!block.isWebImage || note.webImageMode == NoteWebImageMode.SHOW) {
                                val imgFile = block.localPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                                val bitmap = imgFile?.let { decodeSampledBitmap(it.absolutePath, PDF_IMAGE_MAX_EDGE_PX) }
                                if (bitmap != null) {
                                    try {
                                        val aspect = bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
                                        val maxH = 260f
                                        var drawW = contentWidth
                                        var drawH = drawW * aspect
                                        if (drawH > maxH) {
                                            drawH = maxH
                                            drawW = (drawH / aspect.coerceAtLeast(0.05f)).coerceAtMost(contentWidth)
                                        }
                                        ensureSpace(drawH + 28f)
                                        val left = marginX + (contentWidth - drawW) / 2f
                                        val dst = RectF(left, y, left + drawW, y + drawH)
                                        canvas.drawBitmap(bitmap, null, dst, null)
                                        y += drawH + 14f
                                        if (block.caption.isNotBlank()) {
                                            drawWrapped(block.caption, bodyPaint, marginX, contentWidth, 16f)
                                        }
                                        y += 8f
                                    } finally {
                                        bitmap.recycle()
                                    }
                                } else {
                                    drawWrapped("[Photo: ${block.caption.ifBlank { "Attached image" }}]", bodyPaint, marginX, contentWidth, 17f)
                                    y += 6f
                                }
                            }
                        }
                    }
                }
            }

            pdf.finishPage(currentPage)

            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            // Prune previously exported PDFs so plaintext exports don't accumulate in cache
            val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
            exportDir.listFiles()?.forEach { old ->
                if (old.isFile && old.lastModified() < cutoff) old.delete()
            }
            val safeName = note.title.ifBlank { "BetterNotes" }
                .replace(RX_SAFE_FILENAME, "")
                .trim()
                .replace(' ', '_')
                .take(40)
                .ifBlank { "BetterNotes" }
            val outFile = File(exportDir, "$safeName.pdf")
            outFile.outputStream().use { pdf.writeTo(it) }
            outFile
        } finally {
            pdf.close()
        }
    }

    private fun decodeSampledBitmap(path: String, maxEdgePx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (maxOf(w, h) > maxEdgePx * 2) {
            sample *= 2
            w /= 2
            h /= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(path, opts)
    }.getOrNull()

    fun sharePdf(context: Context, pdfFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share note as PDF"))
    }

    fun shareText(context: Context, note: Note) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, note.title.ifBlank { "BetterNotes" })
            putExtra(Intent.EXTRA_TEXT, toReadableText(note))
        }
        context.startActivity(Intent.createChooser(intent, "Share note"))
    }

    private fun cleanInline(raw: String): String = raw
        .replace(RX_BOLD_ITALIC, "$1")
        .replace(RX_BOLD, "$1")
        .replace(RX_BOLD_UNDER, "$1")
        .replace(RX_STRIKE, "$1")
        .replace(RX_HIGHLIGHT, "$1")
        .replace(RX_ITALIC, "$1")
        .replace(RX_INLINE_CODE, "$1")
        .replace(RX_LINK, "$1")
        .replace(RX_PAREN_MATH) { LatexMathFormatter.toReadableInline(it.groupValues[1]) }
        .replace(RX_DOLLAR_MATH) { m ->
            val inner = m.groupValues[1]
            if (RX_CURRENCY_GUARD.containsMatchIn(inner)) m.value
            else LatexMathFormatter.toReadableInline(inner)
        }

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        for (rawParagraph in text.split('\n')) {
            if (rawParagraph.isEmpty()) {
                result.add("")
                continue
            }
            val words = rawParagraph.split(' ')
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) result.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return result
    }
}
