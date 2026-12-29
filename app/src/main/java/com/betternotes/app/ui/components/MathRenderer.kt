package com.betternotes.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betternotes.app.domain.parser.LatexMathFormatter
import com.betternotes.app.domain.parser.MathNode
import com.betternotes.app.ui.theme.EditorialTheme
import com.betternotes.app.ui.theme.NewsreaderFontFamily

/**
 * Native Compose equation renderer for AI-pasted LaTeX math blocks.
 * Renders real stacked fractions, radicals, and super/subscripts in editorial Newsreader serif.
 */
@Composable
fun MathFormulaCard(
    latex: String,
    modifier: Modifier = Modifier,
    textScale: Float = 1f
) {
    val colors = EditorialTheme.colors
    val parsed = remember(latex) { LatexMathFormatter.parse(latex) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.paperSurfaceVariant.copy(alpha = 0.72f))
            .border(1.dp, colors.hairlineBorder, RoundedCornerShape(14.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        MathNodeView(node = parsed, fontSize = (19f * textScale).sp)
    }
}

@Composable
private fun MathNodeView(
    node: MathNode,
    fontSize: TextUnit
) {
    val colors = EditorialTheme.colors
    when (node) {
        is MathNode.Text -> {
            Text(
                text = node.value,
                fontFamily = NewsreaderFontFamily,
                fontSize = fontSize,
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                fontWeight = FontWeight.Medium,
                color = colors.inkPrimary
            )
        }
        is MathNode.Sequence -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                node.nodes.forEach { child ->
                    MathNodeView(node = child, fontSize = fontSize)
                }
            }
        }
        is MathNode.Fraction -> {
            val childSize = (fontSize.value * 0.82f).coerceAtLeast(12f).sp
            Column(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(IntrinsicSize.Max),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MathNodeView(node = node.numerator, fontSize = childSize)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.2.dp)
                        .background(colors.inkPrimary)
                )
                Box(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MathNodeView(node = node.denominator, fontSize = childSize)
                }
            }
        }
        is MathNode.Sqrt -> {
            val innerSize = (fontSize.value * 0.92f).coerceAtLeast(13f).sp
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (node.index != null) {
                    Box(modifier = Modifier.padding(bottom = 8.dp)) {
                        MathNodeView(node = node.index, fontSize = (fontSize.value * 0.6f).sp)
                    }
                }
                Text(
                    text = "√",
                    fontFamily = NewsreaderFontFamily,
                    fontSize = (fontSize.value * 1.15f).sp,
                    color = colors.inkPrimary
                )
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.2.dp)
                            .background(colors.inkPrimary)
                    )
                    Box(modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)) {
                        MathNodeView(node = node.radicand, fontSize = innerSize)
                    }
                }
            }
        }
        is MathNode.Script -> {
            val scriptSize = (fontSize.value * 0.68f).coerceAtLeast(11f).sp
            Row(verticalAlignment = Alignment.CenterVertically) {
                MathNodeView(node = node.base, fontSize = fontSize)
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start
                ) {
                    if (node.superscript != null) {
                        Box(modifier = Modifier.padding(bottom = if (node.subscript != null) 0.dp else 6.dp)) {
                            MathNodeView(node = node.superscript, fontSize = scriptSize)
                        }
                    }
                    if (node.subscript != null) {
                        Box(modifier = Modifier.padding(top = if (node.superscript != null) 0.dp else 6.dp)) {
                            MathNodeView(node = node.subscript, fontSize = scriptSize)
                        }
                    }
                }
            }
        }
    }
}
