package pro.lurg.notes.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSegmentsTest {
  @Test fun `empty document produces single empty text segment`() {
    val segments = segmentizeMarkdown("")
    assertEquals(1, segments.size)
    assertTrue(segments.single() is EditorSegment.Text)
    assertEquals("", segments.single().raw)
  }

  @Test fun `splits russian document with headings tables divider and code block with exact offsets`() {
    val md = """
      # Шпаргалка

      Текст перед таблицей.

      | Орган власти | Статус | Функции |
      | :--- | :--- | :--- |
      | **Президент РФ** | Глава государства | • Пункт 1.<br>• Пункт 2. |

      ---

      ```text
      ПРЕЗИДЕНТ = политика
      ```
    """.trimIndent()
    val segments = segmentizeMarkdown(md)
    assertEquals(
      listOf("Text", "Table", "Divider", "CodeBlock", "Text"),
      segments.map { it::class.simpleName },
    )
    segments.dropLast(1).forEach { seg ->
      assertEquals(seg.raw, md.substring(seg.start, seg.end))
    }
    val table = segments[1] as EditorSegment.Table
    val parsed = MarkdownTables.parse(table.raw)!!
    assertEquals(listOf("Орган власти", "Статус", "Функции"), parsed.headers)

    val code = segments[3] as EditorSegment.CodeBlock
    assertEquals("text", code.language)
    assertEquals("ПРЕЗИДЕНТ = политика", code.code)

    // Always provides trailing editable text slot after non-text block.
    val tail = segments.last() as EditorSegment.Text
    assertEquals("", tail.raw)
    assertEquals(md.length, tail.start)
  }

  @Test fun `adaptive table widths give more space to long prose column`() {
    val md = """
      | Орган | Статус | Основные функции и полномочия |
      | :--- | :--- | :--- |
      | Президент РФ | Глава государства | Очень длинное описание всех полномочий президента для теста |
    """.trimIndent()
    val parsed = MarkdownTables.parse(md)!!
    val widths = tableColumnWidthsDp(parsed, 360f)
    assertEquals(3, widths.size)
    assertTrue("Long prose column should be wider than short label column: $widths", widths[2] > widths[0])
    assertTrue("No column should collapse below 96dp: $widths", widths.all { it >= 96f })
  }

  @Test fun `display math splits cleanly and unclosed table stays in text`() {
    val md = "Вступление\n\n$$\nE = mc^2\n$$\n\n| A | B |"
    val segments = segmentizeMarkdown(md)
    assertEquals(listOf("Text", "DisplayMath", "Text"), segments.map { it::class.simpleName })
    assertEquals("E = mc^2", (segments[1] as EditorSegment.DisplayMath).latex)
    assertEquals("| A | B |", (segments[2] as EditorSegment.Text).raw)
  }

  @Test fun `controller replaceSegment updates slice and supports undo`() {
    val original = "До\n\n| A | B |\n| --- | --- |\n| 1 | 2 |\n\nПосле"
    var latest = original
    val controller = DocumentEditorController(original) { latest = it }
    val table = segmentizeMarkdown(original).filterIsInstance<EditorSegment.Table>().single()
    val updatedTable = "| A | B |\n| --- | --- |\n| 1 | обновлено |"
    controller.replaceSegment(table.start, table.end, updatedTable)
    assertTrue(latest.contains("обновлено"))
    assertTrue(controller.canUndo)
    controller.undo()
    assertEquals(original, controller.markdown)
  }

  @Test fun `transformation does not double shift styles across code fence`() {
    val source = "```kotlin\nval x = 1\n```\n\n**важно**"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    val wordStart = transformed.text.text.indexOf("важно")
    assertTrue(wordStart >= 0)
    val hasBoldOnWord = transformed.text.spanStyles.any { span ->
      span.item.fontWeight == FontWeight.Bold && span.start <= wordStart && span.end >= wordStart + "важно".length
    }
    assertTrue("Bold style after code block must stay aligned on 'важно'", hasBoldOnWord)
  }
}
