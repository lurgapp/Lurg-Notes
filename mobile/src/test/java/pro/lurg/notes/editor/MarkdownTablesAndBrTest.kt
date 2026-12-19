package pro.lurg.notes.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.lurg.notes.data.MarkdownBlockParser
import pro.lurg.notes.importing.DocumentImporter
import pro.lurg.notes.importing.HtmlMarkdownConverter

class MarkdownTablesAndBrTest {
  private val sampleTable = """
    | Орган власти | Статус | Функции |
    | --- | --- | --- |
    | Президент РФ | Глава государства | • Пункт 1.<br>• Пункт 2. |
    | Правительство | Исполнительная власть | • Бюджет.<br>• Политика. |
  """.trimIndent()

  @Test fun `parses russian gfm table with br tags and no hr corruption`() {
    val blocks = previewBlocks(sampleTable)
    assertEquals(1, blocks.size)
    assertEquals("table", blocks.single().kind)
    assertFalse(blocks.any { it.kind == "divider" })

    val parsed = MarkdownTables.parse(blocks.single().text)
    assertNotNull(parsed)
    assertEquals(listOf("Орган власти", "Статус", "Функции"), parsed!!.headers)
    assertEquals(2, parsed.rows.size)
    assertEquals("• Пункт 1.\n• Пункт 2.", InlineMarkdown.parse(parsed.rows[0][2]).text)
    assertEquals("• Бюджет.\n• Политика.", InlineMarkdown.parse(parsed.rows[1][2]).text)

    val docBlocks = MarkdownBlockParser.markdownToBlocks(sampleTable)
    assertEquals(1, docBlocks.size)
    assertEquals("table", docBlocks.single().type)
  }

  @Test fun `supports table alignments compact separators and tables without outer pipes`() {
    val md = """
      Колонка | Центр | Право
      :--- | :---: | ---:
      ~~старое~~ | **жир** | 42
    """.trimIndent()
    val parsed = MarkdownTables.parse(md)!!
    assertEquals(listOf(TableAlignment.LEFT, TableAlignment.CENTER, TableAlignment.RIGHT), parsed.alignments)
    assertEquals(listOf("~~старое~~", "**жир**", "42"), parsed.rows.single())

    val docBlocks = MarkdownBlockParser.markdownToBlocks(md)
    assertEquals("table", docBlocks.single().type)

    val imported = DocumentImporter.decodeDocument(md.toByteArray(Charsets.UTF_8), "table.md")
    val importedLines = imported.markdown.lines()
    assertEquals(3, importedLines.size)
    assertTrue(MarkdownBlockParser.isTableStart(importedLines, 0))
  }

  @Test fun `renders br variants as newlines while keeping code and xss tags literal`() {
    assertEquals("a\nb\nc\nd", InlineMarkdown.parse("a<br>b<br/>c<br />d").text)
    assertEquals("a\nb", InlineMarkdown.parse("a<BR />b").text)
    assertEquals("код <br> тут", InlineMarkdown.parse("код `<br>` тут").text)
    assertEquals("экранировано <br>", InlineMarkdown.parse("экранировано \\<br>").text)
    val xss = "<script>alert(1)</script> <img src=x onerror=alert(1)> <br onclick=\"x\">"
    assertEquals(xss, InlineMarkdown.parse(xss).text)
    assertTrue(InlineMarkdown.parse(xss).runs.isEmpty())
  }

  @Test fun `md import preserves exact russian table without inserting blank lines`() {
    val imported = DocumentImporter.decodeDocument(sampleTable.toByteArray(Charsets.UTF_8), "gov.md")
    assertEquals(sampleTable, imported.markdown)
    val preview = previewBlocks(imported.markdown)
    assertEquals(1, preview.size)
    assertEquals("table", preview.single().kind)
  }

  @Test fun `html table conversion preserves br tags inside cells`() {
    val html = """
      <table>
        <tr><th>Орган</th><th>Функции</th></tr>
        <tr><td>Президент РФ</td><td>• Пункт 1.<br>• Пункт 2.</td></tr>
      </table>
    """.trimIndent()
    val md = HtmlMarkdownConverter.htmlToMarkdown(html)
    assertTrue(md.contains("• Пункт 1.<br>• Пункт 2."))
    val parsed = MarkdownTables.parse(md)!!
    assertEquals("• Пункт 1.\n• Пункт 2.", InlineMarkdown.parse(parsed.rows.single()[1]).text)
  }

  @Test fun `clipboard prefers plain markdown for tables with or without outer pipes and br`() {
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode(sampleTable))
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("A | B\n--- | ---\n1 | 2"))
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("Строка 1<br>Строка 2"))
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("----"))
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("- [x] Готово"))
    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("#### Заголовок 4"))
  }

  @Test fun `preview preserves nested lists checkboxes and code language highlighting`() {
    val md = """
      - Уровень 0
        - Уровень 1
          - [x] Готово
      ```kotlin
      // comment
      val x = 42
      val s = "hi"
      ```
    """.trimIndent()
    val blocks = previewBlocks(md)
    assertEquals(0, blocks[0].depth)
    assertEquals("bullet", blocks[0].kind)
    assertEquals(1, blocks[1].depth)
    assertEquals("bullet", blocks[1].kind)
    assertEquals(2, blocks[2].depth)
    assertEquals("checklist", blocks[2].kind)
    assertTrue(blocks[2].checked)

    val codeBlock = blocks.first { it.kind == "code" }
    assertEquals("kotlin", codeBlock.meta)
    val tokens = CodeSyntaxHighlighter.tokenize(codeBlock.text, codeBlock.meta)
    assertTrue(tokens.any { it.kind == "comment" })
    assertTrue(tokens.any { it.kind == "keyword" })
    assertTrue(tokens.any { it.kind == "number" })
    assertTrue(tokens.any { it.kind == "string" })
  }
}
