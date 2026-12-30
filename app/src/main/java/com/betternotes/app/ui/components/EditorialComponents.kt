package com.betternotes.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.NoteSourceType
import com.betternotes.app.ui.theme.EditorialTheme
import com.betternotes.app.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

fun annotationIcon(kind: AnnotationKind): ImageVector = when (kind) {
    AnnotationKind.NOTE -> Icons.AutoMirrored.Rounded.StickyNote2
    AnnotationKind.IMPORTANT -> Icons.Rounded.PriorityHigh
    AnnotationKind.QUESTION -> Icons.AutoMirrored.Rounded.HelpOutline
    AnnotationKind.TIP -> Icons.Rounded.Lightbulb
    AnnotationKind.QUOTE -> Icons.Rounded.FormatQuote
}

@Composable
fun EditorialPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null
) {
    val colors = EditorialTheme.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = colors.onAccent,
            disabledContainerColor = colors.paperSurfaceSubtle,
            disabledContentColor = colors.inkMuted
        ),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun EditorialSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null
) {
    val colors = EditorialTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.hairlineBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.paperSurface,
            contentColor = colors.inkPrimary
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.inkSecondary
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun EditorialTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    modifier: Modifier = Modifier,
    textScale: Float = 1f
) {
    val colors = EditorialTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperSurface)
            .border(1.dp, colors.hairlineBorder, shape)
    ) {
        val availableWidth = maxWidth
        // Compute consistent per-column widths weighted by content length so every row aligns cleanly
        val colWidths = remember(headers, rows, availableWidth, colCount) {
            val weights = (0 until colCount).map { col ->
                val headerLen = headers.getOrElse(col) { "" }.length
                val maxCellLen = rows.maxOfOrNull { it.getOrElse(col) { "" }.length } ?: 0
                maxOf(headerLen, maxCellLen).coerceIn(6, 36).toFloat()
            }
            val totalWeight = weights.sum().coerceAtLeast(1f)
            val minColDp = if (colCount <= 3) 82.dp else 118.dp
            val proposed = weights.map { w ->
                (availableWidth * (w / totalWeight)).coerceAtLeast(minColDp)
            }
            val sumDp = proposed.fold(0.dp) { acc, d -> acc + d }
            if (sumDp <= availableWidth && colCount <= 3) {
                // Distribute any remaining width so 2–3 column tables fill the card cleanly without clipping
                val scale = availableWidth.value / sumDp.value.coerceAtLeast(1f)
                proposed.map { (it.value * scale).dp }
            } else {
                proposed.map { it.coerceAtMost(210.dp) }
            }
        }

        val needsHorizontalScroll = colWidths.fold(0.dp) { acc, d -> acc + d } > availableWidth + 1.dp

        Box(
            modifier = if (needsHorizontalScroll) {
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                if (headers.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.paperSurfaceVariant)
                            .padding(vertical = 10.dp)
                    ) {
                        for (c in 0 until colCount) {
                            val headerCell = headers.getOrElse(c) { "" }
                            val formattedHeader = remember(headerCell, colors) {
                                RichInlineTextFormatter.format(headerCell, colors, colors.inkPrimary)
                            }
                            val headerStyle = MaterialTheme.typography.labelLarge.let { s ->
                                s.copy(fontSize = s.fontSize * textScale, lineHeight = s.lineHeight * textScale)
                            }
                            Text(
                                text = formattedHeader,
                                style = headerStyle,
                                color = colors.inkPrimary,
                                modifier = Modifier
                                    .width(colWidths[c])
                                    .padding(horizontal = 12.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = colors.hairlineBorder, thickness = 1.dp)
                }
                rows.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (idx % 2 == 1) colors.paperBackground.copy(alpha = 0.55f)
                                else colors.paperSurface
                            )
                            .padding(vertical = 10.dp)
                    ) {
                        for (c in 0 until colCount) {
                            val cell = row.getOrElse(c) { "" }
                            val formattedCell = remember(cell, colors) {
                                RichInlineTextFormatter.format(cell, colors, colors.inkPrimary)
                            }
                            val cellStyle = MaterialTheme.typography.bodyMedium.let { s ->
                                s.copy(fontSize = s.fontSize * textScale, lineHeight = s.lineHeight * textScale)
                            }
                            Text(
                                text = formattedCell,
                                style = cellStyle,
                                color = colors.inkPrimary,
                                modifier = Modifier
                                    .width(colWidths[c])
                                    .padding(horizontal = 12.dp)
                            )
                        }
                    }
                    if (idx < rows.lastIndex) {
                        HorizontalDivider(color = colors.hairlineBorder.copy(alpha = 0.6f), thickness = 1.dp)
                    }
                }
            }
        }
    }
}

@Composable
fun EditorialCodeCard(
    language: String,
    code: String,
    modifier: Modifier = Modifier,
    textScale: Float = 1f,
    onRemove: (() -> Unit)? = null
) {
    val colors = EditorialTheme.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.codeBackground)
            .border(1.dp, colors.codeBorder, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = language.ifBlank { "Snippet" }.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkSecondary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) {
                            clipboard.setText(AnnotatedString(code))
                            copied = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .semantics { contentDescription = "Copy code snippet" },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = if (copied) colors.success else colors.inkSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (copied) colors.success else colors.inkSecondary
                    )
                }
                if (onRemove != null) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onRemove)
                            .semantics { contentDescription = "Remove code snippet" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = colors.codeBorder, thickness = 1.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            Text(
                text = code,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (13f * textScale).sp,
                lineHeight = (20f * textScale).sp,
                color = colors.inkPrimary
            )
        }
    }
}

@Composable
fun SourceTypePill(sourceType: NoteSourceType, modifier: Modifier = Modifier) {
    val colors = EditorialTheme.colors
    val label = when (sourceType) {
        NoteSourceType.MANUAL -> return
        NoteSourceType.AI_PASTE -> "AI Formatted"
        NoteSourceType.MARKDOWN -> "Markdown"
        NoteSourceType.DOCX -> "Word"
        NoteSourceType.PDF -> "PDF"
    }
    val tintBg = when (sourceType) {
        NoteSourceType.AI_PASTE -> colors.accentSoft
        NoteSourceType.PDF -> colors.importantTone.pillBg
        NoteSourceType.DOCX -> colors.questionTone.pillBg
        NoteSourceType.MARKDOWN -> colors.noteTone.pillBg
        NoteSourceType.MANUAL -> colors.paperSurfaceVariant
    }
    val tintInk = when (sourceType) {
        NoteSourceType.AI_PASTE -> colors.accent
        NoteSourceType.PDF -> colors.importantTone.ink
        NoteSourceType.DOCX -> colors.questionTone.ink
        NoteSourceType.MARKDOWN -> colors.noteTone.ink
        NoteSourceType.MANUAL -> colors.inkSecondary
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = tintBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (sourceType == NoteSourceType.AI_PASTE) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = tintInk,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tintInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AnnotationKindChip(
    kind: AnnotationKind,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EditorialTheme.colors
    val tone = colors.toneFor(kind)
    val bg = if (selected) tone.pillBg else colors.paperSurface
    val border = if (selected) tone.ink.copy(alpha = 0.55f) else colors.hairlineBorder

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = annotationIcon(kind),
            contentDescription = null,
            tint = tone.ink,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = kind.displayName,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) tone.ink else colors.inkSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
