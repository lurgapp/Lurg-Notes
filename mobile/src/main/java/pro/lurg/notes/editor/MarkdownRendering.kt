package pro.lurg.notes.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import pro.lurg.notes.data.MarkdownBlockParser
import pro.lurg.notes.data.normalizeMathDelimiters

private val Ink = Color(0xFFF5F6F8)
private val Link = Color(0xFF67B9FA)
private val Muted = Color(0xFF9099A7)

fun InlineDocument.annotated(): AnnotatedString = AnnotatedString.Builder(text).apply {
  runs.forEach { run ->
    val style = when (run.kind) {
      "bold" -> SpanStyle(fontWeight = FontWeight.Bold)
      "italic" -> SpanStyle(fontStyle = FontStyle.Italic)
      "boldItalic" -> SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
      "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
      "code" -> SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0xFF26313D), color = Color(0xFFD5E7F6))
      "link" -> SpanStyle(color = Link, textDecoration = TextDecoration.Underline)
      "sub" -> SpanStyle(fontSize = 0.64.em, baselineShift = BaselineShift(-0.24f))
      "sup" -> SpanStyle(fontSize = 0.64.em, baselineShift = BaselineShift(0.40f))
      else -> SpanStyle()
    }
    addStyle(style, run.start, run.end)
    if (run.kind == "link") addStringAnnotation("URL", run.target.orEmpty(), run.start, run.end)
  }
}.toAnnotatedString()

class InlineMarkdownTransformation : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText {
    val parsed = InlineMarkdown.parse(text.text)
    return TransformedText(parsed.annotated(), object : OffsetMapping {
      override fun originalToTransformed(offset: Int) = parsed.originalToVisible(offset)
      override fun transformedToOriginal(offset: Int) = parsed.visibleToOriginal(offset)
    })
  }
}

@Composable
fun InlineMarkdownText(
  source: String,
  modifier: Modifier = Modifier,
  style: TextStyle = TextStyle(color = Ink, fontSize = 17.sp),
  onNonLinkClick: (() -> Unit)? = null,
) {
  val parsed = remember(source) { InlineMarkdown.parse(source).annotated() }
  val uri = LocalUriHandler.current
  val hasLinks = remember(parsed) { parsed.getStringAnnotations("URL", 0, parsed.length).isNotEmpty() }
  if (!hasLinks && onNonLinkClick != null) {
    Text(parsed, modifier = modifier, style = style)
  } else {
    ClickableText(parsed, modifier = modifier, style = style, onClick = { offset ->
      val url = parsed.getStringAnnotations("URL", offset, offset).firstOrNull()?.item
      if (url != null) runCatching { uri.openUri(url) } else onNonLinkClick?.invoke()
    })
  }
}

/** Read-only preview also used for AI results; code is literal and never fetches remote images. */
@Composable
fun MarkdownDocumentPreview(source: String, modifier: Modifier = Modifier) {
  val blocks = remember(source) { previewBlocks(source) }
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    blocks.forEach { block ->
      when (block.kind) {
        "space" -> Spacer(Modifier.height(4.dp))
        "code" -> {
          val highlighted = remember(block.text, block.meta) { CodeSyntaxHighlighter.highlight(block.text, block.meta, Ink) }
          Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF161B22)).border(1.dp, Color(0xFF30363D), RoundedCornerShape(12.dp))) {
            if (block.meta.isNotBlank()) {
              Text(block.meta, color = Muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().background(Color(0xFF21262D)).padding(horizontal = 12.dp, vertical = 5.dp))
            }
            Text(highlighted, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace,
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp))
          }
        }
        "divider" -> Box(Modifier.fillMaxWidth().height(1.dp).background(Muted.copy(alpha = .35f)))
        "quote" -> Row(Modifier.height(IntrinsicSize.Min)) {
          Box(Modifier.width(3.dp).fillMaxHeight().background(Link))
          InlineMarkdownText(block.text, Modifier.padding(start = 12.dp), TextStyle(color = Muted, fontSize = 17.sp, lineHeight = 25.sp))
        }
        "h1", "h2", "h3" -> InlineMarkdownText(block.text, style = TextStyle(color = Ink, fontSize = when (block.kind) { "h1" -> 28.sp; "h2" -> 23.sp; else -> 20.sp }, fontWeight = FontWeight.Bold))
        "math" -> MathFormula(
          parseMath(block.text),
          style = TextStyle(color = Ink, fontSize = 18.sp, lineHeight = 28.sp),
          modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        "checklist" -> Row(Modifier.fillMaxWidth().padding(start = (block.depth * 18).dp)) {
          Text(if (block.checked) "☑" else "☐", color = if (block.checked) Link else Muted, fontSize = 17.sp, modifier = Modifier.padding(end = 8.dp))
          InlineMarkdownText(
            block.text,
            style = TextStyle(
              color = if (block.checked) Muted else Ink,
              fontSize = 17.sp,
              lineHeight = 25.sp,
              textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
            ),
          )
        }
        "bullet" -> {
          val marker = when (block.depth % 3) { 0 -> "•"; 1 -> "◦"; else -> "▪" }
          Row(Modifier.fillMaxWidth().padding(start = (block.depth * 18).dp)) {
            Text(marker, color = Link, fontSize = 17.sp, modifier = Modifier.padding(end = 8.dp))
            InlineMarkdownText(block.text, style = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 25.sp))
          }
        }
        "numbered" -> Row(Modifier.fillMaxWidth().padding(start = (block.depth * 18).dp)) {
          Text(block.meta, color = Muted, fontSize = 17.sp, modifier = Modifier.padding(end = 8.dp))
          InlineMarkdownText(block.text, style = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 25.sp))
        }
        "table" -> MarkdownPreviewTable(block.text)
        "image" -> {
          if (block.text.startsWith("content://") || block.text.startsWith("file://")) {
            AsyncImage(
              model = block.text,
              contentDescription = "Изображение в заметке",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
            )
          } else Text("Изображение", color = Muted, fontSize = 15.sp)
        }
        "file" -> Text("Приложенный файл", color = Link, fontSize = 15.sp)
        else -> InlineMarkdownText(block.text, style = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 25.sp))
      }
    }
  }
}

@Composable
private fun MarkdownPreviewTable(markdown: String) {
  val table = remember(markdown) { MarkdownTables.parse(markdown) } ?: return
  val borderColor = Muted.copy(alpha = 0.25f)
  val colWidths = remember(markdown) { tableColumnWidthsDp(table, 340f) }
  fun textAlign(col: Int): TextAlign = when (table.alignments.getOrNull(col) ?: TableAlignment.NONE) {
    TableAlignment.CENTER -> TextAlign.Center
    TableAlignment.RIGHT -> TextAlign.End
    TableAlignment.LEFT, TableAlignment.NONE -> TextAlign.Start
  }
  Column(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
      .clip(RoundedCornerShape(10.dp)).border(1.dp, borderColor, RoundedCornerShape(10.dp))
  ) {
    Row(Modifier.height(IntrinsicSize.Min).background(Color(0xFF202A34))) {
      table.headers.forEachIndexed { col, cell ->
        Box(Modifier.width(colWidths.getOrElse(col) { 140f }.dp).fillMaxHeight().border(0.5.dp, borderColor).padding(horizontal = 10.dp, vertical = 9.dp)) {
          InlineMarkdownText(
            cell,
            Modifier.fillMaxWidth(),
            TextStyle(color = Ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = textAlign(col)),
          )
        }
      }
    }
    table.rows.forEachIndexed { rowIndex, row ->
      Row(Modifier.height(IntrinsicSize.Min).background(if (rowIndex % 2 == 1) Color(0xFF141A20) else Color.Transparent)) {
        row.forEachIndexed { col, cell ->
          Box(Modifier.width(colWidths.getOrElse(col) { 140f }.dp).fillMaxHeight().border(0.5.dp, borderColor).padding(horizontal = 10.dp, vertical = 8.dp)) {
            InlineMarkdownText(
              cell,
              Modifier.fillMaxWidth(),
              TextStyle(color = Ink, fontSize = 14.sp, lineHeight = 20.sp, textAlign = textAlign(col)),
            )
          }
        }
      }
    }
  }
}

data class PreviewBlock(
  val kind: String,
  val text: String,
  val meta: String = "",
  val depth: Int = 0,
  val checked: Boolean = false,
)

fun previewBlocks(source: String): List<PreviewBlock> {
  val lines = normalizeMathDelimiters(source).replace("\r\n", "\n").replace('\r', '\n').lines()
  val blocks = mutableListOf<PreviewBlock>()
  var index = 0
  val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
  val checklistRegex = Regex("""^[-*+]\s+\[([ xX]?)\]\s*(.*)$""")
  val unicodeChecklistRegex = Regex("""^([☐☑])\s*(.*)$""")
  val bulletRegex = Regex("""^[-*+•]\s+(.*)$""")
  val numberedRegex = Regex("""^(\d+[.)])\s+(.*)$""")
  val dividerRegex = Regex("""^([-*_])(?:\s*\1){2,}\s*$""")
  while (index < lines.size) {
    val rawLine = lines[index]
    val line = rawLine.trim()
    val leadingCols = rawLine.takeWhile { it == ' ' || it == '\t' }.fold(0) { acc, c -> acc + if (c == '\t') 4 else 1 }
    val depth = (leadingCols / 2).coerceIn(0, 6)
    when {
      line.startsWith("$$") -> {
        val content = StringBuilder(line.removePrefix("$$"))
        if (line.removePrefix("$$").contains("$$")) {
          blocks += PreviewBlock("math", content.toString().substringBefore("$$").trim())
        } else {
          var cursor = index + 1
          while (cursor < lines.size) {
            val closing = lines[cursor].indexOf("$$")
            if (closing >= 0) {
              content.append('\n').append(lines[cursor].substring(0, closing))
              break
            }
            content.append('\n').append(lines[cursor])
            cursor++
          }
          blocks += PreviewBlock("math", content.toString().trim())
          index = cursor
        }
      }
      line.startsWith("```") || line.startsWith("~~~") -> {
        val fenceChar = line.first()
        val fenceLen = line.takeWhile { it == fenceChar }.length
        val fence = fenceChar.toString().repeat(fenceLen)
        val lang = line.drop(fenceLen).trim().substringBefore(' ')
        val code = mutableListOf<String>(); index++
        while (index < lines.size && !lines[index].trim().startsWith(fence)) code += lines[index++]
        blocks += PreviewBlock("code", code.joinToString("\n"), meta = lang)
      }
      // Always parse GFM tables before divider/hr rules.
      MarkdownBlockParser.isTableStart(lines, index) -> {
        val rows = mutableListOf<String>()
        while (index < lines.size && lines[index].trim().isNotBlank() && '|' in lines[index]) rows += lines[index++].trim()
        blocks += PreviewBlock("table", rows.joinToString("\n")); index--
      }
      line.isBlank() -> blocks += PreviewBlock("space", "")
      dividerRegex.matches(line) -> blocks += PreviewBlock("divider", "")
      headingRegex.matchEntire(line) != null -> {
        val match = headingRegex.matchEntire(line)!!
        val level = match.groupValues[1].length.coerceIn(1, 3)
        blocks += PreviewBlock("h$level", match.groupValues[2].replace(Regex("""\s+#+\s*$"""), ""))
      }
      line == ">" || line.startsWith("> ") -> {
        val quoteLines = mutableListOf<String>()
        while (index < lines.size && (lines[index].trim() == ">" || lines[index].trim().startsWith("> "))) {
          val q = lines[index].trim()
          quoteLines += if (q.startsWith("> ")) q.drop(2) else q.drop(1)
          index++
        }
        blocks += PreviewBlock("quote", quoteLines.joinToString("\n"))
        index--
      }
      checklistRegex.matchEntire(line) != null -> {
        val match = checklistRegex.matchEntire(line)!!
        blocks += PreviewBlock("checklist", match.groupValues[2], depth = depth, checked = match.groupValues[1].equals("x", true))
      }
      unicodeChecklistRegex.matchEntire(line) != null -> {
        val match = unicodeChecklistRegex.matchEntire(line)!!
        blocks += PreviewBlock("checklist", match.groupValues[2], depth = depth, checked = match.groupValues[1] == "☑")
      }
      bulletRegex.matchEntire(line) != null -> {
        val match = bulletRegex.matchEntire(line)!!
        blocks += PreviewBlock("bullet", match.groupValues[1], depth = depth)
      }
      numberedRegex.matchEntire(line) != null -> {
        val match = numberedRegex.matchEntire(line)!!
        blocks += PreviewBlock("numbered", match.groupValues[2], meta = match.groupValues[1], depth = depth)
      }
      line.startsWith("![") && line.contains("](") -> blocks += PreviewBlock("image", line.substringAfter("](").substringBeforeLast(")"))
      line.startsWith("[PDF]") || line.startsWith("[Видео]") || line.startsWith("[Файл]") ->
        blocks += PreviewBlock("file", line.substringAfterLast("](").substringBeforeLast(")"))
      else -> blocks += PreviewBlock("text", lines[index])
    }
    index++
  }
  return blocks
}
