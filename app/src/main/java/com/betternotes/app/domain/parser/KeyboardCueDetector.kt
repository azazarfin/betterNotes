package com.betternotes.app.domain.parser

import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.NoteBlock

/**
 * Effortless keyboard cue detector for non-technical users.
 * Typing natural English cues ('Note: ', 'Important: ', 'Tip: ', 'Todo: ') or
 * simple symbols ('! ', '? ', '- ', '[] ', '> ') converts the line immediately
 * into a clean visual block without opening any menu.
 */
object KeyboardCueDetector {

    private val NUMBERED_PREFIX = Regex("^(\\d{1,2})\\.\\s(.*)$")

    /**
     * Checks whether a newly typed paragraph text begins with a keyboard cue
     * and returns the converted [NoteBlock] (keeping the same block ID) or null.
     */
    fun convertParagraphIfTriggered(blockId: String, text: String): NoteBlock? {
        if (text.isEmpty()) return null

        // Natural English annotation cues & simple symbols
        detectAnnotationPrefix(text)?.let { (kind, remainder) ->
            return NoteBlock.Annotation(id = blockId, kind = kind, text = remainder)
        }

        // Checklist cues
        val lower = text.lowercase()
        when {
            lower.startsWith("todo: ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(6), checked = false)
            lower.startsWith("task: ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(6), checked = false)
            text.startsWith("[] ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(3), checked = false)
            text.startsWith("[ ] ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(4), checked = false)
            text.startsWith("- [ ] ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(6), checked = false)
            text.startsWith("[x] ") || text.startsWith("[X] ") ->
                return NoteBlock.ChecklistItem(id = blockId, text = text.substring(4), checked = true)
        }

        // Bullet cues
        if (text.startsWith("- ") || text.startsWith("* ") || text.startsWith("• ")) {
            return NoteBlock.BulletItem(id = blockId, text = text.substring(2))
        }

        // Numbered list cue ("1. ")
        NUMBERED_PREFIX.matchEntire(text)?.let { m ->
            val num = m.groupValues[1].toIntOrNull() ?: 1
            return NoteBlock.NumberedItem(id = blockId, number = num, text = m.groupValues[2])
        }

        // Subtle heading cues ("# ", "## ", "### ")
        when {
            text.startsWith("### ") -> return NoteBlock.Heading(id = blockId, level = 3, text = text.substring(4))
            text.startsWith("## ") -> return NoteBlock.Heading(id = blockId, level = 2, text = text.substring(3))
            text.startsWith("# ") -> return NoteBlock.Heading(id = blockId, level = 1, text = text.substring(2))
        }

        // Divider cue ("--- ")
        if (text == "--- " || text == "---\n") {
            return NoteBlock.Divider(id = blockId)
        }

        return null
    }

    /**
     * Detects natural annotation prefixes both during live typing and inside AI/imported documents.
     */
    fun detectAnnotationPrefix(text: String): Pair<AnnotationKind, String>? {
        val trimmed = text.trimStart()
        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("note: ") -> AnnotationKind.NOTE to trimmed.substring(6)
            lower.startsWith("**note:** ") -> AnnotationKind.NOTE to trimmed.substring(10)
            trimmed.startsWith("// ") -> AnnotationKind.NOTE to trimmed.substring(3)

            lower.startsWith("important: ") -> AnnotationKind.IMPORTANT to trimmed.substring(11)
            lower.startsWith("**important:** ") -> AnnotationKind.IMPORTANT to trimmed.substring(15)
            lower.startsWith("warning: ") -> AnnotationKind.IMPORTANT to trimmed.substring(9)
            trimmed.startsWith("! ") -> AnnotationKind.IMPORTANT to trimmed.substring(2)

            lower.startsWith("question: ") -> AnnotationKind.QUESTION to trimmed.substring(10)
            lower.startsWith("q: ") -> AnnotationKind.QUESTION to trimmed.substring(3)
            trimmed.startsWith("? ") -> AnnotationKind.QUESTION to trimmed.substring(2)

            lower.startsWith("tip: ") -> AnnotationKind.TIP to trimmed.substring(5)
            lower.startsWith("**tip:** ") -> AnnotationKind.TIP to trimmed.substring(9)
            lower.startsWith("hint: ") -> AnnotationKind.TIP to trimmed.substring(6)

            lower.startsWith("quote: ") -> AnnotationKind.QUOTE to trimmed.substring(7)
            trimmed.startsWith("> ") -> AnnotationKind.QUOTE to trimmed.substring(2)

            else -> null
        }
    }

    /**
     * Parses a quick keyboard input typed onto a PDF page into an automatic [AnnotationKind] + clean text.
     */
    fun parsePdfAnnotationInput(raw: String): Pair<AnnotationKind, String> {
        val trimmed = raw.trim()
        detectAnnotationPrefix(trimmed)?.let { (kind, rest) ->
            return kind to rest.trim().ifEmpty { trimmed }
        }
        return when {
            trimmed.endsWith("?") -> AnnotationKind.QUESTION to trimmed
            else -> AnnotationKind.NOTE to trimmed
        }
    }
}
