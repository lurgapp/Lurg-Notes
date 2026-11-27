package pro.lurg.notes.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathTest {
    @Test fun parsesSubscriptsSuperscriptsAndCharges() {
        val row = parseMath("\\text{SO}_3^{2-}")
        val script = row.children.filterIsInstance<MathScript>().single()
        assertEquals("SO", script.base.inlineSpans().joinToString("") { it.text })
        assertEquals("3", script.sub?.inlineSpans()?.joinToString("") { it.text })
        assertEquals("2−", script.sup?.inlineSpans()?.joinToString("") { it.text })

        val spans = parseMath("\\text{Fe(OH)}_2").inlineSpans()
        assertEquals("Fe(OH)2", spans.joinToString("") { it.text })
        assertTrue(spans.single { it.text == "2" }.sub)
        assertFalse(spans.single { it.text == "2" }.sup)
    }

    @Test fun convertsSymbolsAndFractionsForInlineText() {
        assertEquals("NH4+ + OH− = NH3↑ + H2O", parseMath("\\text{NH}_4^+ + \\text{OH}^- = \\text{NH}_3\\uparrow + \\text{H}_2\\text{O}")
            .inlineSpans().joinToString("") { it.text })
        assertEquals("(0,95) / (95)", parseMath("\\frac{0{,}95}{95}").inlineSpans().joinToString("") { it.text })
        assertEquals("⇌", parseMath("\\rightleftharpoons").inlineSpans().joinToString("") { it.text })
    }

    @Test fun parsesDisplayMathAsStructuredRow() {
        val rows = parseMarkdown(
            "$$\\text{NH}_4\\text{NO}_3 + \\text{KOH} = \\text{KNO}_3 + \\text{NH}_3\\uparrow + \\text{H}_2\\text{O}$$"
        )
        val row = rows.single()
        assertTrue(row.spans.isEmpty())
        assertTrue(row.math is MathRow)
        assertEquals(
            "NH4NO3 + KOH = KNO3 + NH3↑ + H2O",
            (row.math as MathRow).inlineSpans().joinToString("") { it.text },
        )
    }

    @Test fun parsesElectronBalanceArray() {
        val source = "$$\\begin{array}{l\\|l\\|c} " +
            "\\text{Cl}_2^0 + 2e^- \\rightarrow 2\\text{Cl}^{-1} & 2 & \\text{восстановление} \\\\ " +
            "2\\text{O}^{-2} - 4e^- \\rightarrow \\text{O}_2^0 & 1 & \\text{окисление} \\end{array}$$"
        val array = (parseMarkdown(source).single().math as MathRow).children.single() as MathArray
        assertEquals(3, array.columns.size)
        assertEquals(2, array.rows.size)
        assertEquals(3, array.rows.first().size)
        assertTrue(array.columns[1].separatorBefore)
        assertTrue(array.columns[2].separatorBefore)
        assertEquals(
            "Cl20 + 2e− → 2Cl−1",
            array.rows.first().first().inlineSpans().joinToString("") { it.text },
        )
    }

    @Test fun parsesArrowLabelsAndRoots() {
        val formula = parseMarkdown("$$\\text{Fe(OH)}_2 \\xrightarrow{t^\\circ} \\text{FeO} + \\text{H}_2\\text{O}$$")
            .single().math as MathRow
        val arrow = formula.children.filterIsInstance<MathArrow>().single()
        assertNotNull(arrow.label)
        assertEquals(
            "Fe(OH)2 →(t°) FeO + H2O",
            formula.inlineSpans().joinToString("") { it.text },
        )
        assertEquals("√(x)", parseMath("\\sqrt{x}").inlineSpans().joinToString("") { it.text })
    }

    @Test fun leavesMathMarkupInsideCodeUntouched() {
        val fenced = parseMarkdown("```\n$$\\text{H}_2\\text{O}$$\n```").single()
        assertTrue(fenced.code)
        assertEquals("$$\\text{H}_2\\text{O}$$", fenced.spans.single().text)

        val inline = parseMarkdown("Код `\$x\$` и текст").single()
        assertEquals("Код \$x\$ и текст", inline.spans.joinToString("") { it.text })
    }

    @Test fun keepsCheckboxOffsetsAfterProtectedMath() {
        val source = "$$\\text{H}_2\\text{O}$$\n\n- [ ] Задача"
        val rows = parseMarkdown(source)
        val task = rows.mapNotNull { it.task }.single()
        assertFalse(task.checked)
        assertTrue(toggleTask(source, task).contains("- [x] Задача"))
    }

    @Test fun previewNeverExposesRawLatexWhenCutInsideMath() {
        val source = "## Вариант 1\n\n$$\\text{NH}_4\\text{NO}_3 + \\text{KOH} = \\text{KNO}_3 + \\text{NH}_3\\uparrow + \\text{H}_2\\text{O}$$"
        val rows = parseMarkdownPreview(source, 60)
        assertTrue(rows.any { it.math != null })
        val visible = rows.flatMap { it.spans + it.cells.flatten() }.joinToString("") { it.text }
        assertFalse(visible.contains("$"))
        assertFalse(visible.contains("\\text"))
    }

    @Test fun doesNotTurnCurrencyOrUnclosedDollarIntoMath() {
        val rows = parseMarkdown("Цена \$5 и \$10, формула \$x + 1")
        val text = rows.single().spans.joinToString("") { it.text }
        assertEquals("Цена \$5 и \$10, формула \$x + 1", text)
        assertNull(rows.single().math)
    }
}
