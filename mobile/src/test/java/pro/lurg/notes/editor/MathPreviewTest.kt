package pro.lurg.notes.editor

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathPreviewTest {
  @Test fun keepsBoldAroundInlineMath() {
    val annotated = InlineMarkdown.parse("**А)** $\\text{NH}_4^+$").annotated()
    assertTrue(annotated.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    assertNotNull(annotated.spanStyles.firstOrNull { it.item.baselineShift != null })
    assertTrue(annotated.text.contains("NH"))
    assertTrue(!annotated.text.contains("\\text"))
    assertTrue(!annotated.text.contains("$"))
    assertTrue(annotated.text.startsWith("А) NH4"))
  }

  @Test fun editorTextRendersMathAndKeepsOffsetsInRange() {
    val source = "**А)** $\\text{NH}_4^+$"
    val doc = InlineMarkdown.parse(source)
    assertEquals("А) NH4+", doc.text)
    assertTrue(doc.runs.any { it.kind == "bold" })
    assertTrue(doc.runs.any { it.kind == "sup" })
    for (offset in 0..doc.text.length) {
      val raw = doc.visibleToOriginal(offset)
      assertTrue(raw in 0..source.length)
      assertTrue(doc.originalToVisible(raw) in 0..doc.text.length)
    }
  }

  @Test fun offsetsAfterMathMapBackToSource() {
    val source = "До $\\text{H}_2\\text{O}$ после"
    val doc = InlineMarkdown.parse(source)
    val visible = doc.text.indexOf("после")
    assertTrue(visible > 0)
    val raw = doc.visibleToOriginal(visible)
    assertTrue(source.substring(raw).startsWith("после"))
    assertEquals(source.length, doc.visibleToOriginal(doc.text.length))
  }

  @Test fun mathInsideCodeIsNotRendered() {
    val doc = InlineMarkdown.parse("Код `\$x\$` и $\\text{H}_2\\text{O}$")
    assertEquals("Код \$x\$ и H2O", doc.text)
  }

  @Test fun previewGroupsDisplayMathIntoBlock() {
    val blocks = previewBlocks(
      "## Задание\n\n$$\\begin{array}{l\\|l\\|c} \\text{Cl}_2^0 & 2 & \\text{восстановление} \\\\ 2\\text{O}^{-2} & 1 & \\text{окисление} \\end{array}$$\n\nПосле"
    )
    val math = blocks.single { it.kind == "math" }
    assertTrue(math.text.contains("begin{array}"))
    assertTrue(math.text.contains("восстановление"))
    assertEquals("После", blocks.last().text)
  }
}
