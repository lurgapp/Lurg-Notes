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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Syntax-highlighted fenced code block card rendered live inside the single editor.
 * Tap anywhere inside to edit directly in place.
 */
@Composable
fun LiveCodeBlockCard(
  language: String,
  code: String,
  accent: Color,
  ink: Color,
  muted: Color,
  onReplace: (String) -> Unit,
  onDelete: () -> Unit,
  onFocused: () -> Unit = {},
) {
  var editing by remember { mutableStateOf(false) }
  var field by remember { mutableStateOf(TextFieldValue(code, TextRange(code.length))) }
  var lastCommitted by remember { mutableStateOf(code) }
  LaunchedEffect(code) {
    if (code != lastCommitted) {
      field = TextFieldValue(code, TextRange(field.selection.end.coerceIn(0, code.length)))
      lastCommitted = code
    }
  }
  val requester = remember { FocusRequester() }
  var hadFocus by remember { mutableStateOf(false) }

  LaunchedEffect(editing) {
    if (editing) {
      delay(24)
      runCatching { requester.requestFocus() }
    }
  }

  Column(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .background(Color(0xFF161B22))
      .border(1.dp, if (editing) accent.copy(alpha = 0.5f) else Color(0xFF30363D), RoundedCornerShape(12.dp))
      .clickable { if (!editing) { editing = true; onFocused() } }
  ) {
    Row(
      Modifier.fillMaxWidth().background(Color(0xFF21262D)).padding(horizontal = 12.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = language.ifBlank { "code" },
        color = muted,
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.weight(1f),
      )
      if (editing) {
        Text(
          text = "Удалить",
          color = Color(0xFFFF8CA3),
          fontSize = 11.sp,
          modifier = Modifier.clickable(onClick = onDelete).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
          text = "Готово",
          color = accent,
          fontSize = 11.sp,
          modifier = Modifier.clickable { editing = false }.padding(start = 6.dp, top = 2.dp, bottom = 2.dp),
        )
      }
    }
    if (editing) {
      BasicTextField(
        value = field,
        onValueChange = { next ->
          field = next
          if (next.text != lastCommitted) {
            lastCommitted = next.text
            val fence = if (next.text.contains("```")) "~~~~" else "```"
            val header = if (language.isBlank()) fence else "$fence$language"
            onReplace("$header\n${next.text}\n$fence")
          }
        },
        textStyle = TextStyle(color = ink, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(accent),
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(14.dp)
          .focusRequester(requester)
          .onFocusChanged { state ->
            if (state.isFocused) { hadFocus = true; onFocused() }
            else if (hadFocus) { editing = false; hadFocus = false }
          },
      )
    } else {
      val highlighted = remember(code, language, ink) { CodeSyntaxHighlighter.highlight(code, language, ink) }
      Text(
        text = highlighted,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),
      )
    }
  }
}

/**
 * Display math (`$$ ... $$`) rendered natively as a formula card; tap to edit LaTeX in place.
 */
@Composable
fun LiveDisplayMathCard(
  latex: String,
  accent: Color,
  ink: Color,
  muted: Color,
  surface: Color,
  onReplace: (String) -> Unit,
  onDelete: () -> Unit,
  onFocused: () -> Unit = {},
) {
  var editing by remember { mutableStateOf(false) }
  var field by remember { mutableStateOf(TextFieldValue(latex, TextRange(latex.length))) }
  var lastCommitted by remember { mutableStateOf(latex) }
  LaunchedEffect(latex) {
    if (latex != lastCommitted) {
      field = TextFieldValue(latex, TextRange(field.selection.end.coerceIn(0, latex.length)))
      lastCommitted = latex
    }
  }
  val requester = remember { FocusRequester() }
  var hadFocus by remember { mutableStateOf(false) }

  LaunchedEffect(editing) {
    if (editing) {
      delay(24)
      runCatching { requester.requestFocus() }
    }
  }

  Column(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .background(surface)
      .border(1.dp, if (editing) accent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
      .clickable { if (!editing) { editing = true; onFocused() } }
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    val parsed = remember(latex) { parseMath(latex) }
    MathFormula(
      parsed,
      style = TextStyle(color = ink, fontSize = 18.sp, lineHeight = 28.sp),
      modifier = Modifier.fillMaxWidth(),
    )
    if (editing) {
      BasicTextField(
        value = field,
        onValueChange = { next ->
          field = next
          if (next.text != lastCommitted) {
            lastCommitted = next.text
            onReplace("$$\n${next.text.trim()}\n$$")
          }
        },
        textStyle = TextStyle(color = ink, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(accent),
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(Color(0xFF14181D))
          .padding(10.dp)
          .focusRequester(requester)
          .onFocusChanged { state ->
            if (state.isFocused) { hadFocus = true; onFocused() }
            else if (hadFocus) { editing = false; hadFocus = false }
          },
      )
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Готово", color = accent, fontSize = 12.sp, modifier = Modifier.clickable { editing = false })
        Text("Удалить", color = Color(0xFFFF8CA3), fontSize = 12.sp, modifier = Modifier.clickable(onClick = onDelete))
      }
    } else {
      Text("Σ · нажмите для правки", color = muted.copy(alpha = 0.65f), fontSize = 11.sp)
    }
  }
}

@Composable
fun LiveDividerLine(
  muted: Color,
  accent: Color,
  onDelete: () -> Unit,
) {
  var selected by remember { mutableStateOf(false) }
  Row(
    Modifier
      .fillMaxWidth()
      .clickable { selected = !selected }
      .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      Modifier
        .weight(1f)
        .height(if (selected) 2.dp else 1.dp)
        .background(if (selected) accent.copy(alpha = 0.7f) else muted.copy(alpha = 0.35f))
    )
    if (selected) {
      Text(
        "Удалить",
        color = Color(0xFFFF8CA3),
        fontSize = 11.sp,
        modifier = Modifier.clickable(onClick = onDelete).padding(start = 10.dp),
      )
    }
  }
}
