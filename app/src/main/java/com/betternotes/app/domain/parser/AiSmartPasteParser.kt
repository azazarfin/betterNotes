package com.betternotes.app.domain.parser

import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.NoteBlock

data class SmartPasteResult(
    val isRichFormatted: Boolean,
    val blocks: List<NoteBlock>,
    val suggestedTitle: String?,
    val summaryLabel: String,
    val webImageCount: Int = 0
) {
    val hasWebImages: Boolean
        get() = webImageCount > 0
}

/**
 * Intelligent parser for content copied from ChatGPT, Claude, Gemini, Perplexity, DeepSeek,
 * or Markdown files. Supports plain Markdown, Android Spanned-converted HTML, and rich WebView HTML
 * (including `<span style="font-weight:700">`, `<b>`, `<strong>`, `<div>`, `<p>`, `<br>`, tables,
 * lists, code blocks, and LaTeX math).
 */
object AiSmartPasteParser {

    private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.+)$")
    private val CHECKLIST_REGEX = Regex("^(\\s*)[-*+•◦▪▫]\\s+\\[([ xX])]\\s*(.*)$")
    private val BULLET_REGEX = Regex("^(\\s*)[-*+•◦▪▫‣●○]\\s+(.+)$")
    private val NUMBERED_REGEX = Regex("^(\\s*)(\\d+)\\\\?[.)]\\s+(.+)$")
    private val DIVIDER_REGEX = Regex("""^\s*(?:---+|\*\*\*+|___+)\s*$""")
    private val TABLE_SEPARATOR_REGEX = Regex("^\\|?(?:\\s*:?-{2,}:?\\s*\\|)+\\s*:?-{2,}:?\\s*\\|?$")
    private val CODE_FENCE_REGEX = Regex("^\\s*(```|~~~)\\s*([\\w#+.-]*)\\s*$")
    private val CALLOUT_REGEX = Regex("^>\\s*\\[!([A-Za-z]+)]\\s*(.*)$")
    private val CITATION_ARTIFACT_REGEX = Regex("[\\uE200-\\uE2FF]+.*?[\\uE200-\\uE2FF]+")
    private val STANDALONE_BOLD_LINE_REGEX = Regex("^\\*\\*([^*\\n]{2,120})\\*\\*$")
    private val STANDALONE_WEB_IMAGE_REGEX = Regex(
        """^!\[([^\]]*)]\((?:<(https?://[^>]+)>|(https?://(?:[^\s()]+|\([^\s()]*\))+))(?:\s+["'][^"']*["'])?\)$""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val LINKED_WEB_IMAGE_REGEX = Regex(
        """^\[!\[([^\]]*)]\((?:<(https?://[^>]+)>|(https?://(?:[^\s()]+|\([^\s()]*\))+))(?:\s+["'][^"']*["'])?\)]\([^)]+\)$""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val INLINE_WEB_IMAGE_REGEX = Regex(
        """\[!\[([^\]]*)]\((?:<(https?://[^>]+)>|(https?://(?:[^\s()]+|\([^\s()]*\))+))(?:\s+["'][^"']*["'])?\)]\([^)]+\)|!\[([^\]]*)]\((?:<(https?://[^>]+)>|(https?://(?:[^\s()]+|\([^\s()]*\))+))(?:\s+["'][^"']*["'])?\)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val PROTECTED_INLINE_SPAN_REGEX = Regex("""`[^`]+`|\\\(.+?\\\)|\$[^\s$\n](?:[^$\n]*?[^\s$\n])?\$""")
    private val MARKDOWN_PUNCT_ESCAPE_REGEX = Regex("""\\([.\-+#!&'"|/:~])""")

    fun parseClipboard(plainText: String, htmlText: String? = null): SmartPasteResult {
        val sourceMarkdown = if (!htmlText.isNullOrBlank() && shouldPreferHtml(plainText, htmlText)) {
            htmlToMarkdown(htmlText)
        } else {
            plainText
        }
        return parseMarkdown(sourceMarkdown)
    }

    fun parseMarkdown(rawInput: String): SmartPasteResult {
        val cleaned = sanitizeChatbotArtifacts(rawInput)
        if (cleaned.isBlank()) {
            return SmartPasteResult(false, listOf(NoteBlock.Paragraph()), null, "")
        }

        val lines = cleaned.lines()
        val blocks = mutableListOf<NoteBlock>()
        var i = 0

        var hasHeadings = false
        var hasTables = false
        var hasCode = false
        var hasMath = false
        var hasLists = false
        var hasAnnotations = false
        var webImageCount = 0
        var hasInlineFormatting = cleaned.contains("**") || cleaned.contains("__") ||
            cleaned.contains("~~") || cleaned.contains("==") ||
            cleaned.contains("$") || cleaned.contains("\\(")

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // 1. Fenced code block (``` or ~~~)
            val fenceMatch = CODE_FENCE_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fenceToken = fenceMatch.groupValues[1]
                val lang = fenceMatch.groupValues[2].trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fenceToken)) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                blocks.add(NoteBlock.Code(language = lang, code = codeLines.joinToString("\n")))
                hasCode = true
                continue
            }

            // 2. Display Math block: $$...$$ or \[...\]
            if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
                val isDollar = trimmed.startsWith("$$")
                val closeToken = if (isDollar) "$$" else "\\]"
                val openToken = if (isDollar) "$$" else "\\["
                val restOnFirstLine = trimmed.removePrefix(openToken).trim()
                if (restOnFirstLine.endsWith(closeToken) && restOnFirstLine.length > closeToken.length) {
                    val expr = restOnFirstLine.removeSuffix(closeToken).trim()
                    blocks.add(NoteBlock.MathFormula(latex = expr))
                    hasMath = true
                    i++
                    continue
                }
                val mathLines = mutableListOf<String>()
                if (restOnFirstLine.isNotEmpty()) mathLines.add(restOnFirstLine)
                i++
                while (i < lines.size) {
                    val ml = lines[i].trim()
                    if (ml.endsWith(closeToken)) {
                        val before = ml.removeSuffix(closeToken).trim()
                        if (before.isNotEmpty()) mathLines.add(before)
                        i++
                        break
                    }
                    mathLines.add(ml)
                    i++
                }
                blocks.add(NoteBlock.MathFormula(latex = mathLines.joinToString(" ").trim()))
                hasMath = true
                continue
            }

            // 3. Markdown Table (header + separator + data rows)
            if (trimmed.contains("|") && i + 1 < lines.size && TABLE_SEPARATOR_REGEX.matches(lines[i + 1].trim())) {
                val headers = splitTableRow(trimmed).map { unescapeMarkdownText(it) }
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().contains("|") && lines[i].trim().isNotEmpty()) {
                    val rowCells = splitTableRow(lines[i].trim()).map { unescapeMarkdownText(it) }
                    val normalizedRow = List(headers.size) { col -> rowCells.getOrElse(col) { "" } }
                    rows.add(normalizedRow)
                    i++
                }
                blocks.add(NoteBlock.Table(headers = headers, rows = rows))
                hasTables = true
                continue
            }

            // 3b. Standalone Markdown Web Image: ![caption](https://...) or [![caption](https://...)](link)
            val standaloneImg = extractStandaloneWebImage(trimmed)
            if (standaloneImg != null) {
                blocks.add(
                    NoteBlock.Image(
                        caption = unescapeMarkdownText(standaloneImg.first),
                        remoteUrl = standaloneImg.second
                    )
                )
                webImageCount++
                i++
                continue
            }

            // 4. Horizontal Rule
            if (DIVIDER_REGEX.matches(line)) {
                blocks.add(NoteBlock.Divider())
                i++
                continue
            }

            // 5. ATX Headings (# .. ######)
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 3)
                val titleText = unescapeMarkdownText(cleanInlineHeading(headingMatch.groupValues[2]))
                blocks.add(NoteBlock.Heading(level = level, text = titleText))
                hasHeadings = true
                i++
                continue
            }

            // 6. Setext Headings (Line followed by === or ---)
            if (i + 1 < lines.size) {
                val nextTrimmed = lines[i + 1].trim()
                if (nextTrimmed.matches(Regex("^={3,}$")) || nextTrimmed.matches(Regex("^-{3,}$"))) {
                    val level = if (nextTrimmed.startsWith("=")) 1 else 2
                    blocks.add(NoteBlock.Heading(level = level, text = unescapeMarkdownText(cleanInlineHeading(trimmed))))
                    hasHeadings = true
                    i += 2
                    continue
                }
            }

            // 7. Blockquotes & GitHub/Obsidian/AI Callouts (> [!NOTE], > **Important:**, > ...)
            if (trimmed.startsWith(">")) {
                val calloutMatch = CALLOUT_REGEX.matchEntire(trimmed)
                var kind = AnnotationKind.QUOTE
                val quoteLines = mutableListOf<String>()
                if (calloutMatch != null) {
                    kind = when (calloutMatch.groupValues[1].uppercase()) {
                        "IMPORTANT", "WARNING", "CAUTION", "ALERT" -> AnnotationKind.IMPORTANT
                        "TIP", "HINT" -> AnnotationKind.TIP
                        "QUESTION", "FAQ", "HELP" -> AnnotationKind.QUESTION
                        else -> AnnotationKind.NOTE
                    }
                    val firstLineText = unescapeMarkdownText(calloutMatch.groupValues[2].trim())
                    if (firstLineText.isNotEmpty()) quoteLines.add(firstLineText)
                } else {
                    val stripped = unescapeMarkdownText(trimmed.removePrefix(">").trim())
                    val cue = KeyboardCueDetector.detectAnnotationPrefix(stripped)
                    if (cue != null) {
                        kind = cue.first
                        quoteLines.add(cue.second)
                    } else if (stripped.isNotEmpty()) {
                        quoteLines.add(stripped)
                    }
                }
                i++
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    val nextLine = unescapeMarkdownText(lines[i].trim().removePrefix(">").trim())
                    if (nextLine.isNotEmpty()) quoteLines.add(nextLine)
                    i++
                }
                blocks.add(NoteBlock.Annotation(kind = kind, text = quoteLines.joinToString("\n")))
                hasAnnotations = true
                continue
            }

            // 8. Checklist items (- [ ] / - [x])
            val checkMatch = CHECKLIST_REGEX.matchEntire(line)
            if (checkMatch != null) {
                val checked = checkMatch.groupValues[2].equals("x", ignoreCase = true)
                val text = unescapeMarkdownText(checkMatch.groupValues[3].trim())
                blocks.add(NoteBlock.ChecklistItem(text = text, checked = checked))
                hasLists = true
                i++
                continue
            }

            // 9. Bullet items (- / * / • / ◦)
            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                val indent = (bulletMatch.groupValues[1].length / 2).coerceAtMost(3)
                blocks.add(NoteBlock.BulletItem(text = unescapeMarkdownText(bulletMatch.groupValues[2].trim()), indent = indent))
                hasLists = true
                i++
                continue
            }

            // 10. Numbered list items (1. / 1\. / 2))
            val numberedMatch = NUMBERED_REGEX.matchEntire(line)
            if (numberedMatch != null) {
                val indent = (numberedMatch.groupValues[1].length / 2).coerceAtMost(3)
                val num = numberedMatch.groupValues[2].toIntOrNull() ?: 1
                blocks.add(NoteBlock.NumberedItem(number = num, text = unescapeMarkdownText(numberedMatch.groupValues[3].trim()), indent = indent))
                hasLists = true
                i++
                continue
            }

            // 11. Standalone all-bold line (Gemini / ChatGPT section title pattern, e.g. "**165Hz: Pushing 144Hz to the DisplayPort 1.2 limit**")
            val boldHeadingMatch = STANDALONE_BOLD_LINE_REGEX.matchEntire(trimmed)
            if (boldHeadingMatch != null) {
                val inner = unescapeMarkdownText(boldHeadingMatch.groupValues[1].trim())
                val looksLikeHeading = inner.length <= 105 &&
                    !inner.endsWith(".") &&
                    !inner.endsWith("!") &&
                    !inner.endsWith(",") &&
                    KeyboardCueDetector.detectAnnotationPrefix(inner) == null
                if (looksLikeHeading) {
                    blocks.add(NoteBlock.Heading(level = 2, text = inner))
                    hasHeadings = true
                    i++
                    continue
                }
            }

            // 12. Natural language annotation cue at paragraph start (e.g., "Important: ...", "Note: ...")
            val unescapedLine = unescapeMarkdownText(trimmed)
            val naturalAnnotation = KeyboardCueDetector.detectAnnotationPrefix(unescapedLine)
            if (naturalAnnotation != null && naturalAnnotation.second.isNotBlank()) {
                blocks.add(NoteBlock.Annotation(kind = naturalAnnotation.first, text = naturalAnnotation.second))
                hasAnnotations = true
                i++
                continue
            }

            // 12b. Inline web image(s) embedded inside a paragraph line
            val inlineImageMatches = INLINE_WEB_IMAGE_REGEX.findAll(trimmed).toList()
            if (inlineImageMatches.isNotEmpty()) {
                var cursor = 0
                for (m in inlineImageMatches) {
                    val before = unescapeMarkdownText(trimmed.substring(cursor, m.range.first).trim())
                    if (before.isNotEmpty()) {
                        blocks.add(NoteBlock.Paragraph(text = before))
                    }
                    val alt = (m.groups[1]?.value ?: m.groups[4]?.value).orEmpty().trim()
                    val url = (m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[5]?.value ?: m.groups[6]?.value).orEmpty().trim()
                    if (url.isNotEmpty()) {
                        blocks.add(NoteBlock.Image(caption = unescapeMarkdownText(alt), remoteUrl = url))
                        webImageCount++
                    }
                    cursor = m.range.last + 1
                }
                val after = unescapeMarkdownText(trimmed.substring(cursor).trim())
                if (after.isNotEmpty()) {
                    blocks.add(NoteBlock.Paragraph(text = after))
                }
                i++
                continue
            }

            // 13. Standard Paragraph: Preserve EVERY newline-delimited paragraph cleanly!
            // Mobile chatbots (Gemini, ChatGPT, Claude) separate paragraphs with single or double newlines,
            // never hard 80-column wraps — keeping each line its own Paragraph prevents walls of text.
            blocks.add(NoteBlock.Paragraph(text = unescapedLine))
            i++
        }

        val finalBlocks = blocks.ifEmpty { listOf(NoteBlock.Paragraph(text = unescapeMarkdownText(cleaned))) }
        val isRich = hasHeadings || hasTables || hasCode || hasMath || hasLists ||
            hasAnnotations || webImageCount > 0 || hasInlineFormatting || finalBlocks.size > 1

        // Only auto-promote a heading as the note title if it appears at the top (first block),
        // preventing a mid-document subheading from duplicating as the document title.
        val suggestedTitle = (finalBlocks.firstOrNull() as? NoteBlock.Heading)
            ?.text
            ?.let { trimTitleAtWordBoundary(it, 80) }
            ?: finalBlocks.filterIsInstance<NoteBlock.Paragraph>()
                .firstOrNull { it.text.isNotBlank() }
                ?.text
                ?.replace(Regex("\\*\\*\\*(.*?)\\*\\*\\*"), "$1")
                ?.replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
                ?.replace(Regex("__(.*?)__"), "$1")
                ?.replace(Regex("~~(.*?)~~"), "$1")
                ?.replace(Regex("`([^`]+)`"), "$1")
                ?.replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
                ?.split(Regex("[.!?]\\s+"), limit = 2)
                ?.firstOrNull()
                ?.trim()
                ?.let { trimTitleAtWordBoundary(it, 64) }

        val featureNames = buildList {
            if (hasHeadings) add("headings")
            if (webImageCount > 0) add("images")
            if (hasTables) add("tables")
            if (hasMath) add("math")
            if (hasCode) add("code")
            if (hasLists) add("lists")
            if (hasAnnotations) add("callouts")
            if (hasInlineFormatting && isEmpty()) add("bold & paragraphs")
        }
        val summary = if (featureNames.isNotEmpty()) {
            "Formatted ${featureNames.take(3).joinToString(", ")}"
        } else {
            "Formatted cleanly"
        }

        return SmartPasteResult(
            isRichFormatted = isRich,
            blocks = finalBlocks,
            suggestedTitle = suggestedTitle,
            summaryLabel = summary,
            webImageCount = webImageCount
        )
    }

    /**
     * Extracts (caption, https/http url) if [line] is a standalone Markdown image
     * (`![alt](https://...)` or `[![alt](https://...)](link)`). Never accepts local file URIs.
     */
    fun extractStandaloneWebImage(line: String): Pair<String, String>? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("![") && !trimmed.startsWith("[![")) return null
        val match = LINKED_WEB_IMAGE_REGEX.matchEntire(trimmed)
            ?: STANDALONE_WEB_IMAGE_REGEX.matchEntire(trimmed)
            ?: return null
        val alt = match.groupValues[1].trim()
        val url = match.groupValues[2].ifEmpty { match.groupValues[3] }.trim()
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
            return null
        }
        return alt to url
    }

    /**
     * Upgrades notes saved before web-image parsing & backslash-unescaping were added:
     * converts standalone `![alt](https://...)` paragraphs into `NoteBlock.Image` blocks
     * and cleans escaped numbered dots like `1\. Education Policy`.
     * Returns null if no blocks needed upgrading.
     */
    fun upgradeLegacyBlocksIfNeeded(blocks: List<NoteBlock>): List<NoteBlock>? {
        var changed = false
        val upgraded = blocks.map { block ->
            when (block) {
                is NoteBlock.Paragraph -> {
                    val img = extractStandaloneWebImage(block.text)
                    if (img != null) {
                        changed = true
                        NoteBlock.Image(
                            id = block.id,
                            caption = unescapeMarkdownText(img.first),
                            remoteUrl = img.second
                        )
                    } else {
                        val cleaned = unescapeMarkdownText(block.text)
                        val numbered = NUMBERED_REGEX.matchEntire(block.text.trim())
                        if (block.text.contains("\\.") && numbered != null) {
                            changed = true
                            NoteBlock.NumberedItem(
                                id = block.id,
                                number = numbered.groupValues[2].toIntOrNull() ?: 1,
                                text = unescapeMarkdownText(numbered.groupValues[3].trim())
                            )
                        } else if (cleaned != block.text) {
                            changed = true
                            block.copy(text = cleaned)
                        } else {
                            block
                        }
                    }
                }
                is NoteBlock.Heading -> {
                    val cleaned = unescapeMarkdownText(block.text)
                    if (cleaned != block.text) {
                        changed = true
                        block.copy(text = cleaned)
                    } else block
                }
                else -> block
            }
        }
        return if (changed) upgraded else null
    }

    /**
     * Unescapes Markdown punctuation escapes (like `1\.`, `\-`, `\#`) outside inline code
     * and inline LaTeX math spans so non-technical users never see raw backslashes.
     */
    internal fun unescapeMarkdownText(input: String): String {
        if (!input.contains('\\')) return input
        val protectedRanges = PROTECTED_INLINE_SPAN_REGEX.findAll(input).map { it.range }.toList()
        if (protectedRanges.isEmpty()) {
            return MARKDOWN_PUNCT_ESCAPE_REGEX.replace(input, "$1")
        }
        val sb = StringBuilder(input.length)
        var cursor = 0
        for (range in protectedRanges) {
            if (range.first > cursor) {
                sb.append(MARKDOWN_PUNCT_ESCAPE_REGEX.replace(input.substring(cursor, range.first), "$1"))
            }
            sb.append(input.substring(range.first, range.last + 1))
            cursor = range.last + 1
        }
        if (cursor < input.length) {
            sb.append(MARKDOWN_PUNCT_ESCAPE_REGEX.replace(input.substring(cursor), "$1"))
        }
        return sb.toString()
    }

    private fun trimTitleAtWordBoundary(text: String, maxChars: Int): String {
        val cleaned = text.trim().trimEnd('.', '!', '?')
        if (cleaned.length <= maxChars) return cleaned
        val cut = cleaned.take(maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        val trimmed = if (lastSpace >= maxChars / 2) cut.substring(0, lastSpace) else cut
        return trimmed.trimEnd(',', ';', ':', '-', '—', '–', '(', '/', ' ')
    }

    private fun sanitizeChatbotArtifacts(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("\u00A0", " ") // non-breaking space from HTML/Gemini
            .replace("\u200B", "")  // zero-width space
            .replace("\uFEFF", "")  // BOM
            .replace(CITATION_ARTIFACT_REGEX, "")
            .trim()
    }

    private fun cleanInlineHeading(raw: String): String =
        raw.trim()
            .removeSuffix("#").trim()
            .replace(Regex("^\\*\\*(.*)\\*\\*$"), "$1")
            .replace(Regex("^__(.*)__$"), "$1")
            .trim()

    private fun splitTableRow(row: String): List<String> {
        var trimmed = row.trim()
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1)
        if (trimmed.endsWith("|")) trimmed = trimmed.dropLast(1)
        return trimmed.split("|").map { it.trim() }
    }

    private fun shouldPreferHtml(plainText: String, htmlText: String): Boolean {
        // Only prefer plainText over HTML if plainText ALREADY carries explicit Markdown markup
        val plainHasExplicitMd = plainText.contains("```") ||
            plainText.contains("**") ||
            Regex("(?m)^#{1,4}\\s+").containsMatchIn(plainText) ||
            TABLE_SEPARATOR_REGEX.containsMatchIn(plainText)
        if (plainHasExplicitMd) return false

        val lower = htmlText.lowercase()
        return lower.contains("<table") ||
            lower.contains("<img") ||
            lower.contains("<h1") ||
            lower.contains("<h2") ||
            lower.contains("<h3") ||
            lower.contains("<h4") ||
            lower.contains("<ul") ||
            lower.contains("<ol") ||
            lower.contains("<li") ||
            lower.contains("<pre") ||
            lower.contains("<strong") ||
            lower.contains("<b ") ||
            lower.contains("<b>") ||
            lower.contains("<em") ||
            lower.contains("<i>") ||
            lower.contains("<i ") ||
            lower.contains("font-weight") ||
            lower.contains("font-style") ||
            lower.contains("<p") ||
            lower.contains("<div")
    }

    /**
     * Converts rich HTML from Android Clipboard (Gemini, ChatGPT, Claude, Chrome, Spanned)
     * into clean Markdown preserving headings, bold/italic (including CSS font-weight spans),
     * paragraphs, lists, tables, blockquotes, and code blocks.
     */
    internal fun htmlToMarkdown(html: String): String {
        var text = html
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("(?is)<script.*?</script>"), "")
            .replace(Regex("(?is)<style.*?</style>"), "")
            .replace(Regex("(?is)<!--.*?-->"), "")

        // 1. Convert HTML tables first
        text = Regex("(?is)<table[^>]*>(.*?)</table>").replace(text) { tableMatch ->
            val tableBody = tableMatch.groupValues[1]
            val rows = Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(tableBody).map { tr ->
                Regex("(?is)<t[hd][^>]*>(.*?)</t[hd]>").findAll(tr.groupValues[1]).map { cell ->
                    stripHtmlTags(convertInlineHtml(cell.groupValues[1]))
                        .replace("\n", " ")
                        .replace("|", "\\|")
                        .trim()
                }.toList()
            }.filter { it.isNotEmpty() }.toList()
            if (rows.isEmpty()) "" else buildString {
                append("\n\n")
                val header = rows.first()
                append("| ").append(header.joinToString(" | ")).append(" |\n")
                append("| ").append(header.joinToString(" | ") { "---" }).append(" |\n")
                for (r in rows.drop(1)) {
                    val padded = List(header.size) { idx -> r.getOrElse(idx) { "" } }
                    append("| ").append(padded.joinToString(" | ")).append(" |\n")
                }
                append("\n")
            }
        }

        // 2. Code blocks
        text = Regex("(?is)<pre[^>]*>\\s*<code(?:[^>]*class=[\"'][^\"']*language-([\\w#+.-]+)[^\"']*[\"'])?[^>]*>(.*?)</code>\\s*</pre>").replace(text) {
            val lang = it.groupValues[1].trim()
            "\n\n```$lang\n${decodeHtmlEntities(stripHtmlTags(it.groupValues[2])).trim()}\n```\n\n"
        }
        text = Regex("(?is)<pre[^>]*>(.*?)</pre>").replace(text) {
            "\n\n```\n${decodeHtmlEntities(stripHtmlTags(it.groupValues[1])).trim()}\n```\n\n"
        }

        // 3. Headings (h1..h6)
        for (lvl in 1..6) {
            val hashes = "#".repeat(lvl.coerceAtMost(3))
            text = Regex("(?is)<h$lvl[^>]*>(.*?)</h$lvl>").replace(text) {
                val inner = stripHtmlTags(it.groupValues[1]).replace("\n", " ").trim()
                if (inner.isNotEmpty()) "\n\n$hashes $inner\n\n" else ""
            }
        }

        // 4. Blockquotes
        text = Regex("(?is)<blockquote[^>]*>(.*?)</blockquote>").replace(text) {
            val inner = stripHtmlTags(convertInlineHtml(it.groupValues[1])).trim()
                .lines()
                .filter { l -> l.isNotBlank() }
                .joinToString("\n") { l -> "> ${l.trim()}" }
            "\n\n$inner\n\n"
        }

        // 5. Ordered & unordered list items
        text = Regex("(?is)<ol[^>]*>(.*?)</ol>").replace(text) { ol ->
            var idx = 1
            val items = Regex("(?is)<li[^>]*>(.*?)</li>").findAll(ol.groupValues[1]).map { li ->
                val cleanedLi = stripHtmlTags(convertInlineHtml(li.groupValues[1]))
                    .replace(Regex("\\s+"), " ").trim()
                "${idx++}. $cleanedLi"
            }.filter { it.length > 3 }.joinToString("\n")
            "\n\n$items\n\n"
        }
        text = Regex("(?is)<li[^>]*>(.*?)</li>").replace(text) { li ->
            val cleanedLi = stripHtmlTags(convertInlineHtml(li.groupValues[1]))
                .replace(Regex("\\s+"), " ").trim()
            if (cleanedLi.isNotEmpty()) "\n- $cleanedLi\n" else ""
        }

        // 5b. Web images (<img src="https://..." alt="...">)
        text = Regex("(?is)<img\\s+([^>]*?)\\s*/?>").replace(text) { imgMatch ->
            val attrs = imgMatch.groupValues[1]
            val rawSrc = Regex("""(?is)\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)')""")
                .find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.trim().orEmpty()
            val src = decodeHtmlEntities(rawSrc)
            if (!src.startsWith("https://", ignoreCase = true) && !src.startsWith("http://", ignoreCase = true)) {
                ""
            } else {
                val rawAlt = Regex("""(?is)\balt\s*=\s*(?:"([^"]*)"|'([^']*)')""")
                    .find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()
                val alt = decodeHtmlEntities(rawAlt)
                    .replace("\n", " ")
                    .replace("[", "")
                    .replace("]", "")
                    .trim()
                "\n\n![$alt]($src)\n\n"
            }
        }

        // 6. Horizontal rules and line breaks
        text = text.replace(Regex("(?i)<hr\\s*/?>"), "\n\n---\n\n")
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")

        // 7. Inline formatting BEFORE stripping block wrappers so nested spans inside <p>/<div> work
        text = convertInlineHtml(text)

        // 8. Block boundaries (<p>, <div>, <section>, <article>) become explicit paragraph breaks
        text = text.replace(Regex("(?i)</(?:p|div|section|article|ul|ol)>"), "\n\n")
        text = text.replace(Regex("(?i)<(?:p|div|section|article)(?:\\s[^>]*)?>"), "\n")

        text = stripHtmlTags(text)
        text = decodeHtmlEntities(text)

        // Clean whitespace per line while preserving every paragraph boundary
        return text
            .lines()
            .map { it.trim().replace(Regex("[ \\t]{2,}"), " ") }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun convertInlineHtml(input: String): String {
        var s = input

        // Anchor links <a href="...">text</a>
        s = Regex("""(?is)<a\s[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""").replace(s) {
            val href = it.groupValues[1].trim()
            val label = stripHtmlTags(it.groupValues[2]).trim()
            if (label.isNotEmpty() && href.startsWith("http")) "[$label]($href)" else label
        }

        // CSS-styled bold + italic combined span
        s = Regex("""(?is)<span\s[^>]*style=["'](?=[^"']*font-weight\s*:\s*(?:bold|bolder|[6-9]00))(?=[^"']*font-style\s*:\s*italic)[^"']*["'][^>]*>(.*?)</span>""")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "***") }

        // CSS-styled bold spans (very common in Gemini / Chrome / Google Docs Android HTML)
        s = Regex("""(?is)<span\s[^>]*style=["'][^"']*font-weight\s*:\s*(?:bold|bolder|[6-9]00)[^"']*["'][^>]*>(.*?)</span>""")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "**") }

        // CSS-styled italic spans
        s = Regex("""(?is)<span\s[^>]*style=["'][^"']*font-style\s*:\s*italic[^"']*["'][^>]*>(.*?)</span>""")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "*") }

        // CSS-styled strikethrough spans
        s = Regex("""(?is)<span\s[^>]*style=["'][^"']*text-decoration[^"']*line-through[^"']*["'][^>]*>(.*?)</span>""")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "~~") }

        // Larger-font spans (Android HtmlCompat.toHtml uses <span style="font-size:1.25em;"> for headings!)
        s = Regex("""(?is)<span\s[^>]*style=["'][^"']*font-size\s*:\s*(?:1\.[1-9]|2\.)\d*em[^"']*["'][^>]*>(.*?)</span>""")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "**") }

        // Standard semantic bold/italic/strikethrough/mark/code tags (run twice to handle nested <b><i>...</i></b>)
        repeat(2) {
            s = Regex("(?is)<(?:strong|b)(?:\\s[^>]*)?>(.*?)</(?:strong|b)>")
                .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "**") }
            s = Regex("(?is)<(?:em|i)(?:\\s[^>]*)?>(.*?)</(?:em|i)>")
                .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "*") }
        }
        s = Regex("(?is)<(?:del|s|strike)(?:\\s[^>]*)?>(.*?)</(?:del|s|strike)>")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "~~") }
        s = Regex("(?is)<mark(?:\\s[^>]*)?>(.*?)</mark>")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "==") }
        s = Regex("(?is)<code(?:\\s[^>]*)?>(.*?)</code>")
            .replace(s) { wrapPreservingEdgeSpaces(it.groupValues[1], "`") }

        return s
    }

    private fun wrapPreservingEdgeSpaces(rawInner: String, marker: String): String {
        val lead = rawInner.takeWhile { it == ' ' || it == '\n' }
        val trail = rawInner.takeLastWhile { it == ' ' || it == '\n' }
        val core = rawInner.trim()
        if (core.isEmpty()) return rawInner
        // Avoid double-wrapping identical markers like ****text****
        if (core.startsWith(marker) && core.endsWith(marker) && core.length > marker.length * 2) {
            return "$lead$core$trail"
        }
        return "$lead$marker$core$marker$trail"
    }

    private fun stripHtmlTags(s: String): String = s.replace(Regex("(?is)<[^>]+>"), "")

    private fun decodeHtmlEntities(s: String): String {
        var out = s
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
            .replace("&bull;", "•")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
        // Decode decimal numeric entities (e.g., &#39;, &#8217;, &#8220;)
        out = Regex("&#(\\d+);").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) {
                if (code == 160) " " else String(Character.toChars(code))
            } else m.value
        }
        // Decode hexadecimal numeric entities (e.g., &#x27;, &#x2019;)
        out = Regex("&#[xX]([0-9a-fA-F]+);").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) {
                if (code == 160) " " else String(Character.toChars(code))
            } else m.value
        }
        return out
    }
}
