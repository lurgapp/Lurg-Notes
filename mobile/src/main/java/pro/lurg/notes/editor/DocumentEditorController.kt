package pro.lurg.notes.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A stable snapshot used to apply an AI result only when the document has not changed. */
internal data class DocumentEditorSnapshot(
  val markdown: String,
  val range: TextRange,
  val selected: String,
  val rawSelected: String,
)

/**
 * State for the single continuous note field.
 *
 * The controller never moves focus between paragraphs: there is exactly one
 * text field, so Backspace at the start of a line is handled by the platform
 * and the IME is never restarted.
 */
internal class DocumentEditorController(
  initialMarkdown: String,
  private val onChanged: (String) -> Unit,
) {
  var value by mutableStateOf(TextFieldValue(initialMarkdown, TextRange(initialMarkdown.length)))
    private set

  val markdown: String get() = value.text

  var canUndo by mutableStateOf(false)
    private set
  var canRedo by mutableStateOf(false)
    private set

  private val undoStack = ArrayDeque<TextFieldValue>()
  private val redoStack = ArrayDeque<TextFieldValue>()
  private var lastTypingAt = 0L
  private var lastTypingCursor = -1

  fun edit(next: TextFieldValue) {
    if (next == value) return
    if (next.text == value.text) {
      // Selection-only updates must not schedule a save or an undo entry.
      value = next
      return
    }
    val normalized = MarkdownClipboardManager.normalizeInsertedSlice(value.text, next)
    val now = System.nanoTime()
    val typing = isSingleCharacterEdit(value.text, normalized.text) &&
      now - lastTypingAt <= TYPING_GROUP_NANOS &&
      abs(normalized.selection.end - lastTypingCursor) <= 2
    if (!typing) pushUndo(value)
    redoStack.clear()
    canRedo = false
    value = normalized
    lastTypingAt = now
    lastTypingCursor = normalized.selection.end
    onChanged(normalized.text)
  }

  /** Updates only the selection/caret range without triggering autosave or undo entries. */
  fun selectAbsolute(range: TextRange) {
    val clamped = TextRange(range.start.coerceIn(0, markdown.length), range.end.coerceIn(0, markdown.length))
    if (value.selection != clamped) value = value.copy(selection = clamped)
  }

  /** Replaces a slice of the document from a live segment (text, table, code block, math, divider). */
  fun replaceSegment(
    start: Int,
    end: Int,
    replacement: String,
    cursorAt: Int? = null,
    normalizeSlice: Boolean = false,
    localSelection: TextRange? = null,
  ) {
    val safeStart = start.coerceIn(0, markdown.length)
    val safeEnd = end.coerceIn(safeStart, markdown.length)
    val rawNextText = markdown.replaceRange(safeStart, safeEnd, replacement)
    val rawSelection = when {
      localSelection != null -> TextRange(
        (safeStart + localSelection.start).coerceIn(0, rawNextText.length),
        (safeStart + localSelection.end).coerceIn(0, rawNextText.length),
      )
      cursorAt != null -> TextRange(cursorAt.coerceIn(0, rawNextText.length))
      else -> TextRange((safeStart + replacement.length).coerceIn(0, rawNextText.length))
    }
    val nextValue = TextFieldValue(rawNextText, rawSelection)
    if (normalizeSlice) {
      edit(nextValue)
    } else if (nextValue.text != markdown) {
      val now = System.nanoTime()
      val typing = isSingleCharacterEdit(markdown, nextValue.text) &&
        now - lastTypingAt <= TYPING_GROUP_NANOS &&
        abs(nextValue.selection.end - lastTypingCursor) <= 2
      if (!typing) pushUndo(value)
      redoStack.clear()
      canRedo = false
      value = nextValue
      lastTypingAt = now
      lastTypingCursor = nextValue.selection.end
      onChanged(nextValue.text)
    } else {
      value = nextValue
    }
  }

  fun undo() {
    val previous = undoStack.pollLast() ?: return
    redoStack.addLast(value)
    applyValue(previous)
    canUndo = undoStack.isNotEmpty()
    canRedo = true
  }

  fun redo() {
    val next = redoStack.pollLast() ?: return
    undoStack.addLast(value)
    applyValue(next)
    canUndo = true
    canRedo = redoStack.isNotEmpty()
  }

  fun bold() = format("bold")
  fun italic() = format("italic")
  fun strike() = format("strike")
  fun inlineCode() = format("code")

  fun format(kind: String) {
    val range = selectionRange()
    val edit = when (kind) {
      "bold" -> MarkdownTransforms.wrap(markdown, range.start, range.end, "**")
      "italic" -> MarkdownTransforms.wrap(markdown, range.start, range.end, "*")
      "strike" -> MarkdownTransforms.wrap(markdown, range.start, range.end, "~~")
      "code" -> MarkdownTransforms.wrap(markdown, range.start, range.end, "`")
      else -> return
    }
    apply(edit)
  }

  fun applyBlockType(type: String) {
    val range = selectionRange()
    val edit = when (type) {
      "paragraph" -> MarkdownTransforms.linePrefix(markdown, range.start, range.end, "")
      "heading1" -> MarkdownTransforms.heading(markdown, range.start, range.end, 1)
      "heading2" -> MarkdownTransforms.heading(markdown, range.start, range.end, 2)
      "heading3" -> MarkdownTransforms.heading(markdown, range.start, range.end, 3)
      "bullet" -> MarkdownTransforms.linePrefix(markdown, range.start, range.end, "- ")
      "numbered" -> MarkdownTransforms.numbered(markdown, range.start, range.end)
      "checklist" -> MarkdownTransforms.linePrefix(markdown, range.start, range.end, "- [ ] ")
      "quote" -> MarkdownTransforms.linePrefix(markdown, range.start, range.end, "> ")
      "code" -> MarkdownTransforms.codeBlock(markdown, range.start, range.end)
      else -> return
    }
    apply(edit)
  }

  fun insertLink(label: String, url: String): Boolean {
    if (!InlineMarkdown.safeLink(url)) return false
    val range = selectionRange()
    val safeLabel = label.ifBlank { "Ссылка" }.replace("[", "\\[").replace("]", "\\]")
    val target = "[$safeLabel]($url)"
    replaceRange(range.start, range.end, target, TextRange(range.start + target.length))
    return true
  }

  fun insertTable() {
    insertText(MarkdownTransforms.table(2, 2))
  }

  fun insertDivider() {
    insertText("\n\n---\n\n")
  }

  fun insertImage(uri: String) {
    insertText("\n\n![Изображение]($uri)\n\n")
  }

  fun insertText(text: String, cursorOffset: Int = text.length) {
    val range = selectionRange()
    replaceRange(range.start, range.end, text, TextRange((range.start + cursorOffset).coerceIn(0, markdown.length + text.length)))
  }

  /**
   * Inserts the Markdown formula template at the caret.  Inline math uses
   * `$  $` with the caret between the dollars; display math uses `$$ ... $$`
   * on its own lines.
   */
  fun insertFormulaTemplate(display: Boolean = false) {
    val range = selectionRange()
    if (!display && range.start != range.end) {
      val selected = markdown.substring(range.start, range.end)
      val token = "$${selected.trim()}$"
      replaceRange(range.start, range.end, token, TextRange(range.start + token.length))
      return
    }
    val template = if (display) "$$\n\n$$" else "$  $"
    val cursor = if (display) 3 else 2
    replaceRange(range.start, range.end, template, TextRange(range.start + cursor))
  }

  fun insertLatex(latex: String, display: Boolean) {
    val value = latex.trim()
    if (value.isEmpty()) return
    val range = selectionRange()
    val text = if (display) "\n\n$$\n$value\n$$\n\n" else "$" + value + "$"
    replaceRange(range.start, range.end, text, TextRange(range.start + text.length))
  }

  fun snapshot(): DocumentEditorSnapshot {
    val range = selectionRange()
    val raw = markdown.substring(range.start, range.end)
    return DocumentEditorSnapshot(
      markdown = markdown,
      range = range,
      selected = InlineMarkdown.parse(raw).text,
      rawSelected = raw,
    )
  }

  /** Applies an AI result only if the document still matches the captured snapshot. */
  fun applyAi(snapshot: DocumentEditorSnapshot, content: String): Boolean {
    if (markdown != snapshot.markdown) return false
    if (snapshot.rawSelected.isBlank()) {
      // Local media stays on the device and must survive a whole-note AI rewrite.
      val attachments = markdown.lineSequence()
        .filter { line ->
          val trimmed = line.trimStart()
          trimmed.startsWith("![") || trimmed.startsWith("[PDF]") || trimmed.startsWith("[Видео]") || trimmed.startsWith("[Файл]")
        }
        .distinct()
        .joinToString("\n")
      val rewritten = if (attachments.isBlank()) content else content.trimEnd() + "\n\n" + attachments
      replaceRange(0, markdown.length, rewritten, TextRange(rewritten.length))
      return true
    }
    if (snapshot.range.max > markdown.length) return false
    if (markdown.substring(snapshot.range.min, snapshot.range.max) != snapshot.rawSelected) return false
    replaceRange(snapshot.range.min, snapshot.range.max, content, TextRange(snapshot.range.min + content.length))
    return true
  }

  fun selectedText(): String = snapshot().selected

  private fun apply(result: TextEditResult) {
    val next = TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
    if (next.text == markdown) {
      value = next
      return
    }
    pushUndo(value)
    redoStack.clear()
    canRedo = false
    value = next
    onChanged(next.text)
  }

  private fun applyValue(next: TextFieldValue) {
    value = next
    onChanged(next.text)
  }

  private fun replaceRange(start: Int, end: Int, text: String, selection: TextRange) {
    val next = markdown.replaceRange(start, end, text)
    if (next == markdown) {
      value = value.copy(selection = selection)
      return
    }
    pushUndo(value)
    redoStack.clear()
    canRedo = false
    value = TextFieldValue(next, selection)
    lastTypingCursor = selection.end
    onChanged(next)
  }

  private fun selectionRange(): TextRange {
    val start = min(value.selection.start, value.selection.end).coerceIn(0, markdown.length)
    val end = max(value.selection.start, value.selection.end).coerceIn(0, markdown.length)
    return TextRange(start, end)
  }

  private fun pushUndo(snapshot: TextFieldValue) {
    if (undoStack.peekLast()?.text == snapshot.text) return
    undoStack.addLast(snapshot)
    while (undoStack.size > 120) undoStack.removeFirst()
    canUndo = true
  }

  private fun isSingleCharacterEdit(before: String, after: String): Boolean {
    if (abs(before.length - after.length) != 1) return false
    val shared = min(before.length, after.length)
    var prefix = 0
    while (prefix < shared && before[prefix] == after[prefix]) prefix++
    var suffix = 0
    while (suffix < shared - prefix && before[before.length - 1 - suffix] == after[after.length - 1 - suffix]) suffix++
    return prefix + suffix >= shared - 1
  }

  private companion object {
    const val TYPING_GROUP_NANOS = 900_000_000L
  }
}
