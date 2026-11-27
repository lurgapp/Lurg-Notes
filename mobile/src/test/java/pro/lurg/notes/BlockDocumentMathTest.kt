package pro.lurg.notes

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.lurg.notes.data.DocumentBlock

class BlockDocumentMathTest {
  @Test fun displayMathReplacesAnEmptyParagraphAndAddsContinuation() {
    val controller = BlockDocumentController(listOf(DocumentBlock("p", "1000", "paragraph", ""))) {}
    controller.insertMath("\\text{H}_2\\text{O}", display = true)
    assertEquals(2, controller.blocks.size)
    assertEquals("math", controller.blocks[0].type)
    assertEquals("\\text{H}_2\\text{O}", controller.blocks[0].text)
    assertEquals("paragraph", controller.blocks[1].type)
  }

  @Test fun inlineMathIsInsertedIntoTheActiveBlock() {
    val controller = BlockDocumentController(listOf(DocumentBlock("p", "1000", "paragraph", "Формула: "))) {}
    controller.select("p", TextFieldValue("Формула: ", TextRange(9)))
    controller.insertMath("\\text{NH}_4^+", display = false)
    assertEquals(1, controller.blocks.size)
    assertEquals("Формула: $\\text{NH}_4^+$", controller.blocks[0].text)
  }

  @Test fun pastingAWholeNoteCreatesFormulaBlocks() {
    val d = "$"
    val note = "## Вариант 1\n\n### Задание 1\n\n**А)** " + d + "\\text{NH}_4\\text{NO}_3 + \\text{KOH}" + d +
      "\n\n" + d + d + "\\text{NH}_4\\text{NO}_3 + \\text{KOH} = \\text{KNO}_3 + \\text{NH}_3\\uparrow + \\text{H}_2\\text{O}" + d + d +
      "\n\n$$\\begin{array}{l|l} A & B \\\\ C & D \\end{array}$$"
    val controller = BlockDocumentController(listOf(DocumentBlock("p", "1000", "paragraph", ""))) {}
    controller.edit("p", note)
    val math = controller.blocks.filter { it.type == "math" }
    assertEquals(2, math.size)
    assertTrue(math.none { it.text.contains("$$") })
    assertEquals("heading2", controller.blocks.first().type)
  }

  @Test fun pastingBracketDelimitersNormalizesThem() {
    val controller = BlockDocumentController(listOf(DocumentBlock("p", "1000", "paragraph", ""))) {}
    controller.edit("p", "Формула \\( \\text{NH}_4^+ \\) и текст")
    assertEquals("Формула $\\text{NH}_4^+$ и текст", controller.blocks.single().text)
  }

  @Test fun updatingMathKeepsTheBlockType() {
    val controller = BlockDocumentController(listOf(DocumentBlock("m", "1000", "math", "x"))) {}
    controller.updateMath("m", "\\frac{1}{2}")
    assertEquals("math", controller.blocks[0].type)
    assertEquals("\\frac{1}{2}", controller.blocks[0].text)
    assertTrue(controller.blocks[0].text.startsWith("\\frac"))
  }
}
