package pro.lurg.notes.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEditorControllerTest {
  @Test fun `formula button inserts an inline template at the cursor`() {
    val saved = mutableListOf<String>()
    val controller = DocumentEditorController("Hello world", { saved += it })
    controller.edit(TextFieldValue("Hello world", TextRange(5)))
    controller.insertFormulaTemplate(display = false)
    assertEquals("Hello$  $ world", controller.markdown)
    assertEquals(TextRange(7), controller.value.selection)
    assertEquals(listOf("Hello$  $ world"), saved)
  }

  @Test fun `display formula template keeps one field and places the caret inside`() {
    val controller = DocumentEditorController("", {})
    controller.insertFormulaTemplate(display = true)
    assertEquals("$$\n\n$$", controller.markdown)
    assertEquals(TextRange(3), controller.value.selection)
  }

  @Test fun `inline formatting touches only the selection and undo restores it`() {
    val controller = DocumentEditorController("One two three", {})
    controller.edit(TextFieldValue("One two three", TextRange(4, 7)))
    controller.bold()
    assertEquals("One **two** three", controller.markdown)
    assertEquals(TextRange(6, 9), controller.value.selection)
    assertTrue(controller.canUndo)
    controller.undo()
    assertEquals("One two three", controller.markdown)
    controller.redo()
    assertEquals("One **two** three", controller.markdown)
  }

  @Test fun `backspace on an empty line is a plain text edit with no extra state`() {
    val controller = DocumentEditorController("First\n\nSecond", {})
    controller.edit(TextFieldValue("First\nSecond", TextRange(6)))
    assertEquals("First\nSecond", controller.markdown)
    assertEquals(TextRange(6), controller.value.selection)
  }

  @Test fun `whole note AI rewrite keeps local attachment links`() {
    val controller = DocumentEditorController("Text\n\n![Изображение](content://photo)\n\n[PDF](content://file)", {})
    val snapshot = controller.snapshot()
    assertTrue(controller.applyAi(snapshot, "Rewritten"))
    assertTrue(controller.markdown.contains("Rewritten"))
    assertTrue(controller.markdown.contains("![Изображение](content://photo)"))
    assertTrue(controller.markdown.contains("[PDF](content://file)"))
  }

  @Test fun `AI result applies only while the document is unchanged`() {
    val controller = DocumentEditorController("Original", {})
    val snapshot = controller.snapshot()
    controller.edit(TextFieldValue("Original changed", TextRange(16)))
    assertFalse(controller.applyAi(snapshot, "Replacement"))
    assertEquals("Original changed", controller.markdown)
    val fresh = controller.snapshot()
    assertTrue(controller.applyAi(fresh, "Replacement"))
    assertEquals("Replacement", controller.markdown)
  }
}
