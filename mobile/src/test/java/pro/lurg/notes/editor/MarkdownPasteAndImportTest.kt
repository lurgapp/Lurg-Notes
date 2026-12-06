package pro.lurg.notes.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.lurg.notes.data.NotesRepository
import pro.lurg.notes.data.normalizeMathDelimiters
import pro.lurg.notes.importing.DocumentImporter
import pro.lurg.notes.importing.HtmlMarkdownConverter
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MarkdownPasteAndImportTest {

  @Test fun `pasting Markdown with LaTeX, CRLF and NBSP normalizes and renders live`() {
    val controller = DocumentEditorController("", {})
    val pasted = "# Заголовок\r\n" +
      "  #### Подзаголовок 4\r\n\r\n" +
      "Текст **жирный**, *курсив **внутри*** и \\( \\text{H}_2\\text{O} \\) за \$10 and \$20.\r\n\r\n" +
      "  -\u00A0Пункт с NBSP\r\n" +
      "  + Плюс пункт\r\n" +
      "  * [x] Готово\r\n" +
      "  1) Шаг первый\r\n\r\n" +
      "> Цитата\r\n\r\n" +
      "___\r\n\r\n" +
      "| Имя | Значение |\r\n" +
      "| :--- | :---: |\r\n" +
      "| А | **100** |\r\n\r\n" +
      "~~~sh\r\necho \"\\(literal\\)\"\r\n~~~\r\n\r\n" +
      "\\[\r\n\\text{NH}_4^+ + \\text{OH}^- = \\text{NH}_3\\uparrow + \\text{H}_2\\text{O}\r\n\\]"

    controller.edit(TextFieldValue(pasted, TextRange(pasted.length)))

    assertFalse(controller.markdown.contains('\r'))
    assertFalse(controller.markdown.contains('\u00A0'))
    assertTrue(controller.markdown.contains("\$\\text{H}_2\\text{O}\$"))
    assertTrue(controller.markdown.contains("\$10 and \$20"))
    assertTrue(controller.markdown.contains("echo \"\\(literal\\)\""))
    assertTrue(controller.markdown.contains("\$\$\\text{NH}_4^+"))

    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(controller.markdown))
    val display = transformed.text.text
    assertTrue(display.contains("Заголовок"))
    assertTrue(display.contains("Подзаголовок 4"))
    assertFalse(display.contains("####"))
    assertTrue(display.contains("жирный"))
    assertTrue(display.contains("курсив внутри"))
    assertFalse(display.contains("**"))
    assertTrue(display.contains("  • Пункт с NBSP"))
    assertTrue(display.contains("  • Плюс пункт"))
    assertTrue(display.contains("  ☑ Готово"))
    assertTrue(display.contains("1) Шаг первый"))
    assertTrue(display.contains("────────"))
    assertTrue(display.contains("echo \"\\(literal\\)\""))
    assertTrue(transformed.text.spanStyles.any { it.item.baselineShift != null })

    for (offset in 0..controller.markdown.length) {
      assertTrue(transformed.offsetMapping.originalToTransformed(offset) in 0..display.length)
    }
    for (offset in 0..display.length) {
      assertTrue(transformed.offsetMapping.transformedToOriginal(offset) in 0..controller.markdown.length)
    }
  }

  @Test fun `pasting into existing document normalizes only inserted slice and skips code fence`() {
    val controller = DocumentEditorController("До\n```sh\n\n```\nПосле", {})
    // Insert \(not math\) inside the fenced code block (after "До\n```sh\n")
    val inCode = "До\n```sh\n\\(not math\\)\n```\nПосле"
    controller.edit(TextFieldValue(inCode, TextRange(19)))
    assertTrue(controller.markdown.contains("\\(not math\\)"))

    // Insert \(x^2\) after "После"
    val withMath = controller.markdown + " \\( x^2 \\)"
    controller.edit(TextFieldValue(withMath, TextRange(withMath.length)))
    assertTrue(controller.markdown.endsWith(" \$x^2\$"))
    assertEquals(TextRange(controller.markdown.length), controller.value.selection)
  }

  @Test fun `remote markdown images and autolinks render cleanly in live editor`() {
    val source = "Смотри <https://lurg.pro>\n\n![Схема](https://lurg.pro/pic.png)"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    val display = transformed.text.text
    assertTrue(display.contains("Смотри https://lurg.pro"))
    assertTrue(display.contains("▧ Изображение"))
    assertFalse(display.contains("https://lurg.pro/pic.png"))
  }

  @Test fun `nested bold inside italic and trailing triple stars parse cleanly`() {
    val nested = InlineMarkdown.parse("*курсив **жирный** конец*")
    assertEquals("курсив жирный конец", nested.text)
    assertEquals(setOf("italic", "bold"), nested.runs.map { it.kind }.toSet())

    val trailingStars = InlineMarkdown.parse("**жирный *и курсив***")
    assertEquals("жирный и курсив", trailingStars.text)
    assertEquals(setOf("bold", "italic"), trailingStars.runs.map { it.kind }.toSet())
  }

  @Test fun `previewBlocks normalize math and handle multiline quotes and tables`() {
    val blocks = previewBlocks("#### Детали\n> Строка 1\n> Строка 2\n\n| A | B |\n| -- | -- |\n| 1 | 2 |\n\n\\[ x^2 \\]")
    assertTrue(blocks.any { it.kind == "h3" && it.text == "Детали" })
    assertTrue(blocks.any { it.kind == "quote" && it.text == "Строка 1\nСтрока 2" })
    assertTrue(blocks.any { it.kind == "table" })
    assertTrue(blocks.any { it.kind == "math" && it.text == "x^2" })
  }

  @Test fun `html clipboard conversion preserves formatting and ignores plain markdown`() {
    val html = """
      <h2>Заголовок</h2>
      <p>Текст <strong>жирный</strong>, <em>курсив</em> и <a href="https://lurg.pro">ссылка</a><br>строка 2</p>
      <ul><li>Пункт</li></ul>
      <ol><li>Шаг</li></ol>
      <blockquote>Цитата</blockquote>
      <table><tr><th>Имя</th><th>Значение</th></tr><tr><td>A</td><td>1</td></tr></table>
      <pre><code>val a = <b>1</b></code></pre>
    """.trimIndent()
    val md = HtmlMarkdownConverter.htmlToMarkdown(html)
    val display = LurgMarkdownEditorTransformation().filter(AnnotatedString(md)).text.text
    assertTrue(display.contains("Заголовок"))
    assertFalse(display.contains("## "))
    assertTrue(display.contains("жирный"))
    assertFalse(display.contains("**"))
    assertTrue(display.contains("• Пункт"))
    assertTrue(display.contains("1. Шаг"))
    assertTrue(display.contains("val a = 1"))

    assertTrue(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("# Title\n- Item"))
    assertFalse(MarkdownClipboardManager.looksLikePlainMarkdownOrCode("Заголовок\nТекст жирный"))
  }

  @Test fun `all sample files and synthetic epub import cleanly into editor and preview`() {
    val samples = listOf("sample.md", "sample.txt", "sample.docx", "sample.doc", "sample.odt", "sample.rtf", "sample.html", "sample.csv")
    for (name in samples) {
      val bytes = javaClass.classLoader!!.getResourceAsStream("import/$name")!!.use { it.readBytes() }
      val imported = DocumentImporter.decodeDocument(bytes, name)
      val blocks = NotesRepository.markdownToBlocks(imported.markdown)
      assertTrue("$name produced empty blocks", blocks.isNotEmpty())
      val preview = previewBlocks(imported.markdown)
      assertTrue("$name produced empty preview", preview.isNotEmpty())

      val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(imported.markdown))
      assertTrue("$name transformed text empty", transformed.text.text.isNotBlank())
      for (offset in 0..imported.markdown.length) {
        assertTrue(transformed.offsetMapping.originalToTransformed(offset) in 0..transformed.text.text.length)
      }
      if (name in listOf("sample.md", "sample.txt", "sample.docx", "sample.doc", "sample.odt", "sample.rtf")) {
        assertFalse("$name should not contain raw **", transformed.text.text.contains("**"))
        assertFalse("$name should not contain raw \\(", transformed.text.text.contains("\\("))
        assertTrue("$name should render bullet •", transformed.text.text.contains("• первый пункт"))
      }
      if (name == "sample.csv") {
        assertEquals("table", blocks.single().type)
        assertFalse(blocks.single().text.contains("<br>"))
      }
    }

    val epubBytes = zipOf(
      "META-INF/container.xml" to "<container/>",
      "OEBPS/ch1.xhtml" to "<html><body><h1>Глава 1</h1><p>Текст с <b>жирным</b></p></body></html>"
    )
    val epub = DocumentImporter.decodeDocument(epubBytes, "book.epub")
    assertTrue(epub.markdown.contains("# Глава 1"))
    assertTrue(epub.markdown.contains("**жирным**"))
  }

  @Test fun `normalizeMathDelimiters preserves currency and fenced code`() {
    val source = "Цена \$10 and \$20\n\n```sh\necho \"\\(not math\\)\"\n```\n\nФормула \\( x_1 \\)"
    val normalized = normalizeMathDelimiters(source)
    assertTrue(normalized.contains("\$10 and \$20"))
    assertTrue(normalized.contains("echo \"\\(not math\\)\""))
    assertTrue(normalized.contains("Формула \$x_1\$"))
    assertNotNull(normalized)
  }

  private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
      for ((name, content) in entries) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
      }
    }
    return out.toByteArray()
  }
}
