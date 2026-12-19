package pro.lurg.notes.shared

import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import java.net.URI
import kotlin.math.min

data class MarkdownTask(val offset: Int, val checked: Boolean)

data class MarkdownSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
    val sub: Boolean = false,
    val sup: Boolean = false,
)

data class MarkdownRow(
    val spans: List<MarkdownSpan>,
    val depth: Int = 0,
    val heading: Int = 0,
    val marker: String? = null,
    val task: MarkdownTask? = null,
    val quote: Boolean = false,
    val code: Boolean = false,
    val rule: Boolean = false,
    val cells: List<List<MarkdownSpan>> = emptyList(),
    val tableHeader: Boolean = false,
    val tableAlignments: List<String> = emptyList(),
    val codeLanguage: String? = null,
    /** Rendered with the math canvas when the source contained a standalone $$...$$ block. */
    val math: MathNode? = null,
)

private val parser = Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS)
    .extensions(listOf(TablesExtension.create(), StrikethroughExtension.create())).build()
private val taskPrefix = Regex("""^(?:[-+*]|[0-9]+[.)])[ \t]+\[([ xX])](?=[ \t]|$)""")
private val textTaskPrefix = Regex("""^\[[ xX]][ \t]*""")
private val lineBreakTagRegex = Regex("""(?i)^<br\s*/?>$""")

internal data class MathSegment(val latex: String, val display: Boolean)

private const val MATH_TOKEN_FIRST = '\uE000'
private const val MATH_TOKEN_LAST = '\uF8FF'

internal class ProtectedMarkdown(
    val text: String,
    private val segments: Map<Char, MathSegment>,
) {
    fun segment(char: Char): MathSegment? = segments[char]

    fun truncated(limit: Int): ProtectedMarkdown =
        if (text.length <= limit) this else ProtectedMarkdown(text.take(limit), segments)
}

fun toggleTask(source: String, task: MarkdownTask): String {
    if (task.offset !in 1 until source.lastIndex ||
        source[task.offset - 1] != '[' || source[task.offset + 1] != ']') return source
    val found = source[task.offset]
    if (task.checked && found !in "xX" || !task.checked && found != ' ') return source
    return source.replaceRange(task.offset, task.offset + 1, if (task.checked) " " else "x")
}

fun parseMarkdown(source: String): List<MarkdownRow> = MarkdownRenderer(source, protectMath(source)).render()

/**
 * Parses only the beginning of a note for the list preview, but protects math across the whole
 * source first so a cut never leaves raw "$$" or TeX commands in the excerpt.
 */
fun parseMarkdownPreview(source: String, limit: Int): List<MarkdownRow> {
    val preview = protectMath(source).truncated(limit)
    return MarkdownRenderer(preview.text, preview).render()
}

/**
 * Replaces math with private-use placeholder runs of the exact same length. CommonMark then never
 * sees TeX backslashes/underscores, while block source spans (and therefore checkbox offsets) stay
 * valid for the original note.
 */
internal fun protectMath(source: String): ProtectedMarkdown {
    val output = StringBuilder(source.length)
    val segments = LinkedHashMap<Char, MathSegment>()
    var nextToken = 0
    var index = 0
    var fence: String? = null

    fun token(latex: String, display: Boolean, from: Int, to: Int): Boolean {
        if (nextToken > MATH_TOKEN_LAST - MATH_TOKEN_FIRST) return false
        val marker = (MATH_TOKEN_FIRST + nextToken).toChar()
        nextToken++
        segments[marker] = MathSegment(latex, display)
        repeat(to - from) { output.append(marker) }
        index = to
        return true
    }

    while (index < source.length) {
        if (index == 0 || source[index - 1] == '\n') {
            val lineEnd = source.indexOf('\n', index).let { if (it == -1) source.length else it }
            val line = source.substring(index, lineEnd)
            val trimmed = line.trimStart(' ', '\t', '\r')
            if (fence == null) {
                val marker = fenceMarker(trimmed)
                if (marker != null) {
                    fence = marker
                    val end = min(lineEnd + 1, source.length)
                    output.append(source, index, end)
                    index = end
                    continue
                }
            } else {
                if (trimmed.startsWith(fence) && trimmed.drop(fence.length).isBlank()) fence = null
                val end = min(lineEnd + 1, source.length)
                output.append(source, index, end)
                index = end
                continue
            }
        }
        if (fence != null) {
            output.append(source[index])
            index++
            continue
        }
        val char = source[index]
        if (char == '\\' && index + 1 < source.length) {
            output.append(source, index, index + 2)
            index += 2
            continue
        }
        if (char == '`') {
            var run = 1
            while (index + run < source.length && source[index + run] == '`') run++
            val close = findBacktickRun(source, index + run, run)
            if (close >= 0) {
                output.append(source, index, close + run)
                index = close + run
            } else {
                output.append(source, index, index + run)
                index += run
            }
            continue
        }
        if (char == '$') {
            if (source.startsWith("$$", index)) {
                val close = findDollar(source, index + 2, double = true)
                if (close > index + 2 && isEscaped(source, index).not() && token(
                        source.substring(index + 2, close), display = true, from = index, to = close + 2,
                    )
                ) continue
            } else if (index + 1 < source.length && !source[index + 1].isWhitespace()) {
                val close = findDollar(source, index + 1, double = false)
                if (close > index + 1 && token(
                        source.substring(index + 1, close), display = false, from = index, to = close + 1,
                    )
                ) continue
            }
        }
        output.append(char)
        index++
    }
    return ProtectedMarkdown(output.toString(), segments)
}

private fun fenceMarker(line: String): String? {
    val char = line.firstOrNull() ?: return null
    if (char != '`' && char != '~') return null
    val run = line.takeWhile { it == char }.length
    return if (run >= 3) char.toString().repeat(run) else null
}

private fun findBacktickRun(source: String, from: Int, length: Int): Int {
    var index = from
    while (index < source.length) {
        if (source[index] != '`') {
            index++
            continue
        }
        var run = 1
        while (index + run < source.length && source[index + run] == '`') run++
        if (run == length) return index
        index += run
    }
    return -1
}

private fun isEscaped(source: String, index: Int): Boolean {
    var backslashes = 0
    var cursor = index - 1
    while (cursor >= 0 && source[cursor] == '\\') {
        backslashes++
        cursor--
    }
    return backslashes % 2 == 1
}

private fun findDollar(source: String, from: Int, double: Boolean): Int {
    var index = from
    while (index < source.length) {
        val char = source[index]
        if (char == '\\') {
            index += 2
            continue
        }
        if (!double && char == '\n') return -1
        if (char == '$' && !isEscaped(source, index)) {
            if (double) {
                if (index + 1 < source.length && source[index + 1] == '$') return index
            } else {
                if (index + 1 < source.length && source[index + 1] == '$') return -1
                if (index > from && !source[index - 1].isWhitespace()) return index
            }
        }
        index++
    }
    return -1
}

private class MarkdownRenderer(private val source: String, private val math: ProtectedMarkdown) {
    fun render(): List<MarkdownRow> = buildList { blocks(parser.parse(math.text), 0, false, this) }

    private fun Node.children() = generateSequence(firstChild) { it.next }

    private fun blocks(node: Node, depth: Int, quote: Boolean, output: MutableList<MarkdownRow>) {
        for (child in node.children()) {
            when (child) {
                is Heading -> output.add(MarkdownRow(inline(child), depth, heading = child.level, quote = quote))
                is Paragraph -> output.add(paragraphRow(child, depth, quote))
                is BlockQuote -> blocks(child, depth, true, output)
                is ListBlock -> listRows(child, depth, quote, output)
                is FencedCodeBlock -> codeRows(child.literal, depth, quote, output, child.info.ifBlank { null })
                is IndentedCodeBlock -> codeRows(child.literal, depth, quote, output)
                is ThematicBreak -> output.add(MarkdownRow(emptyList(), depth, rule = true))
                is HtmlBlock -> {
                    val trimmed = child.literal.trim()
                    if (lineBreakTagRegex.matches(trimmed)) {
                        output.add(MarkdownRow(listOf(MarkdownSpan("\n")), depth, quote = quote))
                    } else {
                        codeRows(child.literal, depth, quote, output)
                    }
                }
                is TableBlock -> {
                    for (section in child.children()) {
                        for (row in section.children()) {
                            val cellNodes = row.children().filterIsInstance<TableCell>().toList()
                            val cells = cellNodes.map { inline(it) }
                            val alignments = cellNodes.map { cell ->
                                when (cell.alignment) {
                                    TableCell.Alignment.LEFT -> "left"
                                    TableCell.Alignment.CENTER -> "center"
                                    TableCell.Alignment.RIGHT -> "right"
                                    null -> "none"
                                }
                            }
                            output.add(MarkdownRow(emptyList(), depth, quote = quote, cells = cells, tableHeader = section is TableHead, tableAlignments = alignments))
                        }
                    }
                }
                else -> blocks(child, depth, quote, output)
            }
        }
    }

    private fun paragraphRow(paragraph: Paragraph, depth: Int, quote: Boolean, marker: String? = null): MarkdownRow {
        val formula = displayMath(paragraph)
        if (formula != null) return MarkdownRow(emptyList(), depth, marker = marker, quote = quote, math = formula)
        return MarkdownRow(inline(paragraph), depth, marker = marker, quote = quote)
    }

    private fun listRows(list: ListBlock, depth: Int, quote: Boolean, output: MutableList<MarkdownRow>) {
        var index = (list as? OrderedList)?.markerStartNumber ?: 1
        for (item in list.children().filterIsInstance<ListItem>()) {
            val marker = if (list is OrderedList) "${index++}." else "•"
            val span = item.sourceSpans.firstOrNull()
            val firstLine = span?.let { source.substring(it.inputIndex, it.inputIndex + it.length) }
            val task = firstLine?.let { taskPrefix.find(it) }?.groups?.get(1)?.let {
                MarkdownTask(requireNotNull(span).inputIndex + it.range.first, it.value != " ")
            }
            val paragraph = item.firstChild as? Paragraph
            if (paragraph == null) output.add(MarkdownRow(emptyList(), depth, marker = marker, quote = quote))
            else {
                val formula = displayMath(paragraph)
                if (formula != null) {
                    output.add(MarkdownRow(emptyList(), depth, marker = marker, quote = quote, math = formula))
                } else {
                    val spans = if (task == null) inline(paragraph) else stripTask(inline(paragraph))
                    output.add(MarkdownRow(spans, depth, marker = if (task == null) marker else null, task = task, quote = quote))
                }
            }
            val rest = if (paragraph == null) item.firstChild else paragraph.next
            for (child in generateSequence(rest) { it.next }) {
                when (child) {
                    is ListBlock -> listRows(child, depth + 1, quote, output)
                    is Paragraph -> output.add(paragraphRow(child, depth + 1, quote))
                    is FencedCodeBlock -> codeRows(child.literal, depth + 1, quote, output, child.info.ifBlank { null })
                    is IndentedCodeBlock -> codeRows(child.literal, depth + 1, quote, output)
                    is BlockQuote -> blocks(child, depth + 1, true, output)
                }
            }
        }
    }

    private fun stripTask(spans: List<MarkdownSpan>): List<MarkdownSpan> {
        val prefix = textTaskPrefix.find(spans.joinToString("") { it.text })?.value?.length ?: return spans
        var remaining = prefix
        return spans.mapNotNull { span ->
            val drop = minOf(remaining, span.text.length)
            remaining -= drop
            if (drop == span.text.length) null else span.copy(text = span.text.drop(drop))
        }
    }

    private fun codeRows(code: String, depth: Int, quote: Boolean, output: MutableList<MarkdownRow>, language: String? = null) {
        code.removeSuffix("\n").split('\n').forEach {
            output.add(MarkdownRow(listOf(MarkdownSpan(it.ifEmpty { " " }, code = true)), depth, quote = quote, code = true, codeLanguage = language))
        }
    }

    private fun displayMath(paragraph: Paragraph): MathNode? {
        val text = paragraph.firstChild as? Text ?: return null
        if (text.next != null) return null
        val literal = text.literal.trim()
        if (literal.isEmpty()) return null
        val token = literal.first()
        if (literal.any { it != token }) return null
        val segment = math.segment(token) ?: return null
        return if (segment.display) parseMath(segment.latex) else null
    }

    private fun inline(node: Node, style: MarkdownSpan = MarkdownSpan("")): List<MarkdownSpan> = buildList {
        for (child in node.children()) {
            when (child) {
                is Text -> appendText(child.literal, style, this)
                is Code -> add(style.copy(text = child.literal, code = true))
                is HtmlInline -> if (lineBreakTagRegex.matches(child.literal.trim())) {
                    add(style.copy(text = "\n"))
                } else {
                    add(style.copy(text = child.literal, code = true))
                }
                is SoftLineBreak -> add(style.copy(text = " "))
                is HardLineBreak -> add(style.copy(text = "\n"))
                is Emphasis -> addAll(inline(child, style.copy(italic = true)))
                is StrongEmphasis -> addAll(inline(child, style.copy(bold = true)))
                is Strikethrough -> addAll(inline(child, style.copy(strike = true)))
                is Link -> addAll(inline(child, style.copy(link = safeLink(child.destination))))
                is Image -> {
                    add(style.copy(text = "▧ ", link = safeLink(child.destination)))
                    addAll(inline(child, style.copy(link = safeLink(child.destination))))
                }
                else -> addAll(inline(child, style))
            }
        }
    }

    private fun appendText(value: String, style: MarkdownSpan, output: MutableList<MarkdownSpan>) {
        if (value.isEmpty()) return
        var start = 0
        var index = 0
        while (index < value.length) {
            val token = value[index]
            val segment = math.segment(token)
            if (segment == null) {
                index++
                continue
            }
            if (index > start) output.add(style.copy(text = value.substring(start, index)))
            var end = index + 1
            while (end < value.length && value[end] == token) end++
            val spans = parseMath(segment.latex).inlineSpans()
            if (spans.isEmpty()) output.add(style) else for (span in spans) output.add(span.merged(style))
            start = end
            index = end
        }
        if (start < value.length) output.add(style.copy(text = value.substring(start)))
    }
}

private fun MarkdownSpan.merged(base: MarkdownSpan): MarkdownSpan = copy(
    bold = bold || base.bold,
    italic = italic || base.italic,
    code = code || base.code,
    strike = strike || base.strike,
    link = link ?: base.link,
)

private fun safeLink(value: String): String? = try {
    val uri = URI(value)
    value.takeIf { uri.scheme?.lowercase() in setOf("https", "http") && uri.host != null }
} catch (_: java.net.URISyntaxException) {
    null
}
