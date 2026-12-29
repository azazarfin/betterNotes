package com.betternotes.app.domain.io

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteBlock
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.domain.model.NoteWebImageMode
import com.betternotes.app.domain.model.WebImagePastePreference
import com.betternotes.app.domain.parser.AiSmartPasteParser
import com.betternotes.app.domain.parser.KeyboardCueDetector
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Effortless document importer for Markdown (.md), Word (.docx), PDF (.pdf), and plain text (.txt).
 */
class DocumentImporter(private val context: Context) {

    init {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    suspend fun importFromUri(
        uri: Uri,
        webImagePastePreference: WebImagePastePreference = WebImagePastePreference.ASK
    ): Note = withContext(Dispatchers.IO) {
        val fileName = queryDisplayName(uri) ?: "Imported Document"
        val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()

        when {
            ext == "pdf" || mimeType == "application/pdf" -> importPdf(uri, fileName)
            ext == "docx" || mimeType.contains("wordprocessingml") -> importDocx(uri, fileName)
            ext == "doc" || mimeType == "application/msword" ->
                error("Older .doc files aren't supported yet — save the document as .docx or PDF to open it in BetterNotes.")
            else -> importMarkdownOrText(
                uri = uri,
                fileName = fileName,
                isMarkdown = ext == "md" || ext == "markdown" || mimeType.contains("markdown"),
                webImagePastePreference = webImagePastePreference
            )
        }
    }

    suspend fun copyImageToAppStorage(uri: Uri): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Could not read selected photo.")
        target.absolutePath
    }

    suspend fun extractPdfToEditableNote(pdfPath: String, originalTitle: String): Note =
        withContext(Dispatchers.IO) {
            val file = File(pdfPath)
            require(file.exists()) { "PDF file could not be found on this device." }
            val extractedText = PDDocument.load(file).use { doc ->
                PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            }
            val parsed = AiSmartPasteParser.parseMarkdown(extractedText)
            Note(
                title = "${originalTitle.removeSuffix(".pdf")} (Extracted)",
                blocks = parsed.blocks.ifEmpty { listOf(NoteBlock.Paragraph(text = extractedText.trim())) },
                sourceType = NoteSourceType.MARKDOWN,
                sourceFileName = file.name
            )
        }

    private fun importMarkdownOrText(
        uri: Uri,
        fileName: String,
        isMarkdown: Boolean,
        webImagePastePreference: WebImagePastePreference
    ): Note {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("Could not read file contents.")

        val parsed = AiSmartPasteParser.parseMarkdown(text)
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { "Imported Note" }
        val chosenTitle = parsed.suggestedTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val bodyBlocks = parsed.blocks.let { list ->
            val first = list.firstOrNull()
            if (first is NoteBlock.Heading && first.text == chosenTitle) list.drop(1) else list
        }
        val imageMode = if (parsed.hasWebImages) {
            when (webImagePastePreference) {
                WebImagePastePreference.ASK -> NoteWebImageMode.PENDING
                WebImagePastePreference.ALWAYS_LOAD -> NoteWebImageMode.SHOW
                WebImagePastePreference.ALWAYS_HIDE -> NoteWebImageMode.HIDE
            }
        } else {
            NoteWebImageMode.SHOW
        }
        return Note(
            title = chosenTitle,
            blocks = bodyBlocks.ifEmpty { listOf(NoteBlock.Paragraph()) },
            sourceType = if (isMarkdown || parsed.isRichFormatted) NoteSourceType.MARKDOWN else NoteSourceType.MANUAL,
            sourceFileName = fileName,
            webImageMode = imageMode
        )
    }

    private fun importPdf(uri: Uri, fileName: String): Note {
        val dir = File(context.filesDir, "documents").apply { mkdirs() }
        val target = File(dir, "${UUID.randomUUID()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Could not open PDF file.")

        val pageCount = runCatching {
            ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.getOrDefault(1)

        return Note(
            title = fileName.substringBeforeLast('.').ifBlank { "PDF Document" },
            blocks = listOf(NoteBlock.Paragraph()),
            sourceType = NoteSourceType.PDF,
            sourceFileName = fileName,
            pdfLocalPath = target.absolutePath,
            pdfPageCount = pageCount
        )
    }

    private fun importDocx(uri: Uri, fileName: String): Note {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Could not open Word document.")
        val blocks = stream.use { parseDocxStream(it) }
        val firstHeading = blocks.filterIsInstance<NoteBlock.Heading>().firstOrNull()?.text
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { "Word Document" }
        val chosenTitle = firstHeading?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val bodyBlocks = blocks.let { list ->
            val first = list.firstOrNull()
            if (first is NoteBlock.Heading && first.text == chosenTitle) list.drop(1) else list
        }

        return Note(
            title = chosenTitle,
            blocks = bodyBlocks.ifEmpty { listOf(NoteBlock.Paragraph(text = "(Empty document)")) },
            sourceType = NoteSourceType.DOCX,
            sourceFileName = fileName
        )
    }

    /**
     * Lightweight native Android OpenXML (.docx) parser using ZipInputStream + XmlPullParser.
     * Supports headings, bold/italic/highlights, numbered & bullet lists, tables, quotes, and embedded images.
     */
    internal fun parseDocxStream(input: InputStream): List<NoteBlock> {
        val zipEntries = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    zipEntries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val docXml = zipEntries["word/document.xml"]
            ?: error("This file does not appear to be a valid .docx Word document.")

        val relsMap = zipEntries["word/_rels/document.xml.rels"]?.let { parseRelationships(it) }.orEmpty()
        val numberingMap = zipEntries["word/numbering.xml"]?.let { parseNumberingFormats(it) }.orEmpty()

        val blocks = mutableListOf<NoteBlock>()
        var numberedCounter = 0

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(ByteArrayInputStream(docXml), "UTF-8")

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "tbl" -> {
                        numberedCounter = 0
                        parseWordTable(parser)?.let { blocks.add(it) }
                    }
                    "p" -> {
                        val parsedPara = parseWordParagraph(parser, relsMap, zipEntries, numberingMap)
                        for (b in parsedPara) {
                            if (b is NoteBlock.NumberedItem) {
                                numberedCounter++
                                blocks.add(b.copy(number = numberedCounter))
                            } else {
                                numberedCounter = 0
                                blocks.add(b)
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return blocks
    }

    private fun parseRelationships(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = target
                }
            }
            event = parser.next()
        }
        return map
    }

    private fun parseNumberingFormats(bytes: ByteArray): Map<String, Boolean> {
        // Maps numId -> true if ordered (decimal/lowerRoman/lowerLetter), false if bullet
        val abstractIsOrdered = mutableMapOf<String, Boolean>()
        val numToAbstract = mutableMapOf<String, String>()

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var currentAbstractId: String? = null
        var currentNumId: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "abstractNum" -> currentAbstractId = attrByLocalName(parser, "abstractNumId")
                    "numFmt" -> {
                        val fmt = attrByLocalName(parser, "val").orEmpty().lowercase()
                        if (currentAbstractId != null && !abstractIsOrdered.containsKey(currentAbstractId)) {
                            abstractIsOrdered[currentAbstractId] = fmt != "bullet" && fmt != "none"
                        }
                    }
                    "num" -> currentNumId = attrByLocalName(parser, "numId")
                    "abstractNumId" -> {
                        val ref = attrByLocalName(parser, "val")
                        if (currentNumId != null && ref != null) {
                            numToAbstract[currentNumId] = ref
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                if (parser.name == "abstractNum") currentAbstractId = null
                if (parser.name == "num") currentNumId = null
            }
            event = parser.next()
        }
        return numToAbstract.mapValues { (_, absId) -> abstractIsOrdered[absId] ?: false }
    }

    private data class WordRunSegment(
        val text: String,
        val bold: Boolean,
        val italic: Boolean,
        val highlight: Boolean
    )

    private fun parseWordParagraph(
        parser: XmlPullParser,
        relsMap: Map<String, String>,
        zipEntries: Map<String, ByteArray>,
        numberingMap: Map<String, Boolean>
    ): List<NoteBlock> {
        var styleName = ""
        var numId: String? = null
        var listIndent = 0
        val segments = mutableListOf<WordRunSegment>()
        val images = mutableListOf<NoteBlock.Image>()

        var inRun = false
        var runBold = false
        var runItalic = false
        var runHighlight = false
        val runText = StringBuilder()

        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "pStyle" -> styleName = attrByLocalName(parser, "val").orEmpty()
                    "numId" -> numId = attrByLocalName(parser, "val")
                    "ilvl" -> listIndent = attrByLocalName(parser, "val")?.toIntOrNull()?.coerceIn(0, 3) ?: 0
                    "r" -> {
                        inRun = true
                        runBold = false
                        runItalic = false
                        runHighlight = false
                        runText.setLength(0)
                    }
                    "b" -> if (inRun && attrByLocalName(parser, "val") != "0" && attrByLocalName(parser, "val") != "false") runBold = true
                    "i" -> if (inRun && attrByLocalName(parser, "val") != "0" && attrByLocalName(parser, "val") != "false") runItalic = true
                    "highlight" -> if (inRun && attrByLocalName(parser, "val") != "none") runHighlight = true
                    "t" -> if (inRun) runText.append(parser.nextText())
                    "tab" -> if (inRun) runText.append("  ")
                    "br" -> if (inRun) runText.append("\n")
                    "blip" -> {
                        val embedId = attrByLocalName(parser, "embed")
                        val target = embedId?.let { relsMap[it] }
                        val entryKey = target?.let { if (it.startsWith("word/")) it else "word/${it.trimStart('/')}" }
                        val imgBytes = entryKey?.let { zipEntries[it] }
                        if (imgBytes != null) {
                            val savedPath = saveEmbeddedImage(imgBytes, entryKey.substringAfterLast('.', "png"))
                            images.add(NoteBlock.Image(localPath = savedPath))
                        }
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "r" -> {
                        val raw = runText.toString()
                        if (raw.isNotEmpty()) {
                            // Merge adjacent runs with identical formatting so Word proofing splits
                            // don't produce broken "**Hel****lo**" fragments!
                            val prev = segments.lastOrNull()
                            if (prev != null && prev.bold == runBold && prev.italic == runItalic && prev.highlight == runHighlight) {
                                segments[segments.lastIndex] = prev.copy(text = prev.text + raw)
                            } else {
                                segments.add(WordRunSegment(raw, runBold, runItalic, runHighlight))
                            }
                        }
                        inRun = false
                    }
                    "p" -> break
                }
            }
            event = parser.next()
        }

        val textBuilder = StringBuilder()
        for (seg in segments) {
            textBuilder.append(applyInlineWordFormatting(seg.text, seg.bold, seg.italic, seg.highlight))
        }

        val out = mutableListOf<NoteBlock>()
        val cleanText = textBuilder.toString().trim()
        if (cleanText.isNotEmpty()) {
            val lowerStyle = styleName.lowercase()
            val headingLevel = when {
                lowerStyle == "title" || lowerStyle == "heading1" || lowerStyle == "heading 1" -> 1
                lowerStyle == "subtitle" || lowerStyle == "heading2" || lowerStyle == "heading 2" -> 2
                lowerStyle.startsWith("heading") -> 3
                else -> 0
            }
            when {
                headingLevel > 0 -> {
                    val plainHeading = cleanText.replace("**", "").replace("==", "")
                    out.add(NoteBlock.Heading(level = headingLevel, text = plainHeading))
                }
                lowerStyle.contains("quote") -> {
                    out.add(NoteBlock.Annotation(kind = AnnotationKind.QUOTE, text = cleanText))
                }
                numId != null && numId != "0" -> {
                    val isOrdered = numberingMap[numId] ?: false
                    if (isOrdered) {
                        out.add(NoteBlock.NumberedItem(number = 1, text = cleanText, indent = listIndent))
                    } else {
                        out.add(NoteBlock.BulletItem(text = cleanText, indent = listIndent))
                    }
                }
                else -> {
                    val cue = KeyboardCueDetector.detectAnnotationPrefix(cleanText)
                    if (cue != null && cue.second.isNotBlank()) {
                        out.add(NoteBlock.Annotation(kind = cue.first, text = cue.second))
                    } else {
                        out.add(NoteBlock.Paragraph(text = cleanText))
                    }
                }
            }
        }
        out.addAll(images)
        return out
    }

    private fun parseWordTable(parser: XmlPullParser): NoteBlock.Table? {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        var inCell = false
        val cellText = StringBuilder()

        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "tr" -> currentRow = mutableListOf()
                    "tc" -> {
                        inCell = true
                        cellText.setLength(0)
                    }
                    "t" -> if (inCell) cellText.append(parser.nextText())
                    "br" -> if (inCell) cellText.append(" ")
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "p" -> if (inCell && cellText.isNotEmpty() && !cellText.endsWith(" ")) cellText.append(" ")
                    "tc" -> {
                        currentRow.add(cellText.toString().trim())
                        inCell = false
                    }
                    "tr" -> if (currentRow.isNotEmpty()) rows.add(currentRow.toList())
                    "tbl" -> break
                }
            }
            event = parser.next()
        }

        if (rows.isEmpty()) return null
        val headers = rows.first()
        val dataRows = rows.drop(1).map { row ->
            List(headers.size) { idx -> row.getOrElse(idx) { "" } }
        }
        return NoteBlock.Table(headers = headers, rows = dataRows)
    }

    private fun applyInlineWordFormatting(
        raw: String,
        bold: Boolean,
        italic: Boolean,
        highlight: Boolean
    ): String {
        if (raw.isBlank()) return raw
        val leadSpace = raw.takeWhile { it == ' ' }
        val trailSpace = raw.takeLastWhile { it == ' ' }
        var core = raw.trim()
        if (core.isEmpty()) return raw
        if (bold && !core.startsWith("**")) core = "**$core**"
        if (italic && !core.startsWith("*")) core = "*$core*"
        if (highlight) core = "==$core=="
        return "$leadSpace$core$trailSpace"
    }

    private fun saveEmbeddedImage(bytes: ByteArray, ext: String): String {
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val safeExt = ext.lowercase().takeIf { it in setOf("png", "jpg", "jpeg", "webp") } ?: "png"
        val file = File(dir, "${UUID.randomUUID()}.$safeExt")
        file.writeBytes(bytes)
        return file.absolutePath
    }

    private fun attrByLocalName(parser: XmlPullParser, localName: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i) == localName) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}
