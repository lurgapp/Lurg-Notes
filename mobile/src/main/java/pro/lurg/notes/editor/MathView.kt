package pro.lurg.notes.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.max

/**
 * Draws a display formula ($$...$$) with real fractions, roots, scripts and arrays. The formula is
 * measured once and scaled down when it does not fit, so the same code works on a phone and on a
 * round watch screen.
 */
@Composable
fun MathFormula(node: MathNode, style: TextStyle, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val metrics = remember(node, style, density, measurer) {
        MathMeasurer(measurer, style, density).measure(node)
    }
    BoxWithConstraints(modifier) {
        val available = constraints.maxWidth.toFloat()
        val factor = if (available > 0f && metrics.width > available) available / metrics.width else 1f
        val height = with(density) { max(1f, metrics.height * factor).toDp() }
        if (factor < 0.70f) {
            // A very dense formula or a small watch screen: normal text wraps at spaces and stays
            // readable instead of shrinking below the legibility threshold.
            val inline = remember(node, style) {
                node.inlineRuns().annotatedMath()
            }
            BasicText(inline, modifier = Modifier.fillMaxWidth(), style = style)
            return@BoxWithConstraints
        }
        Canvas(Modifier.fillMaxWidth().height(height)) {
            if (metrics.width <= 0f) return@Canvas
            val left = (size.width - metrics.width * factor) / 2f
            scale(factor, factor, pivot = Offset.Zero) {
                metrics.draw(this, left / factor, metrics.ascent)
            }
        }
    }
}

private class MathMetrics(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val draw: DrawScope.(Float, Float) -> Unit,
) {
    val height: Float get() = ascent + descent
}

private class MathMeasurer(
    private val measurer: TextMeasurer,
    private val baseStyle: TextStyle,
    private val density: Density,
) {
    private val em: Float = with(density) {
        if (baseStyle.fontSize.isSpecified) baseStyle.fontSize.toPx() else 14.sp.toPx()
    }

    fun measure(node: MathNode, style: TextStyle = baseStyle): MathMetrics = when (node) {
        is MathRow -> row(node.children, style)
        is MathText -> text(node.text, if (node.bold || node.italic) {
            style.copy(
                fontWeight = if (node.bold) androidx.compose.ui.text.font.FontWeight.Bold else style.fontWeight,
                fontStyle = if (node.italic) androidx.compose.ui.text.font.FontStyle.Italic else style.fontStyle,
            )
        } else style)
        is MathSpace -> MathMetrics(em * node.widthEm, 0f, 0f) { _, _ -> }
        is MathFraction -> fraction(node, style)
        is MathScript -> script(node, style)
        is MathRoot -> root(node, style)
        is MathArrow -> arrow(node, style)
        is MathArray -> array(node, style)
    }

    private fun row(nodes: List<MathNode>, style: TextStyle): MathMetrics {
        val boxes = nodes.map { measure(it, style) }
        if (boxes.isEmpty()) return MathMetrics(0f, 0f, 0f) { _, _ -> }
        val width = boxes.fold(0f) { value, box -> value + box.width }
        val ascent = boxes.maxOf { it.ascent }
        val descent = boxes.maxOf { it.descent }
        return MathMetrics(width, ascent, descent) { x, baseline ->
            var cursor = x
            for (box in boxes) {
                box.draw(this, cursor, baseline)
                cursor += box.width
            }
        }
    }

    private fun text(value: String, style: TextStyle): MathMetrics {
        if (value.isEmpty()) return MathMetrics(0f, 0f, 0f) { _, _ -> }
        val measured = measurer.measure(
            text = AnnotatedString(value),
            style = style.copy(lineHeight = TextUnit.Unspecified),
            overflow = TextOverflow.Clip,
            softWrap = false,
            maxLines = 1,
        )
        val ascent = measured.firstBaseline
        val descent = (measured.size.height - ascent).coerceAtLeast(0f)
        return MathMetrics(measured.size.width.toFloat(), ascent, descent) { x, baseline ->
            drawText(measured, topLeft = Offset(x, baseline - ascent))
        }
    }

    private fun fraction(node: MathFraction, style: TextStyle): MathMetrics {
        val small = shrink(style, 0.82f)
        val numerator = measure(node.numerator, small)
        val denominator = measure(node.denominator, small)
        val gap = em * 0.18f
        val bar = max(1f, em * 0.05f)
        val width = max(numerator.width, denominator.width) + em * 0.3f
        val ascent = numerator.height + gap + bar / 2f
        val descent = denominator.height + gap + bar / 2f
        val color = baseStyle.color
        return MathMetrics(width, ascent, descent) { x, baseline ->
            numerator.draw(this, x + (width - numerator.width) / 2f, baseline - bar / 2f - gap - numerator.descent)
            drawRect(color, topLeft = Offset(x, baseline - bar / 2f), size = Size(width, bar))
            denominator.draw(this, x + (width - denominator.width) / 2f, baseline + bar / 2f + gap + denominator.ascent)
        }
    }

    private fun script(node: MathScript, style: TextStyle): MathMetrics {
        val base = measure(node.base, style)
        val small = shrink(style, 0.64f)
        val sup = node.sup?.let { measure(it, small) }
        val sub = node.sub?.let { measure(it, small) }
        val gap = em * 0.05f
        val up = max(1f, em * 0.45f)
        val down = max(1f, em * 0.28f)
        val scriptWidth = max(sup?.width ?: 0f, sub?.width ?: 0f)
        val width = base.width + if (scriptWidth > 0f) gap + scriptWidth else 0f
        val ascent = max(base.ascent, (sup?.ascent ?: 0f) + up)
        val descent = max(base.descent, (sub?.descent ?: 0f) + down)
        return MathMetrics(width, ascent, descent) { x, baseline ->
            base.draw(this, x, baseline)
            if (sup != null) sup.draw(this, x + base.width + gap, baseline - up)
            if (sub != null) sub.draw(this, x + base.width + gap, baseline + down)
        }
    }

    private fun root(node: MathRoot, style: TextStyle): MathMetrics {
        val radical = text("√", style)
        val content = measure(node.content, style)
        val width = radical.width + content.width
        val ascent = max(radical.ascent, content.ascent + em * 0.08f)
        val descent = content.descent
        return MathMetrics(width, ascent, descent) { x, baseline ->
            radical.draw(this, x, baseline)
            content.draw(this, x + radical.width, baseline)
            drawLine(
                baseStyle.color,
                Offset(x + radical.width, baseline - content.ascent - em * 0.05f),
                Offset(x + width, baseline - content.ascent - em * 0.05f),
                strokeWidth = max(1f, em * 0.04f),
            )
        }
    }

    private fun arrow(node: MathArrow, style: TextStyle): MathMetrics {
        val symbol = text(node.symbol, style)
        val label = node.label?.let { measure(it, shrink(style, 0.62f)) } ?: return symbol
        val gap = em * 0.06f
        val width = max(symbol.width, label.width)
        val ascent = label.height + gap + symbol.ascent
        val descent = symbol.descent
        return MathMetrics(width, ascent, descent) { x, baseline ->
            label.draw(this, x + (width - label.width) / 2f, baseline - symbol.ascent - gap - label.descent)
            symbol.draw(this, x + (width - symbol.width) / 2f, baseline)
        }
    }

    private fun array(node: MathArray, style: TextStyle): MathMetrics {
        val columns = node.columns.size.coerceAtLeast(node.rows.maxOfOrNull { it.size } ?: 0)
        if (columns == 0) return MathMetrics(0f, 0f, 0f) { _, _ -> }
        val padding = em * 0.28f
        val columnGap = em * 0.3f
        val rowGap = em * 0.26f
        val boxes = node.rows.map { row -> List(columns) { column -> measure(row.getOrNull(column) ?: MathRow(), style) } }
        val widths = FloatArray(columns) { column ->
            (boxes.maxOfOrNull { it[column].width } ?: 0f) + padding * 2f
        }
        val starts = FloatArray(columns)
        var cursor = 0f
        for (column in 0 until columns) {
            if (column > 0 && node.columns.getOrNull(column)?.separatorBefore == true) cursor += columnGap
            starts[column] = cursor
            cursor += widths[column]
        }
        val bodyWidth = cursor
        val left = node.leftDelimiter?.let { text(it, style) }
        val right = node.rightDelimiter?.let { text(it, style) }
        val leftWidth = left?.width ?: 0f
        val width = leftWidth + bodyWidth + (right?.width ?: 0f)

        val rowsAscent = FloatArray(boxes.size) { index -> boxes[index].maxOfOrNull { it.ascent } ?: 0f }
        val rowsDescent = FloatArray(boxes.size) { index -> boxes[index].maxOfOrNull { it.descent } ?: 0f }
        val rowTops = FloatArray(boxes.size)
        var top = 0f
        for (index in boxes.indices) {
            rowTops[index] = top
            top += rowsAscent[index] + rowsDescent[index] + rowGap
        }
        val totalHeight = if (boxes.isEmpty()) 0f else top - rowGap
        val ascent = if (boxes.isEmpty()) 0f else rowsAscent[0].coerceAtLeast(totalHeight / 2f)
        val descent = totalHeight - ascent
        val color = baseStyle.color

        return MathMetrics(width, ascent, descent) { x, baseline ->
            if (left != null) left.draw(this, x, baseline)
            val bodyX = x + leftWidth
            val bodyTop = baseline - ascent
            for (index in boxes.indices) {
                val rowBaseline = bodyTop + rowTops[index] + rowsAscent[index]
                for (column in 0 until columns) {
                    val box = boxes[index][column]
                    val align = node.columns.getOrNull(column)?.align ?: MathAlign.LEFT
                    val cellX = when (align) {
                        MathAlign.LEFT -> bodyX + starts[column] + padding
                        MathAlign.CENTER -> bodyX + starts[column] + (widths[column] - box.width) / 2f
                        MathAlign.RIGHT -> bodyX + starts[column] + widths[column] - padding - box.width
                    }
                    box.draw(this, cellX, rowBaseline)
                }
            }
            for (column in 1 until columns) {
                if (node.columns.getOrNull(column)?.separatorBefore != true) continue
                val lineX = bodyX + starts[column] - columnGap / 2f
                drawLine(
                    color,
                    Offset(lineX, bodyTop),
                    Offset(lineX, bodyTop + totalHeight),
                    strokeWidth = max(1f, em * 0.035f),
                )
            }
            for (line in node.horizontalLines) {
                val y = when {
                    line <= 0 -> bodyTop
                    line >= boxes.size -> bodyTop + totalHeight
                    else -> bodyTop + rowTops[line]
                }
                drawLine(
                    color,
                    Offset(bodyX, y),
                    Offset(bodyX + bodyWidth, y),
                    strokeWidth = max(1f, em * 0.035f),
                )
            }
            if (right != null) right.draw(this, x + leftWidth + bodyWidth, baseline)
        }
    }

    private fun shrink(style: TextStyle, factor: Float): TextStyle = if (style.fontSize.isSpecified) {
        style.copy(fontSize = style.fontSize * factor)
    } else {
        style.copy(fontSize = (14f * factor).sp)
    }
}


/** Applies the sub/superscript and emphasis styles used by the preview text. */
fun List<MathRun>.annotatedMath(): AnnotatedString = buildAnnotatedString {
    for (run in this@annotatedMath) {
        withStyle(
            SpanStyle(
                fontWeight = if (run.bold) FontWeight.Bold else null,
                fontStyle = if (run.italic) FontStyle.Italic else null,
                fontSize = if (run.sub || run.sup) 0.64.em else TextUnit.Unspecified,
                baselineShift = when {
                    run.sub -> BaselineShift(-0.24f)
                    run.sup -> BaselineShift(0.40f)
                    else -> null
                },
            ),
        ) { append(run.text) }
    }
}
