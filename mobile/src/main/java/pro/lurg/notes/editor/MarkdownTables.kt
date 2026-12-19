package pro.lurg.notes.editor

enum class TableAlignment { LEFT, CENTER, RIGHT, NONE }

data class ParsedTable(
  val headers: List<String>,
  val alignments: List<TableAlignment>,
  val rows: List<List<String>>,
) {
  val columnCount: Int = maxOf(headers.size, alignments.size, rows.maxOfOrNull { it.size } ?: 0)
}

/** Preserve inline Markdown and safe `<br>` tags while interpreting escaped cell separators. */
object MarkdownTables {
  private val separatorCellRegex = Regex("""^:?-{1,}:?$""")

  fun isSeparatorLine(line: String): Boolean {
    val trimmed = line.trim()
    if ('|' !in trimmed || '-' !in trimmed) return false
    val parsed = cells(trimmed)
    return parsed.isNotEmpty() && parsed.all { separatorCellRegex.matches(it) }
  }

  fun alignment(separatorCell: String): TableAlignment {
    val cell = separatorCell.trim()
    if (!separatorCellRegex.matches(cell)) return TableAlignment.NONE
    val left = cell.startsWith(':')
    val right = cell.endsWith(':')
    return when {
      left && right -> TableAlignment.CENTER
      right -> TableAlignment.RIGHT
      left -> TableAlignment.LEFT
      else -> TableAlignment.NONE
    }
  }

  fun cells(line: String): List<String> {
    val source = line.trim()
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var index = 0
    while (index < source.length) {
      val character = source[index]
      if (character == '\\' && source.getOrNull(index + 1) in setOf('\\', '|')) {
        cell.append(source[index + 1]); index += 2; continue
      }
      if (character == '|') { cells += cell.toString().trim(); cell.clear() }
      else cell.append(character)
      index++
    }
    cells += cell.toString().trim()
    if (source.startsWith('|')) cells.removeAt(0)
    if (source.endsWith('|') && source.dropLast(1).takeLastWhile { it == '\\' }.length % 2 == 0 && cells.isNotEmpty()) {
      cells.removeAt(cells.lastIndex)
    }
    return cells
  }

  fun parse(markdown: String): ParsedTable? {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
      .map(String::trim)
      .filter(String::isNotBlank)
    if (lines.isEmpty()) return null
    val rawRows = lines.map(::cells).filter { it.isNotEmpty() }
    if (rawRows.isEmpty()) return null

    val hasSeparator = rawRows.size >= 2 && rawRows[1].all { separatorCellRegex.matches(it) }
    val headers = rawRows.first()
    val parsedAlignments = if (hasSeparator) rawRows[1].map(::alignment) else emptyList()
    val bodyRows = if (hasSeparator) rawRows.drop(2) else rawRows.drop(1).filterNot { row ->
      row.all { separatorCellRegex.matches(it) }
    }

    val columns = maxOf(headers.size, parsedAlignments.size, bodyRows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    fun pad(row: List<String>) = if (row.size >= columns) row else row + List(columns - row.size) { "" }
    val alignments = if (parsedAlignments.size >= columns) parsedAlignments.take(columns)
    else parsedAlignments + List(columns - parsedAlignments.size) { TableAlignment.NONE }

    return ParsedTable(
      headers = pad(headers),
      alignments = alignments,
      rows = bodyRows.map(::pad),
    )
  }

  fun rows(markdown: String): List<List<String>> {
    val parsed = parse(markdown) ?: return emptyList()
    return buildList {
      add(parsed.headers)
      addAll(parsed.rows)
    }
  }

  fun serialize(rows: List<List<String>>, alignments: List<TableAlignment> = emptyList()): String {
    val columns = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val normalized = rows.ifEmpty { listOf(List(columns) { "" }) }.map { it + List(columns - it.size) { "" } }
    fun escapeCell(value: String): String =
      value.replace("\\", "\\\\").replace("|", "\\|").replace("\r\n", "\n").replace('\r', '\n').replace("\n", "<br>")
    fun line(cells: List<String>) = "| ${cells.joinToString(" | ", transform = ::escapeCell)} |"
    fun separatorCell(index: Int) = when (alignments.getOrNull(index) ?: TableAlignment.NONE) {
      TableAlignment.LEFT -> ":---"
      TableAlignment.CENTER -> ":---:"
      TableAlignment.RIGHT -> "---:"
      TableAlignment.NONE -> "---"
    }
    return buildList {
      add(line(normalized.first()))
      add("| ${List(columns, ::separatorCell).joinToString(" | ")} |")
      normalized.drop(1).forEach { add(line(it)) }
    }.joinToString("\n")
  }
}
