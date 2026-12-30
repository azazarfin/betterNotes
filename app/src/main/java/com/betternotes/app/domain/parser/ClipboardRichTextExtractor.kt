package com.betternotes.app.domain.parser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.Spanned
import androidx.core.text.HtmlCompat
import androidx.core.text.toHtml

data class ExtractedClipboard(
    val plainText: String,
    val htmlText: String?
)

/**
 * Extracts BOTH plain text AND rich formatting from Android's clipboard.
 * Native Android apps like Gemini, ChatGPT, Claude, Docs, and Chrome often place
 * bold/italic/heading/list formatting either in ClipData.Item.htmlText OR as Android
 * Spanned spans on ClipData.Item.text — calling .toString() alone destroys them.
 */
object ClipboardRichTextExtractor {

    fun extract(context: Context): ExtractedClipboard? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return extractFromItem(context, clip.getItemAt(0))
    }

    fun extractFromItem(context: Context, item: ClipData.Item): ExtractedClipboard? {
        val rawCharSeq = item.text
        val plain = (rawCharSeq?.toString() ?: item.coerceToText(context)?.toString()).orEmpty()
        var html = item.htmlText?.takeIf { it.isNotBlank() }

        // If htmlText is absent, inspect Spanned spans (StyleSpan BOLD/ITALIC, BulletSpan, etc.)
        if (html == null && rawCharSeq is Spanned) {
            val spans = rawCharSeq.getSpans(0, rawCharSeq.length, Any::class.java)
            if (spans.isNotEmpty()) {
                val converted = runCatching {
                    rawCharSeq.toHtml(HtmlCompat.TO_HTML_PARAGRAPH_LINES_INDIVIDUAL)
                }.getOrNull()
                if (!converted.isNullOrBlank()) {
                    html = converted
                }
            }
        }

        if (plain.isBlank() && html.isNullOrBlank()) return null
        return ExtractedClipboard(plainText = plain, htmlText = html)
    }
}
