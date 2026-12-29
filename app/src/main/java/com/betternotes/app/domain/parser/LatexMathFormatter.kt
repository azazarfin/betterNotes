package com.betternotes.app.domain.parser

/**
 * Pure-Kotlin offline LaTeX math parser & formatter.
 * Renders readable math for non-technical readers with zero raw backslashes or WebView lag.
 */
sealed class MathNode {
    data class Text(val value: String, val italic: Boolean = false) : MathNode()
    data class Sequence(val nodes: List<MathNode>) : MathNode()
    data class Fraction(val numerator: MathNode, val denominator: MathNode) : MathNode()
    data class Sqrt(val radicand: MathNode, val index: MathNode? = null) : MathNode()
    data class Script(
        val base: MathNode,
        val superscript: MathNode? = null,
        val subscript: MathNode? = null
    ) : MathNode()
}

object LatexMathFormatter {

    private val SYMBOL_MAP = mapOf(
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
        "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
        "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ",
        "upsilon" to "υ", "phi" to "φ", "varphi" to "ϕ", "chi" to "χ",
        "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
        "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
        "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓",
        "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
        "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡", "sim" to "∼",
        "propto" to "∝", "infty" to "∞", "partial" to "∂", "nabla" to "∇",
        "sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮",
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
        "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "implies" to "⇒",
        "iff" to "⇔", "mapsto" to "↦",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆",
        "supset" to "⊃", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩", "emptyset" to "∅",
        "forall" to "∀", "exists" to "∃", "neg" to "¬", "land" to "∧", "lor" to "∨",
        "angle" to "∠", "degree" to "°", "circ" to "°", "perp" to "⊥", "parallel" to "∥",
        "ldots" to "…", "cdots" to "⋯", "dots" to "…", "therefore" to "∴", "because" to "∵",
        "quad" to "  ", "qquad" to "    ", "," to " ", ";" to " ", "!" to "",
        "{" to "{", "}" to "}", "%" to "%", "$" to "$", "&" to "&", "_" to "_"
    )

    private val SUPERSCRIPT_CHARS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ', 'y' to 'ʸ', 'a' to 'ᵃ',
        'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ', 'e' to 'ᵉ', 'k' to 'ᵏ', 'm' to 'ᵐ', 't' to 'ᵗ'
    )

    private val SUBSCRIPT_CHARS = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ',
        'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'p' to 'ₚ', 'r' to 'ᵣ',
        's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ'
    )

    private val TEXT_COMMANDS = setOf(
        "text", "mathrm", "mathbf", "mathit", "textbf", "textit", "operatorname", "mbox"
    )

    private val KNOWN_FUNCTIONS = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
        "sinh", "cosh", "tanh", "log", "ln", "exp", "lim", "max", "min", "sup", "inf", "det", "mod"
    )

    fun parse(rawLatex: String): MathNode {
        val cleaned = rawLatex
            .trim()
            .removePrefix("$$").removeSuffix("$$")
            .removePrefix("\\[").removeSuffix("\\]")
            .removePrefix("\\(").removeSuffix("\\)")
            .removePrefix("$").removeSuffix("$")
            .replace("\\left", "")
            .replace("\\right", "")
            .replace("\\displaystyle", "")
            .trim()
        val parser = Parser(cleaned)
        return parser.parseExpression()
    }

    /**
     * Converts inline LaTeX like `\frac{1}{2}mv^2 + \alpha` into clean readable Unicode text.
     */
    fun toReadableInline(rawLatex: String): String = renderInline(parse(rawLatex)).trim()

    private fun renderInline(node: MathNode): String = when (node) {
        is MathNode.Text -> node.value
        is MathNode.Sequence -> node.nodes.joinToString("") { renderInline(it) }
        is MathNode.Fraction -> {
            val n = renderInline(node.numerator).trim()
            val d = renderInline(node.denominator).trim()
            val nWrap = if (n.contains(' ') && !n.startsWith("(")) "($n)" else n
            val dWrap = if (d.contains(' ') && !d.startsWith("(")) "($d)" else d
            "$nWrap/$dWrap"
        }
        is MathNode.Sqrt -> {
            val inner = renderInline(node.radicand).trim()
            val prefix = node.index?.let { toSuperscript(renderInline(it)) }.orEmpty()
            if (inner.length == 1) "${prefix}√$inner" else "${prefix}√($inner)"
        }
        is MathNode.Script -> {
            val base = renderInline(node.base)
            val sub = node.subscript?.let { toSubscript(renderInline(it)) }.orEmpty()
            val sup = node.superscript?.let { toSuperscript(renderInline(it)) }.orEmpty()
            "$base$sub$sup"
        }
    }

    private fun toSuperscript(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val mapped = trimmed.map { SUPERSCRIPT_CHARS[it] }
        return if (mapped.all { it != null }) {
            mapped.joinToString("") { it.toString() }
        } else {
            "^($trimmed)"
        }
    }

    private fun toSubscript(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val mapped = trimmed.map { SUBSCRIPT_CHARS[it] }
        return if (mapped.all { it != null }) {
            mapped.joinToString("") { it.toString() }
        } else {
            "_($trimmed)"
        }
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun parseExpression(stopChar: Char? = null): MathNode {
            val nodes = mutableListOf<MathNode>()
            while (pos < src.length) {
                val c = src[pos]
                if (stopChar != null && c == stopChar) {
                    pos++
                    break
                }
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++
                    if (nodes.isNotEmpty() && (nodes.last() as? MathNode.Text)?.value != " ") {
                        // Preserve single meaningful spaces around operators
                        val next = src.getOrNull(pos)
                        if (next != null && next != stopChar && next != '^' && next != '_') {
                            nodes.add(MathNode.Text(" "))
                        }
                    }
                    continue
                }
                val atom = parseAtom() ?: continue
                var current: MathNode = atom
                var sup: MathNode? = null
                var sub: MathNode? = null
                while (pos < src.length && (src[pos] == '^' || src[pos] == '_')) {
                    val scriptType = src[pos++]
                    skipWhitespace()
                    val arg = parseGroupOrSingle()
                    if (scriptType == '^') sup = arg else sub = arg
                }
                if (sup != null || sub != null) {
                    current = MathNode.Script(current, sup, sub)
                }
                nodes.add(current)
            }
            return if (nodes.size == 1) nodes[0] else MathNode.Sequence(nodes)
        }

        private fun parseAtom(): MathNode? {
            if (pos >= src.length) return null
            return when (val c = src[pos]) {
                '{' -> {
                    pos++
                    parseExpression('}')
                }
                '\\' -> parseCommand()
                '+', '-', '=', '<', '>' -> {
                    pos++
                    val symbol = if (c == '-') "−" else c.toString()
                    MathNode.Text(" $symbol ")
                }
                else -> {
                    pos++
                    val italic = c in 'a'..'z' || c in 'A'..'Z'
                    MathNode.Text(c.toString(), italic = italic)
                }
            }
        }

        private fun parseGroupOrSingle(): MathNode {
            skipWhitespace()
            if (pos >= src.length) return MathNode.Text("")
            return if (src[pos] == '{') {
                pos++
                parseExpression('}')
            } else {
                parseAtom() ?: MathNode.Text("")
            }
        }

        private fun parseCommand(): MathNode {
            pos++ // skip '\'
            if (pos >= src.length) return MathNode.Text("")
            if (src[pos] == '\\') {
                pos++
                return MathNode.Text("\n")
            }
            if (!src[pos].isLetter()) {
                val sym = src[pos++].toString()
                return MathNode.Text(SYMBOL_MAP[sym] ?: sym)
            }
            val start = pos
            while (pos < src.length && src[pos].isLetter()) pos++
            val cmd = src.substring(start, pos)

            return when {
                cmd == "frac" || cmd == "dfrac" || cmd == "tfrac" -> {
                    val num = parseGroupOrSingle()
                    val den = parseGroupOrSingle()
                    MathNode.Fraction(num, den)
                }
                cmd == "sqrt" -> {
                    skipWhitespace()
                    val index = if (pos < src.length && src[pos] == '[') {
                        pos++
                        parseExpression(']')
                    } else null
                    val rad = parseGroupOrSingle()
                    MathNode.Sqrt(rad, index)
                }
                cmd in TEXT_COMMANDS -> {
                    val inner = parseGroupOrSingle()
                    MathNode.Text(flattenPlainText(inner), italic = false)
                }
                cmd in KNOWN_FUNCTIONS -> MathNode.Text(cmd, italic = false)
                cmd == "begin" || cmd == "end" -> {
                    parseGroupOrSingle()
                    MathNode.Text("")
                }
                SYMBOL_MAP.containsKey(cmd) -> MathNode.Text(SYMBOL_MAP.getValue(cmd), italic = false)
                else -> MathNode.Text(cmd, italic = false)
            }
        }

        private fun flattenPlainText(node: MathNode): String = when (node) {
            is MathNode.Text -> node.value
            is MathNode.Sequence -> node.nodes.joinToString("") { flattenPlainText(it) }
            else -> renderInline(node)
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
