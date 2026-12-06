package pro.lurg.notes.data

/**
 * ChatGPT and many sites paste display math as \[...\] and inline math as \(...\).
 * Skips fenced code blocks and inline code spans so shell/code snippets are preserved verbatim.
 */
fun normalizeMathDelimiters(source: String): String {
  if (!source.contains('\\') && !source.contains('$')) return source
  val out = StringBuilder(source.length)
  var index = 0
  while (index < source.length) {
    if (index == 0 || source[index - 1] == '\n') {
      val blockEnd = fencedCodeBlockEnd(source, index)
      if (blockEnd > index) {
        out.append(source, index, blockEnd)
        index = blockEnd
        continue
      }
    }
    when {
      source[index] == '`' -> {
        var run = 1
        while (index + run < source.length && source[index + run] == '`') run++
        val fence = "`".repeat(run)
        val close = source.indexOf(fence, index + run)
        if (close >= 0) {
          out.append(source, index, close + run)
          index = close + run
        } else {
          out.append(fence)
          index += run
        }
      }
      source.startsWith("$$", index) -> {
        val close = source.indexOf("$$", index + 2)
        if (close >= 0) {
          out.append(source, index, close + 2)
          index = close + 2
        } else {
          out.append("$$")
          index += 2
        }
      }
      source.startsWith("\\[", index) -> {
        val close = source.indexOf("\\]", index + 2)
        if (close >= 0) {
          out.append("$$").append(source.substring(index + 2, close).trim()).append("$$")
          index = close + 2
        } else {
          out.append("\\[")
          index += 2
        }
      }
      source.startsWith("\\(", index) -> {
        val close = source.indexOf("\\)", index + 2)
        if (close >= 0) {
          out.append('$').append(source.substring(index + 2, close).trim()).append('$')
          index = close + 2
        } else {
          out.append("\\(")
          index += 2
        }
      }
      source.startsWith("\\begin{", index) -> {
        val endBrace = source.indexOf('}', index + 7)
        val env = if (endBrace > index + 7) source.substring(index + 7, endBrace) else ""
        if (env in mathEnvironments) {
          val endTag = "\\end{$env}"
          val close = source.indexOf(endTag, endBrace + 1)
          if (close >= 0) {
            val inner = if (env == "equation" || env == "equation*") {
              source.substring(endBrace + 1, close).trim()
            } else {
              source.substring(index, close + endTag.length).trim()
            }
            out.append("$$").append(inner).append("$$")
            index = close + endTag.length
            continue
          }
        }
        out.append("\\begin{")
        index += 7
      }
      source[index] == '$' && index + 1 < source.length && source[index + 1] != '$' -> {
        val trimmedEnd = trimInlineDollarSpaces(source, index)
        if (trimmedEnd > index) {
          out.append('$').append(source.substring(index + 1, trimmedEnd).trim()).append('$')
          index = trimmedEnd + 1
        } else {
          out.append('$')
          index++
        }
      }
      else -> {
        out.append(source[index])
        index++
      }
    }
  }
  return out.toString()
}

private val mathEnvironments = setOf(
  "equation", "equation*", "align", "align*", "gather", "gather*", "multline", "multline*"
)

private fun fencedCodeBlockEnd(source: String, lineStart: Int): Int {
  var ws = lineStart
  while (ws < source.length && (source[ws] == ' ' || source[ws] == '\t')) ws++
  if (!source.startsWith("```", ws) && !source.startsWith("~~~", ws)) return -1
  val fenceChar = source[ws]
  var len = 0
  while (ws + len < source.length && source[ws + len] == fenceChar) len++
  val fence = fenceChar.toString().repeat(len)
  val firstLineEnd = source.indexOf('\n', ws + len)
  if (firstLineEnd < 0) return source.length
  var cursor = firstLineEnd + 1
  while (cursor < source.length) {
    val lineEnd = source.indexOf('\n', cursor).let { if (it < 0) source.length else it }
    if (source.substring(cursor, lineEnd).trim().startsWith(fence)) return lineEnd
    cursor = if (lineEnd < source.length) lineEnd + 1 else source.length
  }
  return source.length
}

private fun trimInlineDollarSpaces(source: String, openIndex: Int): Int {
  val lineEnd = source.indexOf('\n', openIndex + 1).let { if (it < 0) source.length else it }
  var close = openIndex + 1
  var found = -1
  while (close < lineEnd) {
    if (source[close] == '\\') {
      close += 2
      continue
    }
    if (source[close] == '$') {
      if (close + 1 < lineEnd && source[close + 1] == '$') break
      found = close
      break
    }
    close++
  }
  if (found <= openIndex + 1) return -1
  val rawInner = source.substring(openIndex + 1, found)
  val nextChar = source.getOrNull(found + 1)
  val hasEdgeSpace = rawInner.first().isWhitespace() || rawInner.last().isWhitespace()
  val boundaryOk = nextChar == null || !nextChar.isLetterOrDigit()
  return if (hasEdgeSpace && boundaryOk && rawInner.trim().isNotEmpty()) found else -1
}
