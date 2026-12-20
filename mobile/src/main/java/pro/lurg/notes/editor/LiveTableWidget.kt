package pro.lurg.notes.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Renders a GFM table live inside the single continuous editor and supports instant
 * in-place editing of every cell, adding/removing rows or columns, and optional raw Markdown mode.
 */
@Composable
fun LiveTableWidget(
  markdown: String,
  accent: Color,
  ink: Color,
  muted: Color,
  surface: Color,
  onReplace: (String) -> Unit,
  onDelete: () -> Unit,
  onAnyCellFocused: () -> Unit = {},
) {
  val table = remember(markdown) { MarkdownTables.parse(markdown) }
  var editingCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
  var rawMode by remember { mutableStateOf(false) }
  var toolbarVisible by remember { mutableStateOf(false) }
  val borderColor = muted.copy(alpha = 0.28f)
  val headerBg = Color(0xFF202A34)
  val zebraBg = Color(0xFF141A20)

  if (table == null || rawMode) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      var rawValue by remember(rawMode) { mutableStateOf(TextFieldValue(markdown, TextRange(markdown.length))) }
      var lastRawCommitted by remember(rawMode) { mutableStateOf(markdown) }
      LaunchedEffect(markdown) {
        if (markdown != lastRawCommitted) {
          rawValue = TextFieldValue(markdown, TextRange(rawValue.selection.end.coerceIn(0, markdown.length)))
          lastRawCommitted = markdown
        }
      }
      val requester = remember { FocusRequester() }
      LaunchedEffect(rawMode) {
        if (rawMode) {
          delay(40)
          requester.requestFocus()
        }
      }
      BasicTextField(
        value = rawValue,
        onValueChange = { next ->
          rawValue = next
          if (next.text != lastRawCommitted) {
            lastRawCommitted = next.text
            onReplace(next.text)
          }
        },
        textStyle = TextStyle(color = ink, fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(accent),
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(10.dp))
          .background(surface)
          .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
          .padding(12.dp)
          .focusRequester(requester)
          .onFocusChanged { if (it.isFocused) { toolbarVisible = true; onAnyCellFocused() } },
      )
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        TableChip("Готово", accent, ink, surface, highlighted = true) {
          rawMode = false
          editingCell = null
        }
        TableChip("Удалить", accent, muted, surface) { onDelete() }
      }
    }
    return
  }

  val screenWidthDp = (LocalConfiguration.current.screenWidthDp - 44).coerceAtLeast(280).toFloat()
  val colWidths = remember(markdown, screenWidthDp) { tableColumnWidthsDp(table, screenWidthDp) }
  val allRows = remember(table) { listOf(table.headers) + table.rows }

  fun textAlign(col: Int): TextAlign = when (table.alignments.getOrNull(col) ?: TableAlignment.NONE) {
    TableAlignment.CENTER -> TextAlign.Center
    TableAlignment.RIGHT -> TextAlign.End
    TableAlignment.LEFT, TableAlignment.NONE -> TextAlign.Start
  }

  fun commitCell(rowIndex: Int, colIndex: Int, editedText: String) {
    val updated = allRows.mapIndexed { r, row ->
      if (r != rowIndex) row
      else row.mapIndexed { c, cell ->
        if (c == colIndex) editedText.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "<br>")
        else cell
      }
    }
    val nextMarkdown = serializeTablePreservingBackslashes(updated, table.alignments)
    if (nextMarkdown != markdown) onReplace(nextMarkdown)
  }

  fun addRow() {
    val cols = table.columnCount.coerceAtLeast(1)
    val updated = allRows + listOf(List(cols) { "" })
    onReplace(serializeTablePreservingBackslashes(updated, table.alignments))
    editingCell = updated.lastIndex to 0
    toolbarVisible = true
  }

  fun addColumn() {
    val updated = allRows.mapIndexed { r, row ->
      row + if (r == 0) "Колонка ${row.size + 1}" else ""
    }
    val nextAlignments = table.alignments + TableAlignment.NONE
    onReplace(serializeTablePreservingBackslashes(updated, nextAlignments))
    editingCell = 0 to (updated.first().lastIndex)
    toolbarVisible = true
  }

  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Column(
      Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .clip(RoundedCornerShape(10.dp))
        .border(1.dp, if (toolbarVisible) accent.copy(alpha = 0.55f) else borderColor, RoundedCornerShape(10.dp))
    ) {
      allRows.forEachIndexed { rowIndex, row ->
        val isHeader = rowIndex == 0
        val rowBg = when {
          isHeader -> headerBg
          rowIndex % 2 == 0 -> zebraBg
          else -> Color.Transparent
        }
        Row(Modifier.height(IntrinsicSize.Min).background(rowBg)) {
          row.forEachIndexed { colIndex, cell ->
            val width = colWidths.getOrElse(colIndex) { 140f }.dp
            val isEditing = editingCell == (rowIndex to colIndex)
            val cellStyle = TextStyle(
              color = ink,
              fontSize = if (isHeader) 15.sp else 14.sp,
              lineHeight = if (isHeader) 21.sp else 20.sp,
              fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
              textAlign = textAlign(colIndex),
            )
            Box(
              Modifier
                .width(width)
                .fillMaxHeight()
                .border(0.5.dp, borderColor)
                .clickable {
                  toolbarVisible = true
                  editingCell = rowIndex to colIndex
                  onAnyCellFocused()
                }
                .padding(horizontal = 10.dp, vertical = if (isHeader) 9.dp else 8.dp)
            ) {
              if (isEditing) {
                EditableTableCell(
                  cellKey = rowIndex to colIndex,
                  initialCell = cell,
                  style = cellStyle,
                  accent = accent,
                  onCommit = { updated -> commitCell(rowIndex, colIndex, updated) },
                  onBlur = { if (editingCell == (rowIndex to colIndex)) editingCell = null },
                )
              } else {
                InlineMarkdownText(
                  cell.ifBlank { " " },
                  Modifier.fillMaxWidth(),
                  cellStyle,
                  onNonLinkClick = {
                    toolbarVisible = true
                    editingCell = rowIndex to colIndex
                    onAnyCellFocused()
                  },
                )
              }
            }
          }
        }
      }
    }
    if (toolbarVisible) {
      Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TableChip("+ строка", accent, ink, surface) { addRow() }
        TableChip("+ колонка", accent, ink, surface) { addColumn() }
        TableChip("Markdown", accent, muted, surface) { rawMode = true; editingCell = null }
        TableChip("Скрыть", accent, muted, surface) { toolbarVisible = false; editingCell = null }
        TableChip("Удалить", accent, Color(0xFFFF8CA3), surface) { onDelete() }
      }
    }
  }
}

@Composable
private fun EditableTableCell(
  cellKey: Pair<Int, Int>,
  initialCell: String,
  style: TextStyle,
  accent: Color,
  onCommit: (String) -> Unit,
  onBlur: () -> Unit,
) {
  val editableInitial = remember(initialCell) { InlineMarkdown.replaceLineBreakTagsOutsideCode(initialCell) }
  var field by remember(cellKey) {
    mutableStateOf(TextFieldValue(editableInitial, TextRange(editableInitial.length)))
  }
  var lastCommitted by remember(cellKey) { mutableStateOf(editableInitial) }
  LaunchedEffect(editableInitial) {
    if (editableInitial != lastCommitted) {
      field = TextFieldValue(editableInitial, TextRange(field.selection.end.coerceIn(0, editableInitial.length)))
      lastCommitted = editableInitial
    }
  }
  val requester = remember(cellKey) { FocusRequester() }
  var hadFocus by remember(cellKey) { mutableStateOf(false) }

  LaunchedEffect(cellKey) {
    delay(24)
    runCatching { requester.requestFocus() }
  }

  BasicTextField(
    value = field,
    onValueChange = { next ->
      field = next
      if (next.text != lastCommitted) {
        lastCommitted = next.text
        onCommit(next.text)
      }
    },
    textStyle = style,
    cursorBrush = SolidColor(accent),
    modifier = Modifier
      .fillMaxWidth()
      .focusRequester(requester)
      .onFocusChanged { state ->
        if (state.isFocused) hadFocus = true
        else if (hadFocus) onBlur()
      },
  )
}

@Composable
private fun TableChip(
  label: String,
  accent: Color,
  ink: Color,
  surface: Color,
  highlighted: Boolean = false,
  onClick: () -> Unit,
) {
  Text(
    text = label,
    color = if (highlighted) accent else ink,
    fontSize = 12.sp,
    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
    modifier = Modifier
      .clip(RoundedCornerShape(8.dp))
      .background(if (highlighted) accent.copy(alpha = 0.16f) else surface)
      .border(0.5.dp, if (highlighted) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp),
  )
}

private fun serializeTablePreservingBackslashes(rows: List<List<String>>, alignments: List<TableAlignment>): String {
  val columns = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
  val normalized = rows.ifEmpty { listOf(List(columns) { "" }) }.map { it + List(columns - it.size) { "" } }
  fun escapeCell(value: String): String {
    val clean = value.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "<br>")
    val out = StringBuilder(clean.length)
    var i = 0
    while (i < clean.length) {
      if (clean[i] == '\\' && i + 1 < clean.length && clean[i + 1] == '|') {
        out.append("\\|"); i += 2
      } else if (clean[i] == '|') {
        out.append("\\|"); i++
      } else {
        out.append(clean[i]); i++
      }
    }
    return out.toString()
  }
  fun line(cells: List<String>) = "| ${cells.joinToString(" | ", transform = ::escapeCell)} |"
  fun sep(index: Int) = when (alignments.getOrNull(index) ?: TableAlignment.NONE) {
    TableAlignment.LEFT -> ":---"
    TableAlignment.CENTER -> ":---:"
    TableAlignment.RIGHT -> "---:"
    TableAlignment.NONE -> "---"
  }
  return buildList {
    add(line(normalized.first()))
    add("| ${List(columns, ::sep).joinToString(" | ")} |")
    normalized.drop(1).forEach { add(line(it)) }
  }.joinToString("\n")
}
