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
    appendDirect(raw.substring(contentStart, contentEnd), contentStart, "codeBlock")
    if (closeStart < raw.length) skip(closeStart, closeEnd)
    return if (closeStart < raw.length) closeEnd else raw.length
  }

  private fun appendNormal(chunk: String, chunkStart: Int) {
    if (chunk.isEmpty()) {
      skip(chunkStart, chunkStart)
      return
    }
    val parsed = InlineMarkdown.parse(chunk)
    val visible = parsed.text
    val visibleToFinal = IntArray(visible.length + 1)
    val finalToVisible = ArrayList<Int>(visible.length + 1)
    val local = StringBuilder(visible.length)

    var lineStart = 0
    while (lineStart < visible.length) {
      val lineEnd = visible.indexOf('\n', lineStart).let { if (it < 0) visible.length else it }
      val line = visible.substring(lineStart, lineEnd)
      val prefix = detectPrefix(line)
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
        if (prefix.style.startsWith("heading") || prefix.style == "quote" || prefix.style == "table") {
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
    for (index in 0 until localStyleCount) {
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
      val body = trimmed.trim().trim('|')
      if (body.isNotEmpty() && body.all { it == '-' || it == ':' || it == '|' || it == ' ' } && body.contains('-')) {
        return Prefix(line.length, "${indent}────────", "quote")
      }
      return Prefix(0, "", "table")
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
