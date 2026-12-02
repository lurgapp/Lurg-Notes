package pro.lurg.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentMarkdownTest {
  @Test fun `single document projection keeps block separation and formulas`() {
    val blocks = listOf(
      DocumentBlock("h", "1000", "heading1", "Заголовок"),
      DocumentBlock("p", "2000", "paragraph", "Первый абзац"),
      DocumentBlock("m", "3000", "math", "\\text{H}_2\\text{O}"),
      DocumentBlock("b", "4000", "bullet", "Пункт"),
    )
    val markdown = documentBlocksToMarkdown(blocks)
    assertEquals("# Заголовок\n\nПервый абзац\n\n$$\\text{H}_2\\text{O}$$\n\n- Пункт", markdown)
    val roundTrip = markdownToDocumentBlocks(markdown)
    assertEquals(listOf("heading1", "paragraph", "math", "bullet"), roundTrip.map { it.type })
    assertEquals("\\text{H}_2\\text{O}", roundTrip[2].text)
  }

  @Test fun `empty note stays an empty continuous document`() {
    val markdown = documentBlocksToMarkdown(listOf(DocumentBlock("p", "1000", "paragraph")))
    assertEquals("", markdown)
    val blocks = markdownToDocumentBlocks(markdown)
    assertEquals(1, blocks.size)
    assertTrue(blocks.single().text.isBlank())
  }
}
