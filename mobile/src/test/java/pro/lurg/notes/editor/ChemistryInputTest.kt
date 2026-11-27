package pro.lurg.notes.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class ChemistryInputTest {
  @Test fun convertsSimpleFormulas() {
    assertEquals("\\text{H}_{2}\\text{O}", simpleFormulaToLatex("H2O"))
    assertEquals("\\text{Fe(OH)}_{3}", simpleFormulaToLatex("Fe(OH)3"))
    assertEquals("\\text{C}_{6}\\text{H}_{12}\\text{O}_{6}", simpleFormulaToLatex("C6H12O6"))
  }

  @Test fun keepsChargesAndEquationsReadable() {
    assertEquals("\\text{NH}_{4}^{+} + \\text{OH}^{-}", simpleFormulaToLatex("NH4+ + OH-"))
    assertEquals("\\text{SO}_{4}^{2-}", simpleFormulaToLatex("SO4^2-"))
    assertEquals("\\text{Ca}^{2+}", simpleFormulaToLatex("Ca2+"))
    assertEquals(
      "2\\text{H}_{2} + \\text{O}_{2} \\rightarrow 2\\text{H}_{2}\\text{O}",
      simpleFormulaToLatex("2H2 + O2 -> 2H2O"),
    )
  }

  @Test fun buildsElectronBalanceArray() {
    val latex = simpleFormulaToLatex(
      "Cl2^0 + 2e^- -> 2Cl^-1 | 2 | восстановление\n2O^-2 - 4e^- -> O2^0 | 1 | окисление"
    )
    assertEquals(true, latex.startsWith("\\begin{array}{l|l|l}"))
    assertEquals(true, latex.contains("\\text{восстановление}"))
    assertEquals(true, latex.contains("\\text{окисление}"))
  }

  @Test fun leavesAdvancedLatexAlone() {
    assertEquals("\\frac{1}{2}", simpleFormulaToLatex("\\frac{1}{2}"))
  }
}
