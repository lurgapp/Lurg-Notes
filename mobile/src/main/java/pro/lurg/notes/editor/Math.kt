package pro.lurg.notes.editor

import kotlin.math.max
import kotlin.math.min

/**
 * A small, dependency-free LaTeX subset used by notes. It deliberately focuses on the constructs
 * that occur in school chemistry and physics notes: text, sub/superscripts, fractions, roots,
 * arrows and simple arrays (electron balances, systems of equations).
 */
sealed interface MathNode

data class MathRow(val children: List<MathNode> = emptyList()) : MathNode

data class MathText(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
) : MathNode

data class MathFraction(val numerator: MathRow, val denominator: MathRow) : MathNode

data class MathScript(
    val base: MathRow,
    val sub: MathRow? = null,
    val sup: MathRow? = null,
) : MathNode

data class MathRoot(val content: MathRow, val index: MathRow? = null) : MathNode

data class MathArrow(val symbol: String, val label: MathRow? = null) : MathNode

data class MathArray(
    val columns: List<MathColumn>,
    val rows: List<List<MathRow>>,
    val horizontalLines: Set<Int> = emptySet(),
    val leftDelimiter: String? = null,
    val rightDelimiter: String? = null,
) : MathNode

data class MathColumn(
    val align: MathAlign = MathAlign.LEFT,
    val separatorBefore: Boolean = false,
)

enum class MathAlign { LEFT, CENTER, RIGHT }

data class MathSpace(val widthEm: Float = 0.28f) : MathNode

/** A linear piece of a formula, used for the phone preview and narrow watch screens. */
data class MathRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val sub: Boolean = false,
    val sup: Boolean = false,
)

/** Parses the LaTeX subset into a tree that both the text and the canvas renderers understand. */
fun parseMath(latex: String): MathRow = LatexParser(latex).parse()

fun MathRow.inlineRuns(): List<MathRun> = children.flatMap { it.inlineRuns() }

/** Linear form used inside a paragraph, headings and note previews (no stacked fractions). */
fun MathNode.inlineRuns(): List<MathRun> = when (this) {
    is MathRow -> inlineRuns()
    is MathText -> listOf(MathRun(text, bold = bold, italic = italic))
    is MathSpace -> listOf(MathRun(" "))
    is MathFraction -> {
        val numeratorSpans = numerator.inlineGroup()
        val denominatorSpans = denominator.inlineGroup()
        listOf(MathRun("(")) + numeratorSpans + listOf(MathRun(") / (")) +
            denominatorSpans + listOf(MathRun(")"))
    }
    is MathScript -> {
        base.inlineRuns() +
            sub?.inlineRuns()?.map { it.copy(sub = true) }.orEmpty() +
            sup?.inlineRuns()?.map { it.copy(sup = true) }.orEmpty()
    }
    is MathRoot -> listOf(MathRun("√(")) + content.inlineRuns() + listOf(MathRun(")"))
    is MathArrow -> listOf(MathRun(symbol)) + (label?.let {
        listOf(MathRun("(")) + it.inlineRuns() + listOf(MathRun(")"))
    } ?: emptyList())
    is MathArray -> rows.flatMapIndexed { rowIndex, cells ->
        val separator = if (rowIndex == 0) emptyList() else listOf(MathRun(" · "))
        separator + cells.flatMapIndexed { cellIndex, cell ->
            val gap = if (cellIndex == 0) emptyList() else listOf(MathRun(" | "))
            gap + cell.inlineRuns()
        }
    }
}

private fun MathRow.inlineGroup(): List<MathRun> {
    val spans = inlineRuns()
    val parts = children.count { it !is MathSpace }
    return if (parts > 1) listOf(MathRun("(")) + spans + listOf(MathRun(")")) else spans
}

private class LatexParser(private val text: String) {
    private var position = 0

    fun parse(): MathRow = parseRow(stopAtBrace = false)

    private fun parseRow(stopAtBrace: Boolean): MathRow {
        val nodes = mutableListOf<MathNode>()
        val buffer = StringBuilder()

        fun flush() {
            if (buffer.isEmpty()) return
            appendText(nodes, buffer.toString())
            buffer.setLength(0)
        }

        while (position < text.length) {
            val char = text[position]
            when {
                char == '}' && stopAtBrace -> {
                    flush()
                    position++
                    return MathRow(nodes).trimmed()
                }
                char == '}' -> {
                    buffer.append('}')
                    position++
                }
                char == '&' -> {
                    flush()
                    position++
                    appendSpace(nodes, 0.28f)
                }
                char == '\\' -> {
                    flush()
                    appendNodes(nodes, parseCommand())
                }
                char == '_' || char == '^' -> {
                    flush()
                    val subscript = char == '_'
                    position++
                    attachScript(nodes, subscript, parseArgument())
                }
                char == '{' -> {
                    flush()
                    position++
                    appendNodes(nodes, parseRow(stopAtBrace = true).children)
                }
                char == '~' -> {
                    flush()
                    position++
                    appendSpace(nodes)
                }
                char.isWhitespace() -> {
                    flush()
                    appendSpace(nodes)
                    while (position < text.length && text[position].isWhitespace()) position++
                }
                else -> {
                    buffer.append(mathChar(char))
                    position++
                }
            }
        }
        flush()
        return MathRow(nodes).trimmed()
    }

    private fun parseArgument(): MathRow {
        skipSpaces()
        if (position >= text.length) return MathRow()
        return when (text[position]) {
            '{' -> {
                position++
                parseRow(stopAtBrace = true)
            }
            '\\' -> MathRow(parseCommand())
            else -> {
                val value = mathChar(text[position])
                position++
                MathRow(listOf(MathText(value.toString())))
            }
        }
    }

    private fun attachScript(nodes: MutableList<MathNode>, subscript: Boolean, argument: MathRow) {
        while (nodes.lastOrNull() is MathSpace) nodes.removeAt(nodes.lastIndex)
        val last = nodes.lastOrNull()
        if (last is MathScript) {
            nodes[nodes.lastIndex] = if (subscript) {
                last.copy(sub = combine(last.sub, argument))
            } else {
                last.copy(sup = combine(last.sup, argument))
            }
        } else {
            val base = if (last == null) MathRow() else {
                nodes.removeAt(nodes.lastIndex)
                MathRow(listOf(last))
            }
            nodes.add(
                MathScript(
                    base = base,
                    sub = if (subscript) argument else null,
                    sup = if (subscript) null else argument,
                ),
            )
        }
    }

    private fun combine(first: MathRow?, second: MathRow): MathRow =
        if (first == null) second else MathRow(first.children + second.children)

    private fun MathRow.trimmed(): MathRow {
        var start = 0
        var end = children.size
        while (start < end && children[start] is MathSpace) start++
        while (end > start && children[end - 1] is MathSpace) end--
        return if (start == 0 && end == children.size) this else MathRow(children.subList(start, end))
    }

    private fun parseCommand(): List<MathNode> {
        val name = readCommandName()
        if (name.isEmpty()) return emptyList()
        when (name) {
            "quad" -> return listOf(MathSpace(1f))
            "qquad" -> return listOf(MathSpace(2f))
            ",", ":", ";", "!", " " -> return listOf(MathSpace(if (name == "!") 0.1f else 0.28f))
            "\\" -> return listOf(MathSpace(0.5f))
            "{", "}", "%", "&", "#", "$", "_" -> return listOf(MathText(name))
            "|" -> return listOf(MathText("‖"))
        }
        symbols[name]?.let { return listOf(MathText(it)) }
        return when (name) {
            "text", "textrm", "textnormal", "mathrm", "operatorname", "mbox", "mathnormal" ->
                listOf(MathText(unescapeText(readRawGroup())))
            "mathbf", "textbf", "boldsymbol", "bm" ->
                listOf(MathText(unescapeText(readRawGroup()), bold = true))
            "mathit", "textit", "emph" ->
                listOf(MathText(unescapeText(readRawGroup()), italic = true))
            "mathsf", "mathtt" -> listOf(MathText(unescapeText(readRawGroup())))
            "frac", "dfrac", "tfrac", "cfrac" -> {
                val numerator = parseGroupRow()
                val denominator = parseGroupRow()
                listOf(MathFraction(numerator, denominator))
            }
            "sqrt" -> {
                val index = if (peek() == '[') parseBracketRow() else null
                listOf(MathRoot(parseGroupRow(), index))
            }
            "xrightarrow", "xleftarrow", "xleftrightarrow", "xRightarrow", "xLeftarrow" -> {
                if (peek() == '[') parseBracketRow()
                listOf(MathArrow(symbolForArrow(name), parseGroupRow()))
            }
            "begin" -> parseEnvironment()
            "left", "right", "middle" -> listOfNotNull(readDelimiter()?.takeIf { it.isNotEmpty() }?.let(::MathText))
            "overline", "underline", "bar", "hat", "vec", "widehat", "widetilde" ->
                listOf(MathText(unescapeText(readRawGroup())))
            "overset" -> {
                val top = parseGroupRow()
                val bottom = parseGroupRow()
                listOf(MathScript(bottom, sup = top))
            }
            "underset" -> {
                val bottom = parseGroupRow()
                val top = parseGroupRow()
                listOf(MathScript(top, sub = bottom))
            }
            "color" -> {
                readRawGroup()
                listOf(MathText(unescapeText(readRawGroup())))
            }
            "textcolor" -> {
                readRawGroup()
                listOf(MathText(unescapeText(readRawGroup())))
            }
            "displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle",
            "limits", "nolimits", "rm", "it", "bf" -> emptyList()
            "hline", "cline" -> emptyList()
            "ce", "pu" -> listOf(MathText(unescapeText(readRawGroup())))
            else -> {
                // Unknown wrapper: keep its argument but never show raw TeX markup.
                skipSpaces()
                if (position < text.length && text[position] == '{') {
                    listOf(MathText(unescapeText(readRawGroup())))
                } else {
                    emptyList()
                }
            }
        }
    }

    private fun parseEnvironment(): List<MathNode> {
        val environment = readRawGroup().trim()
        if (environment.isEmpty()) return emptyList()
        val spec = if (environment == "array" || environment == "tabular" || environment == "array*") {
            readRawGroup()
        } else {
            null
        }
        val content = readEnvironmentContent(environment) ?: return emptyList()
        return listOf(buildArray(environment, spec, content))
    }

    private fun buildArray(environment: String, spec: String?, content: String): MathArray {
        val horizontalLines = mutableSetOf<Int>()
        val rows = mutableListOf<List<MathRow>>()
        for (rawRow in splitRows(content)) {
            var row = rawRow.trim()
            while (row.startsWith("\\hline")) {
                horizontalLines.add(rows.size)
                row = row.removePrefix("\\hline").trim()
            }
            while (row.endsWith("\\hline")) {
                horizontalLines.add(rows.size + 1)
                row = row.removeSuffix("\\hline").trim()
            }
            if (row.isEmpty()) {
                if (rows.isNotEmpty()) rows.add(emptyList())
                continue
            }
            rows.add(splitCells(row).map { cell -> LatexParser(cell).parse() })
        }
        while (rows.lastOrNull()?.isEmpty() == true) rows.removeAt(rows.lastIndex)
        val columnCount = max(1, rows.maxOfOrNull { it.size } ?: 1)
        val delimiters = when (environment) {
            "pmatrix" -> "(" to ")"
            "bmatrix" -> "[" to "]"
            "vmatrix" -> "|" to "|"
            "Vmatrix" -> "‖" to "‖"
            "cases" -> "{" to ""
            else -> null to null
        }
        return MathArray(
            columns = parseColumns(spec, columnCount),
            rows = rows,
            horizontalLines = horizontalLines,
            leftDelimiter = delimiters.first,
            rightDelimiter = delimiters.second,
        )
    }

    private fun readEnvironmentContent(environment: String): String? {
        val start = position
        var depth = 0
        while (position < text.length) {
            if (text.startsWith("\\begin{", position)) {
                val end = text.indexOf('}', position + 7)
                if (end < 0) return null
                depth++
                position = end + 1
            } else if (text.startsWith("\\end{", position)) {
                val end = text.indexOf('}', position + 5)
                if (end < 0) return null
                val name = text.substring(position + 5, end)
                if (name == environment && depth == 0) {
                    val content = text.substring(start, position)
                    position = end + 1
                    return content
                }
                if (depth > 0) depth--
                position = end + 1
            } else {
                position++
            }
        }
        return null
    }

    private fun parseGroupRow(): MathRow {
        skipSpaces()
        if (position >= text.length || text[position] != '{') return parseArgument()
        position++
        return parseRow(stopAtBrace = true)
    }

    private fun parseBracketRow(): MathRow {
        skipSpaces()
        if (position >= text.length || text[position] != '[') return MathRow()
        position++
        val start = position
        var depth = 0
        while (position < text.length) {
            when (text[position]) {
                '\\' -> position = min(position + 2, text.length)
                '{' -> { depth++; position++ }
                '}' -> { depth = max(0, depth - 1); position++ }
                ']' -> if (depth == 0) {
                    val content = text.substring(start, position)
                    position++
                    return LatexParser(content).parse()
                } else {
                    position++
                }
                else -> position++
            }
        }
        return MathRow()
    }

    private fun readRawGroup(): String {
        skipSpaces()
        if (position >= text.length || text[position] != '{') return ""
        position++
        val value = StringBuilder()
        var depth = 1
        while (position < text.length) {
            val char = text[position]
            when {
                char == '\\' && position + 1 < text.length -> {
                    value.append(char).append(text[position + 1])
                    position += 2
                }
                char == '{' -> {
                    depth++
                    value.append(char)
                    position++
                }
                char == '}' -> {
                    depth--
                    position++
                    if (depth == 0) return value.toString()
                    value.append(char)
                }
                else -> {
                    value.append(char)
                    position++
                }
            }
        }
        return value.toString()
    }

    private fun readDelimiter(): String? {
        skipSpaces()
        if (position >= text.length) return null
        if (text[position] != '\\') {
            val value = text[position]
            position++
            return if (value == '.') "" else value.toString()
        }
        val name = readCommandName()
        return when (name) {
            "langle" -> "⟨"
            "rangle" -> "⟩"
            "lceil" -> "⌈"
            "rceil" -> "⌉"
            "lfloor" -> "⌊"
            "rfloor" -> "⌋"
            "lvert", "rvert" -> "|"
            "vert" -> "|"
            "Vert" -> "‖"
            "{", "}" -> name
            "." -> ""
            else -> name
        }
    }

    private fun readCommandName(): String {
        val start = position
        position = min(position + 1, text.length)
        while (position < text.length && text[position].isLetter()) position++
        if (position == start) return ""
        if (position == start + 1) {
            if (position < text.length) {
                val value = text[position]
                position++
                return value.toString()
            }
            return ""
        }
        return text.substring(start + 1, position)
    }

    private fun peek(): Char? {
        skipSpaces()
        return text.getOrNull(position)
    }

    private fun skipSpaces() {
        while (position < text.length && text[position].isWhitespace()) position++
    }

    private fun appendNodes(nodes: MutableList<MathNode>, additions: List<MathNode>) {
        for (node in additions) {
            if (node is MathText && !node.bold && !node.italic) appendText(nodes, node.text) else nodes.add(node)
        }
    }

    private fun appendText(nodes: MutableList<MathNode>, value: String) {
        if (value.isEmpty()) return
        val last = nodes.lastOrNull()
        if (last is MathText && !last.bold && !last.italic) {
            nodes[nodes.lastIndex] = last.copy(text = last.text + value)
        } else {
            nodes.add(MathText(value))
        }
    }

    private fun appendSpace(nodes: MutableList<MathNode>, width: Float = 0.28f) {
        if (nodes.isEmpty() || nodes.last() is MathSpace) return
        nodes.add(MathSpace(width))
    }

    private fun mathChar(char: Char): Char = when (char) {
        '-' -> '−'
        '*' -> '⋅'
        '\'' -> '′'
        else -> char
    }
}

private fun parseColumns(spec: String?, count: Int): List<MathColumn> {
    val columns = mutableListOf<MathColumn>()
    var separator = false
    if (spec != null) {
        for (char in spec) {
            when (char) {
                'l' -> { columns.add(MathColumn(MathAlign.LEFT, separator)); separator = false }
                'c' -> { columns.add(MathColumn(MathAlign.CENTER, separator)); separator = false }
                'r' -> { columns.add(MathColumn(MathAlign.RIGHT, separator)); separator = false }
                '|', '‖' -> separator = true
                else -> Unit
            }
        }
    }
    while (columns.size < count) {
        columns.add(MathColumn(MathAlign.LEFT, separator || columns.isNotEmpty()))
        separator = false
    }
    return columns
}

private fun splitRows(content: String): List<String> = splitTopLevel(content, rowSeparator = true)

private fun splitCells(content: String): List<String> = splitTopLevel(content, rowSeparator = false)

private fun splitTopLevel(content: String, rowSeparator: Boolean): List<String> {
    val result = mutableListOf<String>()
    var braces = 0
    var environments = 0
    var start = 0
    var index = 0
    while (index < content.length) {
        val char = content[index]
        if (char == '\\') {
            if (rowSeparator && braces == 0 && environments == 0 &&
                index + 1 < content.length && content[index + 1] == '\\'
            ) {
                result.add(content.substring(start, index))
                index += 2
                start = index
                continue
            }
            if (content.startsWith("\\begin{", index)) {
                environments++
                index += 7
                continue
            }
            if (content.startsWith("\\end{", index)) {
                if (environments > 0) environments--
                index += 5
                continue
            }
            index += 2
            continue
        }
        if (!rowSeparator && char == '&' && braces == 0 && environments == 0) {
            result.add(content.substring(start, index))
            index++
            start = index
            continue
        }
        when (char) {
            '{' -> braces++
            '}' -> braces = max(0, braces - 1)
        }
        index++
    }
    result.add(content.substring(start))
    return result
}

private fun unescapeText(value: String): String {
    val result = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val char = value[index]
        if (char == '\\' && index + 1 < value.length) {
            val next = value[index + 1]
            when (next) {
                '%', '&', '#', '_', '{', '}', '$', '\\' -> {
                    result.append(next)
                    index += 2
                    continue
                }
                ',', ';', ':', ' ', '!' -> {
                    result.append(' ')
                    index += 2
                    continue
                }
            }
        }
        if (char == '~') {
            result.append(' ')
            index++
            continue
        }
        result.append(char)
        index++
    }
    return result.toString()
}

private fun symbolForArrow(name: String): String = when (name) {
    "xleftarrow" -> "←"
    "xleftrightarrow" -> "↔"
    "xRightarrow" -> "⇒"
    "xLeftarrow" -> "⇐"
    else -> "→"
}

private val symbols = mapOf(
    "cdot" to "·", "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓",
    "rightarrow" to "→", "to" to "→", "longrightarrow" to "⟶", "longto" to "⟶",
    "leftarrow" to "←", "longleftarrow" to "⟵",
    "leftrightarrow" to "↔", "longleftrightarrow" to "⟷",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
    "rightleftharpoons" to "⇌", "rightleftharpoonup" to "⇀", "rightleftharpoondown" to "⇁",
    "uparrow" to "↑", "downarrow" to "↓", "updownarrow" to "↕",
    "approx" to "≈", "simeq" to "≃", "cong" to "≅", "equiv" to "≡",
    "neq" to "≠", "ne" to "≠", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
    "ll" to "≪", "gg" to "≫", "sim" to "∼", "propto" to "∝",
    "infty" to "∞", "partial" to "∂", "nabla" to "∇",
    "sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮",
    "circ" to "°", "degree" to "°", "prime" to "′",
    "angle" to "∠", "perp" to "⊥", "parallel" to "∥",
    "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
    "epsilon" to "ε", "varepsilon" to "ϵ", "zeta" to "ζ", "eta" to "η",
    "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π",
    "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ",
    "phi" to "φ", "varphi" to "ϕ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
    "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
    "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
)
