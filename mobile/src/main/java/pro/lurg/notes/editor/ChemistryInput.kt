package pro.lurg.notes.editor

/**
 * Converts a "chemical" notation that a student can type without knowing LaTeX into the small
 * LaTeX subset understood by [parseMath].
 *
 * Examples:
 *   H2O                      -> \text{H}_2\text{O}
 *   NH4+ + OH- -> NH3 + H2O  -> \text{NH}_4^{+} + \text{OH}^{-} \rightarrow ...
 *   SO4^2-                   -> \text{SO}_4^{2-}
 *   Cl2^0 + 2e^- -> 2Cl^-1 | 2 | восстановление
 *                            -> \begin{array}{l|l|l} ... \end{array}
 */
fun simpleFormulaToLatex(source: String): String {
  val cleaned = source.trim().removePrefix("$$").removeSuffix("$$").trim().removePrefix("$").removeSuffix("$").trim()
  if (cleaned.isEmpty()) return ""
  // Already LaTeX: do not try to reinterpret it.
  if ('\\' in cleaned) return cleaned
  val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
  if (lines.isEmpty()) return ""
  if (lines.any { '|' in it }) {
    val rows = lines.map { line -> line.split('|').map { convertCell(it.trim()) } }
    val columns = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val spec = (0 until columns).joinToString("|") { "l" }
    return "\\begin{array}{$spec} " + rows.joinToString(" \\\\ ") { row ->
      (row + List(columns - row.size) { "" }).joinToString(" & ")
    } + " \\end{array}"
  }
  return lines.joinToString(" \\\\ ") { convertLine(it) }
}

private fun convertCell(value: String): String = if (value.isBlank()) "" else convertLine(value)

private fun convertLine(value: String): String {
  val tokens = value.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
  return tokens.joinToString(" ") { convertToken(it) }
}

private fun convertToken(token: String): String {
  val operator = when (token) {
    "+" -> "+"
    "=" -> "="
    "-" -> "-"
    "->", "→", "⟶", "=>" -> "\\rightarrow"
    "<-", "←" -> "\\leftarrow"
    "<->", "↔", "<=>", "⇌" -> "\\rightleftharpoons"
    "↑" -> "\\uparrow"
    "↓" -> "\\downarrow"
    "·", "*", "⋅" -> "\\cdot"
    "|" -> "\\mid"
    else -> null
  }
  if (operator != null) return operator
  if (token.all { it.isDigit() }) return token

  val formulaLike = token.all { it.isLetterOrDigit() || it in "()[]^+-·⋅*." }
  if (!formulaLike) return "\\text{" + escapeText(token) + "}"

  val (body, charge) = splitCharge(token)
  if (body.isEmpty()) return "\\text{" + escapeText(token) + "}"
  val formula = formulaToLatex(body)
  return if (charge.isNullOrBlank()) formula else formula + "^{" + normalizeCharge(charge) + "}"
}

private fun splitCharge(token: String): Pair<String, String?> {
  val caret = token.lastIndexOf('^')
  if (caret >= 0 && caret < token.lastIndex) return token.substring(0, caret) to token.substring(caret + 1)
  val last = token.lastOrNull() ?: return token to null
  if (last != '+' && last != '-' && last != '−') return token to null
  val body = token.dropLast(1)
  if (body.isEmpty()) return token to null
  val digits = body.takeLastWhile { it.isDigit() }
  if (digits.isNotEmpty()) {
    val prefix = body.dropLast(digits.length)
    // Ca2+, Fe3+, O2- are monatomic ions: the digit belongs to the charge.
    // NH4+, SO42- style polyatomic groups keep the digit as a subscript.
    if (Regex("^[A-Z][a-z]?$").matches(prefix)) return prefix to digits + last
  }
  return body to last.toString()
}

private fun formulaToLatex(body: String): String {
  val out = StringBuilder()
  val text = StringBuilder()
  var index = 0
  fun flushText() {
    if (text.isEmpty()) return
    out.append("\\text{").append(text).append('}')
    text.setLength(0)
  }
  // Leading stoichiometric coefficient stays outside \text{}.
  if (index < body.length && body[index].isDigit()) {
    val start = index
    while (index < body.length && body[index].isDigit()) index++
    out.append(body, start, index)
  }
  while (index < body.length) {
    val char = body[index]
    when {
      char.isLetter() || char == '(' || char == ')' || char == '[' || char == ']' -> {
        text.append(char)
        index++
      }
      char.isDigit() -> {
        flushText()
        val start = index
        while (index < body.length && body[index].isDigit()) index++
        out.append("_{").append(body, start, index).append('}')
      }
      char == '·' || char == '*' || char == '⋅' -> {
        flushText()
        out.append("\\cdot ")
        index++
      }
      else -> {
        text.append(char)
        index++
      }
    }
  }
  flushText()
  return if (out.isEmpty()) "\\text{" + escapeText(body) + "}" else out.toString()
}

private fun normalizeCharge(charge: String): String {
  val value = charge.trim().replace('−', '-')
  return when (value) {
    "+" -> "+"
    "-" -> "-"
    else -> value
  }
}

private fun escapeText(value: String): String {
  val out = StringBuilder(value.length)
  for (char in value) {
    if (char in "\\{}%_#&$") out.append('\\')
    out.append(char)
  }
  return out.toString()
}
