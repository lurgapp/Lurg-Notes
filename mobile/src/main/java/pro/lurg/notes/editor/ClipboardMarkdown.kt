package pro.lurg.notes.editor

import android.content.Context
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import pro.lurg.notes.data.MarkdownBlockParser
import pro.lurg.notes.data.normalizeMathDelimiters
import pro.lurg.notes.importing.HtmlMarkdownConverter

/**
 * Wraps Compose's [ClipboardManager] inside the continuous editor so rich HTML copied from a
 * browser, Docs, or chat app is converted to Markdown on paste, while plain Markdown/code stays intact.
 */
class MarkdownClipboardManager(
  private val context: Context,
  private val delegate: ClipboardManager,
) : ClipboardManager {
  override fun setText(annotatedString: AnnotatedString) = delegate.setText(annotatedString)

  override fun getText(): AnnotatedString? {
    val system = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    val item = system?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
    val plain = item?.coerceToText(context)?.toString()
    val html = item?.htmlText
    if (!html.isNullOrBlank() && !plain.isNullOrBlank() &&
      !looksLikePlainMarkdownOrCode(plain) &&
      HtmlMarkdownConverter.hasSemanticFormatting(html)
    ) {
      val converted = normalizeMathDelimiters(HtmlMarkdownConverter.htmlToMarkdown(html))
      if (converted.isNotBlank()) return AnnotatedString(converted)
    }
    return delegate.getText()
  }

  override fun hasText(): Boolean = delegate.hasText()

  companion object {
    internal fun looksLikePlainMarkdownOrCode(text: String): Boolean {
      val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
      val lines = normalized.lines()
      for (i in lines.indices) {
        val line = lines[i].trim()
        if (line.isEmpty()) continue
        if (MarkdownBlockParser.isTableStart(lines, i) ||
          Regex("""^#{1,6}\s+""").containsMatchIn(line) ||
          Regex("""^([-*_])(?:\s*\1){2,}\s*$""").matches(line) ||
          Regex("""^[-*+]\s+\[[ xX]?]""").containsMatchIn(line) ||
          Regex("""^[☐☑]\s*""").containsMatchIn(line) ||
          Regex("""^[-*+•]\s+""").containsMatchIn(line) ||
          Regex("""^\d+[.)]\s+""").containsMatchIn(line) ||
          line.startsWith("```") || line.startsWith("~~~") ||
          line == ">" || line.startsWith("> ") ||
          line.startsWith("$$") || line.startsWith("|")
        ) return true
      }
      if (normalized.contains("**") || normalized.contains("__") || normalized.contains("~~") || normalized.contains("`")) return true
      if (normalized.contains("\\[") || normalized.contains("\\(") || normalized.contains("\\begin{")) return true
      if (Regex("""(?i)<br\s*/?>""").containsMatchIn(normalized)) return true
      if (Regex("""\[[^\]]+]\(https?://[^)]+\)""").containsMatchIn(normalized)) return true
      return false
    }

    /**
     * Normalizes pasted text slices inside [DocumentEditorController]: CRLF/CR, non-breaking spaces,
     * zero-width characters, and LaTeX delimiters outside fenced code blocks.
     */
    internal fun normalizeInsertedSlice(before: String, after: TextFieldValue): TextFieldValue {
      if (after.text == before) return after
      val maxPrefix = minOf(before.length, after.text.length)
      var prefix = 0
      while (prefix < maxPrefix && before[prefix] == after.text[prefix]) prefix++
      var suffix = 0
      while (suffix < maxPrefix - prefix &&
        before[before.length - 1 - suffix] == after.text[after.text.length - 1 - suffix]
      ) {
        suffix++
      }
      val insertedEnd = after.text.length - suffix
      if (insertedEnd <= prefix) return after
      val inserted = after.text.substring(prefix, insertedEnd)
      val needsCleanup = inserted.length > 1 ||
        '\r' in inserted || '\u00A0' in inserted || '\u200B' in inserted || '\uFEFF' in inserted
      if (!needsCleanup) return after

      var normalized = inserted
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u00A0', ' ')
        .replace("\u200B", "")
        .replace("\uFEFF", "")
      if (!isInsideCodeFence(after.text, prefix)) {
        normalized = normalizeMathDelimiters(normalized)
      }
      if (normalized == inserted) return after

      val updatedText = after.text.substring(0, prefix) + normalized + after.text.substring(insertedEnd)
      val delta = normalized.length - inserted.length
      val newStart = adjustCursor(after.selection.start, prefix, insertedEnd, delta, updatedText.length)
      val newEnd = adjustCursor(after.selection.end, prefix, insertedEnd, delta, updatedText.length)
      return after.copy(text = updatedText, selection = TextRange(newStart, newEnd), composition = null)
    }

    private fun adjustCursor(offset: Int, prefix: Int, insertedEnd: Int, delta: Int, maxLen: Int): Int {
      val shifted = when {
        offset <= prefix -> offset
        offset >= insertedEnd -> offset + delta
        else -> insertedEnd + delta
      }
      return shifted.coerceIn(0, maxLen)
    }

    private fun isInsideCodeFence(text: String, offset: Int): Boolean {
      var activeFence: String? = null
      var index = 0
      val limit = offset.coerceIn(0, text.length)
      while (index < limit) {
        val lineEnd = text.indexOf('\n', index).let { if (it < 0 || it > limit) limit else it }
        val trimmed = text.substring(index, lineEnd).trimStart()
        val ch = trimmed.firstOrNull()
        if (ch == '`' || ch == '~') {
          val run = trimmed.takeWhile { it == ch }.length
          if (run >= 3) {
            val token = ch.toString().repeat(run)
            activeFence = if (activeFence == null) token else if (token.startsWith(activeFence)) null else activeFence
          }
        }
        index = if (lineEnd < limit) lineEnd + 1 else limit
      }
      return activeFence != null
    }
  }
}
