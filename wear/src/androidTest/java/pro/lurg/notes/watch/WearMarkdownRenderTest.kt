package pro.lurg.notes.watch

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import pro.lurg.notes.shared.MarkdownSpan
import pro.lurg.notes.shared.MathFormula
import pro.lurg.notes.shared.parseMarkdown
import pro.lurg.notes.shared.parseMath
import pro.lurg.notes.shared.styledMarkdown

/**
 * Visual regression check for the exact Markdown and math renderers used by
 * the Wear note viewer. The screenshots are pulled from the emulator and can
 * be inspected after the test run.
 */
@RunWith(AndroidJUnit4::class)
class WearMarkdownRenderTest {
    @get:Rule
    val compose = createComposeRule()

    private val ink = Color(0xFFF5F5F7)
    private val gold = Color(0xFFFFD60A)
    private val surface = Color(0xFF1C1C25)
    private val black = Color(0xFF08090D)

    @Test
    fun markdownRowsRenderOnWear() {
        val source = """
            # Формулы

            **Жирный** *курсив* `код` ~~strike~~

            | A | B |
            |---|---|
            | 1 | 2 |

            - [x] задача

            Инлайн-формула: ${'$'}E=mc^2${'$'}.
        """.trimIndent()
        val rows = parseMarkdown(source)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().background(black).padding(8.dp)) {
                    rows.forEach { row ->
                        val spans = if (row.cells.isEmpty()) row.spans
                        else row.cells.flatMapIndexed { index, cell ->
                            if (index == 0) cell else listOf(MarkdownSpan("  ·  ")) + cell
                        }
                        Text(
                            spans.styledMarkdown(gold, surface),
                            color = ink,
                            style = MaterialTheme.typography.body2,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Формулы", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Жирный", substring = true).assertIsDisplayed()
        capture("wear-markdown.png")
    }

    @Test
    fun mathFormulaRendersOnWear() {
        val formula = parseMath("\\frac{2H_2 + O_2}{2H_2O} \\rightarrow 2H_2O")
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().background(black).padding(12.dp)) {
                    MathFormula(
                        formula,
                        style = MaterialTheme.typography.body2.copy(color = ink),
                    )
                }
            }
        }
        compose.waitForIdle()
        capture("wear-math.png")
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("empty screenshot", bitmap.width > 0 && bitmap.height > 0)
        val directory = InstrumentationRegistry.getInstrumentation()
            .targetContext.getExternalFilesDir(null) ?: File("/sdcard")
        val file = File(directory, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("WEAR_SCREENSHOT=${file.absolutePath}")
    }
}
