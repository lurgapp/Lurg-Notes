package pro.lurg.notes.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEditorTransformationTest {
  @Test fun `decoration keeps every original offset and the same text`() {
    val source = "# Заголовок\n\nТекст **жирный** и \$x^2\$ в одной строке"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    assertEquals(source, transformed.text.text)
    assertEquals(source.length, transformed.text.length)
    (0..source.length).forEach { offset ->
      assertEquals(offset, transformed.offsetMapping.originalToTransformed(offset))
      assertEquals(offset, transformed.offsetMapping.transformedToOriginal(offset))
    }
    assertTrue(transformed.offsetMapping === OffsetMapping.Identity)
    assertTrue(transformed.text.spanStyles.isNotEmpty())
  }

  @Test fun `unfinished markdown stays editable and selectable as plain text`() {
    val source = "**typing"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    assertEquals("**typing", transformed.text.text)
    assertEquals(8, transformed.text.length)
  }
}
