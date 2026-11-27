package pro.lurg.notes.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

fun List<MarkdownSpan>.styledMarkdown(
    accent: Color, codeBackground: Color, openLink: ((String) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    for (span in this@styledMarkdown) {
        val script = span.sub || span.sup
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            fontFamily = if (span.code) FontFamily.Monospace else null,
            fontSize = if (script) 0.64.em else TextUnit.Unspecified,
            baselineShift = when {
                span.sub -> BaselineShift(-0.24f)
                span.sup -> BaselineShift(0.40f)
                else -> null
            },
            background = if (span.code) codeBackground else Color.Unspecified,
            color = if (span.link != null) accent else Color.Unspecified,
            textDecoration = if (span.strike) TextDecoration.LineThrough else null,
        )
        withStyle(style) {
            val link = span.link
            if (link != null && openLink != null) {
                val styles = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))
                withLink(LinkAnnotation.Url(link, styles) { openLink(link) }) { append(span.text) }
            } else append(span.text)
        }
    }
}
