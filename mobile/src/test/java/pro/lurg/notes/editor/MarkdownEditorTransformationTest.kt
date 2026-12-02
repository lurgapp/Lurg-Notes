package pro.lurg.notes.editor

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEditorTransformationTest {
  @Test fun `existing notes render inline marks, formulas and block prefixes`() {
    val source = "# Заголовок\n\nТекст **жирный** и \$x^2\$ в одной строке\n\n- пункт\n- [x] готово\n\n> цитата"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    val display = transformed.text.text

    assertTrue(display.contains("Заголовок"))
    assertFalse(display.contains("# Заголовок"))
    assertTrue(display.contains("жирный"))
    assertFalse(display.contains("**"))
    assertFalse(display.contains("\$x^2\$"))
    assertTrue(display.contains("• пункт"))
    assertTrue(display.contains("☑ готово"))
    assertTrue(display.contains("цитата"))
    assertFalse(display.contains("> цитата"))
  }

  @Test fun `mapping stays valid for every cursor and selection endpoint`() {
    val source = "# H1\n\n- [ ] task\n\n**bold** and `code` and \$\$x+1\$\$"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    val display = transformed.text.text

    assertEquals(0, transformed.offsetMapping.originalToTransformed(0))
    assertEquals(display.length, transformed.offsetMapping.originalToTransformed(source.length))
    assertEquals(2, transformed.offsetMapping.transformedToOriginal(0))
    assertEquals(source.length, transformed.offsetMapping.transformedToOriginal(display.length))
    (0..source.length).forEach { offset ->
      assertTrue(transformed.offsetMapping.originalToTransformed(offset) in 0..display.length)
    }
    (0..display.length).forEach { offset ->
      assertTrue(transformed.offsetMapping.transformedToOriginal(offset) in 0..source.length)
    }
  }

  @Test fun `tables and local media links stay readable without raw urls`() {
    val source = "| A | B |\n|---|---|\n| 1 | 2 |\n\n![Изображение](content://photo)\n\n[PDF](content://file)"
    val display = LurgMarkdownEditorTransformation().filter(AnnotatedString(source)).text.text
    assertTrue(display.contains("| A | B |"))
    assertTrue(display.contains("────────"))
    assertTrue(display.contains("▧ Изображение"))
    assertTrue(display.contains("PDF · файл"))
    assertFalse(display.contains("content://"))
  }

  @Test fun `fenced code stays literal and keeps the source mapping`() {
    val source = "```kotlin\nval x = **literal**\n```"
    val transformed = LurgMarkdownEditorTransformation().filter(AnnotatedString(source))
    assertEquals("val x = **literal**\n", transformed.text.text)
    assertEquals(0, transformed.offsetMapping.originalToTransformed(0))
    assertEquals(transformed.text.length, transformed.offsetMapping.originalToTransformed(source.length))
  }
}

