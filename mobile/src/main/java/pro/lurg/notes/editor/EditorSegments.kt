package pro.lurg.notes.editor

import pro.lurg.notes.data.MarkdownBlockParser

/**
 * Splits a Markdown document into contiguous, non-overlapping slices covering `0..source.length`.
 *
 * Rich blocks (GFM tables, fenced code blocks, display math blocks, dividers) become live
 * interactive widgets directly in the single editor; everything else stays in seamless
 * [EditorSegment.Text] fields rendered by [LurgMarkdownEditorTransformation].
 */
sealed class EditorSegment {
  abstract val start: Int
  abstract val end: Int
  abstract val raw: String

  data class Text(
    override val start: Int,
    override val end: Int,
    override val raw: String,
  ) : EditorSegment()

  data class Table(
    override val start: Int,
    override val end: Int,
    override val raw: String,
  ) : EditorSegment()

  data class CodeBlock(
    override val start: Int,
    override val end: Int,
    override val raw: String,
    val language: String,
    val code: String,
  ) : EditorSegment()

  data class DisplayMath(
    override val start: Int,
    override val end: Int,
    override val raw: String,
    val latex: String,
  ) : EditorSegment()

  data class Divider(
    override val start: Int,
    override val end: Int,
    override val raw: String,
  ) : EditorSegment()
}

private val dividerLineRegex = Regex("""^([-*_])(?:\s*\1){2,}\s*$""")

private data class LineSpan(val start: Int, val contentEnd: Int, val end: Int, val text: String)

private fun lineSpans(source: String): List<LineSpan> {
  val spans = mutableListOf<LineSpan>()
  var index = 0
  while (index < source.length) {
    val nl = source.indexOf('\n', index)
    if (nl < 0) {
      spans += LineSpan(index, source.length, source.length, source.substring(index))
      break
    }
    spans += LineSpan(index, nl, nl + 1, source.substring(index, nl))
    index = nl + 1
  }
  return spans
}

private fun openingFence(trimmed: String): String? {
  val ch = trimmed.firstOrNull() ?: return null
  if (ch != '`' && ch != '~') return null
  val run = trimmed.takeWhile { it == ch }.length
  return if (run >= 3) ch.toString().repeat(run) else null
}

fun segmentizeMarkdown(source: String): List<EditorSegment> {
  if (source.isEmpty()) return listOf(EditorSegment.Text(0, 0, ""))
  val lines = lineSpans(source)
  val lineTexts = lines.map(LineSpan::text)
  val segments = mutableListOf<EditorSegment>()
  var textStart = -1

  fun flushText(upTo: Int) {
    if (textStart >= 0 && upTo > textStart) {
      val trimmedStart = trimLeadingNewlines(source, textStart, upTo)
      val trimmedEnd = trimTrailingNewlines(source, trimmedStart, upTo)
      if (trimmedEnd > trimmedStart) {
        segments += EditorSegment.Text(trimmedStart, trimmedEnd, source.substring(trimmedStart, trimmedEnd))
      }
    }
    textStart = -1
  }

  var i = 0
  while (i < lines.size) {
    val span = lines[i]
    val trimmed = span.text.trim()
    val fence = openingFence(trimmed)
    when {
      fence != null -> {
        flushText(span.start)
        val lang = trimmed.removePrefix(fence).trim().substringBefore(' ')
        var j = i + 1
        var closed = false
        while (j < lines.size) {
          if (lines[j].text.trim().startsWith(fence)) {
            closed = true
            break
          }
          j++
        }
        val codeStart = if (i + 1 < lines.size) lines[i + 1].start else span.end
        val codeEnd = if (closed) lines[j].start else source.length
        val blockEnd = if (closed) lines[j].contentEnd else source.length
        val raw = source.substring(span.start, blockEnd)
        val code = source.substring(codeStart.coerceAtMost(codeEnd), codeEnd).removeSuffix("\n")
        segments += EditorSegment.CodeBlock(span.start, blockEnd, raw, lang, code)
        i = if (closed) j + 1 else lines.size
      }

      MarkdownBlockParser.isTableStart(lineTexts, i) -> {
        flushText(span.start)
        var j = i + 2
        while (j < lines.size && lines[j].text.trim().isNotBlank() && '|' in lines[j].text) {
          j++
        }
        val tableEnd = lines[j - 1].contentEnd
        segments += EditorSegment.Table(span.start, tableEnd, source.substring(span.start, tableEnd))
        i = j
      }

      trimmed.startsWith("$$") -> {
        val afterOpen = trimmed.removePrefix("$$")
        val sameLineClose = afterOpen.indexOf("$$")
        if (sameLineClose >= 0 && afterOpen.substring(sameLineClose + 2).isBlank()) {
          val latex = afterOpen.substring(0, sameLineClose).trim()
          if (latex.isNotEmpty()) {
            flushText(span.start)
            segments += EditorSegment.DisplayMath(span.start, span.contentEnd, source.substring(span.start, span.contentEnd), latex)
            i++
            continue
          }
        }
        var j = i + 1
        var closeAt = -1
        while (j < lines.size) {
          if (lines[j].text.trim().endsWith("$$")) {
            closeAt = j
            break
          }
          j++
        }
        if (closeAt >= 0) {
          flushText(span.start)
          val blockEnd = lines[closeAt].contentEnd
          val raw = source.substring(span.start, blockEnd)
          val latex = raw.trim().removePrefix("$$").removeSuffix("$$").trim()
          segments += EditorSegment.DisplayMath(span.start, blockEnd, raw, latex)
          i = closeAt + 1
        } else {
          if (textStart < 0) textStart = span.start
          i++
        }
      }

      dividerLineRegex.matches(trimmed) -> {
        flushText(span.start)
        segments += EditorSegment.Divider(span.start, span.contentEnd, source.substring(span.start, span.contentEnd))
        i++
      }

      else -> {
        if (textStart < 0) textStart = span.start
        i++
      }
    }
  }
  flushText(source.length)
  if (segments.isEmpty() || segments.last() !is EditorSegment.Text) {
    segments += EditorSegment.Text(source.length, source.length, "")
  }
  return segments
}

private fun trimLeadingNewlines(source: String, start: Int, end: Int): Int {
  var i = start
  while (i < end && source[i] == '\n') i++
  return i
}

private fun trimTrailingNewlines(source: String, start: Int, end: Int): Int {
  var i = end
  while (i > start && source[i - 1] == '\n') i--
  return i
}

/**
 * Computes readable, proportional column widths in `dp` so short label columns stay compact
 * while prose columns get room to breathe instead of clipping at a fixed 165dp.
 */
fun tableColumnWidthsDp(table: ParsedTable, availableWidthDp: Float = 360f): List<Float> {
  val columns = table.columnCount.coerceAtLeast(1)
  val rawScores = (0 until columns).map { col ->
    val bodyCells = table.rows.map { it.getOrNull(col).orEmpty() }
    val allCells = listOf(table.headers.getOrNull(col).orEmpty()) + bodyCells
    val avgLen = allCells.sumOf { InlineMarkdown.parse(it).text.length }.toFloat() / allCells.size.coerceAtLeast(1)
    val maxLineLen = allCells.maxOfOrNull { cell ->
      InlineMarkdown.parse(cell).text.lineSequence().maxOfOrNull { it.length } ?: 0
    } ?: 0
    val headerLen = InlineMarkdown.parse(table.headers.getOrNull(col).orEmpty()).text.length
    val weighted = maxOf(headerLen.toFloat() * 0.9f, avgLen * 0.85f, kotlin.math.sqrt(maxLineLen.toFloat()) * 4.5f)
    when {
      col == 0 && columns >= 3 && avgLen < 40f -> (weighted * 4.8f + 56f).coerceIn(104f, 148f)
      avgLen > 90f -> (weighted * 2.1f + 120f).coerceIn(210f, 270f)
      avgLen > 35f -> (weighted * 2.8f + 78f).coerceIn(145f, 225f)
      else -> (weighted * 4.4f + 52f).coerceIn(96f, 165f)
    }
  }
  val total = rawScores.sum()
  if (total <= 0f) return List(columns) { (availableWidthDp / columns).coerceAtLeast(96f) }
  if (total < availableWidthDp) {
    val scale = availableWidthDp / total
    return rawScores.map { it * scale }
  }
  return rawScores
}
