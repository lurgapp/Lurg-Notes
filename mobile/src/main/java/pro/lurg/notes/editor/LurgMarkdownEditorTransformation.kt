package pro.lurg.notes.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

/**
 * Live Markdown decoration for the one continuous editor field.
 *
 * The transformation never inserts, removes or reorders characters, so the
 * cursor, the IME and "select all" keep using the original offsets.  Markers
 * stay visible and are tinted; formatted runs receive bold/italic/code/math
 * styling on top of the original Markdown source.
 */
class LurgMarkdownEditorTransformation(
  private val accent: Color = Color(0xFFF97316),
  private val ink: Color = Color(0xFFF2EDE4),
  private val muted: Color = Color(0xFF8C8880),
  private val codeSurface: Color = Color(0xFF232320),
) : VisualTransformation {

  override fun filter(text: AnnotatedString): TransformedText {
    if (text.text.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
    val source = text.text
    val styled = buildAnnotatedString {
      append(source)

      HEADING.findAll(source).forEach { match ->
        val start = match.range.first
        val end = match.range.last + 1
        val level = match.groupValues[1].length
        val size = when (level) {
          1 -> 31.sp
          2 -> 26.sp
          else -> 22.sp
        }
        addStyle(SpanStyle(color = ink, fontSize = size, fontWeight = FontWeight.Bold), start, end)
        addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start, start + level)
      }

      BOLD.findAll(source).forEach { match -> span(match.groups[1], SpanStyle(fontWeight = FontWeight.Bold, color = ink)) }
      ITALIC.findAll(source).forEach { match -> span(match.groups[1], SpanStyle(fontStyle = FontStyle.Italic, color = ink)) }
      STRIKE.findAll(source).forEach { match ->
        span(match.groups[1], SpanStyle(textDecoration = TextDecoration.LineThrough, color = muted))
      }
      INLINE_CODE.findAll(source).forEach { match ->
        span(match.groups[1], SpanStyle(fontFamily = FontFamily.Monospace, color = Color(0xFFF4C08A), background = codeSurface))
      }
      LINK.findAll(source).forEach { match ->
        span(match.groups[1], SpanStyle(color = accent, textDecoration = TextDecoration.Underline))
      }
      MATH_DISPLAY.findAll(source).forEach { match ->
        span(match.groups[1], SpanStyle(color = Color(0xFFF7B267), fontFamily = FontFamily.Monospace))
      }
      MATH_INLINE.findAll(source).forEach { match ->
        span(match.groups[1], SpanStyle(color = Color(0xFFF7B267), fontFamily = FontFamily.Monospace))
      }
    }
    return TransformedText(styled, OffsetMapping.Identity)
  }

  private fun AnnotatedString.Builder.span(group: MatchGroup?, style: SpanStyle) {
    if (group == null || group.value.isEmpty()) return
    addStyle(style, group.range.first, group.range.last + 1)
  }

  private companion object {
    val HEADING = Regex("""(?m)^(#{1,3})[ \t]+.+$""")
    val BOLD = Regex("""\*\*(?!\s)(.+?)(?<!\s)\*\*""", RegexOption.DOT_MATCHES_ALL)
    val ITALIC = Regex("""(?<!\*)\*(?!\*)([^*\n]+?)(?<!\*)\*(?!\*)""")
    val STRIKE = Regex("""~~(.+?)~~""", RegexOption.DOT_MATCHES_ALL)
    val INLINE_CODE = Regex("""`([^`\n]+)`""")
    val LINK = Regex("""\[([^\]\n]+)]\((?:https?://|mailto:)[^)\s]+\)""")
    val MATH_DISPLAY = Regex("""\$\$(.+?)\$\$""", RegexOption.DOT_MATCHES_ALL)
    val MATH_INLINE = Regex("""(?<!\$)\$(?!\$)([^$\n]+?)(?<!\$)\$(?!\$)""")
  }
}
