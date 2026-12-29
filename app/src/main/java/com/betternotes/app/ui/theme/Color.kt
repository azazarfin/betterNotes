package com.betternotes.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.NoteColorLabel

@Immutable
data class AnnotationTone(
    val container: Color,
    val border: Color,
    val ink: Color,
    val pillBg: Color
)

@Immutable
data class EditorialPalette(
    val isDark: Boolean,
    val paperBackground: Color,
    val paperSurface: Color,
    val paperSurfaceVariant: Color,
    val paperSurfaceSubtle: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val hairlineBorder: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val destructive: Color,
    val destructiveSoft: Color,
    val success: Color,
    val successSoft: Color,
    val codeBackground: Color,
    val codeBorder: Color,
    val highlightWash: Color,
    val noteTone: AnnotationTone,
    val importantTone: AnnotationTone,
    val questionTone: AnnotationTone,
    val tipTone: AnnotationTone,
    val quoteTone: AnnotationTone
) {
    fun toneFor(kind: AnnotationKind): AnnotationTone = when (kind) {
        AnnotationKind.NOTE -> noteTone
        AnnotationKind.IMPORTANT -> importantTone
        AnnotationKind.QUESTION -> questionTone
        AnnotationKind.TIP -> tipTone
        AnnotationKind.QUOTE -> quoteTone
    }

    fun swatchFor(label: NoteColorLabel): Color = when (label) {
        NoteColorLabel.NONE -> paperSurface
        NoteColorLabel.SAND -> if (isDark) Color(0xFF2B241B) else Color(0xFFFAF0DC)
        NoteColorLabel.SAGE -> if (isDark) Color(0xFF1B2921) else Color(0xFFEAF3EB)
        NoteColorLabel.SKY -> if (isDark) Color(0xFF1A2533) else Color(0xFFEBF2F9)
        NoteColorLabel.ROSE -> if (isDark) Color(0xFF2D1E24) else Color(0xFFF8ECF0)
        NoteColorLabel.OCHRE -> if (isDark) Color(0xFF2E2316) else Color(0xFFFBEFD9)
    }

    /**
     * Blends the note reading canvas along a warmth spectrum (0f = crisp, 0.5f = warm cream, 1f = deep parchment).
     * Applied exclusively on the note reading screen.
     */
    fun readingCanvasFor(label: NoteColorLabel, warmth: Float): Color {
        val w = warmth.coerceIn(0f, 1f)
        val base = if (label == NoteColorLabel.NONE) paperBackground else swatchFor(label)
        return if (isDark) {
            // Subtle warm candlelight shift in Dark Folio without washing out obsidian contrast
            val cooler = Color(0xFF141312)
            val warmer = Color(0xFF1F1912)
            val target = if (w < 0.5f) lerp(cooler, paperBackground, w * 2f)
            else lerp(paperBackground, warmer, (w - 0.5f) * 2f)
            if (label == NoteColorLabel.NONE) target else lerp(base, target, 0.35f)
        } else {
            // Crisp Ivory (#FAF8F4) -> Warm Sunlit Cream (#F5ECDC) -> Rich Antique Parchment (#EEDEC3)
            val coolIvory = Color(0xFFFAF8F4)
            val warmCream = Color(0xFFF5ECDC)
            val deepParchment = Color(0xFFEBDBC0)
            val paperTone = if (w < 0.5f) {
                lerp(coolIvory, warmCream, w * 2f)
            } else {
                lerp(warmCream, deepParchment, (w - 0.5f) * 2f)
            }
            if (label == NoteColorLabel.NONE) paperTone else lerp(base, paperTone, 0.42f)
        }
    }

    fun dotFor(label: NoteColorLabel): Color = when (label) {
        NoteColorLabel.NONE -> inkMuted
        NoteColorLabel.SAND -> if (isDark) Color(0xFFD6B585) else Color(0xFFB88A44)
        NoteColorLabel.SAGE -> if (isDark) Color(0xFF7DD3A3) else Color(0xFF2F6F4E)
        NoteColorLabel.SKY -> if (isDark) Color(0xFF86BCEE) else Color(0xFF2C5282)
        NoteColorLabel.ROSE -> if (isDark) Color(0xFFE19BB6) else Color(0xFF8C3B57)
        NoteColorLabel.OCHRE -> if (isDark) Color(0xFFE5953F) else Color(0xFFB45309)
    }
}

val LightEditorialPalette = EditorialPalette(
    isDark = false,
    paperBackground = Color(0xFFF6EFE2),
    paperSurface = Color(0xFFFDFBF6),
    paperSurfaceVariant = Color(0xFFECE2D0),
    paperSurfaceSubtle = Color(0xFFE4D8C2),
    inkPrimary = Color(0xFF1E1A16),
    inkSecondary = Color(0xFF575049),
    inkMuted = Color(0xFF696057),
    hairlineBorder = Color(0xFFDCD0BA),
    accent = Color(0xFFB45309),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFFCECC9),
    destructive = Color(0xFFB91C1C),
    destructiveSoft = Color(0xFFFCEAE8),
    success = Color(0xFF22543D),
    successSoft = Color(0xFFE6F1E8),
    codeBackground = Color(0xFFEFE6D6),
    codeBorder = Color(0xFFD9CCB5),
    highlightWash = Color(0xFFFDE08D),
    noteTone = AnnotationTone(
        container = Color(0xFFEAF4EE),
        border = Color(0xFFC3DFCE),
        ink = Color(0xFF1E4D36),
        pillBg = Color(0xFFD7ECDF)
    ),
    importantTone = AnnotationTone(
        container = Color(0xFFFEF2E4),
        border = Color(0xFFF3CFA4),
        ink = Color(0xFF9A3412),
        pillBg = Color(0xFFFCE2C4)
    ),
    questionTone = AnnotationTone(
        container = Color(0xFFECF3FB),
        border = Color(0xFFC2D7EF),
        ink = Color(0xFF1E4E79),
        pillBg = Color(0xFFD9E8F7)
    ),
    tipTone = AnnotationTone(
        container = Color(0xFFF2F5E8),
        border = Color(0xFFD2DDB5),
        ink = Color(0xFF3F5219),
        pillBg = Color(0xFFE4ECD1)
    ),
    quoteTone = AnnotationTone(
        container = Color(0xFFF7EEF2),
        border = Color(0xFFDFC3CE),
        ink = Color(0xFF6D2E46),
        pillBg = Color(0xFFEDD9E1)
    )
)

val DarkEditorialPalette = EditorialPalette(
    isDark = true,
    paperBackground = Color(0xFF161412),
    paperSurface = Color(0xFF1F1C19),
    paperSurfaceVariant = Color(0xFF2A2520),
    paperSurfaceSubtle = Color(0xFF24201C),
    inkPrimary = Color(0xFFF5EFE6),
    inkSecondary = Color(0xFFC7BEB2),
    inkMuted = Color(0xFF9C9286),
    hairlineBorder = Color(0xFF352F29),
    accent = Color(0xFFE5953F),
    onAccent = Color(0xFF1A140E),
    accentSoft = Color(0xFF3A2A17),
    destructive = Color(0xFFEF7B7B),
    destructiveSoft = Color(0xFF361E1E),
    success = Color(0xFF7DD3A3),
    successSoft = Color(0xFF1A2B22),
    codeBackground = Color(0xFF231F1B),
    codeBorder = Color(0xFF3A332C),
    highlightWash = Color(0xFF5C4315),
    noteTone = AnnotationTone(
        container = Color(0xFF1A2B22),
        border = Color(0xFF2D4C3B),
        ink = Color(0xFF7DD3A3),
        pillBg = Color(0xFF223A2D)
    ),
    importantTone = AnnotationTone(
        container = Color(0xFF322114),
        border = Color(0xFF5B3A1E),
        ink = Color(0xFFF4A962),
        pillBg = Color(0xFF442C19)
    ),
    questionTone = AnnotationTone(
        container = Color(0xFF192636),
        border = Color(0xFF2B435E),
        ink = Color(0xFF86BCEE),
        pillBg = Color(0xFF223449)
    ),
    tipTone = AnnotationTone(
        container = Color(0xFF242A18),
        border = Color(0xFF404C29),
        ink = Color(0xFFB4CE7B),
        pillBg = Color(0xFF313A20)
    ),
    quoteTone = AnnotationTone(
        container = Color(0xFF2E1D25),
        border = Color(0xFF523240),
        ink = Color(0xFFE19BB6),
        pillBg = Color(0xFF3E2631)
    )
)
