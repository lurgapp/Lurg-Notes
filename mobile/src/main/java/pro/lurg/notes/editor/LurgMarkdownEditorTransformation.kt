package pro.lurg.notes.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import pro.lurg.notes.data.MarkdownBlockParser
import pro.lurg.notes.editor.MarkdownTables
import kotlin.math.min

/**
 * Rendered Markdown for the one continuous editor field.
 *
 * Inline markup is parsed by [InlineMarkdown] (which already maps every visible
 * offset back to the source), fenced code is kept literal, and block prefixes
 * are replaced with rendered glyphs (headings, bullets, checkboxes, quotes).
 * The resulting display text is still one editable document: cursor, selection
 * and "select all" use a composed offset mapping instead of a second field.
 */
class LurgMarkdownEditorTransformation(
  private val accent: Color = Color(0xFFF97316),
  private val ink: Color = Color(0xFFF2EDE4),
  private val muted: Color = Color(0xFF8C8880),
  private val codeSurface: Color = Color(0xFF232320),
) : VisualTransformation {

  override fun filter(text: AnnotatedString): TransformedText {
    val raw = text.text
    if (raw.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
    val display = MarkdownDisplayBuilder(raw)
    display.render()
    val styled = buildAnnotatedString {
      append(display.text)
      display.styles.forEach { style ->
        val end = style.end.coerceIn(0, display.text.length)
        val start = style.start.coerceIn(0, end)
        if (end > start) addStyle(style.span(), start, end)
      }
    }
    return TransformedText(
      styled,
      object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = display.rawToDisplay[offset.coerceIn(0, raw.length)]
        override fun transformedToOriginal(offset: Int) = display.displayToRaw.getOrElse(offset.coerceIn(0, display.text.length)) { raw.length }
      },
    )
  }

  private fun DisplayStyle.span(): SpanStyle = when (kind) {
    "heading1" -> SpanStyle(color = ink, fontSize = 31.sp, fontWeight = FontWeight.Bold)
    "heading2" -> SpanStyle(color = ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    "heading3" -> SpanStyle(color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    "bullet" -> SpanStyle(color = accent, fontWeight = FontWeight.Bold)
    "checklist" -> SpanStyle(color = accent, fontWeight = FontWeight.Bold)
    "quote" -> SpanStyle(color = muted, fontStyle = FontStyle.Italic)
    "codeBlock" -> SpanStyle(color = Color(0xFFF4C08A), fontFamily = FontFamily.Monospace, background = codeSurface)
    "math" -> SpanStyle(color = Color(0xFFF7B267), fontFamily = FontFamily.Monospace)
    "bold" -> SpanStyle(fontWeight = FontWeight.Bold)
    "italic" -> SpanStyle(fontStyle = FontStyle.Italic)
    "boldItalic" -> SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
    "strike" -> SpanStyle(color = muted, textDecoration = TextDecoration.LineThrough)
    "code" -> SpanStyle(color = Color(0xFFF4C08A), fontFamily = FontFamily.Monospace, background = codeSurface)
    "link" -> SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
    "table" -> SpanStyle(color = ink, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
    "tableSeparator" -> SpanStyle(color = muted.copy(alpha = 0.65f), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    "syntaxKeyword" -> SpanStyle(color = Color(0xFFFF7B72), fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, background = codeSurface)
    "syntaxString" -> SpanStyle(color = Color(0xFFA5D6FF), fontFamily = FontFamily.Monospace, background = codeSurface)
    "syntaxComment" -> SpanStyle(color = Color(0xFF8B949E), fontStyle = FontStyle.Italic, fontFamily = FontFamily.Monospace, background = codeSurface)
    "syntaxNumber" -> SpanStyle(color = Color(0xFF79C0FF), fontFamily = FontFamily.Monospace, background = codeSurface)
    "syntaxType" -> SpanStyle(color = Color(0xFFFFA657), fontFamily = FontFamily.Monospace, background = codeSurface)
    "syntaxAnnotation" -> SpanStyle(color = Color(0xFFD2A8FF), fontFamily = FontFamily.Monospace, background = codeSurface)
    "sub" -> SpanStyle(fontSize = 0.64.em, baselineShift = BaselineShift(-0.24f), color = Color(0xFFF7B267))
    "sup" -> SpanStyle(fontSize = 0.64.em, baselineShift = BaselineShift(0.40f), color = Color(0xFFF7B267))
    else -> SpanStyle()
  }
}

private data class DisplayStyle(val start: Int, val end: Int, val kind: String)

private class MarkdownDisplayBuilder(private val raw: String) {
  val text = StringBuilder(raw.length)
  val rawToDisplay = IntArray(raw.length + 1)
  val displayToRaw = ArrayList<Int>(raw.length + 1)
  val styles = mutableListOf<DisplayStyle>()

  fun render() {
    var index = 0
    while (index < raw.length) {
      val lineEnd = raw.indexOf('\n', index).let { if (it < 0) raw.length else it }
      val fence = fenceToken(raw.substring(index, lineEnd).trimStart())
      if (fence == null) {
        val next = nextFence(index, lineEnd)
        appendNormal(raw.substring(index, next), index)
        index = next
      } else {
        index = appendCodeFence(index, lineEnd, fence)
      }
    }
    rawToDisplay[raw.length] = text.length
    if (displayToRaw.size < text.length) {
      while (displayToRaw.size < text.length) displayToRaw += raw.length
    }
    displayToRaw += raw.length
  }

  private fun nextFence(index: Int, currentLineEnd: Int): Int {
    var cursor = if (currentLineEnd < raw.length) currentLineEnd + 1 else raw.length
    while (cursor < raw.length) {
      val end = raw.indexOf('\n', cursor).let { if (it < 0) raw.length else it }
      if (fenceToken(raw.substring(cursor, end).trimStart()) != null) return cursor
      cursor = if (end < raw.length) end + 1 else raw.length
    }
    return raw.length
  }

  private fun appendCodeFence(start: Int, lineEnd: Int, fence: String): Int {
    val language = raw.substring(start, lineEnd).trimStart().removePrefix(fence).trim().substringBefore(' ')
    val contentStart = if (lineEnd < raw.length) lineEnd + 1 else raw.length
    skip(start, contentStart)
    var cursor = contentStart
    var closeStart = raw.length
    var closeEnd = raw.length
    while (cursor < raw.length) {
      val end = raw.indexOf('\n', cursor).let { if (it < 0) raw.length else it }
      if (raw.substring(cursor, end).trimStart().startsWith(fence)) {
        closeStart = cursor
        closeEnd = if (end < raw.length) end + 1 else raw.length
        break
      }
      cursor = if (end < raw.length) end + 1 else raw.length
    }
    val contentEnd = if (closeStart < raw.length) closeStart else raw.length
    val code = raw.substring(contentStart, contentEnd)
    val base = text.length
    appendDirect(code, contentStart, "codeBlock")
    CodeSyntaxHighlighter.tokenize(code, language).forEach { token ->
      val styleKind = when (token.kind) {
        "keyword" -> "syntaxKeyword"
        "string" -> "syntaxString"
        "comment" -> "syntaxComment"
        "number" -> "syntaxNumber"
        "type" -> "syntaxType"
        "annotation" -> "syntaxAnnotation"
        else -> null
      }
      if (styleKind != null) styles += DisplayStyle(base + token.start, base + token.end, styleKind)
    }
    if (closeStart < raw.length) skip(closeStart, closeEnd)
    return if (closeStart < raw.length) closeEnd else raw.length
  }

  private fun appendNormal(chunk: String, chunkStart: Int) {
    if (chunk.isEmpty()) {
      skip(chunkStart, chunkStart)
      return
    }
    val rawLines = chunk.lines()
    val tableLineKinds = classifyTableLines(rawLines)
    val rawLineStarts = IntArray(rawLines.size)
    var rawPos = 0
    rawLines.forEachIndexed { idx, l -> rawLineStarts[idx] = rawPos; rawPos += l.length + 1 }
    val parsed = InlineMarkdown.parse(chunk)
    val visible = parsed.text
    val visibleToFinal = IntArray(visible.length + 1)
    val finalToVisible = ArrayList<Int>(visible.length + 1)
    val local = StringBuilder(visible.length)
    val prevStyleCount = styles.size

    var lineStart = 0
    while (lineStart < visible.length) {
      val lineEnd = visible.indexOf('\n', lineStart).let { if (it < 0) visible.length else it }
      val line = visible.substring(lineStart, lineEnd)
      val rawOffset = parsed.visibleToOriginal(lineStart)
      val rawLineIndex = rawLineIndexFor(rawLineStarts, rawOffset)
      val isContinuation = rawOffset > rawLineStarts[rawLineIndex]
      val tableKind = tableLineKinds[rawLineIndex]
      val prefix = when {
        tableKind == "separator" -> Prefix(0, "", "tableSeparator")
        tableKind == "row" -> Prefix(0, "", "table")
        isContinuation -> null
        else -> detectPrefix(line)
      }
      val finalLineStart = local.length
      if (prefix != null) {
        val replacement = prefix.replacement
        for (step in 0..prefix.removeLength) {
          val mapped = finalLineStart + if (prefix.removeLength == 0) 0
          else ((step.toLong() * replacement.length) / prefix.removeLength).toInt()
          visibleToFinal[lineStart + step] = mapped.coerceIn(finalLineStart, finalLineStart + replacement.length)
        }
        replacement.forEachIndexed { offset, _ ->
          finalToVisible += lineStart.coerceAtMost(visible.lastIndex.coerceAtLeast(0))
          local.append(replacement[offset])
        }
        if (replacement.isNotEmpty()) styles += DisplayStyle(finalLineStart, finalLineStart + replacement.length, prefix.style)
        val content = line.substring(prefix.removeLength)
        appendMapped(content, lineStart + prefix.removeLength, local, visibleToFinal, finalToVisible)
        if (prefix.style.startsWith("heading") || prefix.style == "quote" ||
          prefix.style == "table" || prefix.style == "tableSeparator"
        ) {
          styles += DisplayStyle(finalLineStart, local.length, prefix.style)
        }
      } else {
        appendMapped(line, lineStart, local, visibleToFinal, finalToVisible)
      }
      if (lineEnd < visible.length) {
        visibleToFinal[lineEnd] = local.length
        local.append('\n')
        finalToVisible += lineEnd
      }
      lineStart = if (lineEnd < visible.length) lineEnd + 1 else visible.length
    }
    visibleToFinal[visible.length] = local.length

    val base = text.length
    val localStyleCount = styles.size
    text.append(local)
    for (index in prevStyleCount until localStyleCount) {
      styles[index] = styles[index].copy(start = base + styles[index].start, end = base + styles[index].end)
    }
    for (offset in 0..chunk.length) {
      rawToDisplay[chunkStart + offset] = base + visibleToFinal[parsed.originalToVisible(offset).coerceIn(0, visible.length)]
    }
    for (offset in 0 until local.length) {
      val visibleOffset = finalToVisible.getOrElse(offset) { visible.length }
      val rawOffset = parsed.visibleToOriginal(visibleOffset.coerceIn(0, visible.length))
      displayToRaw += (chunkStart + rawOffset).coerceIn(0, raw.length)
    }
    parsed.runs.forEach { run ->
      val start = base + visibleToFinal[run.start.coerceIn(0, visible.length)]
      val end = base + visibleToFinal[run.end.coerceIn(0, visible.length)]
      if (end > start) styles += DisplayStyle(start, end, run.kind)
    }
  }

  private fun appendMapped(
    value: String,
    visibleStart: Int,
    local: StringBuilder,
    visibleToFinal: IntArray,
    finalToVisible: MutableList<Int>,
  ) {
    value.forEachIndexed { offset, char ->
      visibleToFinal[visibleStart + offset] = local.length
      local.append(char)
      finalToVisible += visibleStart + offset
    }
  }

  private fun appendDirect(value: String, rawStart: Int, style: String) {
    if (value.isEmpty()) return
    val start = text.length
    value.forEachIndexed { offset, char ->
      rawToDisplay[rawStart + offset] = start + offset
      displayToRaw += rawStart + offset
      text.append(char)
    }
    styles += DisplayStyle(start, text.length, style)
  }

  private fun skip(rawStart: Int, rawEnd: Int) {
    val at = text.length
    for (offset in rawStart..min(rawEnd, raw.length)) rawToDisplay[offset] = at
  }

  private data class Prefix(val removeLength: Int, val replacement: String, val style: String)

  private fun detectPrefix(line: String): Prefix? {
    if (line.isEmpty()) return null
    val trimmed = line.trimStart()
    val indent = line.substring(0, line.length - trimmed.length)
    if (trimmed.startsWith("![") || trimmed.startsWith("!Изображение")) {
      return Prefix(line.length, "${indent}▧ Изображение", "link")
    }
    if (trimmed.startsWith("[PDF]")) return Prefix(line.length, "${indent}PDF · файл", "link")
    if (trimmed.startsWith("[Видео]")) return Prefix(line.length, "${indent}▶ Видео", "link")
    if (trimmed.startsWith("[Файл]")) return Prefix(line.length, "${indent}Файл", "link")
    if (trimmed.startsWith("|")) {
      return Prefix(0, "", if (MarkdownTables.isSeparatorLine(trimmed)) "tableSeparator" else "table")
    }
    HEADING.find(line)?.let { match ->
      val level = match.groupValues[2].length.coerceIn(1, 3)
      return Prefix(match.value.length, "", "heading$level")
    }
    CHECKLIST.find(line)?.let { match ->
      val checked = match.groupValues[2].equals("x", ignoreCase = true)
      return Prefix(match.value.length, "${match.groupValues[1]}${if (checked) "☑ " else "☐ "}", "checklist")
    }
    UNICODE_CHECKLIST.find(line)?.let { match ->
      return Prefix(match.value.length, "${match.groupValues[1]}${match.groupValues[2]} ", "checklist")
    }
    BULLET.find(line)?.let { match ->
      return Prefix(match.value.length, "${match.groupValues[1]}• ", "bullet")
    }
    NUMBERED.find(line)?.let {
      return Prefix(0, "", "numbered")
    }
    QUOTE.find(line)?.let { match ->
      return Prefix(match.value.length, match.groupValues[1], "quote")
    }
    if (RULE.matches(trimmed)) {
      return Prefix(line.length, "${indent}────────", "quote")
    }
    return null
  }

  private fun classifyTableLines(lines: List<String>): Map<Int, String> {
    val result = HashMap<Int, String>()
    var i = 0
    while (i < lines.size) {
      if (MarkdownBlockParser.isTableStart(lines, i)) {
        result[i] = "row"
        result[i + 1] = "separator"
        i += 2
        while (i < lines.size && lines[i].trim().isNotBlank() && '|' in lines[i]) {
          result[i] = if (MarkdownTables.isSeparatorLine(lines[i])) "separator" else "row"
          i++
        }
      } else {
        i++
      }
    }
    return result
  }

  private fun rawLineIndexFor(starts: IntArray, rawOffset: Int): Int {
    var lo = 0
    var hi = starts.lastIndex
    while (lo < hi) {
      val mid = (lo + hi + 1) / 2
      if (starts[mid] <= rawOffset) lo = mid else hi = mid - 1
    }
    return lo
  }

  private fun fenceToken(trimmed: String): String? {
    val char = trimmed.firstOrNull() ?: return null
    if (char != '`' && char != '~') return null
    val run = trimmed.takeWhile { it == char }.length
    return if (run >= 3) char.toString().repeat(run) else null
  }

  private companion object {
    val HEADING = Regex("^([ \\t]*)(#{1,6})[ \\t]+")
    val CHECKLIST = Regex("^([ \\t]*)[-*+][ \\t]+\\[([ xX]?)](?:[ \\t]+|$)")
    val UNICODE_CHECKLIST = Regex("^([ \\t]*)([☐☑])[ \\t]+")
    val BULLET = Regex("^([ \\t]*)(?:[-*+•])[ \\t]+")
    val NUMBERED = Regex("^[ \\t]*\\d+[.)][ \\t]+")
    val QUOTE = Regex("^([ \\t]*)>[ \\t]?")
    val RULE = Regex("^([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")
  }

}
