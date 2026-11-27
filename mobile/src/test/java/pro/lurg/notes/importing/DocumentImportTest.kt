package pro.lurg.notes.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.lurg.notes.data.NotesRepository

class DocumentImportTest {
  private fun bytes(name: String): ByteArray =
    javaClass.classLoader!!.getResourceAsStream("import/$name")!!.use { it.readBytes() }

  private fun import(name: String): ImportedDocument = DocumentImporter.decodeDocument(bytes(name), name)

  @Test fun importsPlainTextAndRecognizesMarkdownAndMath() {
    val document = import("sample.txt")
    assertTrue(document.markdown.contains("## Вариант 1"))
    assertTrue(document.markdown.contains("$\\text{NH}_4\\text{NO}_3"))
    assertTrue(document.markdown.contains("$$"))
    assertTrue(document.markdown.contains("- первый пункт"))
    val blocks = NotesRepository.markdownToBlocks(document.markdown)
    assertEquals("heading2", blocks.first().type)
    assertTrue(blocks.any { it.type == "math" })
  }

  @Test fun importsDocxOdtRtfAndDoc() {
    for (name in listOf("sample.docx", "sample.odt", "sample.rtf", "sample.doc")) {
      val document = import(name)
      assertTrue("$name should contain chemistry", document.markdown.contains("NH"))
      assertTrue("$name should contain a list", document.markdown.contains("первый пункт"))
      assertTrue("$name should normalize math", document.markdown.contains("$\\text{NH}_4"))
    }
  }

  @Test fun importsHtmlAndCsv() {
    val html = import("sample.html")
    assertTrue(html.markdown.contains("NH"))
    assertTrue(html.markdown.contains("Вариант"))

    val csv = import("sample.csv")
    assertTrue(csv.markdown.startsWith("| Имя | Формула | Комментарий |"))
    assertTrue(csv.markdown.contains("хлорид, натрия"))
  }
}
