package com.betternotes.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.betternotes.app.domain.parser.LatexMathFormatter
import com.betternotes.app.ui.theme.EditorialPalette
import com.betternotes.app.ui.theme.JetBrainsMonoFontFamily
import com.betternotes.app.ui.theme.NewsreaderFontFamily

/**
 * Transforms inline Markdown & LaTeX formatting (***bold italic***, **bold**, __bold__,
 * *italic*, ~~strikethrough~~, ==highlight==, `code`, [label](url), $math$, \(math\))
 * into crisp rich styled text without false positives on currency ("$100 and $250") or
 * spaced multiplication ("2 * 3 * 4").
 */
object RichInlineTextFormatter {

    private val TOKEN_REGEX = Regex(
        """(\*\*\*(.+?)\*\*\*)|(\*\*(.+?)\*\*)|(__(.+?)__)|(~~(.+?)~~)|(==(.+?)==)|(`([^`]+?)`)|(!?\[([^\]]*?)]\(([^)]+?)\))|(\\\((.+?)\\\))|(\$([^\s$\n](?:[^$\n]*?[^\s$\n])?)\$)|(\*([^\s*](?:[^*\n]*?[^\s*])?)\*)""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val PROSE_CURRENCY_START = Regex("^\\d[\\d,.]*\\s+[a-zA-Z]")

    private fun looksLikeInlineMath(candidate: String): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return false
        // Reject currency prose like "$100 for the base model and $250"
        if (PROSE_CURRENCY_START.containsMatchIn(trimmed)) return false
        // Long multi-word plain English sentences without math operators are currency spans, not LaTeX
        val wordCount = trimmed.split(Regex("\\s+")).count { it.matches(Regex("[a-zA-Z]{3,}")) }
        val hasMathSignal = trimmed.contains('\\') || trimmed.contains('^') ||
            trimmed.contains('_') || trimmed.contains('=') || trimmed.contains('<') ||
            trimmed.contains('>') || trimmed.contains('+') || trimmed.contains('{')
        if (wordCount >= 3 && !hasMathSignal) return false
        return true
    }

    fun format(text: String, palette: EditorialPalette, baseColor: Color = palette.inkPrimary): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            var lastIndex = 0
            for (match in TOKEN_REGEX.findAll(text)) {
                if (match.range.first > lastIndex) {
                    append(text.substring(lastIndex, match.range.first))
                }
                when {
                    // ***bold italic***
                    match.groups[2] != null -> {
                        pushStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                fontStyle = FontStyle.Italic,
                                color = baseColor
                            )
                        )
                        append(match.groups[2]!!.value)
                        pop()
                    }
                    // **bold**
                    match.groups[4] != null -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor))
                        append(match.groups[4]!!.value)
                        pop()
                    }
                    // __bold__
                    match.groups[6] != null -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor))
                        append(match.groups[6]!!.value)
                        pop()
                    }
                    // ~~strikethrough~~
                    match.groups[8] != null -> {
                        pushStyle(
                            SpanStyle(
                                textDecoration = TextDecoration.LineThrough,
                                color = palette.inkMuted
                            )
                        )
                        append(match.groups[8]!!.value)
                        pop()
                    }
                    // ==highlight==
                    match.groups[10] != null -> {
                        pushStyle(
                            SpanStyle(
                                background = palette.highlightWash,
                                color = palette.inkPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        append(" ${match.groups[10]!!.value} ")
                        pop()
                    }
                    // `inline code`
                    match.groups[12] != null -> {
                        pushStyle(
                            SpanStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                background = palette.codeBackground,
                                color = palette.accent
                            )
                        )
                        append(" ${match.groups[12]!!.value} ")
                        pop()
                    }
                    // [label](url) or ![alt](url)
                    match.groups[14] != null -> {
                        val label = match.groups[14]!!.value
                        if (label.isNotEmpty()) {
                            pushStyle(
                                SpanStyle(
                                    color = palette.questionTone.ink,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            append(label)
                            pop()
                        }
                    }
                    // \(inline math\)
                    match.groups[17] != null -> {
                        pushStyle(
                            SpanStyle(
                                fontFamily = NewsreaderFontFamily,
                                fontStyle = FontStyle.Italic,
                                color = baseColor,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        append(LatexMathFormatter.toReadableInline(match.groups[17]!!.value))
                        pop()
                    }
                    // $inline math$ (guarded against currency false positives)
                    match.groups[19] != null -> {
                        val candidate = match.groups[19]!!.value
                        if (looksLikeInlineMath(candidate)) {
                            pushStyle(
                                SpanStyle(
                                    fontFamily = NewsreaderFontFamily,
                                    fontStyle = FontStyle.Italic,
                                    color = baseColor,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            append(LatexMathFormatter.toReadableInline(candidate))
                            pop()
                        } else {
                            append(match.value)
                        }
                    }
                    // *italic*
                    match.groups[21] != null -> {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic, color = baseColor))
                        append(match.groups[21]!!.value)
                        pop()
                    }
                    else -> append(match.value)
                }
                lastIndex = match.range.last + 1
            }
            if (lastIndex < text.length) {
                append(text.substring(lastIndex))
            }
        }
    }
}
