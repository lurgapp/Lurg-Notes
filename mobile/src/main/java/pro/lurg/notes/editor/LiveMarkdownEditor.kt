package pro.lurg.notes.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Unified single-mode live Markdown editor: headings, lists, emphasis, inline math,
 * GFM tables, fenced code blocks, display math, and dividers all render immediately
 * and stay directly editable in place without switching between "edit" and "read" modes.
 */
@Composable
internal fun LiveMarkdownEditor(
  noteId: String,
  controller: DocumentEditorController,
  scroll: ScrollState,
  accent: Color,
  ink: Color,
  muted: Color,
  fieldSurface: Color,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val keyboard = LocalSoftwareKeyboardController.current
  val baseClipboard = LocalClipboardManager.current
  val markdownClipboard = remember(context, baseClipboard) { MarkdownClipboardManager(context, baseClipboard) }
  val selectionColors = remember(accent) {
    TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = 0.28f))
  }
  val segments = remember(controller.markdown) { segmentizeMarkdown(controller.markdown) }
  val textTransformation = remember(accent, ink, muted, fieldSurface) {
    LurgMarkdownEditorTransformation(accent, ink, muted, fieldSurface)
  }
  var requestedFocusOffset by remember(noteId) { mutableStateOf<Int?>(null) }
  val trailingFocusRequester = remember(noteId) { FocusRequester() }

  // Auto-focus only genuinely empty new notes so opened notes with tables show full content right away.
  LaunchedEffect(noteId) {
    if (controller.markdown.isEmpty()) {
      delay(120)
      runCatching { trailingFocusRequester.requestFocus() }
      keyboard?.show()
    }
  }

  fun deleteSegment(segment: EditorSegment) {
    val md = controller.markdown
    var start = segment.start
    var end = segment.end
    while (end < md.length && md[end] == '\n' && end - segment.end < 2) end++
    if (end == md.length) {
      while (start > 0 && md[start - 1] == '\n' && segment.start - start < 2) start--
    }
    controller.replaceSegment(start, end, "", cursorAt = start.coerceAtLeast(0))
  }

  CompositionLocalProvider(
    LocalTextSelectionColors provides selectionColors,
    LocalClipboardManager provides markdownClipboard,
  ) {
    Column(
      modifier
        .fillMaxSize()
        .verticalScroll(scroll)
        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 180.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val lastIndex = segments.lastIndex
      val documentIsEmpty = controller.markdown.isEmpty()

      segments.forEachIndexed { index, segment ->
        val stableSlotKey = "$noteId:${segment::class.simpleName}:$index"
        key(stableSlotKey) {
          when (segment) {
            is EditorSegment.Text -> {
              val isLastSegment = index == lastIndex
              val isDetachedEmptyTail = isLastSegment && segment.raw.isEmpty() && index > 0
              val localRequester = remember { FocusRequester() }
              val requester = if (isLastSegment) trailingFocusRequester else localRequester
              LiveTextSegmentField(
                segmentKey = stableSlotKey,
                raw = segment.raw,
                absoluteStart = segment.start,
                placeholder = if (documentIsEmpty && index == 0) "Начните писать..." else null,
                accent = accent,
                ink = ink,
                muted = muted,
                transformation = textTransformation,
                focusRequester = requester,
                autoFocusRequest = requestedFocusOffset?.takeIf { it in segment.start..segment.end },
                onAutoFocusConsumed = { requestedFocusOffset = null },
                onSelectionChanged = { localRange ->
                  val absStart = (segment.start + localRange.start).coerceIn(0, controller.markdown.length)
                  val absEnd = (segment.start + localRange.end).coerceIn(0, controller.markdown.length)
                  controller.selectAbsolute(TextRange(absStart, absEnd))
                },
                onReplace = { nextRaw, localSelection ->
                  val md = controller.markdown
                  val prefix = if (isDetachedEmptyTail && nextRaw.isNotEmpty() && !md.endsWith("\n\n")) {
                    if (md.endsWith("\n")) "\n" else "\n\n"
                  } else ""
                  val replacement = prefix + nextRaw
                  val absCursor = (segment.start + prefix.length + localSelection.end).coerceIn(0, md.length + replacement.length)
                  controller.replaceSegment(
                    segment.start,
                    segment.end,
                    replacement,
                    cursorAt = absCursor,
                    normalizeSlice = true,
                    localSelection = TextRange(prefix.length + localSelection.start, prefix.length + localSelection.end),
                  )
                },
              )
            }

            is EditorSegment.Table -> {
              LiveTableWidget(
                markdown = segment.raw,
                accent = accent,
                ink = ink,
                muted = muted,
                surface = fieldSurface,
                onReplace = { nextTable ->
                  controller.replaceSegment(segment.start, segment.end, nextTable)
                },
                onDelete = { deleteSegment(segment) },
              )
            }

            is EditorSegment.CodeBlock -> {
              LiveCodeBlockCard(
                language = segment.language,
                code = segment.code,
                accent = accent,
                ink = ink,
                muted = muted,
                onReplace = { nextFence ->
                  controller.replaceSegment(segment.start, segment.end, nextFence)
                },
                onDelete = { deleteSegment(segment) },
              )
            }

            is EditorSegment.DisplayMath -> {
              LiveDisplayMathCard(
                latex = segment.latex,
                accent = accent,
                ink = ink,
                muted = muted,
                surface = fieldSurface,
                onReplace = { nextMath ->
                  controller.replaceSegment(segment.start, segment.end, nextMath)
                },
                onDelete = { deleteSegment(segment) },
              )
            }

            is EditorSegment.Divider -> {
              LiveDividerLine(
                muted = muted,
                accent = accent,
                onDelete = { deleteSegment(segment) },
              )
            }
          }
        }
      }

      // Always leave a tappable area beneath the last block so the user can keep writing.
      Box(
        Modifier
          .fillMaxWidth()
          .heightIn(min = 120.dp)
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) {
            requestedFocusOffset = controller.markdown.length
            runCatching { trailingFocusRequester.requestFocus() }
            keyboard?.show()
          }
      )
    }
  }
}

@Composable
private fun LiveTextSegmentField(
  segmentKey: String,
  raw: String,
  absoluteStart: Int,
  placeholder: String?,
  accent: Color,
  ink: Color,
  muted: Color,
  transformation: LurgMarkdownEditorTransformation,
  focusRequester: FocusRequester,
  autoFocusRequest: Int?,
  onAutoFocusConsumed: () -> Unit,
  onSelectionChanged: (TextRange) -> Unit,
  onReplace: (String, TextRange) -> Unit,
) {
  var field by remember(segmentKey) { mutableStateOf(TextFieldValue(raw, TextRange(raw.length))) }
  var lastCommitted by remember(segmentKey) { mutableStateOf(raw) }
  var focused by remember(segmentKey) { mutableStateOf(false) }

  LaunchedEffect(raw) {
    if (raw != lastCommitted) {
      field = field.copy(
        text = raw,
        selection = TextRange(field.selection.start.coerceIn(0, raw.length), field.selection.end.coerceIn(0, raw.length)),
        composition = null,
      )
      lastCommitted = raw
    }
  }

  LaunchedEffect(autoFocusRequest) {
    if (autoFocusRequest != null) {
      val local = (autoFocusRequest - absoluteStart).coerceIn(0, field.text.length)
      field = field.copy(selection = TextRange(local))
      delay(24)
      runCatching { focusRequester.requestFocus() }
      onAutoFocusConsumed()
    }
  }

  BasicTextField(
    value = field,
    onValueChange = { next ->
      val textChanged = next.text != lastCommitted
      val normalized = if (textChanged) {
        MarkdownClipboardManager.normalizeInsertedSlice(lastCommitted, next)
      } else next
      field = normalized
      if (textChanged) {
        lastCommitted = normalized.text
        onReplace(normalized.text, normalized.selection)
      } else if (focused) {
        onSelectionChanged(normalized.selection)
      }
    },
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 28.dp)
      .focusRequester(focusRequester)
      .onFocusChanged { state ->
        focused = state.isFocused
        if (state.isFocused) onSelectionChanged(field.selection)
      }
      .semantics { contentDescription = "Текст заметки" },
    textStyle = TextStyle(
      color = ink,
      fontSize = 18.sp,
      lineHeight = 32.sp,
      fontFamily = FontFamily.Default,
    ),
    cursorBrush = SolidColor(accent),
    visualTransformation = transformation,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default, keyboardType = KeyboardType.Text),
    decorationBox = { inner ->
      if (placeholder != null && field.text.isEmpty()) {
        Text(placeholder, color = muted.copy(alpha = 0.55f), fontSize = 18.sp)
      }
      inner()
    },
  )
}
